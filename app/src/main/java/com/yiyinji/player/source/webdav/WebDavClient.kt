package com.yiyinji.player.source.webdav

import com.yiyinji.player.model.MediaAlbum
import com.yiyinji.player.model.MediaSourceType
import com.yiyinji.player.model.MediaTrack
import com.yiyinji.player.model.MediaTreeNode
import com.yiyinji.player.model.WebDavConfig
import com.yiyinji.player.source.local.LibraryHelpers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.StringReader
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

/** 标准 RFC 4918 WebDAV 目录项。 */
data class DavEntry(
    val href: String,
    val absoluteUrl: String,
    val relativePath: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long = 0L,
    val lastModified: String = "",
)

/**
 * 轻量标准 RFC 4918 WebDAV 客户端（纯 OkHttp + XmlPullParser，零重型依赖）。
 * 兼容 Alist / OpenList / 群晖 / 坚果云 / Nextcloud / Apache / Nginx 等标准 WebDAV 服务。
 */
class WebDavClient(
    private val client: OkHttpClient = DEFAULT_CLIENT,
) {
    /** 测试 WebDAV 连通性与认证，成功返回根目录项数量描述。 */
    suspend fun testConnection(config: WebDavConfig): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val entries = listDirectory(config, config.rootPath)
            val dirs = entries.count { it.isDirectory }
            val files = entries.size - dirs
            "连接成功（根目录含 $dirs 个文件夹、$files 个文件）"
        }
    }

    /** 列出指定目录（Depth: 1），自动过滤目录自身。 */
    suspend fun listDirectory(config: WebDavConfig, relativePath: String): List<DavEntry> = withContext(Dispatchers.IO) {
        val url = buildTargetUrl(config.baseUrl, relativePath, ensureTrailingSlash = true)
        val reqBuilder = Request.Builder()
            .url(url)
            .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML_MEDIA_TYPE))
            .header("Depth", "1")
            .header("Accept", "application/xml, text/xml;q=0.9, */*;q=0.8")
        applyAuth(reqBuilder, config)

        client.newCall(reqBuilder.build()).execute().use { resp ->
            val code = resp.code
            val bodyBytes = resp.body?.source()?.let { src ->
                src.request(MAX_XML_BYTES + 1L)
                val buf = src.buffer
                if (buf.size > MAX_XML_BYTES) throw IOException("WebDAV 目录响应过大，已中止解析")
                buf.readByteArray()
            } ?: ByteArray(0)
            val body = String(bodyBytes, StandardCharsets.UTF_8)
            if (code == 401 || code == 403) {
                throw IOException("WebDAV 认证失败（HTTP $code），请检查用户名或密码")
            }
            if (code !in 200..299) {
                throw IOException("WebDAV 目录读取失败（HTTP $code）")
            }
            parsePropfindXml(body, url, config.baseUrl)
        }
    }

    /**
     * 扫描 WebDAV 根目录，返回专辑列表：
     * - 根目录下的子文件夹作为专辑（封面/音轨数按需懒加载或在单层探测时补齐）；
     * - 若根目录直接包含音频文件，也会把根目录本身作为一个专辑展示。
     */
    suspend fun listRootAlbums(config: WebDavConfig): List<MediaAlbum> = withContext(Dispatchers.IO) {
        val rootPath = normalizeRelativePath(config.rootPath)
        val entries = listDirectory(config, rootPath)
        val albums = ArrayList<MediaAlbum>()

        val directAudios = entries.filter { !it.isDirectory && LibraryHelpers.isAudioFile(it.name) }
        val directCover = LibraryHelpers.pickCoverName(entries.filter { !it.isDirectory }.map { it.name })
            ?.let { coverName -> entries.firstOrNull { !it.isDirectory && it.name == coverName }?.absoluteUrl.orEmpty() }
            .orEmpty()
        val directHasSub = entries.any { !it.isDirectory && LibraryHelpers.isSubtitleFile(it.name) }

        if (directAudios.isNotEmpty()) {
            val albumId = LibraryHelpers.stableWebDavAlbumId(config.id, rootPath)
            albums.add(
                MediaAlbum(
                    albumId = albumId,
                    sourceType = MediaSourceType.WEBDAV,
                    sourceId = config.id,
                    title = config.name.ifBlank { "WebDAV 根目录" },
                    subtitle = "WebDAV · ${config.name}",
                    pathOrUri = rootPath,
                    coverUri = directCover,
                    coverAuthConfigId = config.id,
                    trackCount = directAudios.size,
                    hasSubtitle = directHasSub,
                ),
            )
        }

        val subDirs = entries.filter { it.isDirectory }.sortedBy { it.name.lowercase() }
        for (dir in subDirs) {
            val albumId = LibraryHelpers.stableWebDavAlbumId(config.id, dir.relativePath)
            albums.add(
                MediaAlbum(
                    albumId = albumId,
                    sourceType = MediaSourceType.WEBDAV,
                    sourceId = config.id,
                    title = dir.name,
                    subtitle = "WebDAV · ${config.name}",
                    pathOrUri = dir.relativePath,
                    coverUri = "",
                    coverAuthConfigId = config.id,
                    trackCount = 0,
                    hasSubtitle = false,
                ),
            )
        }
        albums
    }

    /**
     * 递归加载某个 WebDAV 专辑目录的完整目录树、音轨列表与封面 URL（最大深度 4，防循环）。
     */
    suspend fun loadAlbumDetail(
        config: WebDavConfig,
        album: MediaAlbum,
        maxDepth: Int = 4,
    ): Triple<MediaTreeNode, List<MediaTrack>, String> = withContext(Dispatchers.IO) {
        val allTracks = ArrayList<MediaTrack>()
        var detectedCover = album.coverUri

        suspend fun walk(relPath: String, folderName: String, folderPathDisplay: String, depth: Int): MediaTreeNode {
            val entries = listDirectory(config, relPath)
            val files = entries.filter { !it.isDirectory }
            val dirs = entries.filter { it.isDirectory }.sortedBy { it.name.lowercase() }

            if (detectedCover.isBlank()) {
                val coverName = LibraryHelpers.pickCoverName(files.map { it.name })
                if (coverName != null) {
                    detectedCover = files.firstOrNull { it.name == coverName }?.absoluteUrl.orEmpty()
                }
            }

            val subFiles = files.filter { LibraryHelpers.isSubtitleFile(it.name) }
            val audioFiles = files.filter { LibraryHelpers.isAudioFile(it.name) }.sortedBy { it.name.lowercase() }

            val children = ArrayList<MediaTreeNode>()
            if (depth < maxDepth) {
                for (d in dirs) {
                    val childDisplayPath = if (folderPathDisplay.isBlank()) d.name else "$folderPathDisplay/${d.name}"
                    val childNode = walk(d.relativePath, d.name, childDisplayPath, depth + 1)
                    if (childNode.audioCount > 0) {
                        children.add(childNode)
                    }
                }
            }

            for (af in audioFiles) {
                val matchedSub = LibraryHelpers.matchSidecarSubtitle(af.name, subFiles.map { it.name })
                    ?.let { subName -> subFiles.firstOrNull { it.name == subName } }
                val ext = LibraryHelpers.extensionOf(af.name).ifBlank { "mp3" }
                val track = MediaTrack(
                    canonicalKey = LibraryHelpers.stableWebDavTrackKey(config.id, af.relativePath),
                    sourceType = MediaSourceType.WEBDAV,
                    sourceId = config.id,
                    albumId = album.albumId,
                    albumTitle = album.title,
                    title = LibraryHelpers.stripExtension(af.name),
                    folderPath = folderPathDisplay,
                    mediaUri = af.absoluteUrl,
                    sizeBytes = af.sizeBytes,
                    ext = ext,
                    sidecarSubUri = matchedSub?.absoluteUrl.orEmpty(),
                    sidecarSubExt = matchedSub?.let { LibraryHelpers.extensionOf(it.name) }.orEmpty(),
                )
                allTracks.add(track)
                children.add(
                    MediaTreeNode(
                        name = track.title,
                        isFolder = false,
                        path = af.relativePath,
                        track = track,
                        audioCount = 1,
                    ),
                )
            }

            val totalAudio = children.sumOf { it.audioCount }
            return MediaTreeNode(
                name = folderName,
                isFolder = true,
                path = relPath,
                children = children,
                audioCount = totalAudio,
            )
        }

        val rootTree = walk(album.pathOrUri, album.title, "", 0)
        Triple(rootTree, allTracks, detectedCover)
    }

    /** 读取 WebDAV 上的纯文本文件（用于加载同目录外挂 .lrc/.vtt/.srt 字幕；严格同源校验并限制 5 MB）。 */
    suspend fun readTextFile(config: WebDavConfig, fileUrl: String): String = withContext(Dispatchers.IO) {
        requireSameOrigin(config.baseUrl, fileUrl)
        val reqBuilder = Request.Builder().url(fileUrl).get()
        applyAuth(reqBuilder, config)
        client.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("读取远程字幕失败（HTTP ${resp.code}）")
            val bodyBytes = resp.body?.source()?.let { src ->
                src.request(MAX_SUBTITLE_BYTES + 1L)
                val buf = src.buffer
                if (buf.size > MAX_SUBTITLE_BYTES) throw IOException("远程字幕文件超过 5 MB 上限")
                buf.readByteArray()
            } ?: ByteArray(0)
            String(bodyBytes, StandardCharsets.UTF_8)
        }
    }

    /** 将 WebDAV 音频文件流式下载到本地缓存文件（严格同源校验，支持取消与原子替换）。 */
    suspend fun downloadToFile(
        config: WebDavConfig,
        fileUrl: String,
        destFile: File,
        onProgress: (Float) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): File = withContext(Dispatchers.IO) {
        requireSameOrigin(config.baseUrl, fileUrl)
        destFile.parentFile?.mkdirs()
        val partFile = File(destFile.parentFile, "${destFile.name}.part")
        val reqBuilder = Request.Builder().url(fileUrl).get()
        applyAuth(reqBuilder, config)

        val call = client.newCall(reqBuilder.build())
        try {
            call.execute().use { resp ->
                if (resp.code == 401 || resp.code == 403) {
                    throw IOException("WebDAV 下载认证失败（HTTP ${resp.code}）")
                }
                if (!resp.isSuccessful) {
                    throw IOException("WebDAV 下载失败（HTTP ${resp.code}）")
                }
                val body = resp.body ?: throw IOException("WebDAV 返回空响应体")
                val total = body.contentLength()
                var downloaded = 0L
                val buf = ByteArray(64 * 1024)

                FileOutputStream(partFile).use { fos ->
                    body.byteStream().use { input ->
                        while (true) {
                            if (isCancelled()) {
                                call.cancel()
                                throw CancellationException("下载已取消")
                            }
                            val n = input.read(buf)
                            if (n < 0) break
                            if (n > 0) {
                                fos.write(buf, 0, n)
                                downloaded += n
                                if (total > 0L) {
                                    onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                                }
                            }
                        }
                        fos.flush()
                    }
                }
            }
            if (destFile.exists()) destFile.delete()
            if (!partFile.renameTo(destFile)) {
                partFile.copyTo(destFile, overwrite = true)
                runCatching { partFile.delete() }
            }
            onProgress(1f)
            destFile
        } catch (t: Throwable) {
            runCatching { if (partFile.exists()) partFile.delete() }
            throw t
        }
    }

    private fun applyAuth(builder: Request.Builder, config: WebDavConfig) {
        if (config.username.isNotBlank() || config.password.isNotBlank()) {
            builder.header("Authorization", Credentials.basic(config.username, config.password, StandardCharsets.UTF_8))
        }
    }

    companion object {
        private const val MAX_XML_BYTES = 10L * 1024L * 1024L
        private const val MAX_SUBTITLE_BYTES = 5L * 1024L * 1024L
        private val XML_MEDIA_TYPE = "application/xml; charset=utf-8".toMediaType()
        private const val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8"?>
<d:propfind xmlns:d="DAV:">
  <d:prop>
    <d:resourcetype/>
    <d:getcontentlength/>
    <d:getlastmodified/>
  </d:prop>
</d:propfind>"""

        private val DEFAULT_CLIENT: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()

        internal fun normalizeRelativePath(path: String): String {
            val trimmed = path.trim()
            if (trimmed.isEmpty() || trimmed == "/") return "/"
            val cleaned = "/" + trimmed.trim('/')
            return cleaned
        }

        internal fun buildTargetUrl(baseUrl: String, relativePath: String, ensureTrailingSlash: Boolean): String {
            val base = baseUrl.trim().let {
                if (it.startsWith("http://", true) || it.startsWith("https://", true)) it else "https://$it"
            }.trimEnd('/')
            val rel = normalizeRelativePath(relativePath)
            val encodedRel = if (rel == "/") {
                "/"
            } else {
                val safeSegments = rel.split('/').filter { it.isNotEmpty() && it != "." && it != ".." }
                if (safeSegments.isEmpty()) {
                    "/"
                } else {
                    safeSegments.joinToString("/", prefix = "/") { seg ->
                        URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
                    }
                }
            }
            val joined = if (encodedRel == "/") "$base/" else "$base$encodedRel"
            return if (ensureTrailingSlash && !joined.endsWith("/")) "$joined/" else joined
        }

        /** 解析 RFC 4918 PROPFIND 多状态 XML（Android 与纯 JVM 均原生支持，且禁用 DOCTYPE 防 XXE）。 */
        internal fun parsePropfindXml(
            xml: String,
            requestUrl: String,
            baseUrl: String,
        ): List<DavEntry> {
            val reqUri = URI.create(requestUrl)
            val reqPathNorm = decodePath(reqUri.rawPath.orEmpty()).trimEnd('/')
            val baseNorm = baseUrl.trim().let {
                if (it.startsWith("http://", true) || it.startsWith("https://", true)) it else "https://$it"
            }.trimEnd('/')
            val baseUri = URI.create(if (baseNorm.endsWith("/")) baseNorm else "$baseNorm/")
            val basePathNorm = decodePath(baseUri.rawPath.orEmpty()).trimEnd('/')

            val dbf = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                runCatching { isXIncludeAware = false }
                runCatching { isExpandEntityReferences = false }
            }
            val doc = dbf.newDocumentBuilder().parse(InputSource(StringReader(xml)))
            val responses = doc.getElementsByTagNameNS("*", "response")

            val out = ArrayList<DavEntry>()
            for (i in 0 until responses.length) {
                val respNode = responses.item(i) as? Element ?: continue
                val rawHref = findFirstTagText(respNode, "href").trim()
                if (rawHref.isEmpty()) continue

                val resolved = runCatching { reqUri.resolve(rawHref).normalize() }.getOrNull() ?: continue
                val resScheme = resolved.scheme?.lowercase().orEmpty()
                if (resScheme != "http" && resScheme != "https") continue
                if (!isSameOriginUri(baseUri, resolved)) continue

                val itemDecodedPath = decodePath(resolved.rawPath.orEmpty()).trimEnd('/')
                if (!isWithinBasePath(itemDecodedPath, basePathNorm)) continue
                if (itemDecodedPath == reqPathNorm) continue

                val isCollection = hasTag(respNode, "collection")
                val contentLength = findFirstTagText(respNode, "getcontentlength").trim().toLongOrNull() ?: 0L
                val lastModified = findFirstTagText(respNode, "getlastmodified").trim()

                val isDir = isCollection || rawHref.endsWith("/")
                val relPath = extractRelativePath(itemDecodedPath, basePathNorm)
                val displayName = relPath.trimEnd('/').substringAfterLast('/').ifBlank {
                    itemDecodedPath.substringAfterLast('/')
                }
                if (displayName.isBlank()) continue
                val absUrl = resolved.toASCIIString()
                out.add(
                    DavEntry(
                        href = rawHref,
                        absoluteUrl = absUrl,
                        relativePath = relPath,
                        name = displayName,
                        isDirectory = isDir,
                        sizeBytes = contentLength.coerceAtLeast(0L),
                        lastModified = lastModified,
                    ),
                )
            }
            return out
        }

        private fun findFirstTagText(parent: Element, localName: String): String {
            val nodes = parent.getElementsByTagNameNS("*", localName)
            for (i in 0 until nodes.length) {
                val n = nodes.item(i)
                if (n.nodeType == Node.ELEMENT_NODE) {
                    val t = n.textContent
                    if (!t.isNullOrBlank()) return t
                }
            }
            return ""
        }

        private fun hasTag(parent: Element, localName: String): Boolean =
            parent.getElementsByTagNameNS("*", localName).length > 0

        private fun decodePath(rawPath: String): String {
            return runCatching {
                URLDecoder.decode(rawPath.replace("+", "%2B"), "UTF-8")
            }.getOrDefault(rawPath)
        }

        private fun effectivePort(uri: URI): Int = when {
            uri.port > 0 -> uri.port
            uri.scheme.equals("https", ignoreCase = true) -> 443
            uri.scheme.equals("http", ignoreCase = true) -> 80
            else -> -1
        }

        private fun isSameOriginUri(baseUri: URI, targetUri: URI): Boolean {
            val baseScheme = baseUri.scheme?.lowercase().orEmpty()
            val targetScheme = targetUri.scheme?.lowercase().orEmpty()
            val baseHost = baseUri.host?.lowercase().orEmpty()
            val targetHost = targetUri.host?.lowercase().orEmpty()
            return baseScheme == targetScheme &&
                baseHost.isNotEmpty() &&
                baseHost == targetHost &&
                effectivePort(baseUri) == effectivePort(targetUri)
        }

        private fun isWithinBasePath(itemDecodedPath: String, basePathNorm: String): Boolean {
            if (basePathNorm.isEmpty()) return true
            return itemDecodedPath == basePathNorm || itemDecodedPath.startsWith("$basePathNorm/")
        }

        internal fun requireSameOrigin(baseUrl: String, targetUrl: String) {
            val baseNorm = baseUrl.trim().let {
                if (it.startsWith("http://", true) || it.startsWith("https://", true)) it else "https://$it"
            }.trimEnd('/')
            val baseUri = runCatching { URI.create(if (baseNorm.endsWith("/")) baseNorm else "$baseNorm/").normalize() }.getOrNull()
                ?: throw IOException("无效的 WebDAV 服务器地址")
            val targetUri = runCatching { URI.create(targetUrl.trim()).normalize() }.getOrNull()
                ?: throw IOException("无效的 WebDAV 目标文件地址")
            val targetScheme = targetUri.scheme?.lowercase().orEmpty()
            val basePathNorm = decodePath(baseUri.rawPath.orEmpty()).trimEnd('/')
            val targetPathNorm = decodePath(targetUri.rawPath.orEmpty()).trimEnd('/')
            if ((targetScheme != "http" && targetScheme != "https") ||
                !isSameOriginUri(baseUri, targetUri) ||
                !isWithinBasePath(targetPathNorm, basePathNorm)
            ) {
                throw IOException("安全拦截：拒绝向非目标 WebDAV 主机或越界路径发送认证请求")
            }
        }

        private fun extractRelativePath(itemDecodedPath: String, basePathNorm: String): String {
            val stripped = when {
                basePathNorm.isEmpty() -> itemDecodedPath
                itemDecodedPath == basePathNorm -> "/"
                itemDecodedPath.startsWith("$basePathNorm/") -> itemDecodedPath.removePrefix(basePathNorm)
                else -> itemDecodedPath
            }
            return normalizeRelativePath(stripped)
        }
    }
}

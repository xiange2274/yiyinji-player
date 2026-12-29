package com.yiyinji.player.source.local

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.yiyinji.player.model.LocalFolderConfig
import com.yiyinji.player.model.MediaAlbum
import com.yiyinji.player.model.MediaSourceType
import com.yiyinji.player.model.MediaTrack
import com.yiyinji.player.model.MediaTreeNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.Locale

/**
 * 纯 Kotlin 媒体库辅助函数（音频/图片/字幕判定、同名字幕匹配、稳定 key 生成，便于 JVM 单测）。
 */
object LibraryHelpers {
    private val AUDIO_EXTS = setOf("mp3", "wav", "flac", "m4a", "m4b", "aac", "ogg", "oga", "opus", "wma", "aiff", "aif")
    private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp", "bmp")
    private val SUBTITLE_EXTS = setOf("lrc", "vtt", "srt")
    private val COVER_KEYWORDS = listOf("cover", "folder", "front", "jacket", "album", "thumb", "main")

    fun extensionOf(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        if (dot <= 0 || dot >= fileName.length - 1) return ""
        return fileName.substring(dot + 1).lowercase(Locale.ROOT)
    }

    fun stripExtension(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        if (dot <= 0 || dot >= fileName.length - 1) return fileName
        val ext = fileName.substring(dot + 1).lowercase(Locale.ROOT)
        return if (ext in AUDIO_EXTS || ext in IMAGE_EXTS || ext in SUBTITLE_EXTS) {
            fileName.substring(0, dot)
        } else {
            fileName
        }
    }

    fun isAudioFile(fileName: String): Boolean = extensionOf(fileName) in AUDIO_EXTS

    fun isImageFile(fileName: String): Boolean = extensionOf(fileName) in IMAGE_EXTS

    fun isSubtitleFile(fileName: String): Boolean = extensionOf(fileName) in SUBTITLE_EXTS

    /** 从同目录图片列表中挑选最合适的封面文件（优先 cover/folder/front，其次首张图片）。 */
    fun pickCoverName(fileNames: List<String>): String? {
        val images = fileNames.filter { isImageFile(it) }.sortedBy { it.lowercase(Locale.ROOT) }
        if (images.isEmpty()) return null
        for (kw in COVER_KEYWORDS) {
            val hit = images.firstOrNull { stripExtension(it).lowercase(Locale.ROOT).contains(kw) }
            if (hit != null) return hit
        }
        return images.first()
    }

    /** 为某音频文件匹配同目录下的同名字幕（优先精确同名，其次忽略音频后缀，优先 lrc > vtt > srt）。 */
    fun matchSidecarSubtitle(audioFileName: String, subtitleFileNames: List<String>): String? {
        if (subtitleFileNames.isEmpty()) return null
        val audioStem = stripExtension(audioFileName).trim().lowercase(Locale.ROOT)
        val audioFull = audioFileName.trim().lowercase(Locale.ROOT)
        val priority = mapOf("lrc" to 0, "vtt" to 1, "srt" to 2)
        val candidates = subtitleFileNames
            .filter { isSubtitleFile(it) }
            .sortedBy { priority[extensionOf(it)] ?: 9 }

        // 1) 同名匹配：track.mp3 -> track.lrc / track.mp3.lrc
        for (sub in candidates) {
            val subStem = stripExtension(sub).trim().lowercase(Locale.ROOT)
            if (subStem == audioStem || subStem == audioFull) return sub
        }
        // 2) 去空白和标点后的归一化匹配
        val normAudio = normalizeStem(audioStem)
        if (normAudio.length >= 3) {
            for (sub in candidates) {
                val normSub = normalizeStem(stripExtension(sub))
                if (normSub == normAudio) return sub
            }
        }
        return null
    }

    private fun normalizeStem(s: String): String =
        s.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }

    fun stableSha256Prefix(input: String, length: Int = 24): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest(input.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) sb.append(String.format(Locale.US, "%02x", b))
        return sb.toString().take(length)
    }

    fun stableSafAlbumId(treeUri: String, docId: String): String =
        "saf_alb_" + stableSha256Prefix("$treeUri|$docId")

    fun stableSafTrackKey(treeUri: String, docId: String): String =
        "saf_" + stableSha256Prefix("$treeUri|$docId")

    fun stableMediaStoreAlbumId(bucketKey: String): String =
        "ms_alb_" + stableSha256Prefix(bucketKey)

    fun stableMediaStoreTrackKey(bucketKey: String, displayName: String): String =
        "ms_" + stableSha256Prefix("$bucketKey/$displayName")

    fun stableWebDavAlbumId(configId: String, relativePath: String): String =
        "dav_alb_" + stableSha256Prefix("$configId|$relativePath")

    fun stableWebDavTrackKey(configId: String, relativePath: String): String =
        "dav_" + stableSha256Prefix("$configId|$relativePath")
}

/**
 * 本地媒体库仓库：
 * 1) SAF 授权文件夹递归扫描（零高危存储权限，自动识别子目录专辑、封面与同名字幕）；
 * 2) MediaStore 系统音频库快捷扫描（按文件夹/专辑聚合，可选开关）。
 */
class LocalLibraryRepository(private val context: Context) {

    private data class DocEntry(
        val docId: String,
        val name: String,
        val isDir: Boolean,
        val sizeBytes: Long,
        val lastModified: Long,
        val contentUri: Uri,
    )

    /** 扫描所有已授权的 SAF 本地目录，生成专辑列表。 */
    suspend fun scanSafFolders(folders: List<LocalFolderConfig>): List<MediaAlbum> = withContext(Dispatchers.IO) {
        val albums = ArrayList<MediaAlbum>()
        for (folder in folders) {
            val treeUri = runCatching { Uri.parse(folder.treeUri) }.getOrNull() ?: continue
            val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: continue
            val children = queryDocChildren(treeUri, rootDocId)

            val directAudios = children.filter { !it.isDir && LibraryHelpers.isAudioFile(it.name) }
            val directCover = LibraryHelpers.pickCoverName(children.filter { !it.isDir }.map { it.name })
                ?.let { name -> children.firstOrNull { !it.isDir && it.name == name }?.contentUri?.toString().orEmpty() }
                .orEmpty()
            val directHasSub = children.any { !it.isDir && LibraryHelpers.isSubtitleFile(it.name) }

            if (directAudios.isNotEmpty()) {
                albums.add(
                    MediaAlbum(
                        albumId = LibraryHelpers.stableSafAlbumId(folder.treeUri, rootDocId),
                        sourceType = MediaSourceType.LOCAL_SAF,
                        sourceId = folder.treeUri,
                        title = folder.displayName.ifBlank { "本地文件夹" },
                        subtitle = "本地目录",
                        pathOrUri = rootDocId,
                        coverUri = directCover,
                        trackCount = directAudios.size,
                        hasSubtitle = directHasSub,
                        addedAt = folder.addedAt,
                    ),
                )
            }

            val subDirs = children.filter { it.isDir }.sortedBy { it.name.lowercase(Locale.ROOT) }
            for (sub in subDirs) {
                val summary = quickInspectSafDir(treeUri, sub.docId, maxDepth = 3)
                if (summary.audioCount > 0) {
                    albums.add(
                        MediaAlbum(
                            albumId = LibraryHelpers.stableSafAlbumId(folder.treeUri, sub.docId),
                            sourceType = MediaSourceType.LOCAL_SAF,
                            sourceId = folder.treeUri,
                            title = sub.name,
                            subtitle = "本地 · ${folder.displayName}",
                            pathOrUri = sub.docId,
                            coverUri = summary.coverUri,
                            trackCount = summary.audioCount,
                            hasSubtitle = summary.hasSubtitle,
                            addedAt = sub.lastModified,
                        ),
                    )
                }
            }
        }
        albums
    }

    /** 加载某个 SAF 专辑的完整目录树与音轨列表。 */
    suspend fun loadSafAlbumDetail(
        album: MediaAlbum,
        maxDepth: Int = 5,
    ): Triple<MediaTreeNode, List<MediaTrack>, String> = withContext(Dispatchers.IO) {
        val treeUri = Uri.parse(album.sourceId)
        val allTracks = ArrayList<MediaTrack>()
        var detectedCover = album.coverUri

        fun walk(docId: String, folderName: String, folderPathDisplay: String, depth: Int): MediaTreeNode {
            val entries = queryDocChildren(treeUri, docId)
            val files = entries.filter { !it.isDir }
            val dirs = entries.filter { it.isDir }.sortedBy { it.name.lowercase(Locale.ROOT) }

            if (detectedCover.isBlank()) {
                val coverName = LibraryHelpers.pickCoverName(files.map { it.name })
                if (coverName != null) {
                    detectedCover = files.firstOrNull { it.name == coverName }?.contentUri?.toString().orEmpty()
                }
            }

            val subFiles = files.filter { LibraryHelpers.isSubtitleFile(it.name) }
            val audioFiles = files.filter { LibraryHelpers.isAudioFile(it.name) }.sortedBy { it.name.lowercase(Locale.ROOT) }

            val children = ArrayList<MediaTreeNode>()
            if (depth < maxDepth) {
                for (d in dirs) {
                    val nextPath = if (folderPathDisplay.isBlank()) d.name else "$folderPathDisplay/${d.name}"
                    val childNode = walk(d.docId, d.name, nextPath, depth + 1)
                    if (childNode.audioCount > 0) children.add(childNode)
                }
            }

            for (af in audioFiles) {
                val matchedSub = LibraryHelpers.matchSidecarSubtitle(af.name, subFiles.map { it.name })
                    ?.let { subName -> subFiles.firstOrNull { it.name == subName } }
                val ext = LibraryHelpers.extensionOf(af.name).ifBlank { "mp3" }
                val track = MediaTrack(
                    canonicalKey = LibraryHelpers.stableSafTrackKey(album.sourceId, af.docId),
                    sourceType = MediaSourceType.LOCAL_SAF,
                    sourceId = album.sourceId,
                    albumId = album.albumId,
                    albumTitle = album.title,
                    title = LibraryHelpers.stripExtension(af.name),
                    folderPath = folderPathDisplay,
                    mediaUri = af.contentUri.toString(),
                    sizeBytes = af.sizeBytes,
                    ext = ext,
                    sidecarSubUri = matchedSub?.contentUri?.toString().orEmpty(),
                    sidecarSubExt = matchedSub?.let { LibraryHelpers.extensionOf(it.name) }.orEmpty(),
                )
                allTracks.add(track)
                children.add(
                    MediaTreeNode(
                        name = track.title,
                        isFolder = false,
                        path = af.docId,
                        track = track,
                        audioCount = 1,
                    ),
                )
            }

            return MediaTreeNode(
                name = folderName,
                isFolder = true,
                path = docId,
                children = children,
                audioCount = children.sumOf { it.audioCount },
            )
        }

        val rootTree = walk(album.pathOrUri, album.title, "", 0)
        Triple(rootTree, allTracks, detectedCover)
    }

    /**
     * 扫描系统音频库（MediaStore），按目录/专辑聚合为专辑与音轨映射。
     * 权限未授予时安全返回空结果，绝不崩溃。
     */
    suspend fun scanMediaStore(): Pair<List<MediaAlbum>, Map<String, List<MediaTrack>>> = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.SIZE)
            add(MediaStore.Audio.Media.DATE_MODIFIED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Audio.Media.RELATIVE_PATH)
                add(MediaStore.Audio.Media.BUCKET_DISPLAY_NAME)
            }
        }.toTypedArray()

        val grouped = LinkedHashMap<String, MutableList<MediaTrack>>()
        val albumCovers = HashMap<String, String>()
        val albumNames = HashMap<String, String>()
        val albumTimes = HashMap<String, Long>()

        runCatching {
            resolver.query(
                uri,
                projection,
                "${MediaStore.Audio.Media.DURATION} >= ?",
                arrayOf("3000"),
                "${MediaStore.Audio.Media.DATE_MODIFIED} DESC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(MediaStore.Audio.Media._ID)
                val nameIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                val titleIdx = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                val albumIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                val albumIdIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                val durIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                val sizeIdx = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
                val modIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)
                val relIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else -1
                val bucketIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.BUCKET_DISPLAY_NAME)
                } else -1

                var count = 0
                while (cursor.moveToNext() && count < 3000) {
                    if (idIdx < 0 || nameIdx < 0) break
                    val id = cursor.getLong(idIdx)
                    val displayName = cursor.getString(nameIdx) ?: continue
                    if (!LibraryHelpers.isAudioFile(displayName)) continue
                    count++

                    val relPath = if (relIdx >= 0) cursor.getString(relIdx).orEmpty().trimEnd('/') else ""
                    val bucketName = if (bucketIdx >= 0) cursor.getString(bucketIdx).orEmpty() else ""
                    val mediaAlbumName = if (albumIdx >= 0) cursor.getString(albumIdx).orEmpty() else ""
                    val groupKey = relPath.ifBlank { mediaAlbumName.ifBlank { "系统音频" } }
                    val groupTitle = bucketName.ifBlank {
                        relPath.substringAfterLast('/').ifBlank { mediaAlbumName.ifBlank { "系统音频" } }
                    }
                    val albumId = LibraryHelpers.stableMediaStoreAlbumId(groupKey)
                    albumNames.putIfAbsent(albumId, groupTitle)

                    val modSec = if (modIdx >= 0) cursor.getLong(modIdx) * 1000L else 0L
                    albumTimes[albumId] = maxOf(albumTimes[albumId] ?: 0L, modSec)

                    if (!albumCovers.containsKey(albumId) && albumIdIdx >= 0) {
                        val msAlbumId = cursor.getLong(albumIdIdx)
                        if (msAlbumId > 0L) {
                            albumCovers[albumId] = ContentUris.withAppendedId(
                                Uri.parse("content://media/external/audio/albumart"),
                                msAlbumId,
                            ).toString()
                        }
                    }

                    val contentUri = ContentUris.withAppendedId(uri, id).toString()
                    val title = LibraryHelpers.stripExtension(displayName).ifBlank {
                        if (titleIdx >= 0) cursor.getString(titleIdx).orEmpty() else displayName
                    }
                    val durationMs = if (durIdx >= 0) cursor.getLong(durIdx) else 0L
                    val sizeBytes = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                    val ext = LibraryHelpers.extensionOf(displayName).ifBlank { "mp3" }

                    val track = MediaTrack(
                        canonicalKey = LibraryHelpers.stableMediaStoreTrackKey(groupKey, displayName),
                        sourceType = MediaSourceType.LOCAL_MEDIASTORE,
                        sourceId = "mediastore",
                        albumId = albumId,
                        albumTitle = groupTitle,
                        title = title,
                        folderPath = relPath,
                        mediaUri = contentUri,
                        sizeBytes = sizeBytes,
                        durationSec = durationMs / 1000.0,
                        ext = ext,
                    )
                    grouped.getOrPut(albumId) { ArrayList() }.add(track)
                }
            }
        }

        val albums = grouped.map { (albumId, tracks) ->
            tracks.sortBy { it.title.lowercase(Locale.ROOT) }
            MediaAlbum(
                albumId = albumId,
                sourceType = MediaSourceType.LOCAL_MEDIASTORE,
                sourceId = "mediastore",
                title = albumNames[albumId] ?: "系统音频",
                subtitle = "系统音频库",
                pathOrUri = albumId,
                coverUri = albumCovers[albumId].orEmpty(),
                trackCount = tracks.size,
                addedAt = albumTimes[albumId] ?: 0L,
            )
        }.sortedByDescending { it.addedAt }

        albums to grouped
    }

    /** 读取本地 content:// URI 的纯文本内容（用于外挂或手动导入的 LRC/VTT/SRT 字幕）。 */
    suspend fun readTextFromUri(uriString: String): String = withContext(Dispatchers.IO) {
        val uri = Uri.parse(uriString)
        context.contentResolver.openInputStream(uri)?.use { stream ->
            stream.bufferedReader(Charsets.UTF_8).readText()
        }.orEmpty()
    }

    /** 提取 SAF 目录显示名。 */
    fun resolveTreeDisplayName(treeUri: Uri): String {
        return runCatching {
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
            } ?: docId.substringAfterLast(':').substringAfterLast('/').ifBlank { "本地文件夹" }
        }.getOrDefault("本地文件夹")
    }

    private data class DirSummary(
        val audioCount: Int,
        val coverUri: String,
        val hasSubtitle: Boolean,
    )

    private fun quickInspectSafDir(treeUri: Uri, docId: String, maxDepth: Int): DirSummary {
        var audioCount = 0
        var coverUri = ""
        var hasSubtitle = false

        fun walk(id: String, depth: Int) {
            val children = queryDocChildren(treeUri, id)
            val files = children.filter { !it.isDir }
            if (coverUri.isBlank()) {
                val coverName = LibraryHelpers.pickCoverName(files.map { it.name })
                if (coverName != null) {
                    coverUri = files.firstOrNull { it.name == coverName }?.contentUri?.toString().orEmpty()
                }
            }
            for (f in files) {
                if (LibraryHelpers.isAudioFile(f.name)) audioCount++
                else if (LibraryHelpers.isSubtitleFile(f.name)) hasSubtitle = true
            }
            if (depth < maxDepth) {
                for (d in children.filter { it.isDir }) {
                    walk(d.docId, depth + 1)
                }
            }
        }

        walk(docId, 0)
        return DirSummary(audioCount, coverUri, hasSubtitle)
    }

    private fun queryDocChildren(treeUri: Uri, parentDocId: String): List<DocEntry> {
        val out = ArrayList<DocEntry>()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                while (cursor.moveToNext()) {
                    if (idIdx < 0 || nameIdx < 0) continue
                    val id = cursor.getString(idIdx) ?: continue
                    val name = cursor.getString(nameIdx) ?: continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val mod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)
                    out.add(DocEntry(id, name, isDir, size, mod, docUri))
                }
            }
        }
        return out
    }
}

package com.yiyinji.player.asr

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.yiyinji.player.model.ModelState
import com.yiyinji.player.model.ModelUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.security.MessageDigest
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

data class ProfileDiskStatus(
    val profileId: String,
    val downloaded: Boolean,
    val sizeMb: Long,
)

/**
 * 识别模型文件与常驻内存生命周期管理（支持多模型档案切换）：
 * - 每个档案独立目录（filesDir/models/<dirName>），互不覆盖；旧 Turbo 目录 models/kotoba 原样复用；
 * - 一键下载支持 HTTP Range 断点续传（.part 跨候选镜像保留）、多镜像顺序回退、代理失败自动直连重试、
 *   预设文件 SHA-256 完整性校验、临时目录验证齐全后原子替换，以及用户主动取消下载；
 * - 支持 SAF 文件夹导入（按当前选中档案类型校验文件，导入失败不破坏已有模型）与自定义 zip/目录下载；
 * - 默认常驻内存，切换档案时自动释放旧模型腾出内存。
 */
class ModelManager(private val context: Context) {
    private val appCtx = context.applicationContext
    private val mutex = Mutex()
    private val _uiState = MutableStateFlow(ModelUiState())
    val uiState: StateFlow<ModelUiState> = _uiState.asStateFlow()

    private val _activeProfileId = MutableStateFlow(AsrProfiles.activeProfile(appCtx).id)
    val activeProfileId: StateFlow<String> = _activeProfileId.asStateFlow()

    private val _numThreads = MutableStateFlow(AsrProfiles.numThreads(appCtx))
    val numThreadsFlow: StateFlow<Int> = _numThreads.asStateFlow()

    private val _profileStatus = MutableStateFlow(snapshotProfileStatus())
    val profileStatus: StateFlow<Map<String, ProfileDiskStatus>> = _profileStatus.asStateFlow()

    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val activeCalls = ConcurrentLinkedQueue<Call>()
    @Volatile private var userCancelledDownload = false

    val activeProfile: AsrModelProfile
        get() = AsrProfiles.byId(_activeProfileId.value)

    /** 当前选中档案的模型目录（动态计算，始终与当前档案一致） */
    val modelDir: File
        get() = AsrProfiles.dirFor(appCtx, activeProfile)

    init {
        runCatching { modelDir.mkdirs() }
        refresh()
    }

    fun dirForProfile(profile: AsrModelProfile): File = AsrProfiles.dirFor(appCtx, profile)

    fun isReady(profile: AsrModelProfile): Boolean = ModelFiles.isReady(dirForProfile(profile), profile.kind)

    fun isModelReadyOnDisk(): Boolean = ModelFiles.isReady(modelDir, activeProfile.kind)

    private fun snapshotProfileStatus(): Map<String, ProfileDiskStatus> {
        val out = LinkedHashMap<String, ProfileDiskStatus>()
        for (p in AsrProfiles.ALL) {
            val d = dirForProfile(p)
            out[p.id] = ProfileDiskStatus(p.id, ModelFiles.isReady(d, p.kind), ModelFiles.dirTotalMb(d))
        }
        return out
    }

    fun refresh() {
        val p = activeProfile
        val d = modelDir
        val ready = ModelFiles.isReady(d, p.kind)
        val mb = ModelFiles.dirTotalMb(d)
        _profileStatus.value = snapshotProfileStatus()
        _uiState.value = when {
            ready && SherpaAsrEngine.isModelLoaded -> {
                ModelUiState(ModelState.LOADED, "${p.shortName} 已常驻内存（${mb} MB）", mb, 1f)
            }
            ready -> {
                ModelUiState(ModelState.DOWNLOADED, "${p.shortName} 文件已就绪（${mb} MB），翻译时自动加载或点此预热", mb, 0f)
            }
            else -> {
                ModelUiState(ModelState.NOT_DOWNLOADED, "${p.shortName} 尚未下载模型文件（约 ${p.approxDownloadMb} MB），可点击下方一键下载或从文件夹导入", 0L, 0f)
            }
        }
    }

    /** 切换当前识别模型档案：安全释放内存中的旧模型（若在解码则等当次窗口结束后释放）并刷新状态 */
    fun selectProfile(id: String) {
        val p = AsrProfiles.byId(id)
        val changed = _activeProfileId.value != p.id
        AsrProfiles.setActiveProfile(appCtx, p.id)
        _activeProfileId.value = p.id
        if (changed) {
            runCatching { SherpaAsrEngine.releaseModel() }
        }
        runCatching { modelDir.mkdirs() }
        refresh()
    }

    fun setNumThreads(n: Int) {
        val v = n.coerceIn(1, 8)
        AsrProfiles.setNumThreads(appCtx, v)
        val old = _numThreads.value
        _numThreads.value = v
        if (old != v) refresh()
    }

    suspend fun warmup(): Boolean = mutex.withLock {
        val p = activeProfile
        val d = modelDir
        if (!ModelFiles.isReady(d, p.kind)) {
            _uiState.value = ModelUiState(ModelState.NOT_DOWNLOADED, "模型文件尚未就绪，请先一键下载或导入模型文件", 0L, 0f)
            return@withLock false
        }
        _uiState.value = ModelUiState(ModelState.LOADING, "正在载入 ${p.shortName} 到内存…")
        val ok = try {
            SherpaAsrEngine.warmupWithProfile(d, _numThreads.value, p.kind, p.featureDim, p.tailPaddings) { msg ->
                _uiState.value = ModelUiState(ModelState.LOADING, msg)
            }
        } catch (t: Throwable) {
            _uiState.value = ModelUiState(ModelState.ERROR, "模型加载失败：${t.message ?: t.javaClass.simpleName}")
            false
        }
        if (ok) refresh() else {
            _uiState.value = ModelUiState(ModelState.ERROR, "模型加载失败，请检查模型文件是否完整")
        }
        ok
    }

    fun releaseModel() {
        SherpaAsrEngine.releaseModel()
        refresh()
    }

    /**
     * 删除指定模型档案的本地文件（绝不触碰其他档案目录或已保存字幕），返回 Pair(是否成功, 释放 MB)。
     */
    suspend fun deleteProfileModel(profileId: String): Pair<Boolean, Long> = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (_uiState.value.state == ModelState.DOWNLOADING) {
                return@withLock false to 0L
            }
            val p = AsrProfiles.byId(profileId)
            val d = dirForProfile(p)
            if (activeProfile.id == p.id) {
                runCatching { SherpaAsrEngine.releaseModel() }
            }
            val freedMb = ModelFiles.deleteModelFiles(d)
            refresh()
            true to freedMb
        }
    }

    /** 立即取消正在进行的模型下载（中断所有在飞 HTTP 连接并清理临时文件） */
    fun cancelModelDownload() {
        userCancelledDownload = true
        activeCalls.forEach { runCatching { it.cancel() } }
        activeCalls.clear()
    }

    /**
     * 一键下载指定档案的模型：依次尝试候选目录地址，支持断点续传、代理回退与 SHA-256 校验。
     * [customUrl] 非空时优先使用用户填写的目录/zip 地址。
     */
    suspend fun downloadPresetFor(profile: AsrModelProfile, proxyUrl: String = "", customUrl: String = ""): Boolean =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                userCancelledDownload = false
                val candidates: List<String> = if (customUrl.trim().isNotBlank()) {
                    listOf(customUrl.trim())
                } else {
                    AsrProfiles.candidateBaseUrls(appCtx, profile)
                }
                // 若配置了代理，先用代理试一轮；若因代理失效全失败，再直连试一轮
                val clientModes: List<OkHttpClient> = if (proxyUrl.isNotBlank()) {
                    listOf(buildClientWithProxy(proxyUrl), baseClient)
                } else {
                    listOf(baseClient)
                }

                val tmpDir = File(modelDir.parentFile ?: appCtx.cacheDir, ".staging_${profile.dirName}_${System.currentTimeMillis()}")
                tmpDir.mkdirs()
                var downloadedOk = false
                var lastError = ""
                try {
                    outer@ for ((modeIdx, client) in clientModes.withIndex()) {
                        for (baseRaw in candidates) {
                            if (userCancelledDownload) break@outer
                            try {
                                val cleanBase = baseRaw.trim().trimEnd('/')
                                if (isZipLikeUrl(cleanBase)) {
                                    val destZip = File(tmpDir, "model.zip")
                                    downloadOneFile(client, cleanBase, destZip, 0f, 0.85f, cleanBase.substringAfterLast('/'))
                                    if (userCancelledDownload) throw CancellationException("已取消下载")
                                    unzipTo(destZip, tmpDir)
                                    destZip.delete()
                                    val inner = locateModelDir(tmpDir, profile.kind) ?: tmpDir
                                    if (!ModelFiles.isReady(inner, profile.kind)) {
                                        throw IllegalStateException("zip 解压后目录中未找到当前类型所需的模型文件")
                                    }
                                    if (inner != tmpDir) {
                                        copyDirContents(inner, tmpDir)
                                    }
                                } else {
                                    val reqFiles = AsrProfiles.requiredDownloadFiles(profile)
                                    val filesCount = reqFiles.size.coerceAtLeast(1)
                                    for ((idx, pair) in reqFiles.withIndex()) {
                                        if (userCancelledDownload) throw CancellationException("已取消下载")
                                        val (localName, remoteCandidates) = pair
                                        val dest = File(tmpDir, localName)
                                        val segSpan = 1f / filesCount
                                        val segBase = segSpan * idx
                                        var got = false
                                        var fileErr = ""
                                        for (remoteName in remoteCandidates) {
                                            if (userCancelledDownload) throw CancellationException("已取消下载")
                                            val url = "$cleanBase/$remoteName"
                                            try {
                                                downloadOneFile(
                                                    client = client,
                                                    url = url,
                                                    dest = dest,
                                                    baseProg = segBase,
                                                    span = segSpan,
                                                    label = "正在下载 ${profile.shortName} · $localName（来源 ${hostOf(cleanBase)}）",
                                                )
                                                if (!dest.exists() || dest.length() < 500L) {
                                                    dest.delete()
                                                    throw IllegalStateException("下载文件过小或为空")
                                                }
                                                // 预设源逐文件 SHA-256 完整性校验（防止第三方镜像篡改或半包损坏，自定义地址不强制）
                                                val expectSha = if (customUrl.isBlank()) AsrProfiles.expectedSha256(profile.id, localName) else null
                                                if (expectSha != null) {
                                                    val actualSha = sha256Of(dest)
                                                    if (!actualSha.equals(expectSha, ignoreCase = true)) {
                                                        dest.delete()
                                                        File(tmpDir, "$localName.part").delete()
                                                        throw IllegalStateException("SHA256 校验不匹配（期望 ${expectSha.take(12)}… 实得 ${actualSha.take(12)}…）")
                                                    }
                                                }
                                                got = true
                                                break
                                            } catch (t: Throwable) {
                                                if (userCancelledDownload || t is CancellationException) throw CancellationException("已取消下载")
                                                fileErr = t.message ?: t.javaClass.simpleName
                                            }
                                        }
                                        if (!got) throw IllegalStateException("下载 $localName 失败：$fileErr")
                                    }
                                }
                                if (!ModelFiles.isReady(tmpDir, profile.kind)) {
                                    throw IllegalStateException("下载完成后校验未通过（缺少必需模型文件）")
                                }
                                // 全部成功且校验通过，原子替换到正式目录（先把旧文件移入备份目录，异常可回滚）
                                val destDir = dirForProfile(profile)
                                destDir.mkdirs()
                                val backupDir = File(destDir.parentFile, ".bak_${profile.dirName}_${System.currentTimeMillis()}")
                                swapDirectoryContents(tmpDir, destDir, backupDir)
                                downloadedOk = true
                                break@outer
                            } catch (t: Throwable) {
                                if (userCancelledDownload || t is CancellationException) {
                                    lastError = "已取消下载"
                                    break@outer
                                }
                                lastError = "${hostOf(baseRaw)}: ${t.message ?: t.javaClass.simpleName}"
                            }
                        }
                    }

                    if (!downloadedOk) {
                        refresh()
                        if (lastError == "已取消下载") {
                            _uiState.value = ModelUiState(ModelState.NOT_DOWNLOADED, "已取消模型下载（已下载的部分已清理，未影响已有模型）", 0L, 0f)
                        } else {
                            val proxyHint = if (modeCountNote(proxyUrl)) "（已自动尝试代理与直连）" else ""
                            _uiState.value = ModelUiState(ModelState.ERROR, "模型下载未成功${proxyHint}：$lastError。也可改用「从手机文件夹导入模型」。")
                        }
                        return@withLock false
                    }

                    // 切换到刚下载的档案并预热
                    selectProfile(profile.id)
                    refresh()
                    warmup()
                    refresh()
                    return@withLock true
                } finally {
                    runCatching { tmpDir.deleteRecursively() }
                }
            }
        }

    suspend fun downloadFromUrl(url: String, proxyUrl: String = ""): Boolean =
        downloadPresetFor(activeProfile, proxyUrl = proxyUrl, customUrl = url)

    /**
     * SAF 文件夹导入：先复制到临时目录并按当前选中档案类型校验，通过后替换；失败不破坏已有模型。
     */
    suspend fun importFromTreeUri(treeUri: Uri): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val p = activeProfile
            val tmpDir = File(modelDir.parentFile, ".imp_${p.dirName}_${System.currentTimeMillis()}")
            tmpDir.mkdirs()
            try {
                val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
                val doc = context.contentResolver.query(
                    childrenUri,
                    arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                    null, null, null,
                ) ?: throw IllegalStateException("无法读取所选文件夹")

                val candidates = HashMap<String, Uri>()
                doc.use { c ->
                    while (c.moveToNext()) {
                        val docId = c.getString(0) ?: continue
                        val name = c.getString(1) ?: continue
                        candidates[name] = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    }
                }
                val names = candidates.keys.toList()
                val localToSource = ArrayList<Pair<String, String>>()
                when (p.kind) {
                    AsrEngineKind.NEMO_CTC -> {
                        val modelEntry = names.firstOrNull { it.equals("model.int8.onnx", true) || it.equals("model.onnx", true) }
                            ?: names.firstOrNull { it.endsWith(".onnx", true) && it.contains("model", true) && !it.contains("vad", true) }
                            ?: throw IllegalStateException("当前档案为 CTC 模型，文件夹里找不到 model.int8.onnx（请先在上方切换到匹配的模型档案）")
                        val tokEntry = names.firstOrNull { it.endsWith("tokens.txt", true) }
                            ?: throw IllegalStateException("文件夹里找不到 tokens.txt")
                        localToSource.add("model.int8.onnx" to modelEntry)
                        localToSource.add("tokens.txt" to tokEntry)
                    }
                    AsrEngineKind.WHISPER -> {
                        val encName = names.filter { it.lowercase().let { n -> n.contains("encoder") && n.endsWith(".onnx") } }
                            .sortedBy { if (it.contains("int8", true)) 0 else 1 }.firstOrNull()
                            ?: throw IllegalStateException("文件夹里找不到 encoder.onnx（或 encoder.int8.onnx）")
                        val decName = names.filter { it.lowercase().let { n -> n.contains("decoder") && n.endsWith(".onnx") } }
                            .sortedBy { if (it.contains("int8", true)) 0 else 1 }.firstOrNull()
                            ?: throw IllegalStateException("文件夹里找不到 decoder.onnx（或 decoder.int8.onnx）")
                        val tokName = names.firstOrNull { it.endsWith("tokens.txt", true) }
                            ?: throw IllegalStateException("文件夹里找不到 tokens.txt")
                        localToSource.add("encoder.int8.onnx" to encName)
                        localToSource.add("decoder.int8.onnx" to decName)
                        localToSource.add("tokens.txt" to tokName)
                    }
                    AsrEngineKind.TRANSDUCER -> {
                        throw IllegalStateException("暂不支持直接文件夹导入 Transducer，请用模型目录下载")
                    }
                }

                val totalSteps = localToSource.size.coerceAtLeast(1)
                for ((idx, pair) in localToSource.withIndex()) {
                    val (localName, srcKey) = pair
                    val srcUri = candidates[srcKey] ?: throw IllegalStateException("找不到源文件 $srcKey")
                    val dest = File(tmpDir, localName)
                    context.contentResolver.openInputStream(srcUri)?.use { ins ->
                        FileOutputStream(dest).use { out -> ins.copyTo(out, 256 * 1024) }
                    } ?: throw IllegalStateException("无法打开文件 $srcKey")
                    _uiState.value = ModelUiState(ModelState.DOWNLOADING, "正在导入 ${srcKey}", 0L, ((idx + 1).toFloat() / totalSteps * 0.95f))
                }

                if (!ModelFiles.isReady(tmpDir, p.kind)) {
                    throw IllegalStateException("复制后文件不完整，请检查模型文件夹")
                }
                modelDir.mkdirs()
                swapDirectoryContents(tmpDir, modelDir, null)
                refresh()
                return@withLock true
            } catch (t: Throwable) {
                refresh()
                _uiState.value = ModelUiState(ModelState.ERROR, "导入失败：${t.message ?: t.javaClass.simpleName}")
                return@withLock false
            } finally {
                runCatching { tmpDir.deleteRecursively() }
            }
        }
    }

    // ======================== 内部工具 ========================

    private fun modeCountNote(proxyUrl: String): Boolean = proxyUrl.isNotBlank()

    private fun buildClientWithProxy(proxyUrl: String): OkHttpClient {
        val p = proxyUrl.trim()
        if (p.isEmpty()) return baseClient
        return try {
            val cleaned = p.removePrefix("http://").removePrefix("socks5://").substringBefore('/')
            val host = cleaned.substringBefore(':')
            val port = cleaned.substringAfter(':', "7890").toIntOrNull() ?: 7890
            val type = if (p.startsWith("socks", ignoreCase = true)) Proxy.Type.SOCKS else Proxy.Type.HTTP
            baseClient.newBuilder().proxy(Proxy(type, InetSocketAddress(host, port))).build()
        } catch (_: Exception) {
            baseClient
        }
    }

    private suspend fun downloadOneFile(client: OkHttpClient, url: String, dest: File, baseProg: Float, span: Float, label: String) {
        if (userCancelledDownload) throw CancellationException("已取消下载")
        val tmp = File(dest.parentFile, dest.name + ".part")
        val existing = if (tmp.exists()) tmp.length() else 0L
        val reqBuilder = Request.Builder().url(url)
        if (existing > 0L) reqBuilder.header("Range", "bytes=$existing-")
        val call = client.newCall(reqBuilder.build())
        activeCalls.add(call)
        val job = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]
        val jobHandle = job?.invokeOnCompletion { cause ->
            if (cause is CancellationException || userCancelledDownload) runCatching { call.cancel() }
        }
        try {
            call.execute().use { r ->
                if (r.code != 200 && r.code != 206) {
                    if (r.code in 400..599 && tmp.exists() && tmp.length() > 0L) tmp.delete()
                    throw IllegalStateException("HTTP ${r.code} ($url)")
                }
                val body = r.body ?: throw IllegalStateException("空响应体")
                val append = (r.code == 206 && existing > 0L)
                val total = body.contentLength().let { if (it > 0) it + (if (append) existing else 0L) else -1L }
                FileOutputStream(tmp, append).use { out ->
                    body.byteStream().use { ins ->
                        val buf = ByteArray(256 * 1024)
                        var read: Int
                        var written = if (append) existing else 0L
                        while (ins.read(buf).also { read = it } != -1) {
                            if (userCancelledDownload) throw CancellationException("已取消下载")
                            out.write(buf, 0, read)
                            written += read
                            if (total > 0) {
                                val p = (baseProg + span * (written.toFloat() / total)).coerceIn(0f, 0.99f)
                                _uiState.value = ModelUiState(ModelState.DOWNLOADING, "$label · ${written / 1048576L}/${total / 1048576L} MB", 0L, p)
                            }
                        }
                    }
                }
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
        } catch (t: Throwable) {
            if (userCancelledDownload || t is CancellationException) throw CancellationException("已取消下载")
            throw t
        } finally {
            jobHandle?.dispose()
            activeCalls.remove(call)
        }
    }

    private fun swapDirectoryContents(staging: File, target: File, backup: File?) {
        target.mkdirs()
        val movedToBak = ArrayList<Pair<File, File>>()
        if (backup != null) backup.mkdirs()
        try {
            target.listFiles()?.forEach { old ->
                if (old.isFile) {
                    val destBak = if (backup != null) File(backup, old.name) else File(target.parentFile, ".old_${old.name}_${System.nanoTime()}")
                    if (old.renameTo(destBak)) {
                        movedToBak.add(old to destBak)
                    } else {
                        old.delete()
                    }
                }
            }
            staging.listFiles()?.forEach { f ->
                if (f.isFile) {
                    val dest = File(target, f.name)
                    if (!f.renameTo(dest)) {
                        f.copyTo(dest, overwrite = true)
                        f.delete()
                    }
                }
            }
            backup?.let { runCatching { it.deleteRecursively() } }
            target.parentFile?.listFiles { f -> f.name.startsWith(".old_${target.name}_") || f.name.startsWith(".old_model") }?.forEach { runCatching { it.delete() } }
        } catch (t: Throwable) {
            for ((orig, bakFile) in movedToBak) {
                runCatching { bakFile.renameTo(orig) }
            }
            throw t
        } finally {
            // 清理旧备份临时文件
            target.parentFile?.listFiles { f -> f.isFile && f.name.startsWith(".old_") }?.forEach { runCatching { it.delete() } }
        }
    }

    private fun copyDirContents(src: File, dst: File) {
        dst.mkdirs()
        (src.listFiles() ?: emptyArray()).filter { it.isFile }.forEach { f ->
            val out = File(dst, f.name)
            if (out.exists()) out.delete()
            if (!f.renameTo(out)) f.copyTo(out, overwrite = true)
        }
    }

    private fun locateModelDir(root: File, kind: AsrEngineKind): File? {
        if (ModelFiles.isReady(root, kind)) return root
        val stack = ArrayList<File>()
        (root.listFiles() ?: emptyArray()).filter { it.isDirectory && !it.name.startsWith(".") }.forEach { stack.add(it) }
        var guard = 0
        while (stack.isNotEmpty() && guard++ < 64) {
            val d = stack.removeAt(stack.size - 1)
            if (ModelFiles.isReady(d, kind)) return d
            (d.listFiles() ?: emptyArray()).filter { it.isDirectory }.forEach { stack.add(it) }
        }
        return null
    }

    private fun unzipTo(zipFile: File, destDir: File) {
        val canonicalDest = destDir.canonicalPath + File.separator
        val maxEntries = 128
        val maxTotalBytes = 3L * 1024L * 1024L * 1024L
        var entryCount = 0
        var totalBytes = 0L
        val buf = ByteArray(128 * 1024)
        ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entryCount++
                if (entryCount > maxEntries) {
                    throw IllegalStateException("压缩包文件数量超限（>$maxEntries），已中止解压")
                }
                val outFile = File(destDir, entry.name)
                if (!outFile.canonicalPath.startsWith(canonicalDest)) {
                    throw IllegalStateException("非法 zip 路径：${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { out ->
                        while (true) {
                            val n = zis.read(buf)
                            if (n < 0) break
                            totalBytes += n
                            if (totalBytes > maxTotalBytes) {
                                throw IllegalStateException("压缩包解压体积超限（>3 GB），已中止解压")
                            }
                            out.write(buf, 0, n)
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }

    private fun isZipLikeUrl(url: String): Boolean = url.substringBefore('?').endsWith(".zip", ignoreCase = true)

    private fun sha256Of(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { ins ->
            val buf = ByteArray(1024 * 1024)
            var n: Int
            while (ins.read(buf).also { n = it } != -1) md.update(buf, 0, n)
        }
        return md.digest().joinToString("") { b -> (b.toInt() and 0xFF).toString(16).padStart(2, '0') }
    }

    private fun hostOf(url: String): String = runCatching { java.net.URI(url).host ?: url }.getOrDefault(url)
}

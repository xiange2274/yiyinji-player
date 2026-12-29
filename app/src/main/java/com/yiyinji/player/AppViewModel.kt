package com.yiyinji.player

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yiyinji.player.asr.AsrProfiles
import com.yiyinji.player.asr.ModelManager
import com.yiyinji.player.data.LocalFavoriteStore
import com.yiyinji.player.data.LrcParser
import com.yiyinji.player.data.LruAudioCache
import com.yiyinji.player.data.SubtitleRepository
import com.yiyinji.player.data.VttSrtParser
import com.yiyinji.player.model.AppSettings
import com.yiyinji.player.model.LocalFolderConfig
import com.yiyinji.player.model.MediaAlbum
import com.yiyinji.player.model.MediaSourceType
import com.yiyinji.player.model.MediaTrack
import com.yiyinji.player.model.MediaTreeNode
import com.yiyinji.player.model.SettingsStore
import com.yiyinji.player.model.SubtitleLine
import com.yiyinji.player.model.SubtitleRecord
import com.yiyinji.player.model.TaskInfo
import com.yiyinji.player.model.WebDavConfig
import com.yiyinji.player.playback.PlaybackManager
import com.yiyinji.player.playback.PlaybackService
import com.yiyinji.player.playback.QueuedPlaybackItem
import com.yiyinji.player.process.ProcessEngine
import com.yiyinji.player.source.local.LocalLibraryRepository
import com.yiyinji.player.source.webdav.WebDavAuthRegistry
import com.yiyinji.player.source.webdav.WebDavClient
import com.yiyinji.player.stats.ListenStatsStore
import com.yiyinji.player.translate.DeepSeekTranslator
import com.yiyinji.player.translate.SubtitleExporter
import com.yiyinji.player.ui.screens.LibrarySourceFilter
import com.yiyinji.player.ui.screens.WorkListenRank
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val settingsStore = SettingsStore(appContext)
    val modelManager = ModelManager(appContext)
    val subtitleRepo = SubtitleRepository(appContext.filesDir)
    val lruAudioCache = LruAudioCache(appContext)
    val favoriteStore = LocalFavoriteStore(appContext)
    val listenStatsStore = ListenStatsStore(appContext)
    val localLibrary = LocalLibraryRepository(appContext)
    val webDavClient = WebDavClient()
    val playbackManager = PlaybackManager(appContext, viewModelScope)

    private val _settings = MutableStateFlow(settingsStore.load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _localFolders = MutableStateFlow(settingsStore.loadLocalFolders())
    val localFolders: StateFlow<List<LocalFolderConfig>> = _localFolders.asStateFlow()

    private val _webDavConfigs = MutableStateFlow(settingsStore.loadWebDavConfigs())
    val webDavConfigs: StateFlow<List<WebDavConfig>> = _webDavConfigs.asStateFlow()

    private val _albums = MutableStateFlow<List<MediaAlbum>>(emptyList())
    val albums: StateFlow<List<MediaAlbum>> = _albums.asStateFlow()

    private val _libraryLoading = MutableStateFlow(false)
    val libraryLoading: StateFlow<Boolean> = _libraryLoading.asStateFlow()

    private val _libraryError = MutableStateFlow<String?>(null)
    val libraryError: StateFlow<String?> = _libraryError.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _sourceFilter = MutableStateFlow(LibrarySourceFilter.ALL)
    val sourceFilter: StateFlow<LibrarySourceFilter> = _sourceFilter.asStateFlow()

    private val _selectedAlbum = MutableStateFlow<MediaAlbum?>(null)
    val selectedAlbum: StateFlow<MediaAlbum?> = _selectedAlbum.asStateFlow()

    private val _albumTree = MutableStateFlow<MediaTreeNode?>(null)
    val albumTree: StateFlow<MediaTreeNode?> = _albumTree.asStateFlow()

    private val _albumTracks = MutableStateFlow<List<MediaTrack>>(emptyList())
    val albumTracks: StateFlow<List<MediaTrack>> = _albumTracks.asStateFlow()

    private val _albumDetailLoading = MutableStateFlow(false)
    val albumDetailLoading: StateFlow<Boolean> = _albumDetailLoading.asStateFlow()

    private val _albumDetailError = MutableStateFlow<String?>(null)
    val albumDetailError: StateFlow<String?> = _albumDetailError.asStateFlow()

    private val _webDavTestText = MutableStateFlow("")
    val webDavTestText: StateFlow<String> = _webDavTestText.asStateFlow()

    private val _webDavTesting = MutableStateFlow(false)
    val webDavTesting: StateFlow<Boolean> = _webDavTesting.asStateFlow()

    private val _aiTestText = MutableStateFlow("")
    val aiTestText: StateFlow<String> = _aiTestText.asStateFlow()

    private val _aiTesting = MutableStateFlow(false)
    val aiTesting: StateFlow<Boolean> = _aiTesting.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _cacheUsageBytes = MutableStateFlow(lruAudioCache.usageBytes())
    val cacheUsageBytes: StateFlow<Long> = _cacheUsageBytes.asStateFlow()

    private val _cacheUsageText = MutableStateFlow(lruAudioCache.usageText(_settings.value.mediaCacheLimitMb))
    val cacheUsageText: StateFlow<String> = _cacheUsageText.asStateFlow()

    private val _subtitleCount = MutableStateFlow(0)
    val subtitleCount: StateFlow<Int> = _subtitleCount.asStateFlow()

    private val _openPlayerSignal = MutableStateFlow(0)
    val openPlayerSignal: StateFlow<Int> = _openPlayerSignal.asStateFlow()

    private val mediaStoreTracksByAlbum = ConcurrentHashMap<String, List<MediaTrack>>()
    private val hiddenTaskKeys = ConcurrentHashMap.newKeySet<String>()

    val playerState = playbackManager.state
    val tasks: StateFlow<List<TaskInfo>> = ProcessEngine.tasks
    val favorites = favoriteStore.items
    val dailyListenSeconds = listenStatsStore.dailyFlow

    init {
        WebDavAuthRegistry.updateConfigs(_webDavConfigs.value)
        hiddenTaskKeys.addAll(settingsStore.loadStringSet(KEY_HIDDEN_TASKS))

        playbackManager.setSpeed(_settings.value.playbackSpeed)
        playbackManager.setSwapChannels(_settings.value.swapChannels)
        playbackManager.setDisplayMode(_settings.value.defaultDisplayMode)
        playbackManager.applyPlayMode(_settings.value.playMode)
        playbackManager.onListeningDeltaSec = { sec -> listenStatsStore.recordSeconds(sec) }
        playbackManager.onNeedSidecarSubtitle = { track, _, _ ->
            if (_settings.value.autoLoadSidecarSubtitle) {
                loadSidecarSubtitleForTrack(track)
            }
        }

        ProcessEngine.configure(
            context = appContext,
            webDavClient = webDavClient,
            webDavConfigsProvider = { _webDavConfigs.value },
            settingsProvider = { _settings.value },
            repoProvider = { subtitleRepo },
            modelManager = modelManager,
            lruCache = lruAudioCache,
        )
        ProcessEngine.onPartialSubtitleSaved = { track, partialLines ->
            playbackManager.updateLinesForTrack(track.canonicalKey, partialLines)
        }
        ProcessEngine.onTaskFinished = { track, albumTitle, coverUrl, autoPlay ->
            refreshCachedTrackFlags()
            refreshStorageStats()
            val lines = subtitleRepo.load(track.canonicalKey)?.lines.orEmpty()
            playbackManager.updateLinesForTrack(track.canonicalKey, lines)
            if (autoPlay && track.mediaUri.isNotBlank()) {
                playbackManager.playUri(
                    uriString = track.mediaUri,
                    track = track.copy(cachedDone = true),
                    albumTitle = albumTitle,
                    coverUrl = coverUrl,
                    lines = lines,
                    playMode = _settings.value.playMode,
                    coverAuthConfigId = if (track.sourceType == MediaSourceType.WEBDAV) track.sourceId else "",
                )
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            val saved = subtitleRepo.listAllSummaries()
            _subtitleCount.value = saved.size
            ProcessEngine.syncSavedSubtitles(saved, hiddenTaskKeys)
        }
        refreshLibrary()
    }

    fun updateSettings(next: AppSettings) {
        _settings.value = next
        settingsStore.save(next)
        playbackManager.setSpeed(next.playbackSpeed)
        playbackManager.setSwapChannels(next.swapChannels)
        playbackManager.setDisplayMode(next.defaultDisplayMode)
        playbackManager.applyPlayMode(next.playMode)
        PlaybackService.setPauseOnUnplugEnabled(next.pauseOnUnplug)
        _cacheUsageText.value = lruAudioCache.usageText(next.mediaCacheLimitMb)
    }

    fun setSearchQuery(q: String) {
        _searchQuery.value = q
    }

    fun setSourceFilter(filter: LibrarySourceFilter) {
        _sourceFilter.value = filter
    }

    fun clearBanner() {
        _statusBanner.value = null
    }

    fun onLocalFolderPicked(treeUri: Uri?) {
        if (treeUri == null) return
        val uriStr = treeUri.toString()
        val name = localLibrary.resolveTreeDisplayName(treeUri)
        val existing = _localFolders.value
        if (existing.any { it.treeUri == uriStr }) {
            refreshLibrary()
            return
        }
        val next = listOf(LocalFolderConfig(uriStr, name, System.currentTimeMillis())) + existing
        _localFolders.value = next
        settingsStore.saveLocalFolders(next)
        refreshLibrary()
    }

    fun removeLocalFolder(treeUri: String) {
        val next = _localFolders.value.filterNot { it.treeUri == treeUri }
        _localFolders.value = next
        settingsStore.saveLocalFolders(next)
        refreshLibrary()
    }

    fun setMediaStoreScanEnabled(enabled: Boolean) {
        updateSettings(_settings.value.copy(enableMediaStoreScan = enabled))
        refreshLibrary()
    }

    fun saveWebDavConfig(config: WebDavConfig) {
        val current = _webDavConfigs.value
        val next = if (current.any { it.id == config.id }) {
            current.map { if (it.id == config.id) config else it }
        } else {
            listOf(config) + current
        }
        _webDavConfigs.value = next
        settingsStore.saveWebDavConfigs(next)
        WebDavAuthRegistry.updateConfigs(next)
        refreshLibrary()
    }

    fun deleteWebDavConfig(id: String) {
        val next = _webDavConfigs.value.filterNot { it.id == id }
        _webDavConfigs.value = next
        settingsStore.saveWebDavConfigs(next)
        WebDavAuthRegistry.updateConfigs(next)
        refreshLibrary()
    }

    fun clearWebDavTestResult() {
        _webDavTestText.value = ""
    }

    fun clearAiTestResult() {
        _aiTestText.value = ""
    }

    fun testAiConfig(baseUrl: String, apiKey: String, model: String) {
        if (_aiTesting.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _aiTesting.value = true
            _aiTestText.value = "正在测试接口连通性…"
            val res = DeepSeekTranslator({ _settings.value }).testConnection(baseUrl, apiKey, model)
            _aiTestText.value = res.fold(
                onSuccess = { it },
                onFailure = { it.message ?: "连接失败" },
            )
            _aiTesting.value = false
        }
    }

    fun markOnboardingSeen() {
        if (!_settings.value.hasSeenOnboarding) {
            updateSettings(_settings.value.copy(hasSeenOnboarding = true))
        }
    }

    fun replayOnboarding() {
        updateSettings(_settings.value.copy(hasSeenOnboarding = false))
    }

    fun testWebDavConfig(config: WebDavConfig) {
        viewModelScope.launch {
            _webDavTesting.value = true
            _webDavTestText.value = "正在测试 ${config.name}…"
            val res = webDavClient.testConnection(config)
            _webDavTestText.value = res.fold(
                onSuccess = { "${config.name}：$it" },
                onFailure = { "${config.name} 连接失败：${it.message ?: it.javaClass.simpleName}" },
            )
            _webDavTesting.value = false
        }
    }

    fun refreshLibrary() {
        viewModelScope.launch {
            _libraryLoading.value = true
            _libraryError.value = null
            val all = ArrayList<MediaAlbum>()
            val errors = ArrayList<String>()

            // 1) SAF 授权文件夹
            runCatching {
                all.addAll(localLibrary.scanSafFolders(_localFolders.value))
            }.onFailure { errors.add("本地目录扫描失败：${it.message}") }

            // 2) 系统音频库 MediaStore（若已开启）
            if (_settings.value.enableMediaStoreScan) {
                runCatching {
                    val (msAlbums, trackMap) = localLibrary.scanMediaStore()
                    mediaStoreTracksByAlbum.clear()
                    mediaStoreTracksByAlbum.putAll(trackMap)
                    all.addAll(msAlbums)
                }.onFailure { errors.add("系统音频库扫描失败：${it.message}") }
            } else {
                mediaStoreTracksByAlbum.clear()
            }

            // 3) 启用的 WebDAV 远程源
            for (cfg in _webDavConfigs.value.filter { it.enabled }) {
                runCatching {
                    all.addAll(webDavClient.listRootAlbums(cfg))
                }.onFailure {
                    errors.add("WebDAV(${cfg.name}) 读取失败：${it.message ?: it.javaClass.simpleName}")
                }
            }

            val favIds = favoriteStore.items.value.map { it.albumId }.toHashSet()
            _albums.value = all.distinctBy { it.albumId }.map { it.copy(isFavorite = it.albumId in favIds) }
            _libraryError.value = if (errors.isEmpty()) null else errors.joinToString("\n")
            _libraryLoading.value = false
            refreshStorageStats()
        }
    }

    fun openAlbum(album: MediaAlbum) {
        _selectedAlbum.value = album
        _albumTree.value = null
        _albumTracks.value = emptyList()
        _albumDetailError.value = null
        loadSelectedAlbumDetail(album)
    }

    fun closeAlbumDetail() {
        _selectedAlbum.value = null
    }

    fun refreshSelectedAlbum() {
        _selectedAlbum.value?.let { loadSelectedAlbumDetail(it) }
    }

    private fun loadSelectedAlbumDetail(album: MediaAlbum) {
        viewModelScope.launch {
            _albumDetailLoading.value = true
            _albumDetailError.value = null
            try {
                when (album.sourceType) {
                    MediaSourceType.LOCAL_SAF -> {
                        val (tree, tracks, cover) = localLibrary.loadSafAlbumDetail(album)
                        val marked = withContext(Dispatchers.IO) { subtitleRepo.markCachedFlags(tracks) }
                        _albumTree.value = applyCachedFlagsToTree(tree, marked)
                        _albumTracks.value = marked
                        if (cover.isNotBlank() && album.coverUri.isBlank()) {
                            _selectedAlbum.value = album.copy(coverUri = cover, trackCount = marked.size)
                        }
                    }
                    MediaSourceType.LOCAL_MEDIASTORE -> {
                        val raw = mediaStoreTracksByAlbum[album.albumId] ?: run {
                            val (_, map) = localLibrary.scanMediaStore()
                            mediaStoreTracksByAlbum.putAll(map)
                            map[album.albumId].orEmpty()
                        }
                        val marked = withContext(Dispatchers.IO) { subtitleRepo.markCachedFlags(raw) }
                        val root = MediaTreeNode(
                            name = album.title,
                            isFolder = true,
                            path = album.albumId,
                            children = marked.map { t ->
                                MediaTreeNode(name = t.title, isFolder = false, path = t.canonicalKey, track = t, audioCount = 1)
                            },
                            audioCount = marked.size,
                        )
                        _albumTree.value = root
                        _albumTracks.value = marked
                    }
                    MediaSourceType.WEBDAV -> {
                        val cfg = _webDavConfigs.value.firstOrNull { it.id == album.sourceId }
                            ?: throw IllegalStateException("找不到对应的 WebDAV 配置")
                        val (tree, tracks, cover) = webDavClient.loadAlbumDetail(cfg, album)
                        val marked = withContext(Dispatchers.IO) { subtitleRepo.markCachedFlags(tracks) }
                        _albumTree.value = applyCachedFlagsToTree(tree, marked)
                        _albumTracks.value = marked
                        if (cover.isNotBlank() && album.coverUri.isBlank()) {
                            _selectedAlbum.value = album.copy(coverUri = cover, trackCount = marked.size)
                        }
                    }
                }
            } catch (t: Throwable) {
                _albumDetailError.value = t.message ?: t.javaClass.simpleName
            } finally {
                _albumDetailLoading.value = false
            }
        }
    }

    private fun applyCachedFlagsToTree(node: MediaTreeNode, marked: List<MediaTrack>): MediaTreeNode {
        val byKey = marked.associateBy { it.canonicalKey }
        fun walk(n: MediaTreeNode): MediaTreeNode {
            return if (n.isFolder) {
                n.copy(children = n.children.map { walk(it) })
            } else {
                val updated = n.track?.let { byKey[it.canonicalKey] ?: it }
                n.copy(track = updated)
            }
        }
        return walk(node)
    }

    fun playTrackInCurrentAlbum(track: MediaTrack) {
        val album = _selectedAlbum.value
        val tracks = _albumTracks.value.ifEmpty { listOf(track) }
        val startIdx = tracks.indexOfFirst { it.canonicalKey == track.canonicalKey }.coerceAtLeast(0)
        val coverUrl = album?.coverUri.orEmpty()
        val albumTitle = album?.title ?: track.albumTitle
        val authConfigId = if (track.sourceType == MediaSourceType.WEBDAV) track.sourceId else ""

        viewModelScope.launch {
            val items = withContext(Dispatchers.IO) {
                tracks.map { t ->
                    val cachedLines = subtitleRepo.load(t.canonicalKey)?.lines.orEmpty()
                    QueuedPlaybackItem(
                        track = t,
                        uriString = t.mediaUri,
                        albumTitle = albumTitle,
                        coverUrl = coverUrl,
                        coverAuthConfigId = authConfigId,
                        lines = cachedLines,
                    )
                }
            }
            playbackManager.playQueue(items, startIdx, _settings.value.playMode)
            _openPlayerSignal.value += 1
        }
    }

    private fun loadSidecarSubtitleForTrack(track: MediaTrack) {
        if (track.sidecarSubUri.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val raw = when (track.sourceType) {
                    MediaSourceType.WEBDAV -> {
                        val cfg = _webDavConfigs.value.firstOrNull { it.id == track.sourceId } ?: return@launch
                        webDavClient.readTextFile(cfg, track.sidecarSubUri)
                    }
                    else -> localLibrary.readTextFromUri(track.sidecarSubUri)
                }
                val parsed = parseSubtitleText(raw, track.sidecarSubExt)
                if (parsed.isNotEmpty()) {
                    playbackManager.updateLinesForTrack(track.canonicalKey, parsed)
                }
            }
        }
    }

    fun translateTrack(track: MediaTrack, force: Boolean = false) {
        val album = _selectedAlbum.value
        ProcessEngine.enqueue(
            ProcessEngine.WorkRequest(
                track = track,
                albumTitle = album?.title ?: track.albumTitle,
                coverUrl = album?.coverUri.orEmpty(),
                autoPlay = true,
                force = force,
            ),
        )
    }

    fun translateAllInSelectedAlbum() {
        val album = _selectedAlbum.value ?: return
        val tracks = _albumTracks.value
        for ((idx, track) in tracks.withIndex()) {
            ProcessEngine.enqueue(
                ProcessEngine.WorkRequest(
                    track = track,
                    albumTitle = album.title,
                    coverUrl = album.coverUri,
                    autoPlay = idx == 0,
                    force = false,
                ),
            )
        }
    }

    fun toggleFavorite(album: MediaAlbum) {
        val nowFav = favoriteStore.toggle(album)
        if (_selectedAlbum.value?.albumId == album.albumId) {
            _selectedAlbum.value = _selectedAlbum.value?.copy(isFavorite = nowFav)
        }
        _albums.value = _albums.value.map { if (it.albumId == album.albumId) it.copy(isFavorite = nowFav) else it }
    }

    fun playTaskResult(task: TaskInfo) {
        viewModelScope.launch {
            val record = withContext(Dispatchers.IO) { subtitleRepo.load(task.track.canonicalKey) }
            val lines = record?.lines.orEmpty()
            val cachedFile = if (task.track.sourceType == MediaSourceType.WEBDAV) {
                lruAudioCache.findExisting(task.track.canonicalKey, task.track.ext)
            } else null
            val uri = cachedFile?.toURI()?.toString() ?: task.track.mediaUri
            if (uri.isBlank()) {
                _statusBanner.value = "请先从媒体库打开对应专辑后再播放该音轨"
                return@launch
            }
            playbackManager.playUri(
                uriString = uri,
                track = task.track.copy(cachedDone = true),
                albumTitle = task.albumTitle,
                coverUrl = "",
                lines = lines,
                playMode = _settings.value.playMode,
                coverAuthConfigId = if (task.track.sourceType == MediaSourceType.WEBDAV) task.track.sourceId else "",
            )
            _openPlayerSignal.value += 1
        }
    }

    fun clearFinishedTasks() {
        val hidden = ProcessEngine.hideAllFinished()
        if (hidden.isNotEmpty()) {
            hiddenTaskKeys.addAll(hidden)
            settingsStore.saveStringSet(KEY_HIDDEN_TASKS, hiddenTaskKeys)
        }
    }

    fun onLrcFilePicked(uri: Uri?) {
        if (uri == null) return
        val track = playerState.value.track ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val raw = localLibrary.readTextFromUri(uri.toString())
                val lines = parseSubtitleText(raw, uri.lastPathSegment?.substringAfterLast('.', "").orEmpty())
                if (lines.isNotEmpty()) {
                    subtitleRepo.save(
                        SubtitleRecord(
                            canonicalKey = track.canonicalKey,
                            albumId = track.albumId,
                            albumTitle = playerState.value.albumTitle,
                            trackTitle = track.title,
                            durationSec = playerState.value.durationMs / 1000.0,
                            lines = lines,
                            updatedAt = System.currentTimeMillis(),
                            polished = true,
                        ),
                    )
                    playbackManager.updateLines(lines)
                    ProcessEngine.recordExternalCompleted(track, playerState.value.albumTitle, "已导入 ${lines.size} 句外部字幕")
                    refreshStorageStats()
                }
            }
        }
    }

    fun exportCurrentSubtitle() {
        val st = playerState.value
        val track = st.track ?: return
        if (st.lines.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val content = SubtitleExporter.toChineseLrc(
                lines = st.lines,
                title = track.title,
                offsetSec = _settings.value.subtitleOffsetSec.toDouble(),
            )
            val fileName = SubtitleExporter.safeExportFileName(st.albumTitle, track.title, "lrc")
            val (_, msg) = subtitleRepo.exportSubtitleToDownloads(appContext, content, fileName)
            _statusBanner.value = msg
        }
    }

    fun onImportModelFromTree(uri: Uri?) {
        if (uri == null) return
        viewModelScope.launch {
            modelManager.importFromTreeUri(uri)
        }
    }

    fun downloadModelProfile(profileId: String) {
        viewModelScope.launch {
            val p = AsrProfiles.byId(profileId)
            modelManager.selectProfile(p.id)
            modelManager.downloadPresetFor(p, proxyUrl = _settings.value.proxyUrl)
        }
    }

    fun deleteModelProfile(profileId: String) {
        viewModelScope.launch {
            modelManager.deleteProfileModel(profileId)
        }
    }

    fun warmupModel() {
        viewModelScope.launch {
            modelManager.warmup()
        }
    }

    fun clearAudioCache() {
        viewModelScope.launch(Dispatchers.IO) {
            lruAudioCache.clearAll()
            refreshStorageStats()
        }
    }

    fun cyclePlayMode() {
        val order = listOf("sequential", "repeat_list", "repeat_one", "shuffle")
        val idx = order.indexOf(_settings.value.playMode).coerceAtLeast(0)
        val next = order[(idx + 1) % order.size]
        updateSettings(_settings.value.copy(playMode = next))
    }

    fun computeWorkRankings(): List<WorkListenRank> = emptyList()

    private fun refreshCachedTrackFlags() {
        val tracks = _albumTracks.value
        if (tracks.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val marked = subtitleRepo.markCachedFlags(tracks)
            _albumTracks.value = marked
            _albumTree.value?.let { _albumTree.value = applyCachedFlagsToTree(it, marked) }
        }
    }

    private fun refreshStorageStats() {
        viewModelScope.launch(Dispatchers.IO) {
            _cacheUsageBytes.value = lruAudioCache.usageBytes()
            _cacheUsageText.value = lruAudioCache.usageText(_settings.value.mediaCacheLimitMb)
            _subtitleCount.value = subtitleRepo.cachedCanonicalKeys().size
        }
    }

    private fun parseSubtitleText(raw: String, extHint: String): List<SubtitleLine> {
        val ext = extHint.lowercase()
        return when (ext) {
            "vtt" -> VttSrtParser.parseVtt(raw)
            "srt" -> VttSrtParser.parseSrt(raw)
            else -> {
                val lrc = LrcParser.parseLrc(raw)
                if (lrc.isNotEmpty()) lrc else VttSrtParser.parseVtt(raw).ifEmpty { VttSrtParser.parseSrt(raw) }
            }
        }
    }

    override fun onCleared() {
        ProcessEngine.onTaskFinished = null
        ProcessEngine.onPartialSubtitleSaved = null
        listenStatsStore.flush()
        playbackManager.release()
        super.onCleared()
    }

    companion object {
        private const val KEY_HIDDEN_TASKS = "hidden_task_keys"
    }
}

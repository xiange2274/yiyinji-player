package com.yiyinji.player

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.Coil
import coil.ImageLoader
import coil.compose.AsyncImage
import com.yiyinji.player.model.ModelState
import com.yiyinji.player.model.PlayerUiState
import com.yiyinji.player.process.ProcessEngine
import com.yiyinji.player.source.webdav.WebDavAuthRegistry
import com.yiyinji.player.ui.screens.AlbumDetailScreen
import com.yiyinji.player.ui.screens.AppGuideScreen
import com.yiyinji.player.ui.screens.AppTheme
import com.yiyinji.player.ui.screens.FavoritesScreen
import com.yiyinji.player.ui.screens.HeatmapStatsScreen
import com.yiyinji.player.ui.screens.LibraryHomeScreen
import com.yiyinji.player.ui.screens.OnboardingOverlay
import com.yiyinji.player.ui.screens.PlayerScreen
import com.yiyinji.player.ui.screens.SettingsAboutSection
import com.yiyinji.player.ui.screens.SettingsAiSection
import com.yiyinji.player.ui.screens.SettingsAppearanceSection
import com.yiyinji.player.ui.screens.SettingsHubHome
import com.yiyinji.player.ui.screens.SettingsLocalLibrarySection
import com.yiyinji.player.ui.screens.SettingsModelSection
import com.yiyinji.player.ui.screens.SettingsPlaybackSection
import com.yiyinji.player.ui.screens.SettingsStorageSection
import com.yiyinji.player.ui.screens.SettingsWebDavSection
import com.yiyinji.player.ui.screens.TranslationHubScreen
import com.yiyinji.player.ui.screens.WebDavEditDialog
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    private val viewModel: AppViewModel by viewModels()

    private val localFolderLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            viewModel.onLocalFolderPicked(uri)
        }
    }

    private val lrcFileLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        viewModel.onLrcFilePicked(uri)
    }

    private val modelFolderLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            viewModel.onImportModelFromTree(uri)
        }
    }

    private val audioPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            viewModel.setMediaStoreScanEnabled(true)
        }
    }

    private val notificationPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setupImageLoader()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!granted) notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val sysDark = isSystemInDarkTheme()
            val darkTheme = when (settings.themeMode) {
                "dark" -> true
                "light" -> false
                else -> sysDark
            }
            AppTheme(
                darkTheme = darkTheme,
                dynamicColor = settings.dynamicColor,
                seedColorHex = settings.themeSeedColor,
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    MainAppRoot(
                        vm = viewModel,
                        onPickLocalFolder = { localFolderLauncher.launch(null) },
                        onRequestMediaStoreScan = { requestAudioPermissionAndScan() },
                        onPickModelFolder = { modelFolderLauncher.launch(null) },
                        onPickLrcFile = { lrcFileLauncher.launch("*/*") },
                    )
                }
            }
        }
    }

    private fun requestAudioPermissionAndScan() {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED) {
            viewModel.setMediaStoreScanEnabled(true)
        } else {
            audioPermLauncher.launch(perm)
        }
    }

    private fun setupImageLoader() {
        val okHttp = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(WebDavAuthRegistry.createAuthInterceptor())
            .build()
        Coil.setImageLoader(
            ImageLoader.Builder(applicationContext)
                .okHttpClient(okHttp)
                .crossfade(true)
                .build(),
        )
    }
}

private data class NavTabItem(
    val index: Int,
    val label: String,
    val icon: ImageVector,
)

private val NAV_TABS = listOf(
    NavTabItem(0, "媒体库", Icons.Default.LibraryMusic),
    NavTabItem(1, "收藏", Icons.Default.Favorite),
    NavTabItem(2, "翻译", Icons.Default.Translate),
    NavTabItem(3, "设置", Icons.Default.Settings),
)

@Composable
private fun MainAppRoot(
    vm: AppViewModel,
    onPickLocalFolder: () -> Unit,
    onRequestMediaStoreScan: () -> Unit,
    onPickModelFolder: () -> Unit,
    onPickLrcFile: () -> Unit,
) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val albums by vm.albums.collectAsStateWithLifecycle()
    val libraryLoading by vm.libraryLoading.collectAsStateWithLifecycle()
    val libraryError by vm.libraryError.collectAsStateWithLifecycle()
    val searchQuery by vm.searchQuery.collectAsStateWithLifecycle()
    val sourceFilter by vm.sourceFilter.collectAsStateWithLifecycle()
    val selectedAlbum by vm.selectedAlbum.collectAsStateWithLifecycle()
    val albumTree by vm.albumTree.collectAsStateWithLifecycle()
    val albumTracks by vm.albumTracks.collectAsStateWithLifecycle()
    val albumDetailLoading by vm.albumDetailLoading.collectAsStateWithLifecycle()
    val albumDetailError by vm.albumDetailError.collectAsStateWithLifecycle()
    val favorites by vm.favorites.collectAsStateWithLifecycle()
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val playerState by vm.playerState.collectAsStateWithLifecycle()
    val localFolders by vm.localFolders.collectAsStateWithLifecycle()
    val webDavConfigs by vm.webDavConfigs.collectAsStateWithLifecycle()
    val webDavTestText by vm.webDavTestText.collectAsStateWithLifecycle()
    val webDavTesting by vm.webDavTesting.collectAsStateWithLifecycle()
    val aiTestText by vm.aiTestText.collectAsStateWithLifecycle()
    val aiTesting by vm.aiTesting.collectAsStateWithLifecycle()
    val modelState by vm.modelManager.uiState.collectAsStateWithLifecycle()
    val activeProfileId by vm.modelManager.activeProfileId.collectAsStateWithLifecycle()
    val profileStatus by vm.modelManager.profileStatus.collectAsStateWithLifecycle()
    val numThreads by vm.modelManager.numThreadsFlow.collectAsStateWithLifecycle()
    val cacheUsageBytes by vm.cacheUsageBytes.collectAsStateWithLifecycle()
    val cacheUsageText by vm.cacheUsageText.collectAsStateWithLifecycle()
    val subtitleCount by vm.subtitleCount.collectAsStateWithLifecycle()
    val dailyListenSeconds by vm.dailyListenSeconds.collectAsStateWithLifecycle()
    val openPlayerSignal by vm.openPlayerSignal.collectAsStateWithLifecycle()
    val banner by vm.statusBanner.collectAsStateWithLifecycle()

    val hasAnyModelReady = profileStatus.values.any { it.downloaded } ||
        modelState.state == ModelState.DOWNLOADED ||
        modelState.state == ModelState.LOADED

    var currentTab by rememberSaveable { mutableIntStateOf(0) }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var showHeatmap by rememberSaveable { mutableStateOf(false) }
    var settingsSection by rememberSaveable { mutableStateOf<String?>(null) }
    var showQuickAddWebDav by remember { mutableStateOf(false) }

    val gridState = rememberLazyGridState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(openPlayerSignal) {
        if (openPlayerSignal > 0) showPlayer = true
    }

    LaunchedEffect(banner) {
        val msg = banner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            vm.clearBanner()
        }
    }

    BackHandler(enabled = showPlayer || showHeatmap || settingsSection != null || selectedAlbum != null) {
        when {
            showPlayer -> showPlayer = false
            showHeatmap -> showHeatmap = false
            settingsSection != null -> settingsSection = null
            selectedAlbum != null -> vm.closeAlbumDetail()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // 4 Tab 方向感知切换
        AnimatedContent(
            targetState = currentTab,
            transitionSpec = {
                val forward = targetState > initialState
                (slideInHorizontally(tween(260)) { if (forward) it / 4 else -it / 4 } + fadeIn(tween(220)))
                    .togetherWith(slideOutHorizontally(tween(220)) { if (forward) -it / 5 else it / 5 } + fadeOut(tween(180)))
            },
            label = "main_tabs",
        ) { tab ->
            when (tab) {
                0 -> LibraryHomeScreen(
                    albums = albums,
                    isLoading = libraryLoading,
                    errorMessage = libraryError,
                    searchQuery = searchQuery,
                    sourceFilter = sourceFilter,
                    gridColumns = settings.gridColumns,
                    gridState = gridState,
                    onSearchChange = vm::setSearchQuery,
                    onSourceFilterChange = vm::setSourceFilter,
                    onAddLocalFolder = onPickLocalFolder,
                    onScanMediaStore = onRequestMediaStoreScan,
                    onAddWebDav = { showQuickAddWebDav = true },
                    onRefresh = vm::refreshLibrary,
                    onOpenAlbum = vm::openAlbum,
                    onOpenGuide = { settingsSection = "guide" },
                )
                1 -> FavoritesScreen(
                    favorites = favorites,
                    gridColumns = settings.gridColumns,
                    onOpenAlbum = vm::openAlbum,
                    onGoLibrary = { currentTab = 0 },
                )
                2 -> TranslationHubScreen(
                    tasks = tasks,
                    onCancel = { ProcessEngine.cancel(it) },
                    onRetry = { ProcessEngine.retry(it.id) },
                    onPlayTaskResult = vm::playTaskResult,
                    onClearFinished = vm::clearFinishedTasks,
                    onGoDiscover = { currentTab = 0 },
                )
                else -> SettingsHubHome(
                    settings = settings,
                    modelState = modelState,
                    hasAnyModelReady = hasAnyModelReady,
                    localFolderCount = localFolders.size,
                    webDavCount = webDavConfigs.size,
                    cacheUsageText = cacheUsageText,
                    subtitleCacheCount = subtitleCount,
                    onOpenSection = { settingsSection = it },
                    onOpenHeatmapStats = { showHeatmap = true },
                    onOpenGuide = { settingsSection = "guide" },
                )
            }
        }

        // 专辑详情覆层
        AnimatedVisibility(
            visible = selectedAlbum != null,
            enter = slideInHorizontally(tween(260)) { it / 2 } + fadeIn(tween(200)),
            exit = slideOutHorizontally(tween(220)) { it / 2 } + fadeOut(tween(180)),
        ) {
            selectedAlbum?.let { album ->
                AlbumDetailScreen(
                    album = album,
                    rootNode = albumTree,
                    tracks = albumTracks,
                    isLoading = albumDetailLoading,
                    errorMessage = albumDetailError,
                    isFavorite = favorites.any { it.albumId == album.albumId },
                    playingTrackKey = playerState.track?.canonicalKey,
                    isPlayerPlaying = playerState.isPlaying,
                    tasks = tasks,
                    onBack = vm::closeAlbumDetail,
                    onToggleFavorite = { vm.toggleFavorite(album) },
                    onPlayTrack = vm::playTrackInCurrentAlbum,
                    onOpenPlayer = { showPlayer = true },
                    onTogglePlayPause = { vm.playbackManager.togglePlayPause() },
                    onTranslateTrack = { track, force -> vm.translateTrack(track, force) },
                    onRetryTask = { ProcessEngine.retry(it.id) },
                    onTranslateAll = vm::translateAllInSelectedAlbum,
                    onOpenTranslationHub = {
                        vm.closeAlbumDetail()
                        currentTab = 2
                    },
                    onRefresh = vm::refreshSelectedAlbum,
                )
            }
        }

        // 底部悬浮双胶囊导航 + 迷你播放胶囊
        if (settingsSection == null && !showHeatmap && !showPlayer) {
            BottomFloatingCapsuleBar(
                currentTab = currentTab,
                playerState = playerState,
                onSelectTab = {
                    vm.closeAlbumDetail()
                    currentTab = it
                },
                onOpenPlayer = { showPlayer = true },
                onTogglePlayPause = { vm.playbackManager.togglePlayPause() },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }

        // 设置二级子页覆层
        AnimatedVisibility(
            visible = settingsSection != null,
            enter = slideInHorizontally(tween(240)) { it / 2 } + fadeIn(tween(180)),
            exit = slideOutHorizontally(tween(200)) { it / 2 } + fadeOut(tween(160)),
        ) {
            when (settingsSection) {
                "local" -> SettingsLocalLibrarySection(
                    folders = localFolders,
                    enableMediaStoreScan = settings.enableMediaStoreScan,
                    onAddFolder = onPickLocalFolder,
                    onRemoveFolder = vm::removeLocalFolder,
                    onToggleMediaStore = { enabled ->
                        if (enabled) onRequestMediaStoreScan() else vm.setMediaStoreScanEnabled(false)
                    },
                    onBack = { settingsSection = null },
                )
                "webdav" -> SettingsWebDavSection(
                    configs = webDavConfigs,
                    testResultText = webDavTestText,
                    isTesting = webDavTesting,
                    onSaveConfig = vm::saveWebDavConfig,
                    onDeleteConfig = vm::deleteWebDavConfig,
                    onTestConfig = vm::testWebDavConfig,
                    onClearTestResult = vm::clearWebDavTestResult,
                    onBack = { settingsSection = null },
                )
                "ai" -> SettingsAiSection(
                    settings = settings,
                    testResultText = aiTestText,
                    isTesting = aiTesting,
                    onUpdateSettings = vm::updateSettings,
                    onTestConnection = vm::testAiConfig,
                    onClearTestResult = vm::clearAiTestResult,
                    onBack = { settingsSection = null },
                )
                "model" -> SettingsModelSection(
                    modelState = modelState,
                    activeProfileId = activeProfileId,
                    profileStatus = profileStatus,
                    numThreads = numThreads,
                    proxyUrl = settings.proxyUrl,
                    onSelectProfile = { vm.modelManager.selectProfile(it) },
                    onDownloadProfile = vm::downloadModelProfile,
                    onCancelDownload = { vm.modelManager.cancelModelDownload() },
                    onImportFolder = onPickModelFolder,
                    onDeleteProfile = vm::deleteModelProfile,
                    onWarmup = vm::warmupModel,
                    onNumThreadsChange = { vm.modelManager.setNumThreads(it) },
                    onProxyUrlChange = { vm.updateSettings(settings.copy(proxyUrl = it)) },
                    onBack = { settingsSection = null },
                )
                "playback" -> SettingsPlaybackSection(
                    settings = settings,
                    onUpdateSettings = vm::updateSettings,
                    onBack = { settingsSection = null },
                )
                "appearance" -> SettingsAppearanceSection(
                    settings = settings,
                    onUpdateSettings = vm::updateSettings,
                    onBack = { settingsSection = null },
                )
                "storage" -> SettingsStorageSection(
                    settings = settings,
                    cacheUsageText = cacheUsageText,
                    cacheUsageBytes = cacheUsageBytes,
                    subtitleCount = subtitleCount,
                    onUpdateLimitMb = { vm.updateSettings(settings.copy(mediaCacheLimitMb = it)) },
                    onClearAudioCache = vm::clearAudioCache,
                    onBack = { settingsSection = null },
                )
                "about" -> SettingsAboutSection(
                    onOpenGuide = { settingsSection = "guide" },
                    onBack = { settingsSection = null },
                )
                "guide" -> {
                    val hasSource = localFolders.isNotEmpty() || settings.enableMediaStoreScan || webDavConfigs.isNotEmpty()
                    val sourceSummary = buildString {
                        val parts = buildList {
                            if (localFolders.isNotEmpty()) add("${localFolders.size} 个本地目录")
                            if (settings.enableMediaStoreScan) add("系统音频库已开")
                            if (webDavConfigs.isNotEmpty()) add("${webDavConfigs.size} 个 WebDAV")
                        }
                        append(if (parts.isEmpty()) "尚未添加任何本地或远程目录" else parts.joinToString(" · "))
                    }
                    AppGuideScreen(
                        hasAudioSource = hasSource,
                        audioSourceSummary = sourceSummary,
                        hasModelReady = hasAnyModelReady,
                        modelSummary = modelState.detail,
                        hasAiKey = settings.aiApiKey.isNotBlank(),
                        aiSummary = if (settings.aiApiKey.isNotBlank()) {
                            "${settings.aiModel} · 已配置 API Key"
                        } else {
                            "尚未填写 API Key（已有外挂字幕音频可免配置）"
                        },
                        onJumpSection = { settingsSection = it },
                        onReplayOnboarding = {
                            settingsSection = null
                            vm.replayOnboarding()
                        },
                        onBack = { settingsSection = null },
                    )
                }
            }
        }

        // 收听热力图统计覆层
        AnimatedVisibility(
            visible = showHeatmap,
            enter = slideInVertically(tween(260)) { it / 3 } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(220)) { it / 3 } + fadeOut(tween(180)),
        ) {
            HeatmapStatsScreen(
                dailySeconds = dailyListenSeconds,
                workRankings = vm.computeWorkRankings(),
                onClose = { showHeatmap = false },
            )
        }

        // 全屏播放器覆层
        AnimatedVisibility(
            visible = showPlayer,
            enter = slideInVertically(tween(280)) { it } + fadeIn(tween(180)),
            exit = slideOutVertically(tween(240)) { it } + fadeOut(tween(160)),
        ) {
            val currentAlbumFav = playerState.track?.albumId?.let { id -> favorites.any { it.albumId == id } } ?: false
            PlayerScreen(
                state = playerState,
                offsetSec = settings.subtitleOffsetSec,
                fontScale = settings.fontScale,
                swapChannels = settings.swapChannels,
                onClose = { showPlayer = false },
                onPlayPause = { vm.playbackManager.togglePlayPause() },
                onSeekTo = { vm.playbackManager.seekTo(it) },
                onSeekBy = { vm.playbackManager.seekBy(it) },
                onNext = { vm.playbackManager.playNext() },
                onPrevious = { vm.playbackManager.playPrevious() },
                onSpeedChange = { vm.updateSettings(settings.copy(playbackSpeed = it)) },
                onDisplayModeChange = { vm.updateSettings(settings.copy(defaultDisplayMode = it)) },
                onOffsetChange = { vm.updateSettings(settings.copy(subtitleOffsetSec = it)) },
                onFontScaleChange = { vm.updateSettings(settings.copy(fontScale = it)) },
                onSwapChannelsChange = { vm.updateSettings(settings.copy(swapChannels = it)) },
                onSetSleepTimer = { vm.playbackManager.setSleepTimer(it) },
                onExportSubtitle = vm::exportCurrentSubtitle,
                positionFlow = vm.playbackManager.positionMsFlow,
                playerLyricLayout = settings.playerLyricLayout,
                onPlayerLyricLayoutChange = { vm.updateSettings(settings.copy(playerLyricLayout = it)) },
                playMode = settings.playMode,
                onCyclePlayMode = vm::cyclePlayMode,
                isCurrentTrackFavorite = currentAlbumFav,
                onToggleFavoriteForTrack = {
                    val albumId = playerState.track?.albumId
                    albums.firstOrNull { it.albumId == albumId }?.let { vm.toggleFavorite(it) }
                },
                onGoToWorkDetail = {
                    val albumId = playerState.track?.albumId
                    albums.firstOrNull { it.albumId == albumId }?.let {
                        showPlayer = false
                        vm.openAlbum(it)
                    }
                },
                onSleepTimerEndOfTrack = { vm.playbackManager.setSleepTimerEndOfTrack() },
            )
        }

        // 首次启动欢迎引导覆层
        AnimatedVisibility(
            visible = !settings.hasSeenOnboarding,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(180)),
        ) {
            OnboardingOverlay(
                onFinish = { vm.markOnboardingSeen() },
                onFinishAndAddLocal = {
                    vm.markOnboardingSeen()
                    onPickLocalFolder()
                },
                onFinishAndOpenGuide = {
                    vm.markOnboardingSeen()
                    currentTab = 3
                    settingsSection = "guide"
                },
            )
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 86.dp),
        )
    }

    if (showQuickAddWebDav) {
        WebDavEditDialog(
            initial = null,
            onDismiss = { showQuickAddWebDav = false },
            onConfirm = { cfg ->
                vm.saveWebDavConfig(cfg)
                showQuickAddWebDav = false
            },
        )
    }
}

@Composable
private fun BottomFloatingCapsuleBar(
    currentTab: Int,
    playerState: PlayerUiState,
    onSelectTab: (Int) -> Unit,
    onOpenPlayer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 迷你播放条（有当前曲目时显示）
        if (playerState.track != null) {
            Surface(
                onClick = onOpenPlayer,
                shape = RoundedCornerShape(28.dp),
                tonalElevation = 4.dp,
                shadowElevation = 6.dp,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (playerState.coverUrl.isNotBlank()) {
                            AsyncImage(
                                model = playerState.coverUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(Icons.Default.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = playerState.track.title,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (playerState.albumTitle.isNotBlank()) {
                            Text(
                                text = playerState.albumTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    IconButton(onClick = onTogglePlayPause) {
                        Icon(
                            imageVector = if (playerState.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (playerState.isPlaying) "暂停" else "播放",
                        )
                    }
                }
            }
        }

        // 悬浮 4 Tab 胶囊导航栏
        Surface(
            shape = RoundedCornerShape(30.dp),
            tonalElevation = 3.dp,
            shadowElevation = 6.dp,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NAV_TABS.forEach { tab ->
                    val selected = currentTab == tab.index
                    Surface(
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(22.dp))
                            .clickable { onSelectTab(tab.index) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )
                            if (selected) {
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

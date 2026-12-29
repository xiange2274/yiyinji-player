@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.yiyinji.player.ui.screens

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.yiyinji.player.model.MediaAlbum
import com.yiyinji.player.model.MediaSourceType
import com.yiyinji.player.model.MediaTrack
import com.yiyinji.player.model.MediaTreeNode
import com.yiyinji.player.model.TaskInfo
import com.yiyinji.player.model.TaskStatus
import com.yiyinji.player.ui.components.M3Springs
import com.yiyinji.player.ui.components.m3Clickable
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val DETAIL_GREEN = Color(0xFF2E9E5B)
private val DETAIL_TEAL = Color(0xFF148F82)

/** 专辑内曲目筛选模式 */
enum class AlbumTrackFilter(val label: String) {
    ALL("全部"),
    WITH_SUBTITLE("已有字幕"),
    PENDING("待翻译"),
}

/** 专辑详情聚合统计，供头部摘要与进度卡共用 */
internal data class AlbumDetailSummary(
    val totalTracks: Int,
    val translatedCount: Int,
    val sidecarCount: Int,
    val pendingCount: Int,
    val untranslatedCount: Int,
    val totalSizeBytes: Long,
    val totalDurationSec: Double,
    val activeTaskCount: Int,
    val runningTask: TaskInfo?,
) {
    val subtitledCount: Int get() = translatedCount + sidecarCount
}

/** 纯 Kotlin 辅助函数（便于 JVM 单元测试） */
internal object AlbumDetailHelpers {
    fun summarize(
        tracks: List<MediaTrack>,
        tasksByKey: Map<String, TaskInfo>,
    ): AlbumDetailSummary {
        var translated = 0
        var sidecar = 0
        var pending = 0
        var totalSize = 0L
        var totalDur = 0.0
        var activeTasks = 0
        var runningTask: TaskInfo? = null

        for (t in tracks) {
            if (t.cachedDone) {
                translated++
            } else if (t.sidecarSubUri.isNotBlank()) {
                sidecar++
            } else {
                pending++
            }
            if (t.sizeBytes > 0L) totalSize += t.sizeBytes
            if (t.durationSec > 0.0) totalDur += t.durationSec

            val task = tasksByKey[t.canonicalKey]
            if (task != null && (task.status == TaskStatus.QUEUED || task.status == TaskStatus.RUNNING)) {
                activeTasks++
                if (runningTask == null || task.status == TaskStatus.RUNNING) {
                    runningTask = task
                }
            }
        }
        return AlbumDetailSummary(
            totalTracks = tracks.size,
            translatedCount = translated,
            sidecarCount = sidecar,
            pendingCount = pending,
            untranslatedCount = (tracks.size - translated).coerceAtLeast(0),
            totalSizeBytes = totalSize,
            totalDurationSec = totalDur,
            activeTaskCount = activeTasks,
            runningTask = runningTask,
        )
    }

    fun filterFlatTracks(
        tracks: List<MediaTrack>,
        filter: AlbumTrackFilter,
    ): List<MediaTrack> = when (filter) {
        AlbumTrackFilter.ALL -> tracks
        AlbumTrackFilter.WITH_SUBTITLE -> tracks.filter { it.cachedDone || it.sidecarSubUri.isNotBlank() }
        AlbumTrackFilter.PENDING -> tracks.filter { !it.cachedDone && it.sidecarSubUri.isBlank() }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return ""
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 100.0 -> String.format(Locale.US, "%.0f MB", mb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            else -> String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
        }
    }

    fun formatTrackDuration(durationSec: Double): String {
        val total = durationSec.roundToInt()
        if (total <= 0) return ""
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
    }

    fun formatTotalDuration(durationSec: Double): String {
        val total = durationSec.roundToInt()
        if (total <= 0) return ""
        val h = total / 3600
        val m = (total % 3600) / 60
        return when {
            h > 0 && m > 0 -> "${h} 小时 ${m} 分"
            h > 0 -> "${h} 小时"
            m > 0 -> "${m} 分钟"
            else -> "${total} 秒"
        }
    }

    fun deterministicAccentHue(seed: String): Float {
        if (seed.isEmpty()) return 214f
        val hash = abs(seed.hashCode())
        return (hash % 360).toFloat()
    }
}

@Composable
fun AlbumDetailScreen(
    album: MediaAlbum,
    rootNode: MediaTreeNode?,
    tracks: List<MediaTrack>,
    isLoading: Boolean,
    errorMessage: String?,
    isFavorite: Boolean,
    playingTrackKey: String?,
    isPlayerPlaying: Boolean = false,
    tasks: List<TaskInfo> = emptyList(),
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onPlayTrack: (MediaTrack) -> Unit,
    onOpenPlayer: () -> Unit = {},
    onTogglePlayPause: () -> Unit = {},
    onTranslateTrack: (MediaTrack, Boolean) -> Unit,
    onRetryTask: (TaskInfo) -> Unit = {},
    onTranslateAll: () -> Unit,
    onOpenTranslationHub: () -> Unit = {},
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    var folderStack by remember(album.albumId, rootNode) {
        mutableStateOf(if (rootNode != null) listOf(rootNode) else emptyList())
    }
    var trackFilter by remember(album.albumId) { mutableStateOf(AlbumTrackFilter.ALL) }
    var showCoverPreview by remember(album.albumId) { mutableStateOf(false) }

    val tasksByKey = remember(tasks) {
        val map = LinkedHashMap<String, TaskInfo>(tasks.size)
        for (task in tasks) {
            val existing = map[task.track.canonicalKey]
            if (existing == null || task.updatedAt >= existing.updatedAt) {
                map[task.track.canonicalKey] = task
            }
        }
        map
    }
    val summary = remember(tracks, tasksByKey) { AlbumDetailHelpers.summarize(tracks, tasksByKey) }
    val playingTrackInAlbum = remember(tracks, playingTrackKey) {
        if (playingTrackKey.isNullOrBlank()) null
        else tracks.firstOrNull { it.canonicalKey == playingTrackKey }
    }

    // 根据滚动位置平滑浮现顶栏标题和底色
    val topBarElevated by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 220
        }
    }
    val topBarAlpha by animateFloatAsState(
        targetValue = if (topBarElevated) 1f else 0f,
        animationSpec = M3Springs.EffectsDefault,
        label = "detail_topbar_alpha",
    )

    val currentNode = folderStack.lastOrNull() ?: rootNode
    val showFilterChips = !isLoading &&
        tracks.size >= 4 &&
        summary.subtitledCount > 0 &&
        summary.pendingCount > 0

    // 如果当前筛选无意义了，自动复位到全部
    val effectiveFilter = if (showFilterChips) trackFilter else AlbumTrackFilter.ALL

    val isDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val fallbackHue = remember(album.albumId) { AlbumDetailHelpers.deterministicAccentHue(album.albumId) }
    val fallbackTint = remember(fallbackHue, isDarkSurface) {
        hslToColor(
            h = fallbackHue,
            s = if (isDarkSurface) 0.36f else 0.34f,
            l = if (isDarkSurface) 0.28f else 0.78f,
        )
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = modifier.fillMaxSize(),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(bottom = 132.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                // 1) 沉浸式 Hero 头部简介区
                item(key = "hero-header") {
                    AlbumHeroHeader(
                        album = album,
                        summary = summary,
                        isLoading = isLoading,
                        isFavorite = isFavorite,
                        playingTrackInAlbum = playingTrackInAlbum,
                        isPlayerPlaying = isPlayerPlaying,
                        fallbackTint = fallbackTint,
                        isDarkSurface = isDarkSurface,
                        onCoverClick = { if (album.coverUri.isNotBlank()) showCoverPreview = true },
                        onPrimaryPlayClick = {
                            when {
                                playingTrackInAlbum != null && isPlayerPlaying -> onOpenPlayer()
                                playingTrackInAlbum != null -> {
                                    onTogglePlayPause()
                                    onOpenPlayer()
                                }
                                tracks.isNotEmpty() -> onPlayTrack(tracks.first())
                            }
                        },
                        onTranslateAllClick = {
                            if (summary.activeTaskCount > 0 || (tracks.isNotEmpty() && summary.untranslatedCount == 0)) {
                                onOpenTranslationHub()
                            } else {
                                onTranslateAll()
                            }
                        },
                        onToggleFavorite = onToggleFavorite,
                    )
                }

                // 2) 字幕与翻译进度微览条（有字幕或任务进行中时展示）
                if (!isLoading && tracks.isNotEmpty() && (summary.subtitledCount > 0 || summary.activeTaskCount > 0)) {
                    item(key = "subtitle-progress-card") {
                        AlbumSubtitleProgressStrip(
                            summary = summary,
                            onOpenTranslationHub = onOpenTranslationHub,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                }

                // 3) 错误提示态
                if (!errorMessage.isNullOrBlank()) {
                    item(key = "detail-error") {
                        SettingsGroupCard(
                            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                            borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.35f),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(30.dp),
                                )
                                Text(
                                    text = errorMessage,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    textAlign = TextAlign.Center,
                                )
                                FilledTonalButton(
                                    onClick = onRefresh,
                                    shape = RoundedCornerShape(14.dp),
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("重新加载")
                                }
                            }
                        }
                    }
                } else if (isLoading && tracks.isEmpty()) {
                    // 4) 柔和加载骨架态
                    item(key = "detail-skeleton") {
                        AlbumDetailLoadingSkeleton(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }
                } else {
                    // 5) 轻量状态筛选条
                    if (showFilterChips) {
                        item(key = "filter-chips") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val counts = mapOf(
                                    AlbumTrackFilter.ALL to summary.totalTracks,
                                    AlbumTrackFilter.WITH_SUBTITLE to summary.subtitledCount,
                                    AlbumTrackFilter.PENDING to summary.pendingCount,
                                )
                                itemsIndexed(AlbumTrackFilter.entries) { _, filter ->
                                    val count = counts[filter] ?: 0
                                    FilterChip(
                                        selected = effectiveFilter == filter,
                                        onClick = { trackFilter = filter },
                                        label = { Text("${filter.label} ($count)") },
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                }
                            }
                        }
                    }

                    // 6) 目录树视图（全部）或跨目录扁平筛选视图
                    if (effectiveFilter == AlbumTrackFilter.ALL) {
                        // 可点击路径面包屑
                        if (folderStack.size > 1) {
                            item(key = "folder-breadcrumbs") {
                                FolderBreadcrumbBar(
                                    folderStack = folderStack,
                                    onNavigateToIndex = { idx ->
                                        folderStack = folderStack.take(idx + 1)
                                    },
                                    modifier = Modifier.padding(vertical = 4.dp),
                                )
                            }
                        }

                        val children = currentNode?.children.orEmpty()
                        val subFolders = children.filter { it.isFolder }
                        val audioNodes = children.filter { !it.isFolder && it.track != null }

                        if (subFolders.isEmpty() && audioNodes.isEmpty()) {
                            item(key = "empty-folder") {
                                EmptyTracksPlaceholder(
                                    message = "当前目录下没有可播放的音频文件",
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                                )
                            }
                        } else {
                            if (subFolders.isNotEmpty()) {
                                item(key = "folders-section") {
                                    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                        SettingsGroupHeader(title = "子目录 (${subFolders.size})")
                                        SettingsGroupCard {
                                            subFolders.forEachIndexed { idx, folder ->
                                                FolderItemRow(
                                                    node = folder,
                                                    onClick = { folderStack = folderStack + folder },
                                                )
                                                if (idx < subFolders.lastIndex) {
                                                    SettingsGroupDivider(indent = 58.dp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (audioNodes.isNotEmpty()) {
                                item(key = "tracks-header") {
                                    SettingsGroupHeader(
                                        title = if (folderStack.size > 1) {
                                            "当前目录音轨 (${audioNodes.size})"
                                        } else {
                                            "曲目列表 (${audioNodes.size})"
                                        },
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                    )
                                }
                                item(key = "tracks-group-card") {
                                    SettingsGroupCard(
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                    ) {
                                        audioNodes.forEachIndexed { idx, node ->
                                            val track = node.track ?: return@forEachIndexed
                                            TrackItemRow(
                                                indexNumber = idx + 1,
                                                track = track,
                                                showFolderTag = false,
                                                isPlayingThis = track.canonicalKey == playingTrackKey,
                                                isPlayerPlaying = isPlayerPlaying,
                                                task = tasksByKey[track.canonicalKey],
                                                onPlay = { onPlayTrack(track) },
                                                onTranslate = { force -> onTranslateTrack(track, force) },
                                                onRetryTask = onRetryTask,
                                                onOpenTranslationHub = onOpenTranslationHub,
                                            )
                                            if (idx < audioNodes.lastIndex) {
                                                SettingsGroupDivider(indent = 54.dp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        // 筛选模式：跨子目录扁平展示，方便一眼找齐已译/待译曲目
                        val filteredTracks = AlbumDetailHelpers.filterFlatTracks(tracks, effectiveFilter)
                        if (filteredTracks.isEmpty()) {
                            item(key = "filtered-empty") {
                                EmptyTracksPlaceholder(
                                    message = "该筛选条件下暂无曲目",
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                                )
                            }
                        } else {
                            item(key = "filtered-tracks-card") {
                                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                                    SettingsGroupHeader(title = "${effectiveFilter.label} (${filteredTracks.size})")
                                    SettingsGroupCard {
                                        filteredTracks.forEachIndexed { idx, track ->
                                            TrackItemRow(
                                                indexNumber = idx + 1,
                                                track = track,
                                                showFolderTag = track.folderPath.isNotBlank(),
                                                isPlayingThis = track.canonicalKey == playingTrackKey,
                                                isPlayerPlaying = isPlayerPlaying,
                                                task = tasksByKey[track.canonicalKey],
                                                onPlay = { onPlayTrack(track) },
                                                onTranslate = { force -> onTranslateTrack(track, force) },
                                                onRetryTask = onRetryTask,
                                                onOpenTranslationHub = onOpenTranslationHub,
                                            )
                                            if (idx < filteredTracks.lastIndex) {
                                                SettingsGroupDivider(indent = 54.dp)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 顶部悬浮沉浸式 TopAppBar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(MaterialTheme.colorScheme.background.copy(alpha = topBarAlpha * 0.96f)),
            ) {
                TopAppBar(
                    title = {
                        Text(
                            text = album.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.graphicsLayer { alpha = topBarAlpha },
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                if (effectiveFilter == AlbumTrackFilter.ALL && folderStack.size > 1) {
                                    folderStack = folderStack.dropLast(1)
                                } else {
                                    onBack()
                                }
                            },
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                    actions = {
                        IconButton(onClick = onRefresh) {
                            Icon(Icons.Default.Refresh, contentDescription = "刷新专辑")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
                        scrolledContainerColor = Color.Transparent,
                    ),
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    modifier = Modifier.statusBarsPadding(),
                )
                if (topBarAlpha > 0.05f) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = topBarAlpha * 0.7f),
                    )
                }
            }
        }
    }

    // 高清封面大图预览弹窗
    if (showCoverPreview && album.coverUri.isNotBlank()) {
        CoverPreviewDialog(
            coverUri = album.coverUri,
            title = album.title,
            onDismiss = { showCoverPreview = false },
        )
    }
}

@Composable
private fun AlbumHeroHeader(
    album: MediaAlbum,
    summary: AlbumDetailSummary,
    isLoading: Boolean,
    isFavorite: Boolean,
    playingTrackInAlbum: MediaTrack?,
    isPlayerPlaying: Boolean,
    fallbackTint: Color,
    isDarkSurface: Boolean,
    onCoverClick: () -> Unit,
    onPrimaryPlayClick: () -> Unit,
    onTranslateAllClick: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val bgColor = MaterialTheme.colorScheme.background
    val favScale by animateFloatAsState(
        targetValue = if (isFavorite) 1.08f else 1f,
        animationSpec = M3Springs.SpatialFast,
        label = "detail_fav_scale",
    )
    val favTint by animateColorAsState(
        targetValue = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = spring(dampingRatio = 1f, stiffness = 1600f),
        label = "detail_fav_tint",
    )

    Box(modifier = Modifier.fillMaxWidth()) {
        // 顶部柔和氛围层（有封面时取封面柔化氛围，无封面时用 tonal 渐变）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(276.dp),
        ) {
            if (album.coverUri.isNotBlank()) {
                val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Modifier.blur(26.dp)
                } else {
                    Modifier
                }
                AsyncImage(
                    model = album.coverUri,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(blurMod)
                        .graphicsLayer { alpha = if (isDarkSurface) 0.28f else 0.20f },
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    fallbackTint.copy(alpha = if (isDarkSurface) 0.42f else 0.34f),
                                    fallbackTint.copy(alpha = if (isDarkSurface) 0.14f else 0.10f),
                                    Color.Transparent,
                                ),
                            ),
                        ),
                )
            }
            // 底部平滑融合遮罩，确保与页面画布零断层衔接
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to bgColor.copy(alpha = if (isDarkSurface) 0.24f else 0.16f),
                                0.55f to bgColor.copy(alpha = if (isDarkSurface) 0.72f else 0.68f),
                                1.0f to bgColor,
                            ),
                        ),
                    ),
            )
        }

        // 前景内容：预留状态栏 + TopAppBar 高度
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(top = 62.dp, start = 16.dp, end = 16.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 124dp 主封面（带细腻描边、阴影与点击看大图）
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    shadowElevation = 6.dp,
                    tonalElevation = 2.dp,
                    border = BorderStroke(
                        0.75.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDarkSurface) 0.65f else 0.85f),
                    ),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .size(124.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .m3Clickable(
                            shape = RoundedCornerShape(20.dp),
                            enabled = album.coverUri.isNotBlank(),
                            pressedScale = 0.96f,
                            onClick = onCoverClick,
                        ),
                ) {
                    if (album.coverUri.isNotBlank()) {
                        AsyncImage(
                            model = album.coverUri,
                            contentDescription = album.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        VinylArtPlaceholder(
                            sourceType = album.sourceType,
                            accentColor = fallbackTint,
                            isDarkSurface = isDarkSurface,
                        )
                    }
                }

                // 右侧专辑简介信息
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // 来源胶囊徽章
                    SourceBadgePill(sourceType = album.sourceType)

                    Text(
                        text = album.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )

                    if (album.subtitle.isNotBlank()) {
                        Text(
                            text = album.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    // 精简元信息摘要行
                    val metaParts = buildList {
                        val count = if (summary.totalTracks > 0) summary.totalTracks else album.trackCount
                        if (count > 0) add("$count 首音轨")
                        val durText = AlbumDetailHelpers.formatTotalDuration(summary.totalDurationSec)
                        if (durText.isNotEmpty()) add(durText)
                        val sizeText = AlbumDetailHelpers.formatFileSize(summary.totalSizeBytes)
                        if (sizeText.isNotEmpty()) add(sizeText)
                    }
                    if (metaParts.isNotEmpty()) {
                        Text(
                            text = metaParts.joinToString(" · "),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else if (isLoading) {
                        Text(
                            text = "正在扫描曲目信息…",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // 双主行动按钮栏 + 收藏
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val hasTracks = summary.totalTracks > 0
                Button(
                    onClick = onPrimaryPlayClick,
                    enabled = hasTracks || playingTrackInAlbum != null,
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1.15f)
                        .height(46.dp),
                ) {
                    Icon(
                        imageVector = if (playingTrackInAlbum != null && isPlayerPlaying) {
                            Icons.Default.GraphicEq
                        } else {
                            Icons.Default.PlayArrow
                        },
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = when {
                            playingTrackInAlbum != null && isPlayerPlaying -> "正在播放"
                            playingTrackInAlbum != null -> "继续播放"
                            else -> "播放全部"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                val isTranslating = summary.activeTaskCount > 0
                val allTranslated = hasTracks && summary.untranslatedCount == 0
                FilledTonalButton(
                    onClick = onTranslateAllClick,
                    enabled = hasTracks,
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(46.dp),
                ) {
                    when {
                        isTranslating -> {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "翻译中 (${summary.activeTaskCount})",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        allTranslated -> {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = DETAIL_GREEN,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("双语已齐", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        else -> {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (summary.translatedCount > 0) {
                                    "译余下 ${summary.untranslatedCount} 首"
                                } else {
                                    "整辑翻译"
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                FilledTonalIconButton(
                    onClick = onToggleFavorite,
                    shape = RoundedCornerShape(16.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = if (isFavorite) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                    ),
                    modifier = Modifier.size(46.dp),
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                        contentDescription = if (isFavorite) "取消收藏" else "收藏专辑",
                        tint = favTint,
                        modifier = Modifier
                            .size(20.dp)
                            .graphicsLayer {
                                scaleX = favScale
                                scaleY = favScale
                            },
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceBadgePill(sourceType: MediaSourceType) {
    val (icon, label) = when (sourceType) {
        MediaSourceType.LOCAL_SAF -> Icons.Default.Folder to "本地文件夹"
        MediaSourceType.LOCAL_MEDIASTORE -> Icons.Default.LibraryMusic to "系统音频库"
        MediaSourceType.WEBDAV -> Icons.Default.Cloud to "WebDAV 远程"
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

/** 无封面图时的精致黑胶/声波矢量占位图 */
@Composable
private fun VinylArtPlaceholder(
    sourceType: MediaSourceType,
    accentColor: Color,
    isDarkSurface: Boolean,
) {
    val ringColor = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDarkSurface) 0.12f else 0.08f)
    val coreBg = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        accentColor.copy(alpha = if (isDarkSurface) 0.55f else 0.45f),
                        MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxR = size.minDimension * 0.44f
            listOf(0.95f, 0.76f, 0.58f).forEach { factor ->
                drawCircle(
                    color = ringColor,
                    radius = maxR * factor,
                    center = center,
                    style = Stroke(width = 1.2.dp.toPx()),
                )
            }
        }
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(coreBg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (sourceType == MediaSourceType.WEBDAV) Icons.Default.Cloud else Icons.Default.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/** 专辑字幕就绪度与翻译状态微览条 */
@Composable
private fun AlbumSubtitleProgressStrip(
    summary: AlbumDetailSummary,
    onOpenTranslationHub: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val total = summary.totalTracks.coerceAtLeast(1).toFloat()
    val translatedRatio = (summary.translatedCount / total).coerceIn(0f, 1f)
    val sidecarRatio = (summary.sidecarCount / total).coerceIn(0f, 1f - translatedRatio)

    val statusText = remember(summary) {
        val running = summary.runningTask
        when {
            running != null && running.status == TaskStatus.RUNNING -> {
                val pct = (running.progress.coerceIn(0f, 1f) * 100f).roundToInt()
                "正在翻译 · ${running.phaseLabel} $pct%"
            }
            summary.activeTaskCount > 0 -> {
                "${summary.activeTaskCount} 首曲目排队翻译中"
            }
            else -> buildList {
                if (summary.translatedCount > 0) add("双语 ${summary.translatedCount}/${summary.totalTracks}")
                if (summary.sidecarCount > 0) add("外挂 ${summary.sidecarCount} 首")
            }.joinToString(" · ").ifEmpty { "暂无字幕" }
        }
    }

    SettingsGroupCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenTranslationHub)
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (summary.activeTaskCount > 0) Icons.Default.AutoAwesome else Icons.Default.Subtitles,
                    contentDescription = null,
                    tint = if (summary.activeTaskCount > 0) MaterialTheme.colorScheme.primary else DETAIL_GREEN,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "翻译中心",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
            }

            // 双色分段进度条（主色=双语已译，青绿=外挂字幕）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    if (translatedRatio > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight(translatedRatio)
                                .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                    if (sidecarRatio > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight(sidecarRatio)
                                .background(DETAIL_TEAL.copy(alpha = 0.78f)),
                        )
                    }
                    val remain = (1f - translatedRatio - sidecarRatio).coerceAtLeast(0f)
                    if (remain > 0.001f) {
                        Spacer(modifier = Modifier.weight(remain))
                    }
                }
            }
        }
    }
}

/** 可点击多级目录路径面包屑条 */
@Composable
private fun FolderBreadcrumbBar(
    folderStack: List<MediaTreeNode>,
    onNavigateToIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth(),
    ) {
        itemsIndexed(folderStack) { idx, node ->
            val isCurrent = idx == folderStack.lastIndex
            val label = if (idx == 0) "根目录" else node.name
            Surface(
                onClick = { if (!isCurrent) onNavigateToIndex(idx) },
                shape = RoundedCornerShape(10.dp),
                color = if (isCurrent) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainer
                },
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isCurrent) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .widthIn(max = 160.dp)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
            if (!isCurrent) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun FolderItemRow(
    node: MediaTreeNode,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .m3Clickable(shape = RoundedCornerShape(0.dp), pressedScale = 0.985f, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Default.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
        Text(
            text = node.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Text(
                text = "${node.audioCount} 首",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun TrackItemRow(
    indexNumber: Int,
    track: MediaTrack,
    showFolderTag: Boolean,
    isPlayingThis: Boolean,
    isPlayerPlaying: Boolean,
    task: TaskInfo?,
    onPlay: () -> Unit,
    onTranslate: (Boolean) -> Unit,
    onRetryTask: (TaskInfo) -> Unit,
    onOpenTranslationHub: () -> Unit,
) {
    var showSubtitleMenu by remember { mutableStateOf(false) }
    val rowBg by animateColorAsState(
        targetValue = if (isPlayingThis) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.36f)
        } else {
            Color.Transparent
        },
        animationSpec = spring(dampingRatio = 1f, stiffness = 1600f),
        label = "track_row_bg",
    )

    val isActiveTask = task != null && (task.status == TaskStatus.QUEUED || task.status == TaskStatus.RUNNING)
    val isErrorTask = task != null && task.status == TaskStatus.ERROR

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(rowBg)
            .m3Clickable(shape = RoundedCornerShape(0.dp), pressedScale = 0.988f, onClick = onPlay)
            .padding(start = 12.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 左侧 30dp 序号 / 正在播放律动波形
        Box(
            modifier = Modifier.width(30.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (isPlayingThis) {
                PlayingEqualizerBars(
                    isPlaying = isPlayerPlaying,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Text(
                    text = String.format(Locale.US, "%02d", indexNumber),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                )
            }
        }

        // 中间曲名与元数据徽章
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = track.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isPlayingThis) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isPlayingThis) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (showFolderTag && track.folderPath.isNotBlank()) {
                Text(
                    text = track.folderPath,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // 格式胶囊
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.85f),
                ) {
                    Text(
                        text = track.ext.uppercase(Locale.ROOT),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }

                // 时长 / 大小
                val durText = AlbumDetailHelpers.formatTrackDuration(track.durationSec)
                val sizeText = AlbumDetailHelpers.formatFileSize(track.sizeBytes)
                val infoText = listOf(durText, sizeText).filter { it.isNotEmpty() }.joinToString(" · ")
                if (infoText.isNotEmpty()) {
                    Text(
                        text = infoText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }

                // 语义化字幕 / 任务状态胶囊
                when {
                    isActiveTask -> {
                        val pct = (task!!.progress.coerceIn(0f, 1f) * 100f).roundToInt()
                        val label = if (task.status == TaskStatus.RUNNING) "${task.phaseLabel} $pct%" else "排队中"
                        TrackStatusPill(
                            text = label,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.primary,
                        )
                    }
                    isErrorTask -> {
                        TrackStatusPill(
                            text = "翻译失败",
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.error,
                        )
                    }
                    track.cachedDone -> {
                        TrackStatusPill(
                            text = "双语",
                            containerColor = DETAIL_GREEN.copy(alpha = 0.14f),
                            contentColor = DETAIL_GREEN,
                        )
                    }
                    track.sidecarSubUri.isNotBlank() -> {
                        TrackStatusPill(
                            text = "外挂 ${track.sidecarSubExt.uppercase(Locale.ROOT)}",
                            containerColor = DETAIL_TEAL.copy(alpha = 0.14f),
                            contentColor = DETAIL_TEAL,
                        )
                    }
                }
            }
        }

        // 右侧智能翻译操作区
        Box(contentAlignment = Alignment.Center) {
            when {
                isActiveTask -> {
                    IconButton(onClick = onOpenTranslationHub) {
                        if (task!!.status == TaskStatus.RUNNING && task.progress > 0.02f) {
                            CircularProgressIndicator(
                                progress = { task.progress.coerceIn(0.05f, 1f) },
                                strokeWidth = 2.2.dp,
                                modifier = Modifier.size(20.dp),
                            )
                        } else {
                            CircularProgressIndicator(
                                strokeWidth = 2.2.dp,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                isErrorTask -> {
                    IconButton(onClick = { onRetryTask(task!!) }) {
                        Icon(
                            imageVector = Icons.Default.Replay,
                            contentDescription = "重试翻译",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                track.cachedDone -> {
                    IconButton(onClick = { showSubtitleMenu = true }) {
                        Icon(
                            imageVector = Icons.Default.Subtitles,
                            contentDescription = "字幕选项",
                            tint = DETAIL_GREEN,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = showSubtitleMenu,
                        onDismissRequest = { showSubtitleMenu = false },
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        DropdownMenuItem(
                            text = { Text("带双语字幕播放") },
                            leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                            onClick = {
                                showSubtitleMenu = false
                                onPlay()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("重新识别并翻译") },
                            leadingIcon = { Icon(Icons.Default.Replay, contentDescription = null) },
                            onClick = {
                                showSubtitleMenu = false
                                onTranslate(true)
                            },
                        )
                    }
                }
                else -> {
                    IconButton(onClick = { onTranslate(false) }) {
                        Icon(
                            imageVector = Icons.Default.Translate,
                            contentDescription = "识别并翻译双语字幕",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackStatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = containerColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
}

/** 3 柱律动音频波形动画（正在播放曲目指示器） */
@Composable
private fun PlayingEqualizerBars(
    isPlaying: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "eq_bars")
    val bar1 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.95f,
        animationSpec = infiniteRepeatable(
            animation = tween(420, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "eq_1",
    )
    val bar2 by transition.animateFloat(
        initialValue = 0.90f,
        targetValue = 0.30f,
        animationSpec = infiniteRepeatable(
            animation = tween(560, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "eq_2",
    )
    val bar3 by transition.animateFloat(
        initialValue = 0.40f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(480, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "eq_3",
    )

    val h1 = if (isPlaying) bar1 else 0.38f
    val h2 = if (isPlaying) bar2 else 0.62f
    val h3 = if (isPlaying) bar3 else 0.30f

    Canvas(modifier = modifier.size(width = 16.dp, height = 16.dp)) {
        val barWidth = size.width * 0.24f
        val gap = (size.width - barWidth * 3f) / 2f
        val radius = CornerRadius(barWidth / 2f, barWidth / 2f)
        val heights = floatArrayOf(h1, h2, h3)
        for (i in 0..2) {
            val bh = (size.height * heights[i]).coerceAtLeast(barWidth)
            val left = i * (barWidth + gap)
            val top = size.height - bh
            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(barWidth, bh),
                cornerRadius = radius,
            )
        }
    }
}

/** 加载中骨架占位卡 */
@Composable
private fun AlbumDetailLoadingSkeleton(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "detail_skeleton")
    val pulse by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "skeleton_alpha",
    )
    val shimmerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = pulse)

    SettingsGroupCard(modifier = modifier) {
        repeat(5) { idx ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(shimmerColor),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(if (idx % 2 == 0) 0.72f else 0.56f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(shimmerColor),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.38f)
                            .height(10.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(shimmerColor.copy(alpha = pulse * 0.7f)),
                    )
                }
            }
            if (idx < 4) SettingsGroupDivider(indent = 48.dp)
        }
    }
}

@Composable
private fun EmptyTracksPlaceholder(
    message: String,
    modifier: Modifier = Modifier,
) {
    SettingsGroupCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.size(32.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** 点击封面后的高清预览弹窗 */
@Composable
private fun CoverPreviewDialog(
    coverUri: String,
    title: String,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.82f))
                .clickable(onClick = onDismiss)
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(24.dp)),
                ) {
                    AsyncImage(
                        model = coverUri,
                        contentDescription = title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black),
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                FilledTonalIconButton(
                    onClick = onDismiss,
                    shape = CircleShape,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = Color.White.copy(alpha = 0.16f),
                        contentColor = Color.White,
                    ),
                ) {
                    Icon(Icons.Default.Close, contentDescription = "关闭封面预览")
                }
            }
        }
    }
}

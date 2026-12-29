package com.yiyinji.player.ui.screens

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Forward
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.yiyinji.player.model.PlayerUiState
import com.yiyinji.player.model.SubtitleLine
import com.yiyinji.player.ui.components.M3Springs
import com.yiyinji.player.ui.components.m3Clickable
import com.yiyinji.player.ui.components.m3PressScale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.foundation.interaction.MutableInteractionSource
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

/**
 * Google Material 3 原生风格全屏播放器（参考 Google Pixel / Material You 播放器规范与 RikkaHub 极简组件细节）。
 * - 纯净 M3 surface 画布 + 原生 TopAppBar / Slider / FilledIconButton / SegmentedButton；
 * - 所有主视图元素严格对齐统一 24.dp 水平网格；
 * - 主界面不放多余切换按钮：字幕语言、倍速、偏移、字号、定时、导出、播放页布局全部收进右上 ⋮ 二级菜单或「个性化设置」；
 * - 封面图常驻于顶栏缩略图，点缩略图或 ⋮ 菜单/设置切换布局查看大封面。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PlayerScreen(
    state: PlayerUiState,
    offsetSec: Float,
    fontScale: Float,
    swapChannels: Boolean,
    onClose: () -> Unit,
    onPlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onDisplayModeChange: (String) -> Unit,
    onOffsetChange: (Float) -> Unit,
    onFontScaleChange: (Float) -> Unit,
    onSwapChannelsChange: (Boolean) -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    onExportSubtitle: () -> Unit,
    modifier: Modifier = Modifier,
    positionFlow: StateFlow<Long>? = null,
    playerLyricLayout: String = "cover_switch",
    onPlayerLyricLayoutChange: (String) -> Unit = {},
    playMode: String = "sequential",
    onCyclePlayMode: () -> Unit = {},
    isCurrentTrackFavorite: Boolean = false,
    onToggleFavoriteForTrack: () -> Unit = {},
    onGoToWorkDetail: () -> Unit = {},
    onSleepTimerEndOfTrack: () -> Unit = {},
) {
    var settingsSheet by remember { mutableStateOf(false) }
    var timerDialog by remember { mutableStateOf(false) }

    var showBigCover by remember(state.track?.canonicalKey, playerLyricLayout) {
        mutableStateOf(playerLyricLayout == "cover_switch")
    }

    val sortedLines = remember(state.lines) { state.lines.sortedBy { it.start } }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // 1) 标准 Google M3 顶栏（原生组件、左中右严格对齐、无任何自制玻璃圆钮）
            TopAppBar(
                windowInsets = WindowInsets(0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                ),
                navigationIcon = {
                    IconButton(onClick = onClose, modifier = Modifier.size(44.dp)) {
                        Icon(
                            imageVector = Icons.Filled.KeyboardArrowDown,
                            contentDescription = "收起播放器",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                },
                title = {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                // 点小封面直接切到大封面视图（无多余文字按钮）
                                showBigCover = !showBigCover
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                            modifier = Modifier.size(40.dp),
                        ) {
                            if (state.coverUrl.isNotBlank()) {
                                AsyncImage(
                                    model = state.coverUrl,
                                    contentDescription = "当前封面",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Filled.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = state.track?.title ?: "正在播放",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                modifier = Modifier.basicMarquee(),
                            )
                            if (state.albumTitle.isNotBlank()) {
                                Text(
                                    text = state.albumTitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { settingsSheet = true }, modifier = Modifier.size(44.dp)) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "播放与字幕设置",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                },
            )

            // 2) 主视图区：统一水平 24.dp 网格对齐
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
            ) {
                // 视图间平滑淡入淡出 + 弹性微缩放切换动效（M3 Spatial 弹簧）
                AnimatedContent(
                    targetState = showBigCover,
                    transitionSpec = {
                        (fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(160)))
                    },
                    label = "playerMainView",
                    modifier = Modifier.fillMaxSize(),
                ) { bigCover ->
                    if (bigCover) {
                        M3CoverSection(
                            coverUrl = state.coverUrl,
                            trackTitle = state.track?.title.orEmpty(),
                            workTitle = state.albumTitle,
                            isPlaying = state.isPlaying,
                            onClickCover = { showBigCover = false },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        if (sortedLines.isEmpty()) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        Icons.Filled.MusicNote,
                                        contentDescription = null,
                                        modifier = Modifier.size(40.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                                    )
                                    Spacer(Modifier.height(12.dp))
                                    Text(
                                        text = if (state.errorMessage != null) "播放提示：${state.errorMessage}" else "本条音轨暂无字幕",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "可在右上角 ⋮ 调整字幕，或回作品页翻译生成字幕",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        } else {
                            CenteredLyricList(
                                lines = sortedLines,
                                isPlaying = state.isPlaying,
                                speed = state.speed,
                                displayMode = state.displayMode,
                                offsetSec = offsetSec,
                                fontScale = fontScale,
                                positionFlow = positionFlow,
                                onSeekLine = { line ->
                                    val seekMs = ((line.start + offsetSec) * 1000.0).toLong().coerceAtLeast(0L)
                                    onSeekTo(seekMs)
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }

            // 3) 底部控制区：严格对齐同一 24.dp 网格
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
            ) {
                PlayerProgressBar(
                    trackKey = state.track?.canonicalKey,
                    durationMs = state.durationMs,
                    initialPositionMs = state.positionMs,
                    positionFlow = positionFlow,
                    onSeekTo = onSeekTo,
                )

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        IconButton(
                            onClick = { onSeekBy(-15_000L) },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                Icons.Filled.Replay,
                                contentDescription = "后退15秒",
                                modifier = Modifier.size(28.dp),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        val prevInt = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = onPrevious,
                            interactionSource = prevInt,
                            modifier = Modifier.size(48.dp).m3PressScale(prevInt, 0.88f),
                        ) {
                            Icon(
                                Icons.Filled.SkipPrevious,
                                contentDescription = "上一首",
                                modifier = Modifier.size(32.dp),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        val playInt = remember { MutableInteractionSource() }
                        FilledIconButton(
                            onClick = onPlayPause,
                            interactionSource = playInt,
                            modifier = Modifier
                                .size(64.dp)
                                .m3PressScale(playInt, 0.92f),
                            shape = CircleShape,
                        ) {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (state.isPlaying) "暂停" else "播放",
                                modifier = Modifier.size(32.dp),
                            )
                        }
                    }

                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        val nextInt = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = onNext,
                            interactionSource = nextInt,
                            modifier = Modifier.size(48.dp).m3PressScale(nextInt, 0.88f),
                        ) {
                            Icon(
                                Icons.Filled.SkipNext,
                                contentDescription = "下一首",
                                modifier = Modifier.size(32.dp),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        IconButton(
                            onClick = { onSeekBy(15_000L) },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                Icons.Filled.Forward,
                                contentDescription = "前进15秒",
                                modifier = Modifier.size(28.dp),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                // 5) 听歌快捷键排（参考经典盲听播放器：模式 / 定时 / 收藏 / 回到简介），圆润图标 + 小字标签
                var timerMenuExpanded by remember { mutableStateOf(false) }
                val (modeIcon, modeShortLabel) = when (playMode) {
                    "repeat_list" -> Pair(Icons.Filled.Repeat, "列表循环")
                    "repeat_one" -> Pair(Icons.Filled.RepeatOne, "单曲循环")
                    "shuffle" -> Pair(Icons.Filled.Shuffle, "随机播放")
                    else -> Pair(Icons.Filled.List, "顺序播放")
                }
                val timerActive = state.timerMinutesLeft > 0 || state.sleepEndOfTrack
                val timerShortLabel = when {
                    state.sleepEndOfTrack -> "本曲播完停"
                    state.timerMinutesLeft > 0 -> "剩 ${state.timerMinutesLeft} 分"
                    else -> "定时"
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.Top,
                ) {
                    PlayerQuickShortcut(
                        icon = modeIcon,
                        label = modeShortLabel,
                        active = playMode != "sequential",
                        contentDesc = "当前听歌模式：$modeShortLabel，点击切换",
                        onClick = onCyclePlayMode,
                    )
                    Box {
                        PlayerQuickShortcut(
                            icon = Icons.Filled.Schedule,
                            label = timerShortLabel,
                            active = timerActive,
                            contentDesc = "定时关闭",
                            onClick = { timerMenuExpanded = true },
                        )
                        RoundedDropdownMenu(
                            expanded = timerMenuExpanded,
                            onDismissRequest = { timerMenuExpanded = false },
                        ) {
                            listOf(10, 15, 30, 45, 60).forEach { mins ->
                                RoundedMenuItem(
                                    text = "${mins} 分钟后停止",
                                    selected = state.timerMinutesLeft == mins && state.timerMinutesLeft > 0,
                                    onClick = {
                                        timerMenuExpanded = false
                                        onSetSleepTimer(mins)
                                    },
                                )
                            }
                            RoundedMenuDivider()
                            RoundedMenuItem(
                                text = "本曲播完即停",
                                leadingIcon = Icons.Filled.Schedule,
                                selected = state.sleepEndOfTrack,
                                onClick = {
                                    timerMenuExpanded = false
                                    onSleepTimerEndOfTrack()
                                },
                            )
                            RoundedMenuItem(
                                text = "取消定时",
                                enabled = timerActive,
                                onClick = {
                                    timerMenuExpanded = false
                                    onSetSleepTimer(0)
                                },
                            )
                        }
                    }
                    PlayerQuickShortcut(
                        icon = if (isCurrentTrackFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        label = if (isCurrentTrackFavorite) "已收藏" else "收藏",
                        active = isCurrentTrackFavorite,
                        activeColor = Color(0xFFE14C63),
                        contentDesc = if (isCurrentTrackFavorite) "取消收藏当前作品" else "收藏当前作品",
                        onClick = onToggleFavoriteForTrack,
                    )
                    PlayerQuickShortcut(
                        icon = Icons.Filled.Description,
                        label = "简介",
                        active = false,
                        contentDesc = "回到作品简介页",
                        onClick = onGoToWorkDetail,
                    )
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // 4) 二级菜单：全部字幕、倍速、偏移、定时、布局切换收纳处（Google 原生 SegmentedButton）
    if (settingsSheet) {
        ModalBottomSheet(
            onDismissRequest = { settingsSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = "播放与字幕设置",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                // 字幕显示
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("字幕显示", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val displayOptions = listOf("zh" to "中文", "bilingual" to "中日双语", "ja" to "日文")
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        displayOptions.forEachIndexed { idx, (key, label) ->
                            SegmentedButton(
                                selected = state.displayMode == key,
                                onClick = { onDisplayModeChange(key) },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = displayOptions.size),
                                label = { Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                            )
                        }
                    }
                }

                // 播放页布局（放二级菜单与个性化设置中，主页不放丑按钮）
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("播放页布局", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val layoutOptions = listOf("cover_switch" to "封面与歌词切换", "lyrics_first" to "歌词优先")
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        layoutOptions.forEachIndexed { idx, (key, label) ->
                            SegmentedButton(
                                selected = playerLyricLayout == key,
                                onClick = {
                                    onPlayerLyricLayoutChange(key)
                                    showBigCover = (key == "cover_switch")
                                },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = layoutOptions.size),
                                label = { Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                            )
                        }
                    }
                }

                // 播放倍速
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("播放倍速", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        speeds.forEachIndexed { idx, sp ->
                            val label = if (sp == sp.toInt().toFloat()) "${sp.toInt()}.0x" else "${sp}x"
                            SegmentedButton(
                                selected = abs(state.speed - sp) < 0.03f,
                                onClick = { onSpeedChange(sp) },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = speeds.size),
                                label = { Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false) },
                            )
                        }
                    }
                }

                // 字幕偏移与字号（紧凑细描边胶囊组，参考 RikkaHub 细节）
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("字幕时间偏移", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(-0.5f to "提前 0.5s", 0f to "归零", 0.5f to "延后 0.5s").forEach { (delta, label) ->
                            M3OutlinedMiniChip(label = label, onClick = { onOffsetChange((offsetSec + delta).coerceIn(-10f, 10f)) })
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("字幕字号", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        M3OutlinedMiniChip(label = "A-", onClick = { onFontScaleChange((fontScale - 0.1f).coerceIn(0.7f, 1.6f)) })
                        Text(
                            "${(fontScale * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(38.dp),
                            textAlign = TextAlign.Center,
                        )
                        M3OutlinedMiniChip(label = "A+", onClick = { onFontScaleChange((fontScale + 0.1f).coerceIn(0.7f, 1.6f)) })
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                // 定时关闭行
                Surface(
                    onClick = { timerDialog = true },
                    shape = RoundedCornerShape(14.dp),
                    color = Color.Transparent,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Schedule, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("定时关闭", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = when {
                                state.sleepEndOfTrack -> "本曲播完即停"
                                state.timerMinutesLeft > 0 -> "剩余 ${state.timerMinutesLeft} 分钟"
                                else -> "未开启"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // 声道反转行
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("左右声道互换（耳机单耳听反相）", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    Switch(checked = swapChannels, onCheckedChange = onSwapChannelsChange)
                }

                // 导出字幕行
                Surface(
                    onClick = {
                        settingsSheet = false
                        onExportSubtitle()
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = Color.Transparent,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("导出字幕 (.lrc)", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }

    if (timerDialog) {
        AlertDialog(
            onDismissRequest = { timerDialog = false },
            title = { Text("定时关闭") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(10, 15, 30, 45, 60).forEach { mins ->
                        TextButton(
                            onClick = {
                                onSetSleepTimer(mins)
                                timerDialog = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("${mins} 分钟后关闭", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Start)
                        }
                    }
                    TextButton(
                        onClick = {
                            onSleepTimerEndOfTrack()
                            timerDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("本曲播完即停", modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Start)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSetSleepTimer(0)
                    timerDialog = false
                }) { Text("取消定时") }
            },
            dismissButton = {
                TextButton(onClick = { timerDialog = false }) { Text("关闭") }
            },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(26.dp),
        )
    }
}

@Composable
private fun PlayerProgressBar(
    trackKey: String?,
    durationMs: Long,
    initialPositionMs: Long,
    positionFlow: StateFlow<Long>?,
    onSeekTo: (Long) -> Unit,
) {
    var sliderPos by remember(trackKey) { mutableLongStateOf(initialPositionMs) }
    var isDraggingSlider by remember { mutableStateOf(false) }
    LaunchedEffect(trackKey, positionFlow) {
        val flow = positionFlow
        while (isActive) {
            if (!isDraggingSlider) {
                sliderPos = flow?.value ?: initialPositionMs
            }
            delay(150L)
        }
    }
    val dur = durationMs.coerceAtLeast(1L)
    val seekScope = rememberCoroutineScope()
    // 纯正 Google Material 3 原生 Slider：原生默认手柄与轨道同源绘制，数学严格同心，杜绝自绘偏移
    Slider(
        value = (sliderPos.coerceIn(0L, dur)).toFloat() / dur.toFloat(),
        onValueChange = { v ->
            isDraggingSlider = true
            sliderPos = (v * dur).toLong().coerceIn(0L, dur)
        },
        onValueChangeFinished = {
            val target = sliderPos.coerceIn(0L, dur)
            onSeekTo(target)
            // 等 ExoPlayer 完成 seek 回写新进度后再放开轮询，避免松手后进度条回跳
            seekScope.launch {
                delay(350)
                isDraggingSlider = false
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
    Row(modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
        Text(
            text = formatSec(sliderPos),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = formatSec(durationMs),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PlayerQuickShortcut(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    contentDesc: String,
    activeColor: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit,
) {
    val fg = if (active) activeColor else MaterialTheme.colorScheme.onSurfaceVariant
    val bg = if (active) activeColor.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.75f)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(78.dp),
    ) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = bg,
            modifier = Modifier.size(42.dp),
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDesc,
                    tint = fg,
                    modifier = Modifier.size(21.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            color = if (active) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun M3OutlinedMiniChip(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun M3CoverSection(
    coverUrl: String,
    trackTitle: String,
    workTitle: String,
    isPlaying: Boolean,
    onClickCover: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 播放时极克制的呼吸缩放（M3 Spatial 慢速弹簧平滑过渡）
    val scale by animateFloatAsState(
        targetValue = if (isPlaying) 1.0f else 0.975f,
        animationSpec = M3Springs.SpatialSlow,
        label = "coverSettle",
    )

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            modifier = Modifier
                .weight(1f, fill = false)
                .aspectRatio(1f)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(RoundedCornerShape(24.dp))
                .clickable(onClick = onClickCover),
        ) {
            if (coverUrl.isNotBlank()) {
                AsyncImage(
                    model = coverUrl,
                    contentDescription = "作品封面（点击看歌词）",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        Text(
            text = trackTitle,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        if (workTitle.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = workTitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun CenteredLyricList(
    lines: List<SubtitleLine>,
    isPlaying: Boolean,
    displayMode: String,
    offsetSec: Float,
    fontScale: Float,
    positionFlow: StateFlow<Long>?,
    onSeekLine: (SubtitleLine) -> Unit,
    modifier: Modifier = Modifier,
    speed: Float = 1f,
) {
    val listState = rememberLazyListState()
    var activeIndex by remember(lines) { mutableIntStateOf(-1) }

    val playAnchor = remember(lines) { LongArray(2) }
    LaunchedEffect(lines, offsetSec, displayMode, isPlaying, speed, positionFlow) {
        playAnchor[0] = positionFlow?.value ?: 0L
        playAnchor[1] = SystemClock.elapsedRealtime()
        var lastSeenFlowPos = playAnchor[0]
        while (isActive) {
            val reported = positionFlow?.value ?: playAnchor[0]
            if (reported != lastSeenFlowPos) {
                playAnchor[0] = reported
                playAnchor[1] = SystemClock.elapsedRealtime()
                lastSeenFlowPos = reported
            }
            val estMs = if (isPlaying) {
                playAnchor[0] + ((SystemClock.elapsedRealtime() - playAnchor[1]).coerceAtLeast(0L) * speed.coerceIn(0.5f, 2.0f)).toLong()
            } else {
                reported
            }
            val timeSec = estMs / 1000.0 - offsetSec.toDouble()
            val idx = binarySearchActiveLine(lines, timeSec)
            if (idx != activeIndex) activeIndex = idx
            delay(140L)
        }
    }

    var userPreviewing by remember { mutableStateOf(false) }
    var lastUserInputMs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(lastUserInputMs) {
        if (lastUserInputMs == 0L) return@LaunchedEffect
        delay(3_500L)
        if (System.currentTimeMillis() - lastUserInputMs >= 3_400L) {
            userPreviewing = false
        }
    }

    val nestedConn = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) {
                    lastUserInputMs = System.currentTimeMillis()
                    userPreviewing = true
                }
                return Offset.Zero
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) {
                    lastUserInputMs = System.currentTimeMillis()
                    userPreviewing = true
                }
                return Offset.Zero
            }
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (lastUserInputMs != 0L) lastUserInputMs = System.currentTimeMillis()
                return Velocity.Zero
            }
        }
    }

    LaunchedEffect(activeIndex, userPreviewing, fontScale, displayMode) {
        if (activeIndex < 0 || userPreviewing) return@LaunchedEffect
        val firstInfo = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == activeIndex }
        if (firstInfo == null) {
            listState.scrollToItem(activeIndex, 0)
            yield()
        }
        val info = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == activeIndex } ?: return@LaunchedEffect
        val vpCenter = (listState.layoutInfo.viewportStartOffset + listState.layoutInfo.viewportEndOffset) / 2f
        val diff = (info.offset + info.size / 2f) - vpCenter
        if (abs(diff) > 1.5f) {
            try {
                listState.animateScrollBy(diff, tween(durationMillis = 320, easing = FastOutSlowInEasing))
            } catch (_: Exception) {
            }
        }
        if (!userPreviewing) {
            val after = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == activeIndex }
            if (after != null) {
                val vpCenter2 = (listState.layoutInfo.viewportStartOffset + listState.layoutInfo.viewportEndOffset) / 2f
                val d2 = (after.offset + after.size / 2f) - vpCenter2
                if (abs(d2) > 1.5f) listState.scrollBy(d2)
            }
        }
    }

    BoxWithConstraints(modifier = modifier) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = maxHeight * 0.5f, bottom = maxHeight * 0.5f),
            modifier = Modifier.fillMaxSize().nestedScroll(nestedConn).lyricTextAlphaFade(28.dp, 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            itemsIndexed(items = lines, key = { _, l -> l.id }, contentType = { _, _ -> "lyricLine" }) { index, line ->
                val active = index == activeIndex
                val dist = abs(index - activeIndex)
                val itemAlpha = when {
                    activeIndex < 0 -> 0.6f
                    active -> 1f
                    dist == 1 -> 0.58f
                    dist == 2 -> 0.38f
                    else -> 0.22f
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateItem()
                        .alpha(itemAlpha)
                        .padding(vertical = 3.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            lastUserInputMs = 0L
                            userPreviewing = false
                            onSeekLine(line)
                        }
                        .padding(horizontal = 4.dp, vertical = 9.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val primaryText = when (displayMode) {
                        "ja" -> line.ja.ifBlank { line.jaAsr }
                        "bilingual" -> line.ja.ifBlank { line.jaAsr }
                        else -> line.zh.ifBlank { line.ja }
                    }.ifBlank { line.jaAsr }

                    val secondaryText = when (displayMode) {
                        "bilingual" -> line.zh.ifBlank { line.ja }
                        else -> ""
                    }

                    Text(
                        text = primaryText,
                        fontSize = if (active) (20f * fontScale).sp else (17f * fontScale).sp,
                        lineHeight = ((if (active) 29f else 25f) * fontScale).sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    if (secondaryText.isNotBlank() && secondaryText != primaryText) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = secondaryText,
                            fontSize = ((if (active) 14f else 12.5f) * fontScale).sp,
                            lineHeight = ((if (active) 20f else 18f) * fontScale).sp,
                            color = if (active) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

private fun binarySearchActiveLine(lines: List<SubtitleLine>, timeSec: Double): Int {
    if (lines.isEmpty()) return -1
    var lo = 0
    var hi = lines.lastIndex
    var best = -1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        if (lines[mid].start <= timeSec + 0.05) {
            best = mid
            lo = mid + 1
        } else {
            hi = mid - 1
        }
    }
    if (best < 0) return if (timeSec >= lines.first().start - 1.5) 0 else -1
    return best
}

/**
 * 只对歌词文字像素做上下边缘 alpha 渐隐，背景画布完全不受影响。
 */
private fun Modifier.lyricTextAlphaFade(top: Dp, bottom: Dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val w = size.width
        val h = size.height
        val topPx = top.toPx().coerceAtMost(h / 2f)
        val bottomPx = bottom.toPx().coerceAtMost(h / 2f)
        if (topPx > 1f) {
            drawRect(
                brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black),
                    startY = 0f,
                    endY = topPx,
                ),
                size = Size(w, topPx),
                blendMode = BlendMode.DstIn,
            )
        }
        if (bottomPx > 1f) {
            drawRect(
                brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                    colors = listOf(Color.Black, Color.Transparent),
                    startY = h - bottomPx,
                    endY = h,
                ),
                topLeft = Offset(0f, h - bottomPx),
                size = Size(w, bottomPx),
                blendMode = BlendMode.DstIn,
            )
        }
    }



@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.yiyinji.player.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yiyinji.player.asr.AsrEngineKind
import com.yiyinji.player.asr.AsrProfiles
import com.yiyinji.player.asr.ProfileDiskStatus
import com.yiyinji.player.model.AppSettings
import com.yiyinji.player.model.LocalFolderConfig
import com.yiyinji.player.model.ModelState
import com.yiyinji.player.model.ModelUiState
import com.yiyinji.player.model.WebDavConfig
import java.net.URLDecoder
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

private val STATUS_GREEN = Color(0xFF2E9E5B)
private val STATUS_AMBER = Color(0xFFD97706)

// =========================================================================
// 共用 Material 3 Minimal 设置原语（与 Theme.kt 极简灰阶体系一致）
// =========================================================================

@Composable
internal fun SettingsGroupHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        if (trailing != null) {
            trailing()
        }
    }
}

@Composable
internal fun SettingsGroupCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    borderColor: Color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f),
    borderWidth: Dp = 0.5.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = containerColor,
        border = BorderStroke(borderWidth, borderColor),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
internal fun SettingsGroupDivider(indent: Dp = 56.dp) {
    HorizontalDivider(
        modifier = Modifier.padding(start = indent),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
    )
}

@Composable
internal fun SettingsItemRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    statusDotColor: Color? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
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
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (statusDotColor != null) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(statusDotColor),
            )
        }
        if (trailingContent != null) {
            trailingContent()
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
internal fun SettingsSwitchItem(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
internal fun SettingsSubPageScaffold(
    title: String,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding(),
        ) {
            TopAppBar(
                title = {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = { actions() },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
                windowInsets = WindowInsets(0, 0, 0, 0),
                modifier = Modifier.statusBarsPadding(),
            )
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .navigationBarsPadding(),
            ) {
                content(PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 36.dp))
            }
        }
    }
}

@Composable
internal fun SettingsInfoBanner(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Outlined.Info,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    leadingProgress: Boolean = false,
    onDismiss: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (leadingProgress) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = contentColor,
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor,
                modifier = Modifier.weight(1f),
            )
            if (onDismiss != null) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "关闭提示",
                        tint = contentColor,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun SettingsEmptyStateCard(
    icon: ImageVector,
    title: String,
    description: String,
    primaryButtonText: String? = null,
    onPrimaryClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    SettingsGroupCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (!primaryButtonText.isNullOrBlank() && onPrimaryClick != null) {
                Spacer(Modifier.height(4.dp))
                FilledTonalButton(onClick = onPrimaryClick) {
                    Text(primaryButtonText)
                }
            }
        }
    }
}

@Composable
private fun SettingsStatusBadge(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

// =========================================================================
// 设置首页（分组极简 M3 列表）
// =========================================================================

@Composable
fun SettingsHubHome(
    settings: AppSettings,
    modelState: ModelUiState,
    hasAnyModelReady: Boolean,
    localFolderCount: Int,
    webDavCount: Int,
    cacheUsageText: String,
    subtitleCacheCount: Int,
    onOpenSection: (String) -> Unit,
    onOpenHeatmapStats: () -> Unit,
    onOpenGuide: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasSource = localFolderCount > 0 || settings.enableMediaStoreScan || webDavCount > 0
    val hasAiKey = settings.aiApiKey.isNotBlank()
    val readyCount = listOf(hasSource, hasAnyModelReady, hasAiKey).count { it }
    val missingHint = buildList {
        if (!hasSource) add("音频源")
        if (!hasAnyModelReady) add("离线模型")
        if (!hasAiKey) add("AI Key")
    }.joinToString("、")

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 128.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        item(key = "header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "设置",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                FilledTonalButton(
                    onClick = onOpenGuide,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.HelpOutline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text("使用指引", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        if (readyCount < 3) {
            item(key = "setup-progress") {
                Surface(
                    onClick = onOpenGuide,
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 4.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "快速上手 · 已完成 $readyCount/3 项准备",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "去配置 →",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            text = "还差：$missingHint（外挂字幕音频可免配置直接听）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        LinearProgressIndicator(
                            progress = { (readyCount / 3f).coerceIn(0.06f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                        )
                    }
                }
            }
        }

        // 1. 媒体源
        item(key = "group-sources") {
            SettingsGroupHeader("媒体源")
            SettingsGroupCard {
                SettingsItemRow(
                    icon = Icons.Default.Folder,
                    title = "本地媒体库",
                    subtitle = "已授权 $localFolderCount 个文件夹 · 系统扫描${if (settings.enableMediaStoreScan) "开" else "关"}",
                    statusDotColor = if (localFolderCount > 0 || settings.enableMediaStoreScan) STATUS_GREEN else null,
                    onClick = { onOpenSection("local") },
                )
                SettingsGroupDivider()
                SettingsItemRow(
                    icon = Icons.Default.Cloud,
                    title = "WebDAV 远程源",
                    subtitle = if (webDavCount > 0) "已配置 $webDavCount 个远程目录" else "挂载 Alist / NAS / 网盘标准 WebDAV",
                    statusDotColor = if (webDavCount > 0) STATUS_GREEN else null,
                    onClick = { onOpenSection("webdav") },
                )
            }
        }

        // 2. 语音识别与翻译
        item(key = "group-asr-ai") {
            SettingsGroupHeader("语音识别与翻译")
            SettingsGroupCard {
                SettingsItemRow(
                    icon = Icons.Default.Memory,
                    title = "本地语音识别模型",
                    subtitle = modelState.detail,
                    statusDotColor = if (hasAnyModelReady) STATUS_GREEN else MaterialTheme.colorScheme.outline,
                    onClick = { onOpenSection("model") },
                )
                SettingsGroupDivider()
                SettingsItemRow(
                    icon = Icons.Default.AutoAwesome,
                    title = "AI 翻译接口",
                    subtitle = if (hasAiKey) {
                        "${settings.aiModel} · 并发 ${settings.aiConcurrency}"
                    } else {
                        "待填写 API Key（支持 DeepSeek / OpenAI 兼容）"
                    },
                    statusDotColor = if (hasAiKey) STATUS_GREEN else STATUS_AMBER,
                    onClick = { onOpenSection("ai") },
                )
            }
        }

        // 3. 播放与外观
        item(key = "group-playback-appearance") {
            SettingsGroupHeader("播放与外观")
            SettingsGroupCard {
                SettingsItemRow(
                    icon = Icons.Default.PlayCircle,
                    title = "播放与字幕",
                    subtitle = "${displayModeLabel(settings.defaultDisplayMode)} · ${formatSpeedShort(settings.playbackSpeed)} · 外挂字幕${if (settings.autoLoadSidecarSubtitle) "开" else "关"}",
                    onClick = { onOpenSection("playback") },
                )
                SettingsGroupDivider()
                val colorLabel = if (settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    "动态取色"
                } else {
                    presetColorNameForHex(settings.themeSeedColor)
                }
                SettingsItemRow(
                    icon = Icons.Default.Palette,
                    title = "外观与主题",
                    subtitle = "${themeModeLabel(settings.themeMode)} · $colorLabel · ${settings.gridColumns} 列",
                    trailingContent = {
                        Box(
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(
                                    if (settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        parseHexColorSafe(settings.themeSeedColor)
                                    },
                                )
                                .border(0.5.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                        )
                    },
                    onClick = { onOpenSection("appearance") },
                )
            }
        }

        // 4. 数据与帮助
        item(key = "group-data-help") {
            SettingsGroupHeader("数据与帮助")
            SettingsGroupCard {
                SettingsItemRow(
                    icon = Icons.Default.BarChart,
                    title = "收听热力图统计",
                    subtitle = "查看每日收听时长趋势与年度热力图",
                    onClick = onOpenHeatmapStats,
                )
                SettingsGroupDivider()
                SettingsItemRow(
                    icon = Icons.Default.Storage,
                    title = "缓存与字幕存储",
                    subtitle = "音频缓存 $cacheUsageText · 字幕 $subtitleCacheCount 条",
                    onClick = { onOpenSection("storage") },
                )
                SettingsGroupDivider()
                SettingsItemRow(
                    icon = Icons.AutoMirrored.Filled.HelpOutline,
                    title = "使用指引与常见问题",
                    subtitle = "快速上手流程、目录命名规则与 FAQ",
                    onClick = onOpenGuide,
                )
                SettingsGroupDivider()
                val versionName = rememberAppVersionName()
                SettingsItemRow(
                    icon = Icons.Default.Info,
                    title = "关于译音姬",
                    subtitle = "纯净版 v$versionName · 开源致谢与免责声明",
                    onClick = { onOpenSection("about") },
                )
            }
        }
    }
}

// =========================================================================
// 二级页 1：本地媒体库
// =========================================================================

@Composable
fun SettingsLocalLibrarySection(
    folders: List<LocalFolderConfig>,
    enableMediaStoreScan: Boolean,
    onAddFolder: () -> Unit,
    onRemoveFolder: (String) -> Unit,
    onToggleMediaStore: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    var pendingDelete by remember { mutableStateOf<LocalFolderConfig?>(null) }

    SettingsSubPageScaffold(
        title = "本地媒体库",
        onBack = onBack,
        actions = {
            TextButton(onClick = onAddFolder) {
                Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("添加")
            }
        },
    ) { padding ->
        LazyColumn(
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "mediastore") {
                SettingsGroupHeader("系统音频库")
                SettingsGroupCard {
                    SettingsSwitchItem(
                        title = "扫描系统音频库（MediaStore）",
                        subtitle = "自动按文件夹聚合手机媒体库中的音频（需授予音频读取权限）",
                        checked = enableMediaStoreScan,
                        onCheckedChange = onToggleMediaStore,
                    )
                }
            }

            item(key = "saf-header") {
                SettingsGroupHeader("已授权本地目录（${folders.size}）")
            }

            if (folders.isEmpty()) {
                item(key = "saf-empty") {
                    SettingsEmptyStateCard(
                        icon = Icons.Default.FolderOpen,
                        title = "尚未添加本地目录",
                        description = "通过系统目录授权（SAF）选择存放音频的文件夹，会自动识别子目录专辑、封面与同名字幕。",
                        primaryButtonText = "选择本地文件夹",
                        onPrimaryClick = onAddFolder,
                    )
                }
            } else {
                item(key = "saf-list") {
                    SettingsGroupCard {
                        folders.forEachIndexed { idx, folder ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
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
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = folder.displayName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = formatSafTreeUriForDisplay(folder.treeUri),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = { pendingDelete = folder }) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = "移除目录",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            if (idx < folders.lastIndex) {
                                SettingsGroupDivider()
                            }
                        }
                    }
                }
            }

            item(key = "saf-tips") {
                SettingsGroupHeader("目录与自动识别规则")
                SettingsInfoBanner(
                    text = "每个子文件夹会自动识别为一张专辑；同目录内命名为 cover / folder / front 的图片会自动作为封面，同名 .lrc / .vtt / .srt 文件会自动作为外挂字幕加载。",
                )
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("移除授权目录") },
            text = { Text("确定从媒体库移除「${target.displayName}」吗？仅取消展示，不会删除手机中的任何音频文件或已生成字幕。") },
            confirmButton = {
                TextButton(onClick = {
                    onRemoveFolder(target.treeUri)
                    pendingDelete = null
                }) { Text("移除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            },
        )
    }
}

// =========================================================================
// 二级页 2：WebDAV 远程源
// =========================================================================

@Composable
fun SettingsWebDavSection(
    configs: List<WebDavConfig>,
    testResultText: String,
    isTesting: Boolean,
    onSaveConfig: (WebDavConfig) -> Unit,
    onDeleteConfig: (String) -> Unit,
    onTestConfig: (WebDavConfig) -> Unit,
    onClearTestResult: () -> Unit,
    onBack: () -> Unit,
) {
    var editingConfig by remember { mutableStateOf<WebDavConfig?>(null) }
    var showDialog by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<WebDavConfig?>(null) }

    SettingsSubPageScaffold(
        title = "WebDAV 远程源",
        onBack = onBack,
        actions = {
            TextButton(onClick = {
                editingConfig = null
                showDialog = true
            }) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("添加")
            }
        },
    ) { padding ->
        LazyColumn(
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (testResultText.isNotBlank()) {
                item(key = "webdav-test-banner") {
                    val isErr = !isTesting && testResultText.contains("失败")
                    SettingsInfoBanner(
                        text = testResultText,
                        leadingProgress = isTesting,
                        containerColor = when {
                            isTesting -> MaterialTheme.colorScheme.secondaryContainer
                            isErr -> MaterialTheme.colorScheme.errorContainer
                            else -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        },
                        contentColor = when {
                            isTesting -> MaterialTheme.colorScheme.onSecondaryContainer
                            isErr -> MaterialTheme.colorScheme.onErrorContainer
                            else -> MaterialTheme.colorScheme.onPrimaryContainer
                        },
                        onDismiss = if (isTesting) null else onClearTestResult,
                    )
                }
            }

            if (configs.isEmpty()) {
                item(key = "webdav-empty") {
                    SettingsEmptyStateCard(
                        icon = Icons.Default.Cloud,
                        title = "尚未配置 WebDAV 远程源",
                        description = "支持标准 RFC 4918 WebDAV 协议（Alist、OpenList、群晖 NAS、坚果云等），账号与密码仅保存在本机。",
                        primaryButtonText = "添加 WebDAV 服务器",
                        onPrimaryClick = {
                            editingConfig = null
                            showDialog = true
                        },
                    )
                }
            } else {
                item(key = "webdav-header") {
                    SettingsGroupHeader("已配置的服务器（${configs.size}）")
                }
                configs.forEach { cfg ->
                    item(key = cfg.id) {
                        SettingsGroupCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Cloud,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = cfg.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            SettingsStatusBadge(
                                                text = if (cfg.enabled) "已启用" else "已停用",
                                                containerColor = if (cfg.enabled) {
                                                    STATUS_GREEN.copy(alpha = 0.14f)
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceVariant
                                                },
                                                contentColor = if (cfg.enabled) {
                                                    STATUS_GREEN
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            )
                                        }
                                        Text(
                                            text = "${sanitizeDisplayUrl(cfg.baseUrl)} · 路径 ${cfg.rootPath}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = if (cfg.username.isNotBlank()) "账号：${cfg.username}" else "匿名访问",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Switch(
                                        checked = cfg.enabled,
                                        onCheckedChange = { onSaveConfig(cfg.copy(enabled = it)) },
                                    )
                                }

                                HorizontalDivider(
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    OutlinedButton(
                                        enabled = !isTesting,
                                        onClick = { onTestConfig(cfg) },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        modifier = Modifier.height(34.dp),
                                    ) {
                                        Text(if (isTesting) "测试中…" else "测试连接", style = MaterialTheme.typography.labelMedium)
                                    }
                                    TextButton(
                                        onClick = {
                                            editingConfig = cfg
                                            showDialog = true
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(34.dp),
                                    ) { Text("编辑", style = MaterialTheme.typography.labelMedium) }
                                    Spacer(Modifier.weight(1f))
                                    TextButton(
                                        onClick = { pendingDelete = cfg },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(34.dp),
                                    ) {
                                        Text("删除", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item(key = "webdav-tips") {
                SettingsInfoBanner(
                    text = "提示：所有连接凭证仅加密/隔离保存在本机应用数据中，仅用于直连你自行配置的 WebDAV 服务。",
                )
            }
        }
    }

    if (showDialog) {
        WebDavEditDialog(
            initial = editingConfig,
            onDismiss = { showDialog = false },
            onConfirm = { cfg ->
                onSaveConfig(cfg)
                showDialog = false
            },
        )
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除 WebDAV 配置") },
            text = { Text("确定删除远程源「${target.name}」吗？不会影响远程服务器上的文件，也绝不会删除已生成的本地字幕。") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteConfig(target.id)
                    pendingDelete = null
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            },
        )
    }
}

@Composable
fun WebDavEditDialog(
    initial: WebDavConfig?,
    onDismiss: () -> Unit,
    onConfirm: (WebDavConfig) -> Unit,
) {
    var name by remember(initial) { mutableStateOf(initial?.name ?: "") }
    var baseUrl by remember(initial) { mutableStateOf(initial?.baseUrl ?: "") }
    var rootPath by remember(initial) { mutableStateOf(initial?.rootPath ?: "/") }
    var username by remember(initial) { mutableStateOf(initial?.username ?: "") }
    var password by remember(initial) { mutableStateOf(initial?.password ?: "") }
    var showPassword by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "添加 WebDAV 远程源" else "编辑 WebDAV 远程源") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称") },
                    placeholder = { Text("如：我的 NAS / Alist") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("服务器地址") },
                    placeholder = { Text("https://nas.example.com:5006/dav") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = rootPath,
                    onValueChange = { rootPath = it },
                    label = { Text("初始目录路径") },
                    placeholder = { Text("默认 /") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("用户名（可选）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("密码 / 应用令牌（可选）") },
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showPassword) "隐藏密码" else "显示密码",
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "账号与密码仅保存在本机，用于直接访问你的 WebDAV 服务器。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                enabled = baseUrl.trim().isNotEmpty(),
                onClick = {
                    val cleanUrl = baseUrl.trim()
                    val cleanName = name.trim().ifBlank { cleanUrl }
                    val cfg = WebDavConfig(
                        id = initial?.id ?: UUID.randomUUID().toString().take(12),
                        name = cleanName,
                        baseUrl = cleanUrl,
                        username = username.trim(),
                        password = password,
                        rootPath = rootPath.trim().ifBlank { "/" },
                        enabled = initial?.enabled ?: true,
                    )
                    onConfirm(cfg)
                },
            ) { Text("保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

// =========================================================================
// 二级页 3：本地语音识别模型
// =========================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsModelSection(
    modelState: ModelUiState,
    activeProfileId: String,
    profileStatus: Map<String, ProfileDiskStatus>,
    numThreads: Int,
    proxyUrl: String,
    onSelectProfile: (String) -> Unit,
    onDownloadProfile: (String) -> Unit,
    onCancelDownload: () -> Unit,
    onImportFolder: () -> Unit,
    onDeleteProfile: (String) -> Unit,
    onWarmup: () -> Unit,
    onNumThreadsChange: (Int) -> Unit,
    onProxyUrlChange: (String) -> Unit,
    onBack: () -> Unit,
) {
    var showImportHelp by remember { mutableStateOf(false) }
    var showProxyConfig by remember { mutableStateOf(proxyUrl.isNotBlank()) }
    var proxyDraft by remember(proxyUrl) { mutableStateOf(proxyUrl) }
    var pendingDeleteId by remember { mutableStateOf<String?>(null) }

    val activeProfile = remember(activeProfileId) { AsrProfiles.byId(activeProfileId) }
    val (stateLabel, stateBg, stateFg) = when (modelState.state) {
        ModelState.LOADED -> Triple("已加载", STATUS_GREEN.copy(alpha = 0.14f), STATUS_GREEN)
        ModelState.DOWNLOADED -> Triple("已就绪", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
        ModelState.DOWNLOADING -> Triple("下载中", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
        ModelState.LOADING -> Triple("加载中", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
        ModelState.ERROR -> Triple("异常", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
        ModelState.NOT_DOWNLOADED -> Triple("未下载", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
    }

    SettingsSubPageScaffold(title = "本地语音识别模型", onBack = onBack) { padding ->
        LazyColumn(
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // 1. 当前引擎状态
            item(key = "model-status") {
                SettingsGroupHeader("引擎状态")
                SettingsGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = activeProfile.shortName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            SettingsStatusBadge(text = stateLabel, containerColor = stateBg, contentColor = stateFg)
                        }
                        Text(
                            text = modelState.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (modelState.state == ModelState.DOWNLOADING) {
                            val pct = (modelState.progress.coerceIn(0f, 1f) * 100f).roundToInt()
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                LinearProgressIndicator(
                                    progress = { modelState.progress.coerceIn(0f, 1f) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp)),
                                )
                                Text(
                                    text = "$pct%",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            OutlinedButton(
                                onClick = onCancelDownload,
                                modifier = Modifier.height(36.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                            ) { Text("取消下载") }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = onWarmup,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                ) { Text("预热到内存", maxLines = 1) }
                                OutlinedButton(
                                    onClick = onImportFolder,
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                ) { Text("从本地导入", maxLines = 1) }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { showImportHelp = !showImportHelp }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "本地文件夹导入需要哪些文件？",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = if (showImportHelp) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            AnimatedVisibility(visible = showImportHelp) {
                                Text(
                                    text = "• Parakeet CTC：目录内需包含 tokens.txt 与 model.int8.onnx（或 model.onnx）\n• Whisper 系列：目录内需包含 tokens.txt、encoder.int8.onnx 与 decoder.int8.onnx\n先在下方选中对应模型方案，再点「从本地导入」选择所在文件夹即可。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            // 2. 推理与下载设置
            item(key = "model-perf") {
                SettingsGroupHeader("推理与下载设置")
                SettingsGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "识别线程数",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            SettingsStatusBadge(
                                text = "$numThreads 线程",
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        Text(
                            text = "线程越多速度越快，但发热与耗电会增加，日常建议设为 4 线程。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Slider(
                            value = numThreads.toFloat(),
                            onValueChange = { onNumThreadsChange(it.roundToInt().coerceIn(1, 8)) },
                            valueRange = 1f..8f,
                            steps = 6,
                        )
                    }
                    SettingsGroupDivider(indent = 14.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showProxyConfig = !showProxyConfig },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "模型下载代理（可选）",
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = if (proxyUrl.isNotBlank()) "当前：$proxyUrl" else "直连下载失败时可填写本地 HTTP 代理",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = if (showProxyConfig) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        AnimatedVisibility(visible = showProxyConfig) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedTextField(
                                    value = proxyDraft,
                                    onValueChange = { proxyDraft = it },
                                    placeholder = { Text("http://127.0.0.1:7890") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                )
                                FilledTonalButton(
                                    onClick = { onProxyUrlChange(proxyDraft.trim()) },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                ) { Text("应用") }
                            }
                        }
                    }
                }
            }

            // 3. 可用模型方案
            item(key = "model-list-header") {
                SettingsGroupHeader("可用模型方案（离线运行，零识别费用）")
            }

            AsrProfiles.ALL.forEach { profile ->
                item(key = profile.id) {
                    val disk = profileStatus[profile.id]
                    val selected = activeProfileId == profile.id
                    val isReady = disk?.downloaded == true
                    val archLabel = when (profile.kind) {
                        AsrEngineKind.NEMO_CTC -> "CTC 极速"
                        AsrEngineKind.WHISPER -> "Whisper 架构"
                        AsrEngineKind.TRANSDUCER -> "Transducer"
                    }

                    SettingsGroupCard(
                        containerColor = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        borderColor = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)
                        },
                        borderWidth = if (selected) 1.5.dp else 0.5.dp,
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectProfile(profile.id) }
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = profile.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                if (selected) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = "当前选中",
                                                tint = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        }
                                    }
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                SettingsStatusBadge(
                                    text = archLabel,
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                SettingsStatusBadge(
                                    text = if (isReady) "已占 ${disk.sizeMb} MB" else "约 ${profile.approxDownloadMb} MB",
                                    containerColor = if (isReady) {
                                        STATUS_GREEN.copy(alpha = 0.14f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    contentColor = if (isReady) STATUS_GREEN else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (profile.id == AsrProfiles.ID_PARAKEET) {
                                    SettingsStatusBadge(
                                        text = "日常首选",
                                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }

                            Text(
                                text = profile.summary,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (isReady) {
                                    if (!selected) {
                                        FilledTonalButton(
                                            onClick = { onSelectProfile(profile.id) },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            modifier = Modifier.height(34.dp),
                                        ) { Text("切换使用", style = MaterialTheme.typography.labelMedium) }
                                    } else {
                                        Text(
                                            text = "当前使用中",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    Spacer(Modifier.weight(1f))
                                    TextButton(
                                        onClick = { pendingDeleteId = profile.id },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(34.dp),
                                    ) {
                                        Text("删除模型", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                                    }
                                } else {
                                    Button(
                                        enabled = modelState.state != ModelState.DOWNLOADING,
                                        onClick = { onDownloadProfile(profile.id) },
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                        modifier = Modifier.height(36.dp),
                                    ) {
                                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("一键下载", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDeleteId?.let { id ->
        val p = AsrProfiles.byId(id)
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            title = { Text("删除本地语音模型") },
            text = { Text("确定删除「${p.shortName}」的离线模型文件吗？之后如需使用可随时重新下载或本地导入。") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteProfile(id)
                    pendingDeleteId = null
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteId = null }) { Text("取消") }
            },
        )
    }
}

// =========================================================================
// 二级页 4：AI 翻译接口
// =========================================================================

private data class AiProviderPreset(
    val label: String,
    val baseUrl: String,
    val model: String,
)

private val AI_PROVIDER_PRESETS = listOf(
    AiProviderPreset("DeepSeek", "https://api.deepseek.com", "deepseek-chat"),
    AiProviderPreset("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
    AiProviderPreset("OpenRouter", "https://openrouter.ai/api/v1", "deepseek/deepseek-chat"),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsAiSection(
    settings: AppSettings,
    testResultText: String,
    isTesting: Boolean,
    onUpdateSettings: (AppSettings) -> Unit,
    onTestConnection: (baseUrl: String, apiKey: String, model: String) -> Unit,
    onClearTestResult: () -> Unit,
    onBack: () -> Unit,
) {
    var baseUrl by remember(settings.aiBaseUrl) { mutableStateOf(settings.aiBaseUrl) }
    var apiKey by remember(settings.aiApiKey) { mutableStateOf(settings.aiApiKey) }
    var model by remember(settings.aiModel) { mutableStateOf(settings.aiModel) }
    var customPrompt by remember(settings.customTranslatePrompt) { mutableStateOf(settings.customTranslatePrompt) }
    var concurrency by remember(settings.aiConcurrency) { mutableIntStateOf(settings.aiConcurrency) }
    var polish by remember(settings.polishEnabled) { mutableStateOf(settings.polishEnabled) }
    var showApiKey by remember { mutableStateOf(false) }

    val hasUnsavedChanges = baseUrl.trim() != settings.aiBaseUrl.trim() ||
        apiKey.trim() != settings.aiApiKey.trim() ||
        model.trim() != settings.aiModel.trim() ||
        customPrompt.trim() != settings.customTranslatePrompt.trim() ||
        concurrency != settings.aiConcurrency ||
        polish != settings.polishEnabled

    fun saveAndReturn(closeAfterSave: Boolean) {
        onUpdateSettings(
            settings.copy(
                aiBaseUrl = baseUrl.trim().ifBlank { "https://api.deepseek.com" },
                aiApiKey = apiKey.trim(),
                aiModel = model.trim().ifBlank { "deepseek-chat" },
                aiConcurrency = concurrency.coerceIn(1, 8),
                polishEnabled = polish,
                customTranslatePrompt = customPrompt.trim(),
            ),
        )
        if (closeAfterSave) onBack()
    }

    SettingsSubPageScaffold(
        title = "AI 翻译接口",
        onBack = onBack,
        actions = {
            TextButton(onClick = { saveAndReturn(closeAfterSave = true) }) {
                Text(
                    text = if (hasUnsavedChanges) "保存*" else "保存",
                    fontWeight = if (hasUnsavedChanges) FontWeight.Bold else FontWeight.Medium,
                )
            }
        },
    ) { padding ->
        LazyColumn(
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "ai-presets") {
                SettingsGroupHeader("常用服务商快捷填充")
                SettingsGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            AI_PROVIDER_PRESETS.forEach { preset ->
                                val matched = baseUrl.trim().equals(preset.baseUrl, ignoreCase = true)
                                FilterChip(
                                    selected = matched,
                                    onClick = {
                                        baseUrl = preset.baseUrl
                                        model = preset.model
                                    },
                                    label = { Text(preset.label) },
                                )
                            }
                        }
                        Text(
                            text = "点击仅填充地址与推荐模型名，不会覆盖已填 API Key。密钥仅保存在本机，直连你配置的接口，不做任何中转。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item(key = "ai-credentials") {
                SettingsGroupHeader("接口凭证")
                SettingsGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedTextField(
                            value = baseUrl,
                            onValueChange = { baseUrl = it },
                            label = { Text("接口地址（Base URL）") },
                            placeholder = { Text("https://api.deepseek.com") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = apiKey,
                            onValueChange = { apiKey = it },
                            label = { Text("API Key") },
                            placeholder = { Text("sk-...") },
                            singleLine = true,
                            visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                            trailingIcon = {
                                Row {
                                    if (apiKey.isNotEmpty()) {
                                        IconButton(onClick = { apiKey = "" }) {
                                            Icon(Icons.Default.Close, contentDescription = "清空 API Key")
                                        }
                                    }
                                    IconButton(onClick = { showApiKey = !showApiKey }) {
                                        Icon(
                                            imageVector = if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                            contentDescription = if (showApiKey) "隐藏密钥" else "显示密钥",
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = model,
                            onValueChange = { model = it },
                            label = { Text("模型名称") },
                            placeholder = { Text("deepseek-chat") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                enabled = !isTesting && apiKey.trim().isNotEmpty(),
                                onClick = {
                                    onTestConnection(
                                        baseUrl.trim().ifBlank { "https://api.deepseek.com" },
                                        apiKey.trim(),
                                        model.trim().ifBlank { "deepseek-chat" },
                                    )
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text(if (isTesting) "测试中…" else "测试连通性")
                            }
                            Button(
                                onClick = { saveAndReturn(closeAfterSave = true) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("保存配置")
                            }
                        }

                        if (testResultText.isNotBlank()) {
                            val isOk = !isTesting && testResultText.startsWith("连接成功")
                            SettingsInfoBanner(
                                text = testResultText,
                                leadingProgress = isTesting,
                                containerColor = when {
                                    isTesting -> MaterialTheme.colorScheme.secondaryContainer
                                    isOk -> STATUS_GREEN.copy(alpha = 0.14f)
                                    else -> MaterialTheme.colorScheme.errorContainer
                                },
                                contentColor = when {
                                    isTesting -> MaterialTheme.colorScheme.onSecondaryContainer
                                    isOk -> STATUS_GREEN
                                    else -> MaterialTheme.colorScheme.onErrorContainer
                                },
                                onDismiss = if (isTesting) null else onClearTestResult,
                            )
                        }
                    }
                }
            }

            item(key = "ai-strategy") {
                SettingsGroupHeader("翻译策略")
                SettingsGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "并发翻译数",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            SettingsStatusBadge(
                                text = "$concurrency 路并发",
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        Text(
                            text = "并发越高整辑翻译越快；若接口频繁提示 429 限流，建议调低至 2–3。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Slider(
                            value = concurrency.toFloat(),
                            onValueChange = { concurrency = it.roundToInt().coerceIn(1, 8) },
                            valueRange = 1f..8f,
                            steps = 6,
                        )
                    }
                    SettingsGroupDivider(indent = 14.dp)
                    SettingsSwitchItem(
                        title = "启用第二遍整段润色",
                        subtitle = "结合上下文统一称呼与口语流畅度（耗时与 Token 用量略增）",
                        checked = polish,
                        onCheckedChange = { polish = it },
                    )
                }
            }

            item(key = "ai-prompt") {
                SettingsGroupHeader("自定义术语与风格补充（可选）")
                SettingsGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedTextField(
                            value = customPrompt,
                            onValueChange = { customPrompt = it },
                            placeholder = { Text("例如：固定人名译法、希望保留的称呼习惯、偏自然口语或书面风格等…") },
                            minLines = 3,
                            maxLines = 6,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "已输入 ${customPrompt.trim().length} 字",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.End),
                        )
                    }
                }
            }
        }
    }
}

// =========================================================================
// 二级页 5：播放与字幕（完整覆盖 11 项偏好）
// =========================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsPlaybackSection(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
    onBack: () -> Unit,
) {
    val displayModes = listOf("bilingual" to "双语", "zh" to "仅中文", "ja" to "仅日文")
    val lyricLayouts = listOf("cover_switch" to "封面切换", "lyrics_first" to "歌词优先")
    val playModes = listOf(
        "sequential" to "顺序播放",
        "repeat_list" to "列表循环",
        "repeat_one" to "单曲循环",
        "shuffle" to "随机播放",
    )
    val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

    SettingsSubPageScaffold(title = "播放与字幕", onBack = onBack) { padding ->
        LazyColumn(
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // 1. 字幕显示
            item(key = "pb-subtitle") {
                SettingsGroupHeader("字幕显示")
                SettingsGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("默认字幕模式", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            displayModes.forEachIndexed { idx, (code, label) ->
                                SegmentedButton(
                                    selected = settings.defaultDisplayMode == code,
                                    onClick = { onUpdateSettings(settings.copy(defaultDisplayMode = code)) },
                                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = displayModes.size),
                                    label = { Text(label, maxLines = 1) },
                                )
                            }
                        }
                    }

                    SettingsGroupDivider(indent = 14.dp)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("播放页默认视图", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            lyricLayouts.forEachIndexed { idx, (code, label) ->
                                SegmentedButton(
                                    selected = settings.playerLyricLayout == code,
                                    onClick = { onUpdateSettings(settings.copy(playerLyricLayout = code)) },
                                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = lyricLayouts.size),
                                    label = { Text(label, maxLines = 1) },
                                )
                            }
                        }
                    }

                    SettingsGroupDivider(indent = 14.dp)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "字幕字号缩放",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            SettingsStatusBadge(
                                text = "${(settings.fontScale * 100f).roundToInt()}%",
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            if (abs(settings.fontScale - 1f) > 0.02f) {
                                TextButton(
                                    onClick = { onUpdateSettings(settings.copy(fontScale = 1f)) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.height(28.dp),
                                ) { Text("重置", style = MaterialTheme.typography.labelSmall) }
                            }
                        }
                        Slider(
                            value = settings.fontScale.coerceIn(0.7f, 1.6f),
                            onValueChange = {
                                val snapped = (it * 10f).roundToInt() / 10f
                                onUpdateSettings(settings.copy(fontScale = snapped.coerceIn(0.7f, 1.6f)))
                            },
                            valueRange = 0.7f..1.6f,
                            steps = 8,
                        )
                    }

                    SettingsGroupDivider(indent = 14.dp)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "字幕时间偏移",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            SettingsStatusBadge(
                                text = String.format(Locale.US, "%+.1fs", settings.subtitleOffsetSec),
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(-0.5f to "-0.5s", -0.1f to "-0.1s", 0f to "归零", 0.1f to "+0.1s", 0.5f to "+0.5s").forEach { (delta, label) ->
                                OutlinedButton(
                                    onClick = {
                                        val next = if (delta == 0f) {
                                            0f
                                        } else {
                                            ((settings.subtitleOffsetSec + delta) * 10f).roundToInt() / 10f
                                        }
                                        onUpdateSettings(settings.copy(subtitleOffsetSec = next.coerceIn(-10f, 10f)))
                                    },
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(34.dp),
                                ) {
                                    Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            }
                        }
                    }

                    SettingsGroupDivider(indent = 14.dp)

                    SettingsSwitchItem(
                        title = "自动加载同目录外挂字幕",
                        subtitle = "播放时自动匹配同目录同名 .lrc / .vtt / .srt 字幕文件",
                        checked = settings.autoLoadSidecarSubtitle,
                        onCheckedChange = { onUpdateSettings(settings.copy(autoLoadSidecarSubtitle = it)) },
                    )
                }
            }

            // 2. 播放体验
            item(key = "pb-experience") {
                SettingsGroupHeader("播放体验")
                SettingsGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("默认播放模式", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            playModes.forEach { (code, label) ->
                                FilterChip(
                                    selected = settings.playMode == code,
                                    onClick = { onUpdateSettings(settings.copy(playMode = code)) },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }

                    SettingsGroupDivider(indent = 14.dp)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("默认播放倍速", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            speeds.forEachIndexed { idx, sp ->
                                SegmentedButton(
                                    selected = abs(settings.playbackSpeed - sp) < 0.03f,
                                    onClick = { onUpdateSettings(settings.copy(playbackSpeed = sp)) },
                                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = speeds.size),
                                    label = { Text(formatSpeedShort(sp), maxLines = 1) },
                                )
                            }
                        }
                    }

                    SettingsGroupDivider(indent = 14.dp)

                    SettingsSwitchItem(
                        title = "左右声道互换",
                        subtitle = "适用于部分录制方向相反的立体声双声道音频",
                        checked = settings.swapChannels,
                        onCheckedChange = { onUpdateSettings(settings.copy(swapChannels = it)) },
                    )

                    SettingsGroupDivider(indent = 14.dp)

                    SettingsSwitchItem(
                        title = "拔出耳机自动暂停",
                        subtitle = "断开蓝牙或有线耳机时自动暂停播放",
                        checked = settings.pauseOnUnplug,
                        onCheckedChange = { onUpdateSettings(settings.copy(pauseOnUnplug = it)) },
                    )
                }
            }

            // 3. 翻译完成联动
            item(key = "pb-translate-link") {
                SettingsGroupHeader("翻译完成联动")
                SettingsGroupCard {
                    SettingsSwitchItem(
                        title = "翻译完成发送通知",
                        subtitle = "后台识别并翻译完成时弹出系统通知提醒",
                        checked = settings.notifyOnTranslateDone,
                        onCheckedChange = { onUpdateSettings(settings.copy(notifyOnTranslateDone = it)) },
                    )
                    SettingsGroupDivider(indent = 14.dp)
                    SettingsSwitchItem(
                        title = "翻译完成后自动播放",
                        subtitle = "队列首条任务完成时自动切入播放器收听",
                        checked = settings.autoPlayOnTranslateDone,
                        onCheckedChange = { onUpdateSettings(settings.copy(autoPlayOnTranslateDone = it)) },
                    )
                }
            }
        }
    }
}

// =========================================================================
// 二级页 6：外观与主题（实时预览 + 12 套预设主题色）
// =========================================================================

@Composable
fun SettingsAppearanceSection(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
    onBack: () -> Unit,
) {
    val themeModes = listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色")
    val gridOptions = listOf(1 to "1 列", 2 to "2 列", 3 to "3 列")

    SettingsSubPageScaffold(title = "外观与主题", onBack = onBack) { padding ->
        LazyColumn(
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // 顶部实时配色预览卡
            item(key = "theme-preview") {
                SettingsGroupHeader("实时效果预览")
                SettingsGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "雨夜のラジオ · Track 01",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "今夜もゆっくり聴いていってね / 今晚也慢慢听吧",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(34.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                        LinearProgressIndicator(
                            progress = { 0.42f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                    }
                }
            }

            // 1. 深浅外观
            item(key = "theme-mode") {
                SettingsGroupHeader("深浅外观")
                SettingsGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("深浅模式", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            themeModes.forEachIndexed { idx, (code, label) ->
                                SegmentedButton(
                                    selected = settings.themeMode == code,
                                    onClick = { onUpdateSettings(settings.copy(themeMode = code)) },
                                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = themeModes.size),
                                    label = { Text(label, maxLines = 1) },
                                )
                            }
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        SettingsGroupDivider(indent = 14.dp)
                        SettingsSwitchItem(
                            title = "动态取色（Material You）",
                            subtitle = "跟随系统壁纸自动生成 Material 3 配色",
                            checked = settings.dynamicColor,
                            onCheckedChange = { onUpdateSettings(settings.copy(dynamicColor = it)) },
                        )
                    }
                }
            }

            // 2. 12 套主题强调色（直接复用 Theme.kt 的 PRESET_THEME_COLORS）
            item(key = "theme-colors") {
                SettingsGroupHeader("主题强调色（12 套精选）")
                SettingsGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Text(
                                text = "当前已启用壁纸动态取色，点选任意预设色将切换为手动配色。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        PRESET_THEME_COLORS.chunked(4).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowItems.forEach { (name, hex) ->
                                    val c = parseHexColorSafe(hex)
                                    val active = !settings.dynamicColor && settings.themeSeedColor.equals(hex, ignoreCase = true)
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                onUpdateSettings(settings.copy(themeSeedColor = hex, dynamicColor = false))
                                            }
                                            .padding(vertical = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .clip(CircleShape)
                                                .background(c)
                                                .border(
                                                    width = if (active) 2.5.dp else 0.5.dp,
                                                    color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                                                    shape = CircleShape,
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (active) {
                                                Icon(
                                                    imageVector = Icons.Default.Check,
                                                    contentDescription = "当前选中",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        }
                                        Text(
                                            text = name,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. 媒体库排版
            item(key = "theme-grid") {
                SettingsGroupHeader("媒体库排版")
                SettingsGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("专辑网格列数", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text(
                            text = "1 列适合长标题阅读，2 列均衡展示封面，3 列适合海量专辑快速浏览。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                            gridOptions.forEachIndexed { idx, (cols, label) ->
                                SegmentedButton(
                                    selected = settings.gridColumns == cols,
                                    onClick = { onUpdateSettings(settings.copy(gridColumns = cols)) },
                                    shape = SegmentedButtonDefaults.itemShape(index = idx, count = gridOptions.size),
                                    label = { Text(label, maxLines = 1) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// =========================================================================
// 二级页 7：缓存与字幕存储
// =========================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsStorageSection(
    settings: AppSettings,
    cacheUsageText: String,
    cacheUsageBytes: Long,
    subtitleCount: Int,
    onUpdateLimitMb: (Int) -> Unit,
    onClearAudioCache: () -> Unit,
    onBack: () -> Unit,
) {
    var limitMb by remember(settings.mediaCacheLimitMb) { mutableFloatStateOf(settings.mediaCacheLimitMb.toFloat()) }
    var showClearDialog by remember { mutableStateOf(false) }

    val limitBytes = (limitMb.roundToInt().coerceAtLeast(64) * 1024L * 1024L).toFloat()
    val usageRatio = (cacheUsageBytes.coerceAtLeast(0L) / limitBytes).coerceIn(0f, 1f)
    val presetLimits = listOf(512 to "512 MB", 1024 to "1 GB", 2048 to "2 GB", 4096 to "4 GB")

    SettingsSubPageScaffold(title = "缓存与字幕存储", onBack = onBack) { padding ->
        LazyColumn(
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "storage-overview") {
                SettingsGroupHeader("存储概览")
                SettingsGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "WebDAV 临时音频缓存",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = cacheUsageText,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        LinearProgressIndicator(
                            progress = { usageRatio },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                        OutlinedButton(
                            onClick = { showClearDialog = true },
                            enabled = cacheUsageBytes > 0L,
                            modifier = Modifier.height(36.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (cacheUsageBytes > 0L) "清理临时音频缓存" else "暂无可清理缓存")
                        }
                    }

                    SettingsGroupDivider(indent = 14.dp)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "已保存精翻双语字幕",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "共 $subtitleCount 条音轨字幕，独立保存，永不随缓存清理删除",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        SettingsStatusBadge(
                            text = "独立保留",
                            containerColor = STATUS_GREEN.copy(alpha = 0.14f),
                            contentColor = STATUS_GREEN,
                        )
                    }
                }
            }

            item(key = "storage-limit") {
                SettingsGroupHeader("音频缓存上限")
                SettingsGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "自动淘汰阈值",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.weight(1f),
                            )
                            SettingsStatusBadge(
                                text = "${limitMb.roundToInt()} MB",
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            presetLimits.forEach { (mb, label) ->
                                FilterChip(
                                    selected = abs(limitMb.roundToInt() - mb) <= 64,
                                    onClick = {
                                        limitMb = mb.toFloat()
                                        onUpdateLimitMb(mb)
                                    },
                                    label = { Text(label) },
                                )
                            }
                        }
                        Slider(
                            value = limitMb,
                            onValueChange = { limitMb = (it / 128f).roundToInt() * 128f },
                            onValueChangeFinished = { onUpdateLimitMb(limitMb.roundToInt().coerceIn(256, 4096)) },
                            valueRange = 256f..4096f,
                        )
                    }
                }
            }

            item(key = "storage-notes") {
                SettingsGroupHeader("存储说明")
                SettingsInfoBanner(
                    text = "应用内三类数据互不影响：\n1. 临时音频缓存仅用于 WebDAV 远程音频流式解码，超过上限自动按最久未用淘汰；\n2. 精翻双语字幕单独保存在应用私有数据目录，永久保留；\n3. 离线语音识别模型可在「本地语音识别模型」页面单独管理与删除。",
                )
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("清理临时音频缓存") },
            text = { Text("确定清理全部 WebDAV 临时音频缓存吗？已生成的本地双语字幕和离线语音模型会被完整保留。") },
            confirmButton = {
                TextButton(onClick = {
                    onClearAudioCache()
                    showClearDialog = false
                }) { Text("确认清理", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text("取消") }
            },
        )
    }
}

// =========================================================================
// 二级页 8：关于译音姬
// =========================================================================

@Composable
fun SettingsAboutSection(
    onOpenGuide: () -> Unit,
    onBack: () -> Unit,
) {
    SettingsSubPageScaffold(title = "关于译音姬", onBack = onBack) { padding ->
        LazyColumn(
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // 顶部品牌卡片
            item(key = "about-hero") {
                SettingsGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                        Text(
                            text = "译音姬",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        val versionName = rememberAppVersionName()
                        SettingsStatusBadge(
                            text = "纯净版 v$versionName",
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            text = "纯本地与标准 WebDAV 通用音频播放器，集成离线日语语音识别与用户自配 AI 接口的双语字幕辅助工具。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }

            item(key = "about-guide") {
                SettingsGroupCard {
                    SettingsItemRow(
                        icon = Icons.AutoMirrored.Filled.HelpOutline,
                        title = "使用指引与常见问题",
                        subtitle = "查看导入音频、模型下载、AI 接口配置教程",
                        onClick = onOpenGuide,
                    )
                }
            }

            item(key = "about-oss") {
                SettingsGroupHeader("开源协议与组件致谢")
                SettingsGroupCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("本软件采用 MIT License 开源许可。", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            text = "• Sherpa-ONNX (Apache-2.0)\n• Silero VAD (MIT)\n• AndroidX Media3 / WorkManager / Compose & Material 3 (Apache-2.0)\n• Kotlin Coroutines / OkHttp / Coil (Apache-2.0)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item(key = "about-disclaimer") {
                SettingsGroupHeader("隐私与免责声明")
                SettingsGroupCard {
                    Text(
                        text = "本软件仅提供本地音频文件与标准 WebDAV 目录的播放与字幕辅助功能，不内置任何在线内容源，亦不提供公共大模型 API 密钥。所有音频文件、远程存储地址与 API 密钥均仅保存在本机，由用户自行配置并承担相应责任。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        }
    }
}

// =========================================================================
// 工具函数
// =========================================================================

@Composable
private fun rememberAppVersionName(): String {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "1.0.1"
    }
}

internal fun formatSafTreeUriForDisplay(treeUri: String): String {
    val raw = treeUri.trim()
    if (raw.isEmpty()) return ""
    val decoded = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
    val treeMarker = "/tree/"
    val afterTree = decoded.substringAfter(treeMarker, missingDelimiterValue = "")
    if (afterTree.isEmpty()) return decoded
    val colonIdx = afterTree.indexOf(':')
    if (colonIdx < 0) return afterTree
    val volume = afterTree.substring(0, colonIdx)
    val relPath = afterTree.substring(colonIdx + 1).trim('/').replace('/', ' ')
    val prettyRel = afterTree.substring(colonIdx + 1).trim('/').split('/').filter { it.isNotBlank() }.joinToString(" / ")
    val volumeLabel = if (volume.equals("primary", ignoreCase = true)) "内部存储" else "存储($volume)"
    return when {
        prettyRel.isNotEmpty() -> "$volumeLabel / $prettyRel"
        relPath.isNotEmpty() -> "$volumeLabel / $relPath"
        else -> volumeLabel
    }
}

private fun displayModeLabel(mode: String): String = when (mode) {
    "zh" -> "仅中文"
    "ja" -> "仅日文"
    else -> "双语"
}

private fun themeModeLabel(mode: String): String = when (mode) {
    "light" -> "浅色"
    "dark" -> "深色"
    else -> "跟随系统"
}

private fun formatSpeedShort(speed: Float): String {
    val rounded = (speed * 100f).roundToInt() / 100f
    return if (abs(rounded - rounded.roundToInt()) < 0.01f) {
        "${rounded.roundToInt()}.0x"
    } else if (abs(rounded * 10f - (rounded * 10f).roundToInt()) < 0.01f) {
        String.format(Locale.US, "%.1fx", rounded)
    } else {
        String.format(Locale.US, "%.2fx", rounded)
    }
}

private fun sanitizeDisplayUrl(raw: String): String {
    return runCatching {
        val u = java.net.URI.create(raw.trim())
        if (u.userInfo != null) {
            java.net.URI(u.scheme, null, u.host, u.port, u.path, u.query, u.fragment).toString()
        } else {
            raw
        }
    }.getOrDefault(raw)
}

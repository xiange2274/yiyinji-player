@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.yiyinji.player.ui.screens

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yiyinji.player.asr.AsrProfiles
import com.yiyinji.player.asr.ProfileDiskStatus
import com.yiyinji.player.model.AppSettings
import com.yiyinji.player.model.LocalFolderConfig
import com.yiyinji.player.model.ModelState
import com.yiyinji.player.model.ModelUiState
import com.yiyinji.player.model.WebDavConfig
import java.util.UUID
import kotlin.math.roundToInt

@Composable
fun SettingsHubHome(
    settings: AppSettings,
    modelState: ModelUiState,
    localFolderCount: Int,
    webDavCount: Int,
    cacheUsageText: String,
    subtitleCacheCount: Int,
    onOpenSection: (String) -> Unit,
    onOpenHeatmapStats: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 128.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        item {
            Text(
                text = "设置",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 6.dp),
            )
        }

        item {
            SettingsEntryCard(
                icon = Icons.Default.Folder,
                title = "本地媒体库",
                subtitle = "已授权 $localFolderCount 个文件夹 · 系统音频扫描${if (settings.enableMediaStoreScan) "已开启" else "未开启"}",
                onClick = { onOpenSection("local") },
            )
        }
        item {
            SettingsEntryCard(
                icon = Icons.Default.Cloud,
                title = "WebDAV 远程源",
                subtitle = if (webDavCount > 0) "已配置 $webDavCount 个远程目录" else "挂载 Alist / NAS / 网盘标准 WebDAV",
                onClick = { onOpenSection("webdav") },
            )
        }
        item {
            SettingsEntryCard(
                icon = Icons.Default.Memory,
                title = "本地语音识别模型",
                subtitle = modelState.detail,
                onClick = { onOpenSection("model") },
            )
        }
        item {
            SettingsEntryCard(
                icon = Icons.Default.AutoAwesome,
                title = "AI 翻译接口",
                subtitle = if (settings.aiApiKey.isNotBlank()) "${settings.aiModel} · 并发 ${settings.aiConcurrency}" else "未填写 API Key（支持 DeepSeek / OpenAI 兼容）",
                onClick = { onOpenSection("ai") },
            )
        }
        item {
            SettingsEntryCard(
                icon = Icons.Default.PlayCircle,
                title = "播放与字幕",
                subtitle = "默认字幕：${displayModeLabel(settings.defaultDisplayMode)} · 外挂字幕自动加载${if (settings.autoLoadSidecarSubtitle) "开" else "关"}",
                onClick = { onOpenSection("playback") },
            )
        }
        item {
            SettingsEntryCard(
                icon = Icons.Default.Palette,
                title = "外观与主题",
                subtitle = "主题：${themeModeLabel(settings.themeMode)} · 网格 ${settings.gridColumns} 列",
                onClick = { onOpenSection("appearance") },
            )
        }
        item {
            SettingsEntryCard(
                icon = Icons.Default.BarChart,
                title = "收听热力图统计",
                subtitle = "查看每日收听时长趋势与年度热力图",
                onClick = onOpenHeatmapStats,
            )
        }
        item {
            SettingsEntryCard(
                icon = Icons.Default.Storage,
                title = "缓存与字幕存储",
                subtitle = "音频缓存 $cacheUsageText · 已保存字幕 $subtitleCacheCount 条",
                onClick = { onOpenSection("storage") },
            )
        }
        item {
            SettingsEntryCard(
                icon = Icons.Default.Info,
                title = "关于译音姬",
                subtitle = "纯净版 v1.0.0 · 开源组件与免责声明",
                onClick = { onOpenSection("about") },
            )
        }
    }
}

@Composable
private fun SettingsEntryCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    ElevatedCard(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Icons.Default.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SettingsSubPageScaffold(
    title: String,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = { actions() },
                windowInsets = WindowInsets(0, 0, 0, 0),
                modifier = Modifier.statusBarsPadding(),
            )
            content(PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 40.dp))
        }
    }
}

@Composable
fun SettingsLocalLibrarySection(
    folders: List<LocalFolderConfig>,
    enableMediaStoreScan: Boolean,
    onAddFolder: () -> Unit,
    onRemoveFolder: (String) -> Unit,
    onToggleMediaStore: (Boolean) -> Unit,
    onBack: () -> Unit,
) {
    SettingsSubPageScaffold(
        title = "本地媒体库",
        onBack = onBack,
        actions = {
            IconButton(onClick = onAddFolder) {
                Icon(Icons.Default.CreateNewFolder, contentDescription = "添加本地文件夹")
            }
        },
    ) { padding ->
        LazyColumn(
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        ) {
            item {
                ElevatedCard(shape = RoundedCornerShape(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("扫描系统音频库（MediaStore）", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "开启后将自动按文件夹聚合手机媒体库中的音频（需授予音频读取权限）。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(checked = enableMediaStoreScan, onCheckedChange = onToggleMediaStore)
                    }
                }
            }

            item {
                Button(onClick = onAddFolder, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.CreateNewFolder, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("添加授权文件夹（SAF）")
                }
            }

            if (folders.isEmpty()) {
                item {
                    Text(
                        text = "暂未添加本地授权文件夹。通过系统 SAF 选择目录后，会自动识别子文件夹专辑、封面与同名字幕。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            } else {
                items(folders, key = { it.treeUri }) { folder ->
                    ElevatedCard(shape = RoundedCornerShape(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(folder.displayName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    folder.treeUri,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = { onRemoveFolder(folder.treeUri) }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "移除")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsWebDavSection(
    configs: List<WebDavConfig>,
    testResultText: String,
    isTesting: Boolean,
    onSaveConfig: (WebDavConfig) -> Unit,
    onDeleteConfig: (String) -> Unit,
    onTestConfig: (WebDavConfig) -> Unit,
    onBack: () -> Unit,
) {
    var editingConfig by remember { mutableStateOf<WebDavConfig?>(null) }
    var showDialog by remember { mutableStateOf(false) }

    SettingsSubPageScaffold(
        title = "WebDAV 远程源",
        onBack = onBack,
        actions = {
            IconButton(onClick = {
                editingConfig = null
                showDialog = true
            }) {
                Icon(Icons.Default.Add, contentDescription = "添加 WebDAV")
            }
        },
    ) { padding ->
        LazyColumn(
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        ) {
            item {
                Button(
                    onClick = {
                        editingConfig = null
                        showDialog = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("添加 WebDAV 服务器")
                }
            }

            if (testResultText.isNotBlank()) {
                item {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = testResultText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }

            if (configs.isEmpty()) {
                item {
                    Text(
                        text = "支持标准 RFC 4918 WebDAV 协议（如 Alist、OpenList、群晖 NAS、坚果云等），凭证仅保存在本机，用于访问你自己挂载的远程文件夹。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(configs, key = { it.id }) { cfg ->
                    ElevatedCard(shape = RoundedCornerShape(18.dp)) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Cloud, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(cfg.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${sanitizeDisplayUrl(cfg.baseUrl)} (${cfg.rootPath})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Switch(
                                    checked = cfg.enabled,
                                    onCheckedChange = { onSaveConfig(cfg.copy(enabled = it)) },
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    enabled = !isTesting,
                                    onClick = { onTestConfig(cfg) },
                                ) {
                                    Text(if (isTesting) "测试中…" else "测试连接")
                                }
                                TextButton(onClick = {
                                    editingConfig = cfg
                                    showDialog = true
                                }) { Text("编辑") }
                                TextButton(onClick = { onDeleteConfig(cfg.id) }) {
                                    Text("删除", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "添加 WebDAV 远程源" else "编辑 WebDAV 远程源") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称（如 我的 NAS）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("服务器地址（https://.../dav）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = rootPath,
                    onValueChange = { rootPath = it },
                    label = { Text("初始目录路径（默认 /）") },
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
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth(),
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

@Composable
fun SettingsAiSection(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
    onBack: () -> Unit,
) {
    var baseUrl by remember(settings.aiBaseUrl) { mutableStateOf(settings.aiBaseUrl) }
    var apiKey by remember(settings.aiApiKey) { mutableStateOf(settings.aiApiKey) }
    var model by remember(settings.aiModel) { mutableStateOf(settings.aiModel) }
    var customPrompt by remember(settings.customTranslatePrompt) { mutableStateOf(settings.customTranslatePrompt) }
    var concurrency by remember(settings.aiConcurrency) { mutableIntStateOf(settings.aiConcurrency) }
    var polish by remember(settings.polishEnabled) { mutableStateOf(settings.polishEnabled) }

    SettingsSubPageScaffold(title = "AI 翻译接口", onBack = onBack) { padding ->
        LazyColumn(
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        ) {
            item {
                Text(
                    text = "请自行填写 DeepSeek 或任意 OpenAI 兼容 API Key。密钥仅存于本机，本软件不内置公共密钥，也不做中转。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    label = { Text("接口地址（Base URL）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("模型名称（默认 deepseek-chat）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                Column {
                    Text("并发翻译数：$concurrency", style = MaterialTheme.typography.titleSmall)
                    Slider(
                        value = concurrency.toFloat(),
                        onValueChange = { concurrency = it.roundToInt().coerceIn(1, 8) },
                        valueRange = 1f..8f,
                        steps = 6,
                    )
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("启用第二遍整段润色", style = MaterialTheme.typography.titleSmall)
                        Text("提升前后文称呼一致性与口语流畅度", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = polish, onCheckedChange = { polish = it })
                }
            }
            item {
                OutlinedTextField(
                    value = customPrompt,
                    onValueChange = { customPrompt = it },
                    label = { Text("自定义术语与风格补充（可选）") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item {
                Button(
                    onClick = {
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
                        onBack()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("保存配置") }
            }
        }
    }
}

@Composable
fun SettingsModelSection(
    modelState: ModelUiState,
    activeProfileId: String,
    profileStatus: Map<String, ProfileDiskStatus>,
    numThreads: Int,
    onSelectProfile: (String) -> Unit,
    onDownloadProfile: (String) -> Unit,
    onCancelDownload: () -> Unit,
    onImportFolder: () -> Unit,
    onDeleteProfile: (String) -> Unit,
    onWarmup: () -> Unit,
    onNumThreadsChange: (Int) -> Unit,
    onBack: () -> Unit,
) {
    SettingsSubPageScaffold(title = "本地语音识别模型", onBack = onBack) { padding ->
        LazyColumn(
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        ) {
            item {
                ElevatedCard(shape = RoundedCornerShape(18.dp)) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("当前状态", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(modelState.detail, style = MaterialTheme.typography.bodySmall)
                        if (modelState.state == ModelState.DOWNLOADING) {
                            LinearProgressIndicator(
                                progress = { modelState.progress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedButton(onClick = onCancelDownload) { Text("取消下载") }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = onWarmup) { Text("预热模型") }
                                OutlinedButton(onClick = onImportFolder) { Text("从本地文件夹导入") }
                            }
                        }
                    }
                }
            }

            item {
                Column {
                    Text("识别线程数：$numThreads", style = MaterialTheme.typography.titleSmall)
                    Slider(
                        value = numThreads.toFloat(),
                        onValueChange = { onNumThreadsChange(it.roundToInt().coerceIn(1, 8)) },
                        valueRange = 1f..8f,
                        steps = 6,
                    )
                }
            }

            items(AsrProfiles.ALL, key = { it.id }) { profile ->
                val disk = profileStatus[profile.id]
                val selected = activeProfileId == profile.id
                ElevatedCard(
                    onClick = { onSelectProfile(profile.id) },
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = profile.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) {
                                Icon(Icons.Default.Check, contentDescription = "当前选中", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Text(profile.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (disk?.downloaded == true) {
                                Text(
                                    "已就绪（${disk.sizeMb} MB）",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.align(Alignment.CenterVertically),
                                )
                                TextButton(onClick = { onDeleteProfile(profile.id) }) {
                                    Text("删除模型", color = MaterialTheme.colorScheme.error)
                                }
                            } else {
                                Button(
                                    enabled = modelState.state != ModelState.DOWNLOADING,
                                    onClick = { onDownloadProfile(profile.id) },
                                ) { Text("一键下载（约 ${profile.approxDownloadMb} MB）") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsPlaybackSection(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
    onBack: () -> Unit,
) {
    SettingsSubPageScaffold(title = "播放与字幕", onBack = onBack) { padding ->
        LazyColumn(
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        ) {
            item {
                Text("默认字幕显示", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("bilingual" to "双语", "zh" to "仅中文", "ja" to "仅日文").forEach { (code, label) ->
                        FilterChip(
                            selected = settings.defaultDisplayMode == code,
                            onClick = { onUpdateSettings(settings.copy(defaultDisplayMode = code)) },
                            label = { Text(label) },
                        )
                    }
                }
            }
            item {
                SettingSwitchRow(
                    title = "自动加载同目录外挂字幕",
                    subtitle = "播放本地或 WebDAV 音频时自动匹配同目录同名 .lrc / .vtt / .srt",
                    checked = settings.autoLoadSidecarSubtitle,
                    onCheckedChange = { onUpdateSettings(settings.copy(autoLoadSidecarSubtitle = it)) },
                )
            }
            item {
                SettingSwitchRow(
                    title = "拔出耳机自动暂停",
                    subtitle = "断开蓝牙或有线耳机时自动暂停播放",
                    checked = settings.pauseOnUnplug,
                    onCheckedChange = { onUpdateSettings(settings.copy(pauseOnUnplug = it)) },
                )
            }
            item {
                SettingSwitchRow(
                    title = "翻译完成发送通知",
                    subtitle = "后台识别并翻译完成时弹出通知提醒",
                    checked = settings.notifyOnTranslateDone,
                    onCheckedChange = { onUpdateSettings(settings.copy(notifyOnTranslateDone = it)) },
                )
            }
            item {
                SettingSwitchRow(
                    title = "翻译完成后自动播放",
                    subtitle = "首条完成时自动切入播放器收听",
                    checked = settings.autoPlayOnTranslateDone,
                    onCheckedChange = { onUpdateSettings(settings.copy(autoPlayOnTranslateDone = it)) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsAppearanceSection(
    settings: AppSettings,
    onUpdateSettings: (AppSettings) -> Unit,
    onBack: () -> Unit,
) {
    val seedColors = listOf("#3F6B96", "#6750A4", "#2E7D32", "#B85C38", "#006874", "#984061")
    SettingsSubPageScaffold(title = "外观与主题", onBack = onBack) { padding ->
        LazyColumn(
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        ) {
            item {
                Text("深浅主题", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("system" to "跟随系统", "light" to "浅色", "dark" to "深色").forEach { (code, label) ->
                        FilterChip(
                            selected = settings.themeMode == code,
                            onClick = { onUpdateSettings(settings.copy(themeMode = code)) },
                            label = { Text(label) },
                        )
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                item {
                    SettingSwitchRow(
                        title = "动态取色（Material You）",
                        subtitle = "跟随系统壁纸生成 Material 3 配色",
                        checked = settings.dynamicColor,
                        onCheckedChange = { onUpdateSettings(settings.copy(dynamicColor = it)) },
                    )
                }
            }
            item {
                Text("主题种子色", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    seedColors.forEach { hex ->
                        val c = runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color(0xFF3F6B96))
                        val active = settings.themeSeedColor.equals(hex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(c)
                                .border(
                                    width = if (active) 3.dp else 1.dp,
                                    color = if (active) MaterialTheme.colorScheme.onSurface else Color.Transparent,
                                    shape = CircleShape,
                                )
                                .clickable { onUpdateSettings(settings.copy(themeSeedColor = hex, dynamicColor = false)) },
                        )
                    }
                }
            }
            item {
                Text("媒体库网格列数：${settings.gridColumns} 列", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 3).forEach { cols ->
                        FilterChip(
                            selected = settings.gridColumns == cols,
                            onClick = { onUpdateSettings(settings.copy(gridColumns = cols)) },
                            label = { Text("$cols 列") },
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsStorageSection(
    settings: AppSettings,
    cacheUsageText: String,
    subtitleCount: Int,
    onUpdateLimitMb: (Int) -> Unit,
    onClearAudioCache: () -> Unit,
    onBack: () -> Unit,
) {
    var limitMb by remember(settings.mediaCacheLimitMb) { mutableFloatStateOf(settings.mediaCacheLimitMb.toFloat()) }
    SettingsSubPageScaffold(title = "缓存与字幕存储", onBack = onBack) { padding ->
        LazyColumn(
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        ) {
            item {
                ElevatedCard(shape = RoundedCornerShape(18.dp)) {
                    Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("WebDAV 临时音频缓存：$cacheUsageText", style = MaterialTheme.typography.titleSmall)
                        Text("已保存精翻字幕：$subtitleCount 条（清理音频缓存绝不删除已生成的字幕）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        OutlinedButton(onClick = onClearAudioCache) { Text("清理临时音频缓存") }
                    }
                }
            }
            item {
                Text("缓存上限：${limitMb.roundToInt()} MB", style = MaterialTheme.typography.titleSmall)
                Slider(
                    value = limitMb,
                    onValueChange = { limitMb = it },
                    onValueChangeFinished = { onUpdateLimitMb(limitMb.roundToInt()) },
                    valueRange = 256f..4096f,
                )
            }
        }
    }
}

@Composable
fun SettingsAboutSection(onBack: () -> Unit) {
    SettingsSubPageScaffold(title = "关于译音姬", onBack = onBack) { padding ->
        LazyColumn(
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
        ) {
            item {
                ElevatedCard(shape = RoundedCornerShape(20.dp)) {
                    Column(modifier = Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("译音姬（纯净版 v1.0.0）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "一款纯本地与标准 WebDAV 音频播放器，集成离线日语语音识别（Sherpa-ONNX）与用户自配 AI 接口的双语字幕辅助工具。",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        Text("开源协议与组件致谢", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "本软件采用 MIT License 开源许可。\n第三方开源组件：\n• Sherpa-ONNX (Apache-2.0)\n• Silero VAD (MIT)\n• AndroidX Media3 / WorkManager / Compose & Material 3 (Apache-2.0)\n• Kotlin Coroutines / OkHttp / Coil (Apache-2.0)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        Text("免责声明", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "本软件仅提供本地音频文件与标准 WebDAV 目录的播放与字幕辅助功能，不内置任何在线内容源，亦不提供公共大模型 API 密钥。所有音频文件、远程存储地址与 API 密钥均由用户自行配置并承担相应责任。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    ElevatedCard(shape = RoundedCornerShape(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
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

package com.yiyinji.player.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yiyinji.player.model.TaskInfo
import com.yiyinji.player.model.TaskStatus

/** 按专辑归并后的一组翻译任务。 */
private data class TranslationTaskGroup(
    val key: String,
    val title: String,
    val tasks: List<TaskInfo>,
    val lastActiveAt: Long,
)

/** 分组 key：优先按专辑 ID 分组，其次按专辑名分组。 */
private fun translationGroupKey(task: TaskInfo): String =
    task.track.albumId.ifBlank { task.albumTitle.ifBlank { "其他任务" } }

/** 组内排序权重：进行中 → 排队 → 异常/取消 → 完成。 */
private fun statusOrder(status: TaskStatus): Int = when (status) {
    TaskStatus.RUNNING -> 0
    TaskStatus.QUEUED -> 1
    TaskStatus.ERROR, TaskStatus.CANCELLED -> 2
    TaskStatus.DONE -> 3
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranslationHubScreen(
    tasks: List<TaskInfo>,
    onCancel: (String) -> Unit,
    onRetry: (TaskInfo) -> Unit,
    onPlayTaskResult: (TaskInfo) -> Unit,
    onClearFinished: () -> Unit,
    onGoDiscover: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val running = tasks.count { it.status == TaskStatus.RUNNING }
    val queued = tasks.count { it.status == TaskStatus.QUEUED }
    val done = tasks.count { it.status == TaskStatus.DONE }
    val failed = tasks.count { it.status == TaskStatus.ERROR }
    val hasFinished = tasks.any { it.status != TaskStatus.QUEUED && it.status != TaskStatus.RUNNING }

    var selectedFilter by remember { mutableStateOf<TaskStatus?>(null) }
    val filteredTasks = remember(tasks, selectedFilter) {
        if (selectedFilter == null) tasks else tasks.filter { it.status == selectedFilter }
    }

    // 按专辑分组，组内按状态权重 + 更新时间排序，组间按最近活跃时间倒序。
    val groups = remember(filteredTasks) {
        filteredTasks
            .groupBy { translationGroupKey(it) }
            .map { (groupId, groupTasks) ->
                TranslationTaskGroup(
                    key = groupId,
                    title = groupTasks.firstOrNull { it.albumTitle.isNotBlank() }?.albumTitle ?: "未命名专辑",
                    tasks = groupTasks.sortedWith(
                        compareBy<TaskInfo> { statusOrder(it.status) }
                            .thenByDescending { it.updatedAt },
                    ),
                    lastActiveAt = groupTasks.maxOfOrNull { it.updatedAt } ?: 0L,
                )
            }
            .sortedByDescending { it.lastActiveAt }
    }
    // 每组的展开状态；未写入时按默认规则决定（全完成且排在第 3 组之后默认收起）。
    val expandedMap = remember { mutableStateMapOf<String, Boolean>() }

    var showClearConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .padding(top = 10.dp),
    ) {
        // 顶部不再放大号「翻译」标题，也不再放右侧「清理记录」文字按钮：
        // 小垃圾桶放在「进行中/排队/完成/异常」这一排的最后面，点击展开二次确认再删除
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TaskStatPill(
                text = "进行中 $running",
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                selected = selectedFilter == TaskStatus.RUNNING,
                onClick = {
                    selectedFilter = if (selectedFilter == TaskStatus.RUNNING) null else TaskStatus.RUNNING
                },
                modifier = Modifier.weight(1f),
            )
            TaskStatPill(
                text = "排队 $queued",
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                selected = selectedFilter == TaskStatus.QUEUED,
                onClick = {
                    selectedFilter = if (selectedFilter == TaskStatus.QUEUED) null else TaskStatus.QUEUED
                },
                modifier = Modifier.weight(1f),
            )
            TaskStatPill(
                text = "完成 $done",
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                selected = selectedFilter == TaskStatus.DONE,
                onClick = {
                    selectedFilter = if (selectedFilter == TaskStatus.DONE) null else TaskStatus.DONE
                },
                modifier = Modifier.weight(1f),
            )
            TaskStatPill(
                text = "异常 $failed",
                containerColor = if (failed > 0) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant,
                contentColor = if (failed > 0) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                selected = selectedFilter == TaskStatus.ERROR,
                onClick = {
                    selectedFilter = if (selectedFilter == TaskStatus.ERROR) null else TaskStatus.ERROR
                },
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = { if (hasFinished) showClearConfirm = !showClearConfirm },
                enabled = hasFinished,
                modifier = Modifier.size(38.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = "清理已结束的任务记录",
                    tint = if (hasFinished) {
                        if (showClearConfirm) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.32f)
                    },
                    modifier = Modifier.size(21.dp),
                )
            }
        }

        // 点击垃圾桶后展开的小确认条（确认才真删，绝不一点就清空）
        AnimatedVisibility(visible = showClearConfirm && hasFinished) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 6.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "确认隐藏全部已结束的任务记录？（已生成的本地双语字幕会永久保留，不会被删除）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { showClearConfirm = false },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) { Text("取消", style = MaterialTheme.typography.labelSmall) }
                    TextButton(
                        onClick = {
                            showClearConfirm = false
                            onClearFinished()
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) { Text("确认隐藏", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
                }
            }
        }

        if (failed > 0) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 6.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Text(
                    text = "有 $failed 条任务未成功。点对应音轨右侧「重试」会在原卡片继续处理，并自动复用已下载的音频文件。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }

        if (tasks.isEmpty()) {
            TranslationHubEmptyState(
                onGoDiscover = onGoDiscover,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        } else if (filteredTasks.isEmpty()) {
            Box(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "当前分类暂无任务，点一下胶囊可恢复查看全部",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(10.dp))
                    TextButton(onClick = { selectedFilter = null }) {
                        Text("查看全部任务")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 156.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(groups, key = { _, g -> g.key }) { groupIndex, group ->
                    val allDone = group.tasks.all { it.status == TaskStatus.DONE }
                    val isExpanded = expandedMap[group.key] ?: !(allDone && groupIndex >= 2)
                    TranslationTaskGroupCard(
                        group = group,
                        isExpanded = isExpanded,
                        onToggle = { expandedMap[group.key] = !isExpanded },
                        onCancel = onCancel,
                        onRetry = onRetry,
                        onPlayTaskResult = onPlayTaskResult,
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskStatPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    selected: Boolean = false,
    onClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(34.dp),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Box(
            modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun TranslationTaskGroupCard(
    group: TranslationTaskGroup,
    isExpanded: Boolean,
    onToggle: () -> Unit,
    onCancel: (String) -> Unit,
    onRetry: (TaskInfo) -> Unit,
    onPlayTaskResult: (TaskInfo) -> Unit,
) {
    val gTasks = group.tasks
    val doneCnt = gTasks.count { it.status == TaskStatus.DONE }
    val runCnt = gTasks.count { it.status == TaskStatus.RUNNING }
    val failCnt = gTasks.count { it.status == TaskStatus.ERROR }
    val groupProgress = (
        (doneCnt + gTasks.filter { it.status == TaskStatus.RUNNING }.sumOf { it.progress.toDouble() }) /
            gTasks.size.coerceAtLeast(1)
        ).toFloat().coerceIn(0.02f, 1f)
    val summary = buildString {
        append("共 ${gTasks.size} 条音轨 · 完成 $doneCnt")
        if (runCnt > 0) append(" · 进行中 $runCnt")
        if (failCnt > 0) append(" · 失败 $failCnt")
    }
    val rotateAngle by animateFloatAsState(
        targetValue = if (isExpanded) 0f else -90f,
        label = "arrowRotate",
    )

    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
    ) {
        // 组头：整行可点击折叠 / 展开
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggle() }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.widthIn(max = 132.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(6.dp),
            ) {
                Text(
                    text = if (group.key.startsWith("dav_")) "WebDAV" else "本地",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (failCnt > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = if (isExpanded) "收起" else "展开",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.rotate(rotateAngle),
            )
        }

        // 组进度细条
        LinearProgressIndicator(
            progress = { groupProgress },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp)),
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
        )

        AnimatedVisibility(visible = isExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp)
                    .padding(top = 4.dp, bottom = 8.dp),
            ) {
                gTasks.forEachIndexed { index, task ->
                    key(task.id) {
                        TranslationTaskRow(
                            task = task,
                            onCancel = onCancel,
                            onRetry = onRetry,
                            onPlayTaskResult = onPlayTaskResult,
                        )
                    }
                    if (index < gTasks.lastIndex) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TranslationTaskRow(
    task: TaskInfo,
    onCancel: (String) -> Unit,
    onRetry: (TaskInfo) -> Unit,
    onPlayTaskResult: (TaskInfo) -> Unit,
) {
    val errorText = task.errorMessage.orEmpty()
    val (subtitleText, subtitleColor) = when (task.status) {
        TaskStatus.QUEUED -> "排队等待中" to MaterialTheme.colorScheme.onSurfaceVariant
        TaskStatus.RUNNING -> cleanDetailText(task.phaseLabel, task.detail) to MaterialTheme.colorScheme.primary
        TaskStatus.DONE -> (if (task.detail.isNotBlank()) task.detail.take(40) else "字幕已生成并保存") to MaterialTheme.colorScheme.onSurfaceVariant
        TaskStatus.ERROR -> "处理失败 · 点右侧重试可复用音频继续" to MaterialTheme.colorScheme.error
        TaskStatus.CANCELLED -> "已取消 · 可点右侧重试重新开始" to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 左侧状态图标
        Box(modifier = Modifier.width(24.dp), contentAlignment = Alignment.Center) {
            when (task.status) {
                TaskStatus.RUNNING -> CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
                TaskStatus.DONE -> Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = Color(0xFF2E9E5B),
                    modifier = Modifier.size(20.dp),
                )
                TaskStatus.ERROR -> Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp),
                )
                TaskStatus.QUEUED -> Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.outline),
                )
                TaskStatus.CANCELLED -> Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Spacer(Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = task.track.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = subtitleText,
                style = MaterialTheme.typography.labelSmall,
                color = subtitleColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (task.status == TaskStatus.RUNNING || task.status == TaskStatus.QUEUED) {
                Spacer(Modifier.height(6.dp))
                val animatedProgress by animateFloatAsState(
                    targetValue = task.progress.coerceIn(0f, 1f),
                    animationSpec = tween(250),
                    label = "p",
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${(animatedProgress * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        textAlign = TextAlign.End,
                        modifier = Modifier.widthIn(min = 34.dp),
                    )
                }
            }

            // 错误详情默认收起，避免长英文报错糊满卡片
            if (task.status == TaskStatus.ERROR && errorText.isNotBlank()) {
                var errExpanded by remember(task.id) { mutableStateOf(false) }
                TextButton(
                    onClick = { errExpanded = !errExpanded },
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.height(28.dp),
                ) {
                    Text(
                        text = if (errExpanded) "收起错误详情" else "查看错误详情",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (errExpanded) {
                    Text(
                        text = errorText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }

        Spacer(Modifier.width(6.dp))

        // 右侧紧凑操作区
        when (task.status) {
            TaskStatus.RUNNING, TaskStatus.QUEUED -> IconButton(
                onClick = { onCancel(task.id) },
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "取消",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
            TaskStatus.ERROR, TaskStatus.CANCELLED -> OutlinedButton(
                onClick = { onRetry(task) },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(32.dp),
            ) {
                Text("重试", style = MaterialTheme.typography.labelSmall)
            }
            TaskStatus.DONE -> TextButton(
                onClick = { onPlayTaskResult(task) },
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.height(32.dp),
            ) {
                Text("播放", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun TranslationHubEmptyState(
    onGoDiscover: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(32.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(64.dp),
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.List,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(36.dp),
                    )
                }
            }
            Text(
                text = "暂无翻译任务",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "在媒体库打开音频专辑，点「翻译」即可自动生成双语字幕。\n同一专辑下的多条音轨会自动分组管理。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Button(onClick = onGoDiscover, shape = RoundedCornerShape(20.dp)) {
                Text("去媒体库看看")
            }
        }
    }
}

/** 把引擎阶段文案清洗成用户能看懂的一句话，最长 40 字符。 */
private fun cleanDetailText(phaseLabel: String, detail: String): String {
    val raw = when {
        detail.contains("MediaCodec", ignoreCase = true) -> "解码与本地识别中"
        detail.contains('%') && phaseLabel.contains("下载") -> "下载音频中 $detail"
        detail.isNotBlank() && phaseLabel.isNotBlank() -> "$phaseLabel · $detail"
        detail.isNotBlank() -> detail
        phaseLabel.isNotBlank() -> phaseLabel
        else -> "处理中"
    }
    return if (raw.length > 40) raw.take(40) + "…" else raw
}

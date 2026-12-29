package com.yiyinji.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yiyinji.player.stats.ListenStatsMath
import java.time.LocalDate
import kotlin.math.roundToInt

// ------------------------------------------------------------------ 布局常量（格子 12dp + 间距 3dp = 列 pitch 15dp）

private val CELL_SIZE = 12.dp
private val CELL_GAP = 3.dp
private val CELL_PITCH = CELL_SIZE + CELL_GAP
private val HEATMAP_CELL_SHAPE = RoundedCornerShape(3.dp)
private val WEEKDAY_COLUMN_WIDTH = 20.dp
private val MONTH_ROW_HEIGHT = 16.dp
private val MONTH_GRID_GAP = 4.dp
private const val MIN_MONTH_LABEL_COLUMN_GAP = 3

/** 时间范围选项：默认 26 周（半年）；1 年 = 53 列横向滑动。 */
private val RANGE_OPTIONS: List<Pair<Int, String>> = listOf(
    12 to "12周",
    26 to "半年",
    53 to "1年",
)

/** 行序为周一到周日；只在周一/三/五显示文字，其余留空占位以保持行对齐。 */
private val WEEKDAY_LABELS: List<String> = listOf("一", "", "三", "", "五", "", "")

private const val DEFAULT_WEEKS = 26

/**
 * 收听热力图卡片（GitHub 贡献热力图风格）。
 *
 * 纯展示组件：只持有选中日期 [selectedKey] 与时间范围 [selectedWeeks] 两个 remember 状态，
 * 不读写存储、不发网络请求。调用方直接传入 `dailySeconds: Map<"yyyy-MM-dd", 秒数>`。
 */
@Composable
fun ListenHeatmapCard(
    dailySeconds: Map<String, Double>,
    modifier: Modifier = Modifier,
) {
    val today = LocalDate.now()
    val todayKey = ListenStatsMath.dateToKey(today)

    var selectedWeeks by remember { mutableIntStateOf(DEFAULT_WEEKS) }
    var selectedKey by remember { mutableStateOf(todayKey) }

    val weekGrid = remember(today, selectedWeeks) {
        ListenStatsMath.buildWeekGrid(today, selectedWeeks)
    }
    val monthLabels = remember(weekGrid) { buildMonthLabels(weekGrid) }
    val scrollState = rememberScrollState()
    val rangeKey = selectedWeeks

    // 切范围 / 首次布局后，滚到最右边（最新的一周）。maxValue 变化时重新滚一次。
    // 注意：ScrollState 首次布局完成前 maxValue 是哨兵值 Int.MAX_VALUE，需排除；
    // 布局完成、maxValue 变为真实值后会再次触发本 effect，滚到最新一周。
    LaunchedEffect(rangeKey, scrollState.maxValue) {
        val target = scrollState.maxValue
        if (target > 0 && target != Int.MAX_VALUE) {
            scrollState.scrollTo(target)
        }
    }

    // 切到更短的范围后，若选中日期已不在网格内，则回落到今天。
    LaunchedEffect(selectedWeeks, todayKey) {
        val visible = weekGrid.any { week -> week.any { ListenStatsMath.dateToKey(it) == selectedKey } }
        if (!visible) {
            selectedKey = todayKey
        }
    }

    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val tertiary = MaterialTheme.colorScheme.tertiary
    val surfaceVariant = MaterialTheme.colorScheme.surfaceVariant

    val totalSeconds = ListenStatsMath.computeTotalSeconds(dailySeconds, today)
    val streakDays = ListenStatsMath.computeStreakDays(dailySeconds, today)
    val todaySeconds = dailySeconds[todayKey] ?: 0.0
    val activeDays = ListenStatsMath.computeActiveDays(dailySeconds)

    val selectedDate = parseDateOrNull(selectedKey) ?: today
    val selectedSeconds = dailySeconds[selectedKey] ?: 0.0
    val selectedDateLabel = buildString {
        if (selectedDate.year != today.year) {
            append(selectedDate.year).append("年")
        }
        append(selectedDate.monthValue).append("月").append(selectedDate.dayOfMonth).append("日")
    }
    val detailText = if (selectedSeconds > 0.0) {
        "$selectedDateLabel：收听了 ${ListenStatsMath.formatDurationZh(selectedSeconds)}"
    } else {
        "$selectedDateLabel：这天还没听过音频，快去听一段吧"
    }

    ElevatedCard(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // ---------------- 标题行：标题 + 副标题 + 时间范围胶囊 ----------------
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "收听热力图",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                Text(
                    text = "记录每一段陪伴",
                    style = MaterialTheme.typography.labelSmall,
                    color = onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                RANGE_OPTIONS.forEach { (weeks, label) ->
                    val selected = selectedWeeks == weeks
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) primary else surfaceVariant)
                            .clickable { selectedWeeks = weeks }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) onPrimary else onSurfaceVariant,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                        )
                    }
                }
            }

            // ---------------- 统计摘要行：3 列等宽 ----------------
            Row(modifier = Modifier.fillMaxWidth()) {
                StatBlock(
                    label = "累计收听",
                    value = ListenStatsMath.formatDurationZh(totalSeconds),
                    modifier = Modifier.weight(1f),
                )
                StatBlock(
                    label = "连续收听",
                    value = "$streakDays 天",
                    modifier = Modifier.weight(1f),
                )
                StatBlock(
                    label = "今日已听",
                    value = formatTodayDurationZh(todaySeconds),
                    modifier = Modifier.weight(1f),
                )
            }

            // ---------------- 热力网格：左侧星期标签固定，右侧月份+格子共享一个横向滚动 ----------------
            Row(modifier = Modifier.fillMaxWidth()) {
                // 左侧固定列：顶部预留月份行高度，下面 7 个星期标签与格子行完全同 pitch。
                Column(modifier = Modifier.width(WEEKDAY_COLUMN_WIDTH)) {
                    Spacer(modifier = Modifier.height(MONTH_ROW_HEIGHT + MONTH_GRID_GAP))
                    Column(verticalArrangement = Arrangement.spacedBy(CELL_GAP)) {
                        WEEKDAY_LABELS.forEach { label ->
                            Box(
                                modifier = Modifier
                                    .width(WEEKDAY_COLUMN_WIDTH)
                                    .height(CELL_SIZE),
                                contentAlignment = Alignment.CenterStart,
                            ) {
                                if (label.isNotEmpty()) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            lineHeight = 12.sp,
                                        ),
                                        color = onSurfaceVariant.copy(alpha = 0.75f),
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }

                // 右侧：同一个 horizontalScroll 容器纵向包住「月份行 + 网格」，天然对齐、共享滚动。
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(scrollState),
                ) {
                    Column {
                        MonthLabelRow(weekGrid = weekGrid, labels = monthLabels)
                        Spacer(modifier = Modifier.height(MONTH_GRID_GAP))
                        Row(horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
                            weekGrid.forEach { week ->
                                Column(verticalArrangement = Arrangement.spacedBy(CELL_GAP)) {
                                    week.forEach { date ->
                                        val dateKey = ListenStatsMath.dateToKey(date)
                                        val isFuture = date.isAfter(today)
                                        val seconds = dailySeconds[dateKey] ?: 0.0
                                        val level = ListenStatsMath.levelForSeconds(seconds)
                                        val cellColor = if (isFuture) {
                                            // 未来日期：极淡占位（不可点击）
                                            onSurface.copy(alpha = 0.04f)
                                        } else {
                                            heatLevelColor(level, primary, onSurface)
                                        }
                                        val isSelected = dateKey == selectedKey
                                        Box(
                                            modifier = Modifier
                                                .size(CELL_SIZE)
                                                .clip(HEATMAP_CELL_SHAPE)
                                                .background(cellColor)
                                                .then(
                                                    if (isSelected) {
                                                        Modifier.border(1.5.dp, tertiary, HEATMAP_CELL_SHAPE)
                                                    } else {
                                                        Modifier
                                                    },
                                                )
                                                .clickable(enabled = !isFuture) {
                                                    selectedKey = dateKey
                                                },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ---------------- 选中日期详情 ----------------
            Text(
                text = detailText,
                style = MaterialTheme.typography.bodySmall,
                color = onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )

            // ---------------- 底部图例 ----------------
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "活跃 $activeDays 天",
                    style = MaterialTheme.typography.labelSmall,
                    color = onSurfaceVariant,
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = "少",
                    style = MaterialTheme.typography.labelSmall,
                    color = onSurfaceVariant,
                )
                Spacer(modifier = Modifier.width(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (level in 0..4) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(heatLevelColor(level, primary, onSurface)),
                        )
                    }
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "多",
                    style = MaterialTheme.typography.labelSmall,
                    color = onSurfaceVariant,
                )
            }
        }
    }
}

// ------------------------------------------------------------------ 私有小组件与纯计算辅助

@Composable
private fun StatBlock(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** 月份标签：放在某一列上方，向右延伸直到下一个标签列（避免与后面的标签重叠）。 */
private data class MonthLabel(val column: Int, val text: String)

/**
 * 月份标签只在「月份发生变化」的那一列显示：
 * - 第 0 列一定显示；
 * - 某一周的周一与周日跨月时，视为新月份从该周开始（显示周日所在月份）；
 * - 与上一个已展示标签至少相隔 [MIN_MONTH_LABEL_COLUMN_GAP] 列，保证文字不重叠。
 */
private fun buildMonthLabels(weekGrid: List<List<LocalDate>>): List<MonthLabel> {
    if (weekGrid.isEmpty()) return emptyList()
    val labels = ArrayList<MonthLabel>()
    var lastShownColumn = Int.MIN_VALUE / 2
    var previousAnchorMonth = -1
    for (column in weekGrid.indices) {
        val week = weekGrid[column]
        if (week.isEmpty()) continue
        val mondayMonth = week.first().monthValue
        val sundayMonth = week.last().monthValue
        // 周内跨月时，新月份从本周开始 —— 以周日所在月份为锚点。
        val anchorMonth = if (mondayMonth != sundayMonth) sundayMonth else mondayMonth
        val monthChanged = column == 0 || anchorMonth != previousAnchorMonth
        previousAnchorMonth = anchorMonth
        if (!monthChanged) continue
        if (column == 0 || column - lastShownColumn >= MIN_MONTH_LABEL_COLUMN_GAP) {
            labels.add(MonthLabel(column = column, text = "${anchorMonth}月"))
            lastShownColumn = column
        }
    }
    return labels
}

/**
 * 月份标签行：每个标签的 Box 宽度覆盖「从本标签列到下一标签列」的整段列宽，
 * 这样与下面的格子网格共享同一左起点与列 pitch，横向滑动时 100% 对齐。
 */
@Composable
private fun MonthLabelRow(
    weekGrid: List<List<LocalDate>>,
    labels: List<MonthLabel>,
) {
    if (weekGrid.isEmpty() || labels.isEmpty()) return
    Row(modifier = Modifier.height(MONTH_ROW_HEIGHT)) {
        labels.forEachIndexed { index, label ->
            val nextColumn = if (index + 1 < labels.size) labels[index + 1].column else weekGrid.size
            val spanColumns = (nextColumn - label.column).coerceAtLeast(1)
            // spanColumns 列的宽度：span * (12 + 3) - 3；若后面还有标签再补 3dp 间距。
            val boxWidth = CELL_PITCH * spanColumns.toFloat() - CELL_GAP
            Box(
                modifier = Modifier
                    .width(boxWidth)
                    .height(MONTH_ROW_HEIGHT),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = label.text,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (index < labels.lastIndex) {
                Spacer(modifier = Modifier.width(CELL_GAP))
            }
        }
    }
}

/** 5 档色阶：0 未听/不足 30 秒，1 = [30s, 20min)，2 = [20min, 60min)，3 = [60min, 120min)，4 = >= 120min。 */
private fun heatLevelColor(level: Int, primary: Color, onSurface: Color): Color = when (level) {
    0 -> onSurface.copy(alpha = 0.08f)
    1 -> primary.copy(alpha = 0.25f)
    2 -> primary.copy(alpha = 0.45f)
    3 -> primary.copy(alpha = 0.70f)
    else -> primary
}

/** 今日已听：0 → "0分钟"；(0, 60) 秒 → "<1分钟"；[60, 3600) 秒 → 四舍五入的分钟数；更久 → 时/分格式。 */
private fun formatTodayDurationZh(seconds: Double): String {
    if (seconds.isNaN() || seconds <= 0.0) return "0分钟"
    if (seconds < 60.0) return "<1分钟"
    if (seconds < 3600.0) return "${(seconds / 60.0).roundToInt()}分钟"
    return ListenStatsMath.formatDurationZh(seconds)
}

private fun parseDateOrNull(key: String): LocalDate? = try {
    ListenStatsMath.keyToDate(key)
} catch (e: Exception) {
    null
}

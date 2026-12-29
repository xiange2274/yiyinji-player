package com.yiyinji.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.yiyinji.player.stats.ListenStatsMath
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** 「常听排行」列表条目：一个作品 + 累计收听秒数（由调用方从持久化统计中汇总）。 */
data class WorkListenRank(
    val key: String,
    val title: String,
    val coverUrl: String,
    val seconds: Double,
)

private val HEATMAP_PERIOD_OPTIONS: List<String> = listOf("总", "年", "月", "周")
private val HEATMAP_WEEKDAY_TITLES: List<String> = listOf("一", "二", "三", "四", "五", "六", "日")

// 色阶阈值（秒）：0 = 未听/不足 30 秒，1 = [30s, 20min)，2 = [20min, 60min)，3 = [60min, 120min)，4 = >= 120min。
private const val HEAT_LEVEL_1_SEC = 30.0
private const val HEAT_LEVEL_2_SEC = 20.0 * 60.0
private const val HEAT_LEVEL_3_SEC = 60.0 * 60.0
private const val HEAT_LEVEL_4_SEC = 120.0 * 60.0

/**
 * 「听音频热力图 / 统计」整页。
 *
 * 版式：顶部「统计」大标题 → 周期胶囊（总/年/月/周）→ 日期导航 → 月度总览卡 →
 * 收听热力网格 → 黑底圆角收听月历 → 竖向柱状收听趋势 → 常听排行。
 *
 * 完全无副作用：不读写存储、不发网络请求；只做本地展示与日期切换。
 * 所有配色均取自 [MaterialTheme.colorScheme]，浅色 / 深色主题下自动适配。
 *
 * @param dailySeconds 日期 key（`yyyy-MM-dd`）→ 当天收听秒数。
 * @param workRankings 各作品累计收听秒数（用于「听过的作品」计数与「常听排行」）。
 * @param onClose 关闭统计页。
 */
@Composable
fun HeatmapStatsScreen(
    dailySeconds: Map<String, Double>,
    workRankings: List<WorkListenRank>,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val today = LocalDate.now()
    val currentMonth = remember(today) { YearMonth.from(today) }

    var period by remember { mutableStateOf("月") }
    var monthOffset by remember { mutableIntStateOf(0) }
    var weekOffset by remember { mutableIntStateOf(0) }
    var yearOffset by remember { mutableIntStateOf(0) }
    var selectedKey by remember { mutableStateOf(today.toString()) }

    val thisMonday = remember(today) { today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
    val weekStart = remember(thisMonday, weekOffset) { thisMonday.plusWeeks(weekOffset.toLong()) }
    val weekEnd = remember(weekStart) { weekStart.plusDays(6) }
    val selectedYear = today.year + yearOffset

    // 当前展示的月份：月视图跟随 monthOffset；周视图跟随所选周的周一所在月；
    // 年视图跟随所选年份的当前月；总览固定当月。
    val displayMonth: YearMonth = when (period) {
        "月" -> currentMonth.plusMonths(monthOffset.toLong())
        "周" -> YearMonth.from(weekStart)
        "年" -> YearMonth.of(selectedYear, today.monthValue)
        else -> currentMonth
    }

    // ---------------- 当前周期的区间与汇总（趋势/热力/月历另按展示月计算） ----------------
    val periodStart: LocalDate = when (period) {
        "月" -> displayMonth.atDay(1)
        "周" -> weekStart
        "年" -> LocalDate.of(selectedYear, 1, 1)
        else -> LocalDate.MIN
    }
    val periodEndExclusive: LocalDate = when (period) {
        "月" -> displayMonth.plusMonths(1).atDay(1)
        "周" -> weekStart.plusDays(7)
        "年" -> LocalDate.of(selectedYear + 1, 1, 1)
        else -> today.plusDays(1)
    }
    val periodTotalSec = remember(dailySeconds, periodStart, periodEndExclusive, today) {
        sumDailySeconds(dailySeconds, periodStart, periodEndExclusive, today)
    }
    val listenDays = remember(dailySeconds, periodStart, periodEndExclusive, today) {
        countListenDays(dailySeconds, periodStart, periodEndExclusive, today)
    }
    val prevPeriodTotalSec: Double = remember(dailySeconds, period, displayMonth, weekStart, selectedYear, today) {
        when (period) {
            "月" -> sumDailySeconds(
                dailySeconds,
                displayMonth.minusMonths(1).atDay(1),
                displayMonth.atDay(1),
                today,
            )
            "周" -> sumDailySeconds(dailySeconds, weekStart.minusWeeks(1), weekStart, today)
            "年" -> sumDailySeconds(
                dailySeconds,
                LocalDate.of(selectedYear - 1, 1, 1),
                LocalDate.of(selectedYear, 1, 1),
                today,
            )
            else -> 0.0
        }
    }

    val monthStart = remember(displayMonth) { displayMonth.atDay(1) }
    val monthEndExclusive = remember(displayMonth) { displayMonth.plusMonths(1).atDay(1) }
    val monthTotalSec = remember(dailySeconds, monthStart, monthEndExclusive, today) {
        sumDailySeconds(dailySeconds, monthStart, monthEndExclusive, today)
    }
    val monthListenDays = remember(dailySeconds, monthStart, monthEndExclusive, today) {
        countListenDays(dailySeconds, monthStart, monthEndExclusive, today)
    }

    // 日均分钟 = 周期总分钟 / 周期内已经过去的天数（至少 1，防除零）。
    val elapsedDays: Int = remember(dailySeconds, period, displayMonth, currentMonth, weekOffset, selectedYear, today) {
        when (period) {
            "月" -> if (displayMonth == currentMonth) today.dayOfMonth else displayMonth.lengthOfMonth()
            "周" -> if (weekOffset == 0) today.dayOfWeek.value else 7
            "年" -> if (selectedYear == today.year) today.dayOfYear else if (Year.isLeap(selectedYear.toLong())) 366 else 365
            else -> {
                val earliest = earliestListenedDate(dailySeconds, today)
                if (earliest == null) 1 else (ChronoUnit.DAYS.between(earliest, today) + 1L).toInt().coerceAtLeast(1)
            }
        }
    }
    val avgMinutesPerDay = (periodTotalSec / 60.0 / elapsedDays.coerceAtLeast(1)).roundToInt()

    val streakDays = remember(dailySeconds, today) {
        ListenStatsMath.computeStreakDays(dailySeconds, today)
    }
    val longestStreakDays = remember(dailySeconds, today) {
        computeLongestStreak(dailySeconds, today)
    }
    val listenedWorkCount = workRankings.count { it.seconds.isFinite() && it.seconds > 0.0 }
    val rankedWorks = remember(workRankings) {
        workRankings
            .filter { it.seconds.isFinite() && it.seconds > 0.0 }
            .sortedByDescending { it.seconds }
            .take(10)
    }

    // 选中日期不在当前展示月份时自动回落到本月（当月回到今天，历史月回到 1 日）。
    LaunchedEffect(displayMonth) {
        val selected = parseDateKeyOrNull(selectedKey)
        if (selected == null || YearMonth.from(selected) != displayMonth) {
            selectedKey = if (displayMonth == currentMonth) {
                today.toString()
            } else {
                displayMonth.atDay(1).toString()
            }
        }
    }

    val selectedDate = parseDateKeyOrNull(selectedKey) ?: today
    val selectedSeconds = secondsFor(dailySeconds, selectedKey)
    val selectedText = if (selectedSeconds > 0.0) {
        "${selectedDate.monthValue}月${selectedDate.dayOfMonth}日：收听了 ${formatZhShort(selectedSeconds)}"
    } else {
        "${selectedDate.monthValue}月${selectedDate.dayOfMonth}日：这天还没收听"
    }

    val periodTitle = when (period) {
        "月" -> "当月收听"
        "周" -> "本周收听"
        "年" -> "今年收听"
        else -> "累计收听"
    }
    val periodLabel = when (period) {
        "月" -> "${displayMonth.year}年${displayMonth.monthValue}月"
        "周" -> formatWeekRangeLabel(weekStart, weekEnd, today)
        "年" -> "${selectedYear}年"
        else -> "全部时间累计"
    }
    val compareText: String = if (period == "总") {
        "持续积累每一段陪伴"
    } else {
        val previousLabel = when (period) {
            "月" -> "上月"
            "周" -> "上周"
            else -> "去年"
        }
        val diff = periodTotalSec - prevPeriodTotalSec
        when {
            !diff.isFinite() || abs(diff) < 1.0 -> "与上一周期持平"
            diff > 0.0 -> "比${previousLabel}多 ${formatHM(diff)}"
            else -> "比${previousLabel}少 ${formatHM(-diff)}"
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // ---------------- 顶部标题区 ----------------
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "返回",
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(Modifier.width(2.dp))
            Text(
                text = "统计",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "period-selector") {
                PeriodSelector(
                    period = period,
                    onPeriodChange = { period = it },
                )
            }

            item(key = "period-navigator") {
                if (period == "总") {
                    PeriodNavigator(
                        label = periodLabel,
                        showArrows = false,
                        canGoNext = false,
                        onPrev = {},
                        onNext = {},
                    )
                } else {
                    PeriodNavigator(
                        label = periodLabel,
                        showArrows = true,
                        canGoNext = when (period) {
                            "月" -> monthOffset < 0
                            "周" -> weekOffset < 0
                            else -> yearOffset < 0
                        },
                        onPrev = {
                            when (period) {
                                "月" -> monthOffset -= 1
                                "周" -> weekOffset -= 1
                                "年" -> if (selectedYear > 1970) yearOffset -= 1
                            }
                        },
                        onNext = {
                            when (period) {
                                "月" -> if (monthOffset < 0) monthOffset += 1
                                "周" -> if (weekOffset < 0) weekOffset += 1
                                "年" -> if (yearOffset < 0) yearOffset += 1
                            }
                        },
                    )
                }
            }

            item(key = "overview") {
                OverviewCard(
                    periodTitle = periodTitle,
                    periodTotalSec = periodTotalSec,
                    compareText = compareText,
                    listenDays = listenDays,
                    listenedWorkCount = listenedWorkCount,
                    avgMinutesPerDay = avgMinutesPerDay,
                    streakDays = streakDays,
                    longestStreakDays = longestStreakDays,
                )
            }

            item(key = "heatmap") {
                HeatmapCard(
                    month = displayMonth,
                    dailySeconds = dailySeconds,
                    today = today,
                    selectedKey = selectedKey,
                    monthListenDays = monthListenDays,
                    selectedText = selectedText,
                    onSelectDate = { selectedKey = it },
                )
            }

            item(key = "calendar") {
                ListenCalendarCard(
                    month = displayMonth,
                    dailySeconds = dailySeconds,
                    today = today,
                    selectedKey = selectedKey,
                    monthListenDays = monthListenDays,
                    monthTotalSec = monthTotalSec,
                    onSelectDate = { selectedKey = it },
                )
            }

            item(key = "trend") {
                TrendCard(
                    month = displayMonth,
                    dailySeconds = dailySeconds,
                )
            }

            item(key = "ranking") {
                RankingCard(rankedWorks = rankedWorks)
            }
        }
    }
}

// ------------------------------------------------------------------ 周期胶囊 + 日期导航

@Composable
private fun PeriodSelector(
    period: String,
    onPeriodChange: (String) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HEATMAP_PERIOD_OPTIONS.forEach { option ->
                val selected = option == period
                val pillShape = RoundedCornerShape(19.dp)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .then(if (selected) Modifier.shadow(2.dp, pillShape) else Modifier)
                        .clip(pillShape)
                        .background(
                            if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                        )
                        .clickable { onPeriodChange(option) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = option,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun PeriodNavigator(
    label: String,
    showArrows: Boolean,
    canGoNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (showArrows) {
            IconButton(
                onClick = onPrev,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "上一周期",
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        Row(
            modifier = if (showArrows) Modifier.weight(1f) else Modifier,
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showArrows) {
                Icon(
                    imageVector = Icons.Filled.DateRange,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
            )
        }
        if (showArrows) {
            IconButton(
                onClick = onNext,
                enabled = canGoNext,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "下一周期",
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

// ------------------------------------------------------------------ 卡片 1：周期总览

@Composable
private fun OverviewCard(
    periodTitle: String,
    periodTotalSec: Double,
    compareText: String,
    listenDays: Int,
    listenedWorkCount: Int,
    avgMinutesPerDay: Int,
    streakDays: Int,
    longestStreakDays: Int,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
            Text(
                text = periodTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = formatHM(periodTotalSec),
                style = MaterialTheme.typography.displaySmall.copy(
                    fontSize = 44.sp,
                    lineHeight = 50.sp,
                ),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = compareText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatBlock(
                    value = listenDays.toString(),
                    label = "收听天数",
                    modifier = Modifier.weight(1f),
                )
                StatBlock(
                    value = listenedWorkCount.toString(),
                    label = "听过的作品",
                    modifier = Modifier.weight(1f),
                )
                StatBlock(
                    value = avgMinutesPerDay.toString(),
                    label = "日均分钟",
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "连续收听 $streakDays 天",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "最长 $longestStreakDays 天",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StatBlock(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp, lineHeight = 28.sp),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

// ------------------------------------------------------------------ 卡片 2：收听热力

@Composable
private fun HeatmapCard(
    month: YearMonth,
    dailySeconds: Map<String, Double>,
    today: LocalDate,
    selectedKey: String,
    monthListenDays: Int,
    selectedText: String,
    onSelectDate: (String) -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val cells = remember(month) { buildMonthCells(month) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
            Text(
                text = "收听热力",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${month.year}年${month.monthValue}月 · 收听 $monthListenDays 天",
                style = MaterialTheme.typography.labelSmall,
                color = onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            WeekdayHeader(gap = 6.dp)
            Spacer(Modifier.height(4.dp))

            cells.chunked(7).forEach { week ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    week.forEach { date ->
                        if (date == null) {
                            // 空占位：与真实格子等高，保证 7 列严格对齐。
                            Box(modifier = Modifier.weight(1f).aspectRatio(1f))
                        } else {
                            val key = date.toString()
                            val seconds = secondsFor(dailySeconds, key)
                            val isFuture = date.isAfter(today)
                            val isSelected = key == selectedKey
                            val level = heatLevelOf(seconds)
                            val cellShape = RoundedCornerShape(9.dp)
                            val cellColor = if (isFuture) {
                                onSurface.copy(alpha = 0.03f)
                            } else {
                                heatLevelColor(level, primary, onSurface)
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(cellShape)
                                    .background(cellColor)
                                    .then(
                                        if (isSelected) {
                                            Modifier.border(2.dp, primary, cellShape)
                                        } else {
                                            Modifier
                                        },
                                    )
                                    .clickable(enabled = !isFuture) { onSelectDate(key) },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isSelected) {
                                    // 高色阶格与 primary 边框同色时，用中心小点补充选中态辨识度。
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(if (level >= 3) onPrimary else primary),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
            ) {
                Text("少", style = MaterialTheme.typography.labelSmall, color = onSurfaceVariant)
                Spacer(Modifier.width(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (level in 0..4) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(heatLevelColor(level, primary, onSurface)),
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))
                Text("多", style = MaterialTheme.typography.labelSmall, color = onSurfaceVariant)
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = selectedText,
                style = MaterialTheme.typography.bodySmall,
                color = onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun WeekdayHeader(gap: Dp) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(gap),
    ) {
        HEATMAP_WEEKDAY_TITLES.forEach { title ->
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

// ------------------------------------------------------------------ 卡片 3：收听月历

@Composable
private fun ListenCalendarCard(
    month: YearMonth,
    dailySeconds: Map<String, Double>,
    today: LocalDate,
    selectedKey: String,
    monthListenDays: Int,
    monthTotalSec: Double,
    onSelectDate: (String) -> Unit,
) {
    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val surfaceColor = MaterialTheme.colorScheme.surface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val cells = remember(month) { buildMonthCells(month) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "收听月历",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "$monthListenDays 个收听日 · ${formatHM(monthTotalSec)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = primary,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(8.dp))
            WeekdayHeader(gap = 3.dp)
            Spacer(Modifier.height(2.dp))

            cells.chunked(7).forEach { week ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    week.forEach { date ->
                        if (date == null) {
                            Spacer(modifier = Modifier.weight(1f).aspectRatio(1f))
                        } else {
                            val key = date.toString()
                            val seconds = secondsFor(dailySeconds, key)
                            val isFuture = date.isAfter(today)
                            val hasListen = !isFuture && seconds >= 1.0
                            val isSelected = key == selectedKey
                            val cellShape = RoundedCornerShape(9.dp)
                            if (hasListen) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .clip(cellShape)
                                        .background(onSurface)
                                        .then(
                                            if (isSelected) {
                                                Modifier.border(2.dp, primary, cellShape)
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .clickable { onSelectDate(key) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        Text(
                                            text = date.dayOfMonth.toString(),
                                            color = surfaceColor,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            lineHeight = 12.sp,
                                            maxLines = 1,
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = shortDurTag(seconds),
                                            color = surfaceColor.copy(alpha = 0.9f),
                                            fontSize = 9.sp,
                                            lineHeight = 10.sp,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .clip(cellShape)
                                        .then(
                                            if (isSelected) {
                                                Modifier.background(primary.copy(alpha = 0.14f)).border(1.8.dp, primary, cellShape)
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .clickable(enabled = !isFuture) { onSelectDate(key) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = date.dayOfMonth.toString(),
                                        color = if (isSelected) {
                                            primary
                                        } else if (isFuture) {
                                            onSurfaceVariant.copy(alpha = 0.3f)
                                        } else {
                                            onSurfaceVariant.copy(alpha = 0.75f)
                                        },
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            Text(
                text = "点选日期格子即可查看当天收听时长",
                style = MaterialTheme.typography.labelSmall,
                color = onSurfaceVariant,
            )
        }
    }
}

// ------------------------------------------------------------------ 卡片 4：收听趋势

@Composable
private fun TrendCard(
    month: YearMonth,
    dailySeconds: Map<String, Double>,
) {
    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val dayCount = month.lengthOfMonth()
    val daySeconds = remember(month, dailySeconds) {
        (1..dayCount).map { day -> secondsFor(dailySeconds, month.atDay(day).toString()) }
    }
    val maxSeconds = daySeconds.maxOrNull() ?: 0.0

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
            Text(
                text = "收听趋势",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "当月每日收听时长",
                style = MaterialTheme.typography.labelSmall,
                color = onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp),
            ) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    daySeconds.forEach { seconds ->
                        val ratio = if (maxSeconds > 0.0) {
                            (seconds / maxSeconds).toFloat().coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        val barHeight = 6.dp + 104.dp * ratio
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(barHeight)
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                .background(
                                    if (seconds >= 30.0) {
                                        primary
                                    } else {
                                        onSurface.copy(alpha = 0.08f)
                                    },
                                ),
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                listOf("1", "6", "11", "16", "21", "26", dayCount.toString()).forEach { tick ->
                    Text(
                        text = tick,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "最高 ${formatZhShort(maxSeconds)}",
                style = MaterialTheme.typography.labelSmall,
                color = onSurfaceVariant,
            )
        }
    }
}

// ------------------------------------------------------------------ 卡片 5：常听排行

@Composable
private fun RankingCard(rankedWorks: List<WorkListenRank>) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
            Text(
                text = "常听排行",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "听得最多的音频作品",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))

            if (rankedWorks.isEmpty()) {
                Text(
                    text = "还没有收听记录，去播放一段音频就会自动统计啦",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                )
            } else {
                val topSeconds = rankedWorks.first().seconds.coerceAtLeast(1.0)
                rankedWorks.forEachIndexed { index, rank ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = (index + 1).toString().padStart(2, '0'),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(26.dp),
                        )
                        if (rank.coverUrl.isNotBlank()) {
                            AsyncImage(
                                model = rank.coverUrl,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = rank.title.trim().take(1).ifEmpty { "音" },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = rank.title.ifBlank { "未命名作品" },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(
                                            (rank.seconds / topSeconds).toFloat().coerceIn(0.04f, 1f),
                                        )
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(MaterialTheme.colorScheme.primary),
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = formatHM(rank.seconds),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (index != rankedWorks.lastIndex) {
                        HorizontalDivider(
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                        )
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ 纯计算 / 格式化辅助

/** 构造某月的 7 列月历格子：首行按周一=0 左偏移，末尾补 null 对齐整周。 */
private fun buildMonthCells(month: YearMonth): List<LocalDate?> {
    val leading = month.atDay(1).dayOfWeek.value - 1
    val result = ArrayList<LocalDate?>(42)
    repeat(leading) { result.add(null) }
    for (day in 1..month.lengthOfMonth()) {
        result.add(month.atDay(day))
    }
    while (result.size % 7 != 0) {
        result.add(null)
    }
    return result
}

private fun parseDateKeyOrNull(key: String): LocalDate? = try {
    LocalDate.parse(key)
} catch (e: Exception) {
    null
}

/** 读取某天收听秒数，非法/负值/NaN 统一归零。 */
private fun secondsFor(dailySeconds: Map<String, Double>, key: String): Double {
    val value = dailySeconds[key] ?: return 0.0
    return if (value.isFinite() && value > 0.0) value else 0.0
}

/** 累加 [start, endExclusive) 内、且不晚于 [today] 的收听秒数（忽略无法解析的 key）。 */
private fun sumDailySeconds(
    dailySeconds: Map<String, Double>,
    start: LocalDate,
    endExclusive: LocalDate,
    today: LocalDate,
): Double {
    var total = 0.0
    for ((key, value) in dailySeconds) {
        if (!value.isFinite() || value <= 0.0) continue
        val date = parseDateKeyOrNull(key) ?: continue
        if (date.isBefore(start)) continue
        if (!date.isBefore(endExclusive)) continue
        if (date.isAfter(today)) continue
        total += value
    }
    return total
}

/** 统计 [start, endExclusive) 内有收听（> 0 秒）且不晚于 [today] 的天数。 */
private fun countListenDays(
    dailySeconds: Map<String, Double>,
    start: LocalDate,
    endExclusive: LocalDate,
    today: LocalDate,
): Int {
    var days = 0
    for ((key, value) in dailySeconds) {
        if (!value.isFinite() || value <= 0.0) continue
        val date = parseDateKeyOrNull(key) ?: continue
        if (date.isBefore(start)) continue
        if (!date.isBefore(endExclusive)) continue
        if (date.isAfter(today)) continue
        days += 1
    }
    return days
}

/** 历史最早有收听的日期（用于「总」周期的日均分钟分母）。 */
private fun earliestListenedDate(dailySeconds: Map<String, Double>, today: LocalDate): LocalDate? =
    dailySeconds.entries
        .asSequence()
        .filter { it.value.isFinite() && it.value > 0.0 }
        .mapNotNull { parseDateKeyOrNull(it.key) }
        .filter { !it.isAfter(today) }
        .minOrNull()

/** 全部历史里最长连续收听天数：有效日期升序，相邻恰好差 1 天则连击 +1。 */
private fun computeLongestStreak(dailySeconds: Map<String, Double>, today: LocalDate): Int {
    val dates = dailySeconds.entries
        .asSequence()
        .filter { it.value.isFinite() && it.value > 0.0 }
        .mapNotNull { parseDateKeyOrNull(it.key) }
        .filter { !it.isAfter(today) }
        .distinct()
        .sorted()
        .toList()
    if (dates.isEmpty()) return 0
    var best = 1
    var current = 1
    for (i in 1 until dates.size) {
        current = if (ChronoUnit.DAYS.between(dates[i - 1], dates[i]) == 1L) current + 1 else 1
        if (current > best) best = current
    }
    return best
}

/** 5 档色阶：0 = <30s，1 = <20min，2 = <60min，3 = <120min，4 = >=120min。 */
private fun heatLevelOf(seconds: Double): Int = when {
    !seconds.isFinite() || seconds < HEAT_LEVEL_1_SEC -> 0
    seconds < HEAT_LEVEL_2_SEC -> 1
    seconds < HEAT_LEVEL_3_SEC -> 2
    seconds < HEAT_LEVEL_4_SEC -> 3
    else -> 4
}

private fun heatLevelColor(level: Int, primary: Color, onSurface: Color): Color = when (level) {
    0 -> onSurface.copy(alpha = 0.06f)
    1 -> primary.copy(alpha = 0.22f)
    2 -> primary.copy(alpha = 0.42f)
    3 -> primary.copy(alpha = 0.66f)
    else -> primary
}

/** 大号时长：`18h39m`、`2h05m`；不足 1 小时显示 `39m`，0 显示 `0m`。 */
private fun formatHM(seconds: Double): String {
    if (!seconds.isFinite() || seconds <= 0.0) return "0m"
    val totalMinutes = (seconds / 60.0).toInt()
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours > 0) {
        "${hours}h${minutes.toString().padStart(2, '0')}m"
    } else {
        "${minutes}m"
    }
}

/** 中文短时长：`不足1分钟` / `25分钟` / `1小时36分` / `2小时`。 */
private fun formatZhShort(seconds: Double): String {
    if (!seconds.isFinite() || seconds <= 0.0) return "0分钟"
    if (seconds < 60.0) return "不足1分钟"
    val totalMinutes = (seconds / 60.0).toInt()
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours <= 0 -> "${minutes}分钟"
        minutes == 0 -> "${hours}小时"
        else -> "${hours}小时${minutes}分"
    }
}

/**
 * 月历黑底格子里的极短时长标签：<60 分钟 → `39分`；<10 小时 → `4h22m`；
 * 超过 5 个字符或 ≥10 小时 → `4.4h` 这类紧凑写法，保证 7 列窄格内不折行、不溢出。
 */
private fun shortDurTag(seconds: Double): String {
    if (!seconds.isFinite() || seconds < 3600.0) {
        val minutes = (seconds / 60.0).toInt().coerceAtLeast(1)
        return "${minutes}分"
    }
    val hours = seconds / 3600.0
    if (hours < 10.0) {
        val totalMinutes = (seconds / 60.0).roundToInt()
        val h = totalMinutes / 60
        val m = totalMinutes % 60
        val tag = "${h}h${m}m"
        if (tag.length <= 5) return tag
    }
    return String.format(Locale.US, "%.1fh", hours)
}

/** 周视图日期区间文本；跨年/非当年时带上年份，其它时候用紧凑的 `12月21日 - 12月27日`。 */
private fun formatWeekRangeLabel(start: LocalDate, end: LocalDate, today: LocalDate): String {
    return when {
        start.year == end.year && start.year == today.year ->
            "${start.monthValue}月${start.dayOfMonth}日 - ${end.monthValue}月${end.dayOfMonth}日"
        start.year == end.year ->
            "${start.year}年${start.monthValue}月${start.dayOfMonth}日 - ${end.monthValue}月${end.dayOfMonth}日"
        else ->
            "${start.year}年${start.monthValue}月${start.dayOfMonth}日 - ${end.year}年${end.monthValue}月${end.dayOfMonth}日"
    }
}

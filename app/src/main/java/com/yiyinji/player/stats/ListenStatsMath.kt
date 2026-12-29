package com.yiyinji.player.stats

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * 收听时长统计的纯逻辑工具：不引用任何 android.* 类，可直接在 JVM 单测中运行。
 *
 * 约定：
 * - 日期 key 使用 `"yyyy-MM-dd"`（本地日期，无时区信息）。
 * - 时长值单位为秒（Double）。
 * - 周网格按周一到周日排列，最后一列是 [today] 所在的一周。
 */
object ListenStatsMath {

    /** 日期 key 的格式模式，与 [dateToKey] 输出一致。 */
    const val DATE_PATTERN: String = "yyyy-MM-dd"

    private const val SECONDS_PER_MINUTE = 60.0
    private const val SECONDS_PER_HOUR = 3600.0

    /** 色阶阈值（秒）：0 = 未听，1 = [30, 1200)，2 = [1200, 3600)，3 = [3600, 7200)，4 = >= 7200。 */
    private const val LEVEL_ONE_MIN_SECONDS = 30.0
    private const val LEVEL_TWO_MIN_SECONDS = 20.0 * 60.0
    private const val LEVEL_THREE_MIN_SECONDS = 60.0 * 60.0
    private const val LEVEL_FOUR_MIN_SECONDS = 120.0 * 60.0

    /**
     * 构建规整的周网格：返回 [weekCount] 列，每列固定 7 个日期（周一到周日）。
     *
     * 最后一列是 [today] 所在的一周（周一到周日），第一列往前推 `weekCount - 1` 周。
     * [today] 之后的日期仍然作为日期对象保留在最后一列里（由 UI 决定画成未来格且不可点击）。
     * `weekCount <= 0` 时返回空列表。
     */
    fun buildWeekGrid(today: LocalDate, weekCount: Int): List<List<LocalDate>> {
        if (weekCount <= 0) return emptyList()
        val thisMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return (0 until weekCount).map { column ->
            val columnMonday = thisMonday.minusWeeks((weekCount - 1 - column).toLong())
            (0 until 7).map { dayOffset -> columnMonday.plusDays(dayOffset.toLong()) }
        }
    }

    /**
     * 把某天收听秒数映射到 5 档色阶（0..4）：
     * `< 30s` → 0；`< 20 分钟` → 1；`< 60 分钟` → 2；`< 120 分钟` → 3；其余 → 4。
     * 负数与 NaN 归为 0（不构成收听）。
     */
    fun levelForSeconds(seconds: Double): Int = when {
        seconds.isNaN() || seconds < LEVEL_ONE_MIN_SECONDS -> 0
        seconds < LEVEL_TWO_MIN_SECONDS -> 1
        seconds < LEVEL_THREE_MIN_SECONDS -> 2
        seconds < LEVEL_FOUR_MIN_SECONDS -> 3
        else -> 4
    }

    /**
     * 计算截至 [today] 的连续收听天数。
     *
     * 从 [today] 开始：若今天已听（> 0 秒），往前逐日统计连续非零天数；
     * 若今天还没听，则从昨天开始统计（当天未结束不打断连击）；
     * 今天、昨天都没听则返回 0。只统计连续区间，中间断一天即停止。
     */
    fun computeStreakDays(dailySeconds: Map<String, Double>, today: LocalDate): Int {
        var cursor = today
        if (!hasListened(dailySeconds, cursor)) {
            cursor = today.minusDays(1)
            if (!hasListened(dailySeconds, cursor)) return 0
        }
        var streak = 0
        while (hasListened(dailySeconds, cursor)) {
            streak += 1
            cursor = cursor.minusDays(1)
        }
        return streak
    }

    /** 把 [LocalDate] 格式化为 `"yyyy-MM-dd"` 日期 key（带前导零，不受系统 Locale 影响）。 */
    fun dateToKey(date: LocalDate): String =
        String.format(Locale.US, "%04d-%02d-%02d", date.year, date.monthValue, date.dayOfMonth)

    /** 把 `"yyyy-MM-dd"` 日期 key 解析回 [LocalDate]；格式非法时抛 [DateTimeParseException]。 */
    fun keyToDate(key: String): LocalDate = LocalDate.parse(key, DateTimeFormatter.ISO_LOCAL_DATE)

    /**
     * 时长中文格式化：
     * - `<= 0`（含 NaN）→ `"0分钟"`
     * - `< 60` → `"不足1分钟"`
     * - `< 3600` → `"N分钟"`（向下取整）
     * - `>= 3600` → `"H小时"` 或 `"H小时M分"`
     */
    fun formatDurationZh(seconds: Double): String {
        if (seconds.isNaN() || seconds <= 0.0) return "0分钟"
        if (seconds < SECONDS_PER_MINUTE) return "不足1分钟"
        if (seconds < SECONDS_PER_HOUR) return "${(seconds / SECONDS_PER_MINUTE).toInt()}分钟"
        val hours = (seconds / SECONDS_PER_HOUR).toInt()
        val minutes = ((seconds - hours * SECONDS_PER_HOUR) / SECONDS_PER_MINUTE).toInt()
        return if (minutes == 0) "${hours}小时" else "${hours}小时${minutes}分"
    }

    /**
     * 累计收听秒数。
     *
     * @param uptoDate 为 null 时统计 [dailySeconds] 中全部值；
     *   非 null 时只累加能解析为日期且 `<= uptoDate` 的 key 对应的秒数（非法 key 忽略）。
     */
    fun computeTotalSeconds(dailySeconds: Map<String, Double>, uptoDate: LocalDate? = null): Double {
        if (uptoDate == null) {
            var total = 0.0
            for (value in dailySeconds.values) total += value
            return total
        }
        var total = 0.0
        for ((key, value) in dailySeconds) {
            val date = try {
                keyToDate(key)
            } catch (e: DateTimeParseException) {
                null
            }
            if (date != null && !date.isAfter(uptoDate)) total += value
        }
        return total
    }

    /** 统计累计秒数 `>= minSeconds` 的天数；默认满 60 秒（1 分钟）算活跃一天。 */
    fun computeActiveDays(dailySeconds: Map<String, Double>, minSeconds: Double = 60.0): Int =
        dailySeconds.values.count { it >= minSeconds }

    private fun hasListened(dailySeconds: Map<String, Double>, date: LocalDate): Boolean {
        val seconds = dailySeconds[dateToKey(date)] ?: return false
        return seconds > 0.0
    }
}

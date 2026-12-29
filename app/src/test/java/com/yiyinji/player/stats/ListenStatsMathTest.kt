package com.yiyinji.player.stats

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [ListenStatsMath] 的纯 JVM JUnit4 单元测试（不碰任何 Android 类）。
 *
 * 覆盖：周网格形状/周一起始/跨年周/未来日期保留、色阶阈值、
 * 连续收听（今天已听、今天未听宽限到昨天、断签、跨年）、日期 key 往返与前导零、
 * 时长中文格式化各档位、累计时长过滤、活跃天数阈值。
 */
class ListenStatsMathTest {

    private fun date(text: String): LocalDate = LocalDate.parse(text)

    private fun assertClose(expected: Double, actual: Double, delta: Double = 1e-9) {
        assertEquals(expected, actual, delta)
    }

    // 1. buildWeekGrid：列数、每列 7 天、周一开头周日结尾，最后一列即今天所在周。
    @Test
    fun buildWeekGrid_columnsRows_andMondayToSundayOrder() {
        val today = date("2026-12-25") // 周五
        val grid = ListenStatsMath.buildWeekGrid(today, 26)

        assertEquals(26, grid.size)
        assertTrue(grid.all { it.size == 7 })
        for (week in grid) {
            assertEquals(DayOfWeek.MONDAY, week.first().dayOfWeek)
            assertEquals(DayOfWeek.SUNDAY, week.last().dayOfWeek)
            for (i in 1 until week.size) {
                assertEquals(week[i - 1].plusDays(1), week[i])
            }
        }

        // 最后一列 = 2026-12-21(周一) ~ 2026-12-27(周日)，今天在周五位置
        val lastWeek = grid.last()
        assertEquals(date("2026-12-21"), lastWeek.first())
        assertEquals(date("2026-12-27"), lastWeek.last())
        assertEquals(today, lastWeek[4])
        // 26 周的第一列周一 = 今天所在周一往前 25 周 = 2026-06-29
        assertEquals(date("2026-06-29"), grid.first().first())
    }

    // 2. 未来日期仍保留在最后一列（矩形网格），今天之前的周不含未来日期。
    @Test
    fun buildWeekGrid_keepsFutureDatesInLastColumn() {
        val today = date("2026-12-25")
        val grid = ListenStatsMath.buildWeekGrid(today, 12)
        val lastWeek = grid.last()

        assertEquals(date("2026-12-26"), lastWeek[5])
        assertEquals(date("2026-12-27"), lastWeek[6])
        assertTrue(lastWeek[5].isAfter(today))
        assertTrue(lastWeek[6].isAfter(today))
        assertTrue(grid.dropLast(1).flatten().none { it.isAfter(today) })
        assertTrue(grid.flatten().contains(today))
    }

    // 3. 跨年周：今天为 2026-01-01（周四）时，最后一列从 2025-12-29 到 2026-01-04。
    @Test
    fun buildWeekGrid_crossesYearBoundary() {
        val today = date("2026-01-01")
        val grid = ListenStatsMath.buildWeekGrid(today, 2)

        assertEquals(2, grid.size)
        assertEquals(
            listOf(
                date("2025-12-22"), date("2025-12-23"), date("2025-12-24"), date("2025-12-25"),
                date("2025-12-26"), date("2025-12-27"), date("2025-12-28"),
            ),
            grid[0],
        )
        assertEquals(
            listOf(
                date("2025-12-29"), date("2025-12-30"), date("2025-12-31"), date("2026-01-01"),
                date("2026-01-02"), date("2026-01-03"), date("2026-01-04"),
            ),
            grid[1],
        )
        assertEquals(today, grid.last()[3])
    }

    // 4. 53 周（1 年）列数/总数/首列；相邻列相差 7 天；非正周数返回空；1 周只有最后一列。
    @Test
    fun buildWeekGrid_fiftyThreeWeeks_andInvalidWeekCounts() {
        val today = date("2026-12-25")
        val grid = ListenStatsMath.buildWeekGrid(today, 53)

        assertEquals(53, grid.size)
        assertEquals(371, grid.sumOf { it.size })
        assertEquals(date("2025-12-22"), grid.first().first())
        assertEquals(date("2026-12-27"), grid.last().last())
        for (i in 1 until grid.size) {
            assertEquals(7L, ChronoUnit.DAYS.between(grid[i - 1].first(), grid[i].first()))
        }

        assertTrue(ListenStatsMath.buildWeekGrid(today, 0).isEmpty())
        assertTrue(ListenStatsMath.buildWeekGrid(today, -3).isEmpty())
        val oneWeek = ListenStatsMath.buildWeekGrid(today, 1)
        assertEquals(1, oneWeek.size)
        assertEquals(date("2026-12-21"), oneWeek[0].first())
        assertEquals(date("2026-12-27"), oneWeek[0].last())
    }

    // 5. 今天为周日/周一时都正确归入「周一到周日」的所在周。
    @Test
    fun buildWeekGrid_sundayAndMondayBoundaries() {
        val sunday = date("2026-12-27")
        val sundayGrid = ListenStatsMath.buildWeekGrid(sunday, 1)
        assertEquals(date("2026-12-21"), sundayGrid[0].first())
        assertEquals(sunday, sundayGrid[0].last())

        val monday = date("2026-12-21")
        val mondayGrid = ListenStatsMath.buildWeekGrid(monday, 1)
        assertEquals(monday, mondayGrid[0].first())
        assertEquals(date("2026-12-27"), mondayGrid[0].last())
    }

    // 6. levelForSeconds 各边界：30s / 20min / 60min / 120min。
    @Test
    fun levelForSeconds_thresholds() {
        assertEquals(0, ListenStatsMath.levelForSeconds(0.0))
        assertEquals(0, ListenStatsMath.levelForSeconds(29.9))
        assertEquals(0, ListenStatsMath.levelForSeconds(-10.0))
        assertEquals(0, ListenStatsMath.levelForSeconds(Double.NaN))
        assertEquals(1, ListenStatsMath.levelForSeconds(30.0))
        assertEquals(1, ListenStatsMath.levelForSeconds(1199.9))
        assertEquals(2, ListenStatsMath.levelForSeconds(1200.0))
        assertEquals(2, ListenStatsMath.levelForSeconds(3599.9))
        assertEquals(3, ListenStatsMath.levelForSeconds(3600.0))
        assertEquals(3, ListenStatsMath.levelForSeconds(7199.9))
        assertEquals(4, ListenStatsMath.levelForSeconds(7200.0))
        assertEquals(4, ListenStatsMath.levelForSeconds(43200.0))
    }

    // 7. 连续收听：今天已听，从今天往前数连续非零天数；中间断一天即停。
    @Test
    fun computeStreakDays_todayListened_countsConsecutiveDays() {
        val today = date("2026-12-25")
        val data = mapOf(
            "2026-12-25" to 120.0,
            "2026-12-24" to 61.0,
            "2026-12-23" to 5.0,
            "2026-12-21" to 300.0, // 22 日断签
        )
        assertEquals(3, ListenStatsMath.computeStreakDays(data, today))
    }

    // 8. 今天还没听但昨天已听：不打断连击（宽限到当天结束）；昨天为 0 不算收听。
    @Test
    fun computeStreakDays_todayMissing_graceUntilYesterday() {
        val today = date("2026-12-25")
        val data = mapOf(
            "2026-12-24" to 90.0,
            "2026-12-23" to 30.0,
            "2026-12-22" to 1.0,
        )
        assertEquals(3, ListenStatsMath.computeStreakDays(data, today))

        val zeroYesterday = mapOf("2026-12-24" to 0.0, "2026-12-23" to 100.0)
        assertEquals(0, ListenStatsMath.computeStreakDays(zeroYesterday, today))
    }

    // 9. 中间断一天即截断 / 空数据 / 仅今天 / 仅昨天。
    @Test
    fun computeStreakDays_gapBreaksAndSimpleCases() {
        val today = date("2026-12-25")
        assertEquals(0, ListenStatsMath.computeStreakDays(emptyMap(), today))
        assertEquals(0, ListenStatsMath.computeStreakDays(mapOf("2026-12-20" to 100.0), today))
        assertEquals(1, ListenStatsMath.computeStreakDays(mapOf("2026-12-25" to 1.0), today))
        assertEquals(1, ListenStatsMath.computeStreakDays(mapOf("2026-12-24" to 1.0), today))
        assertEquals(
            2,
            ListenStatsMath.computeStreakDays(
                mapOf("2026-12-25" to 1.0, "2026-12-24" to 1.0, "2026-12-22" to 1.0),
                today,
            ),
        )
        assertEquals(
            2,
            ListenStatsMath.computeStreakDays(
                mapOf("2026-12-24" to 1.0, "2026-12-23" to 1.0, "2026-12-21" to 1.0),
                today,
            ),
        )
    }

    // 10. 跨年连续收听：从 2026-01-01 一路往前数到 2025-12-29；去掉今天后从昨天起算。
    @Test
    fun computeStreakDays_crossYearBoundary() {
        val today = date("2026-01-01")
        val data = mapOf(
            "2026-01-01" to 10.0,
            "2025-12-31" to 20.0,
            "2025-12-30" to 30.0,
            "2025-12-29" to 40.0,
        )
        assertEquals(4, ListenStatsMath.computeStreakDays(data, today))
        assertEquals(3, ListenStatsMath.computeStreakDays(data - "2026-01-01", today))
    }

    // 11. 跨月连续；今天的 0 / 负数不算收听。
    @Test
    fun computeStreakDays_crossMonth_andNonPositiveToday() {
        val today = date("2026-12-02")
        val data = mapOf(
            "2026-12-02" to 1.0,
            "2026-12-01" to 1.0,
            "2026-11-30" to 1.0,
            "2026-11-29" to 0.0,
        )
        assertEquals(3, ListenStatsMath.computeStreakDays(data, today))
        assertEquals(0, ListenStatsMath.computeStreakDays(mapOf("2026-12-02" to 0.0), today))
        assertEquals(0, ListenStatsMath.computeStreakDays(mapOf("2026-12-02" to -5.0), today))
    }

    // 12. dateToKey 前导零、DATE_PATTERN、keyToDate 往返。
    @Test
    fun dateKey_roundTripAndLeadingZeros() {
        assertEquals("2026-01-05", ListenStatsMath.dateToKey(date("2026-01-05")))
        assertEquals("2026-12-25", ListenStatsMath.dateToKey(date("2026-12-25")))
        assertEquals("2024-02-29", ListenStatsMath.dateToKey(date("2024-02-29")))
        assertEquals("0099-01-02", ListenStatsMath.dateToKey(LocalDate.of(99, 1, 2)))
        assertEquals("2026-01-05", ListenStatsMath.dateToKey(LocalDate.of(2026, 1, 5)))

        assertEquals(date("2026-01-05"), ListenStatsMath.keyToDate("2026-01-05"))
        assertEquals(date("2024-02-29"), ListenStatsMath.keyToDate("2024-02-29"))
        assertEquals(
            date("2026-12-25"),
            ListenStatsMath.keyToDate(ListenStatsMath.dateToKey(date("2026-12-25"))),
        )
        assertEquals("yyyy-MM-dd", ListenStatsMath.DATE_PATTERN)
    }

    // 13. formatDurationZh 各档位：0 / 不足 1 分钟 / 分钟 / 整小时 / 小时+分钟。
    @Test
    fun formatDurationZh_tiersAndHours() {
        assertEquals("0分钟", ListenStatsMath.formatDurationZh(0.0))
        assertEquals("0分钟", ListenStatsMath.formatDurationZh(-5.0))
        assertEquals("0分钟", ListenStatsMath.formatDurationZh(Double.NaN))
        assertEquals("不足1分钟", ListenStatsMath.formatDurationZh(0.5))
        assertEquals("不足1分钟", ListenStatsMath.formatDurationZh(59.9))
        assertEquals("1分钟", ListenStatsMath.formatDurationZh(60.0))
        assertEquals("59分钟", ListenStatsMath.formatDurationZh(3599.0))
        assertEquals("1小时", ListenStatsMath.formatDurationZh(3600.0))
        assertEquals("1小时", ListenStatsMath.formatDurationZh(3659.0))
        assertEquals("1小时1分", ListenStatsMath.formatDurationZh(3660.0))
        assertEquals("1小时59分", ListenStatsMath.formatDurationZh(7199.0))
        assertEquals("2小时", ListenStatsMath.formatDurationZh(7200.0))
        assertEquals("2小时3分", ListenStatsMath.formatDurationZh(7380.0))
        assertEquals(
            "128小时30分",
            ListenStatsMath.formatDurationZh(128.0 * 3600.0 + 30.0 * 60.0),
        )
    }

    // 14. formatDurationZh 向下取整到分钟，不四舍五入。
    @Test
    fun formatDurationZh_floorsPartialMinutes() {
        assertEquals("1分钟", ListenStatsMath.formatDurationZh(119.9))
        assertEquals("59分钟", ListenStatsMath.formatDurationZh(3599.9))
        assertEquals("1小时", ListenStatsMath.formatDurationZh(3659.9))
        assertEquals("1小时30分", ListenStatsMath.formatDurationZh(5400.0))
    }

    // 15. computeTotalSeconds：默认统计全部；uptoDate 只统计 <= 当天的 key（含当天边界）。
    @Test
    fun computeTotalSeconds_sumsAllOrUpToDate() {
        val data = mapOf(
            "2026-12-23" to 60.0,
            "2026-12-24" to 120.5,
            "2026-12-25" to 180.25,
        )
        assertClose(360.75, ListenStatsMath.computeTotalSeconds(data))
        assertClose(360.75, ListenStatsMath.computeTotalSeconds(data, date("2026-12-25")))
        assertClose(180.5, ListenStatsMath.computeTotalSeconds(data, date("2026-12-24")))
        assertClose(60.0, ListenStatsMath.computeTotalSeconds(data, date("2026-12-23")))
        assertClose(0.0, ListenStatsMath.computeTotalSeconds(data, date("2026-12-22")))
        assertClose(0.0, ListenStatsMath.computeTotalSeconds(emptyMap()))
        assertClose(0.0, ListenStatsMath.computeTotalSeconds(emptyMap(), date("2026-12-25")))
    }

    // 16. computeTotalSeconds：uptoDate 非空时忽略非法 key 不崩溃；null 时按「全部」求和。
    @Test
    fun computeTotalSeconds_ignoresMalformedKeysWhenFiltering() {
        val data = mapOf(
            "2026-12-24" to 10.0,
            "2026-12-25" to 20.0,
            "not-a-date" to 5.0,
        )
        assertClose(30.0, ListenStatsMath.computeTotalSeconds(data, date("2026-12-31")))
        assertClose(35.0, ListenStatsMath.computeTotalSeconds(data))
    }

    // 17. computeActiveDays：默认满 60 秒算活跃一天，支持自定义阈值。
    @Test
    fun computeActiveDays_defaultAndCustomThreshold() {
        val data = mapOf(
            "2026-12-20" to 0.0,
            "2026-12-21" to 30.0,
            "2026-12-22" to 59.9,
            "2026-12-23" to 60.0,
            "2026-12-24" to 61.0,
            "2026-12-25" to 3600.0,
        )
        assertEquals(3, ListenStatsMath.computeActiveDays(data))
        assertEquals(4, ListenStatsMath.computeActiveDays(data, minSeconds = 59.9))
        assertEquals(2, ListenStatsMath.computeActiveDays(data, minSeconds = 61.0))
        assertEquals(0, ListenStatsMath.computeActiveDays(emptyMap()))
        // 默认阈值就是 60 秒
        assertEquals(
            ListenStatsMath.computeActiveDays(data, 60.0),
            ListenStatsMath.computeActiveDays(data),
        )
    }

    // 18. 周网格日期连续递增、不重复；跨年时 Dec -> Jan 仍严格 +1 天。
    @Test
    fun buildWeekGrid_datesAreStrictlyIncrementingAcrossYear() {
        val today = date("2026-01-01")
        val grid = ListenStatsMath.buildWeekGrid(today, 5)
        val flat = grid.flatten()
        assertEquals(35, flat.size)
        for (i in 1 until flat.size) {
            assertEquals(flat[i - 1].plusDays(1), flat[i])
            assertEquals(1L, ChronoUnit.DAYS.between(flat[i - 1], flat[i]))
        }
        assertEquals(date("2025-12-01"), flat.first())
        assertEquals(date("2026-01-04"), flat.last())
        assertFalse(flat.contains(date("2025-11-30")))
        assertTrue(flat.contains(date("2025-12-21")))
        assertTrue(flat.contains(date("2025-12-22")))
        assertTrue(flat.contains(date("2026-01-04")))
    }
}

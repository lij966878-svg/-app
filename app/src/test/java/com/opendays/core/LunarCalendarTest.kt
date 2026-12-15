package com.opendays.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

/**
 * LunarCalendar 测试 —— 对应原版 d84（LunarCalendar）。
 *
 * 对照值来自公开历法数据，并已用 tools/verify_lunar.py 交叉验证。
 */
class LunarCalendarTest {

    private fun solar(year: Int, month: Int, day: Int): Calendar =
        GregorianCalendar(year, month - 1, day).apply { DateHelper.zeroTime(this) }

    private fun assertLunar(
        solarYear: Int, solarMonth: Int, solarDay: Int,
        lunarYear: Int, lunarMonth: Int, lunarDay: Int, leap: Boolean
    ) {
        val l = LunarCalendar.from(solar(solarYear, solarMonth, solarDay))
        val label = "$solarYear-$solarMonth-$solarDay → ${l.year}年${l.monthName()}${l.dayName()}"
        assertEquals("$label 年不符", lunarYear, l.year)
        assertEquals("$label 月不符", lunarMonth, l.month)
        assertEquals("$label 日不符", lunarDay, l.day)
        assertEquals("$label 闰月标记不符", leap, l.isLeapMonth)
    }

    // ---------------------------------------------------------------
    // 闰月识别
    // ---------------------------------------------------------------

    @Test
    fun `闰月识别`() {
        assertEquals("2023 年应闰二月", 2, LunarCalendar.leapMonth(2023))
        assertEquals("2020 年应闰四月", 4, LunarCalendar.leapMonth(2020))
        assertEquals("2017 年应闰六月", 6, LunarCalendar.leapMonth(2017))
        assertEquals("2024 年应无闰月", 0, LunarCalendar.leapMonth(2024))
        assertEquals("2025 年应闰六月", 6, LunarCalendar.leapMonth(2025))
    }

    @Test
    fun `年度天数`() {
        assertEquals("2023 年含闰月应 384 天", 384, LunarCalendar.yearDays(2023))
        assertEquals("2024 年应 354 天", 354, LunarCalendar.yearDays(2024))
        assertEquals("2020 年含闰月应 384 天", 384, LunarCalendar.yearDays(2020))
        assertEquals("2021 年应 354 天", 354, LunarCalendar.yearDays(2021))
    }

    // ---------------------------------------------------------------
    // 春节（农历正月初一）
    // ---------------------------------------------------------------

    @Test
    fun `春节对照`() {
        assertLunar(2019, 2, 5, 2019, 1, 1, false)
        assertLunar(2020, 1, 25, 2020, 1, 1, false)
        assertLunar(2021, 2, 12, 2021, 1, 1, false)
        assertLunar(2022, 2, 1, 2022, 1, 1, false)
        assertLunar(2023, 1, 22, 2023, 1, 1, false)
        assertLunar(2024, 2, 10, 2024, 1, 1, false)
        assertLunar(2025, 1, 29, 2025, 1, 1, false)
        assertLunar(2026, 2, 17, 2026, 1, 1, false)
    }

    // ---------------------------------------------------------------
    // 中秋（八月十五）
    // ---------------------------------------------------------------

    @Test
    fun `中秋对照`() {
        assertLunar(2022, 9, 10, 2022, 8, 15, false)
        assertLunar(2023, 9, 29, 2023, 8, 15, false)
        assertLunar(2024, 9, 17, 2024, 8, 15, false)
        assertLunar(2025, 10, 6, 2025, 8, 15, false)
    }

    // ---------------------------------------------------------------
    // 端午（五月初五）
    // ---------------------------------------------------------------

    @Test
    fun `端午对照`() {
        assertLunar(2023, 6, 22, 2023, 5, 5, false)
        assertLunar(2024, 6, 10, 2024, 5, 5, false)
        assertLunar(2025, 5, 31, 2025, 5, 5, false)
    }

    // ---------------------------------------------------------------
    // 闰月日期
    // ---------------------------------------------------------------

    @Test
    fun `闰二月十五`() {
        assertLunar(2023, 4, 5, 2023, 2, 15, true)
    }

    // ---------------------------------------------------------------
    // 干支
    // ---------------------------------------------------------------

    @Test
    fun `干支纪年`() {
        assertEquals("甲辰", LunarCalendar.from(solar(2024, 6, 1)).ganZhi())
        assertEquals("乙巳", LunarCalendar.from(solar(2025, 6, 1)).ganZhi())
    }

    // ---------------------------------------------------------------
    // 往返
    // ---------------------------------------------------------------

    @Test
    fun `公历农历往返一致`() {
        val samples = listOf(
            solar(2020, 3, 15), solar(2021, 7, 4), solar(2022, 11, 20),
            solar(2023, 5, 1), solar(2024, 12, 31), solar(2025, 8, 8),
            solar(2026, 1, 1), solar(2027, 6, 15), solar(2028, 2, 29),
            solar(2029, 10, 10)
        )
        samples.forEach { date ->
            val lunar = LunarCalendar.from(date)
            val back = lunar.toCalendar()
            assertEquals(
                "往返不一致：${DateHelper.format(date, DateHelper.DateStyle.ISO_DASH)}",
                DateHelper.daysBetween(back, date), 0L
            )
        }
    }

    // ---------------------------------------------------------------
    // 边界
    // ---------------------------------------------------------------

    @Test
    fun `基准日正确`() {
        val l = LunarCalendar.from(solar(1900, 1, 31))
        assertEquals(1900, l.year)
        assertEquals(1, l.month)
        assertEquals(1, l.day)
    }

    @Test
    fun `上下界不越界`() {
        val early = LunarCalendar.from(solar(1900, 1, 1))
        assertTrue(early.year >= 1900)

        val late = LunarCalendar.from(solar(2099, 12, 31))
        assertTrue(late.year in 1900..2099)
        assertTrue(late.month in 1..12)
        assertTrue(late.day in 1..30)
    }

    @Test
    fun `月名与日名`() {
        assertEquals("正月", LunarCalendar.from(solar(2024, 2, 10)).monthName())
        assertEquals("初一", LunarCalendar.from(solar(2024, 2, 10)).dayName())
        assertNotEquals("", LunarCalendar.from(solar(2024, 2, 10)).fullText())
    }

    @Test
    fun `每月天数在合理范围`() {
        // 抽查 2024 全年 12 个月
        for (m in 1..12) {
            val len = LunarCalendar.monthLen(2024, m, false)
            assertTrue("2024 年第 $m 个月天数异常：$len", len == 29 || len == 30)
        }
    }
}

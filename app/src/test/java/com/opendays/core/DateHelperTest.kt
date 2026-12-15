package com.opendays.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone

/**
 * DateHelper 测试。
 *
 * 对应原版 com.clover.daysmatter.nv1（DateHelper）。
 */
class DateHelperTest {

    private fun cal(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0): Calendar =
        GregorianCalendar(year, month - 1, day, hour, minute, 0).apply {
            set(Calendar.MILLISECOND, 0)
        }

    // ---------------------------------------------------------------
    // daysBetween
    // ---------------------------------------------------------------

    @Test
    fun `同一天返回0`() {
        val a = cal(2026, 3, 15, 9, 30)
        val b = cal(2026, 3, 15, 18, 45)
        assertEquals("同一天不同时刻应得 0", 0L, DateHelper.daysBetween(a, b))
    }

    @Test
    fun `相邻两天返回1`() {
        assertEquals(1L, DateHelper.daysBetween(cal(2026, 3, 15), cal(2026, 3, 16)))
    }

    @Test
    fun `跨月正确`() {
        assertEquals(17L, DateHelper.daysBetween(cal(2026, 1, 31), cal(2026, 2, 17)))
    }

    @Test
    fun `跨年正确`() {
        assertEquals(366L, DateHelper.daysBetween(cal(2024, 1, 1), cal(2025, 1, 1)))
    }

    /**
     * 原版核心细节：必须先归零到 0 点再相减。
     * 这条用例验证「今天 23:59」到「明天 00:01」应得 1 而不是 0。
     */
    @Test
    fun `跨午夜应算一天而不是零天`() {
        val lateToday = cal(2026, 3, 15, 23, 59)
        val earlyTomorrow = cal(2026, 3, 16, 0, 1)
        assertEquals("跨午夜必须算 1 天", 1L, DateHelper.daysBetween(lateToday, earlyTomorrow))
    }

    /**
     * 跨夏令时：纽约 2026-03-08 是夏令时开始（当天只有 23 小时）。
     * 如果直接用毫秒相除会得到 0 而不是 1。
     */
    @Test
    fun `跨夏令时开始仍得一天`() {
        val original = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
            val before = cal(2026, 3, 7)
            val after = cal(2026, 3, 8)
            assertEquals(1L, DateHelper.daysBetween(before, after))
        } finally {
            TimeZone.setDefault(original)
        }
    }

    @Test
    fun `反向相减得负数`() {
        assertEquals(-3L, DateHelper.daysBetween(cal(2026, 3, 18), cal(2026, 3, 15)))
    }

    // ---------------------------------------------------------------
    // zeroTime
    // ---------------------------------------------------------------

    @Test
    fun `zeroTime清空时分秒毫秒`() {
        val c = cal(2026, 6, 1, 13, 47)
        c.set(Calendar.SECOND, 33)
        c.set(Calendar.MILLISECOND, 999)
        DateHelper.zeroTime(c)
        assertEquals(0, c.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, c.get(Calendar.MINUTE))
        assertEquals(0, c.get(Calendar.SECOND))
        assertEquals(0, c.get(Calendar.MILLISECOND))
    }

    // ---------------------------------------------------------------
    // format（抽 6 种常用格式断言）
    // ---------------------------------------------------------------

    @Test
    fun `格式ISO`() {
        assertEquals("2026-3-5", DateHelper.format(cal(2026, 3, 5), DateHelper.DateStyle.ISO))
    }

    @Test
    fun `格式ISO_DASH`() {
        assertEquals("2026-03-05", DateHelper.format(cal(2026, 3, 5), DateHelper.DateStyle.ISO_DASH))
    }

    @Test
    fun `格式中文全日期`() {
        assertEquals("2026年3月5日", DateHelper.format(cal(2026, 3, 5), DateHelper.DateStyle.CN_FULL))
    }

    @Test
    fun `格式中文月日`() {
        assertEquals("3月5日", DateHelper.format(cal(2026, 3, 5), DateHelper.DateStyle.CN_MONTH_DAY))
    }

    @Test
    fun `格式点分隔`() {
        assertEquals("2026.3.5", DateHelper.format(cal(2026, 3, 5), DateHelper.DateStyle.DOT))
    }

    @Test
    fun `格式年份`() {
        assertEquals("2026", DateHelper.format(cal(2026, 3, 5), DateHelper.DateStyle.YEAR))
    }

    // ---------------------------------------------------------------
    // weekdayName
    // ---------------------------------------------------------------

    @Test
    fun `星期映射正确`() {
        // 2026-03-15 是周日
        assertEquals("周日", DateHelper.weekdayName(cal(2026, 3, 15)))
        // 2026-03-16 是周一
        assertEquals("周一", DateHelper.weekdayName(cal(2026, 3, 16)))
        // 2026-03-21 是周六
        assertEquals("周六", DateHelper.weekdayName(cal(2026, 3, 21)))
    }

    // ---------------------------------------------------------------
    // breakdown
    // ---------------------------------------------------------------

    @Test
    fun `拆分年月天`() {
        val from = cal(2025, 1, 1)
        val to = cal(2026, 3, 15)
        val list = DateHelper.breakdown(from, to)
        // 第一项应是最细的「周+天」
        assertEquals(true, list.isNotEmpty())
        // 应包含年/月/天 的表述
        assertEquals(true, list.any { it.contains("年") })
    }

    @Test
    fun `拆分同一天返回空或0`() {
        val d = cal(2026, 3, 15)
        val list = DateHelper.breakdown(d, d)
        // 同一天：三段都是空，列表应为空
        assertEquals(0, list.size)
    }
}

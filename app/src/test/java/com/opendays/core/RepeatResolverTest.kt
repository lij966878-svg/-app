package com.opendays.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

/**
 * RepeatResolver 测试 —— 核心算法，对应原版 bx1.Oooo00O。
 *
 * 三个重点验证：
 *   1. 大小月钳制（1/31 + 1 月 = 2/28/29）
 *   2. 每 1 天不死循环
 *   3. 每周 = +7*step 天
 */
class RepeatResolverTest {

    private fun cal(year: Int, month: Int, day: Int): Calendar =
        GregorianCalendar(year, month - 1, day).apply {
            DateHelper.zeroTime(this)
        }

    private fun formatDate(c: Calendar): String =
        DateHelper.format(c, DateHelper.DateStyle.ISO_DASH)

    private val today = cal(2026, 12, 14) // 周一

    // ---------------------------------------------------------------
    // NONE
    // ---------------------------------------------------------------

    @Test
    fun `不重复原样返回`() {
        val due = cal(2020, 1, 1)
        val result = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.NONE, 1, false, today
        )
        assertEquals("2020-01-01", formatDate(result))
    }

    // ---------------------------------------------------------------
    // 每周
    // ---------------------------------------------------------------

    @Test
    fun `每周推进到下一个同星期`() {
        // 2026-11-14 是周六，每 7 天：11/14 → 11/21 → ... → 12/12 → 12/19
        val due = cal(2026, 11, 14)
        val result = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.WEEKLY, 1, false, today
        )
        assertEquals("2026-12-19", formatDate(result))
    }

    @Test
    fun `每两周`() {
        // 11/14, 11/28, 12/12, 12/26
        val due = cal(2026, 11, 14)
        val result = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.WEEKLY, 2, false, today
        )
        assertEquals("2026-12-26", formatDate(result))
    }

    // ---------------------------------------------------------------
    // 每月 + 大小月钳制（原版核心细节 ②）
    // ---------------------------------------------------------------

    @Test
    fun `一月三十一日推二月钳制到二十八日`() {
        val due = cal(2026, 1, 31)
        val result = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.MONTHLY, 1, false, cal(2026, 2, 1)
        )
        assertEquals("2026-02-28", formatDate(result))
    }

    @Test
    fun `闰年一月三十一日钳制到二月二十九日`() {
        val due = cal(2024, 1, 31)
        val result = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.MONTHLY, 1, false, cal(2024, 2, 1)
        )
        assertEquals("2024-02-29", formatDate(result))
    }

    @Test
    fun `三月三十一日推四月钳制到三十日`() {
        val due = cal(2026, 3, 31)
        val result = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.MONTHLY, 1, false, cal(2026, 4, 1)
        )
        assertEquals("2026-04-30", formatDate(result))
    }

    @Test
    fun `十五号不触发钳制`() {
        val due = cal(2026, 11, 15)
        val result = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.MONTHLY, 1, false, today
        )
        assertEquals("2026-12-15", formatDate(result))
    }

    @Test
    fun `每两月跨年`() {
        // 7/15 → 9/15 → 11/15 → 次年 1/15（今天 12/14）
        val due = cal(2026, 7, 15)
        val result = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.MONTHLY, 2, false, today
        )
        assertEquals("2027-01-15", formatDate(result))
    }

    // ---------------------------------------------------------------
    // 每年
    // ---------------------------------------------------------------

    @Test
    fun `二月二十九日在平年降到二十八日`() {
        val due = cal(2024, 2, 29)
        val result = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.YEARLY, 1, false, cal(2026, 1, 1)
        )
        assertEquals("2026-02-28", formatDate(result))
    }

    @Test
    fun `普通每年`() {
        val due = cal(2020, 5, 20)
        val result = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.YEARLY, 1, false, today
        )
        assertEquals("2027-05-20", formatDate(result))
    }

    // ---------------------------------------------------------------
    // 每 N 天（原版核心细节 ①：防死循环）
    // ---------------------------------------------------------------

    @Test
    fun `每1天返回今天且不死循环`() {
        val due = cal(2026, 1, 1)
        val start = System.currentTimeMillis()
        val result = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.EVERY_N_DAYS, 1, false, today
        )
        val elapsed = System.currentTimeMillis() - start
        assertEquals("2026-12-14", formatDate(result))
        assertTrue("每 1 天必须快速返回，实际耗时 ${elapsed}ms", elapsed < 1000)
    }

    @Test
    fun `每1天即使原始日是1900年也不死循环`() {
        val due = cal(1900, 1, 1)
        val start = System.currentTimeMillis()
        val result = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.EVERY_N_DAYS, 1, false, today
        )
        val elapsed = System.currentTimeMillis() - start
        assertEquals("2026-12-14", formatDate(result))
        assertTrue("1900 年起的每 1 天事件必须快速返回，实际 ${elapsed}ms", elapsed < 1000)
    }

    @Test
    fun `每7天推进`() {
        val due = cal(2026, 1, 1)
        val result = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.EVERY_N_DAYS, 7, false, today
        )
        // 1/1 + 7*50 = 2026-01-01 + 350 天 = 2026-12-17
        assertEquals("2026-12-17", formatDate(result))
    }

    @Test
    fun `每100天推进`() {
        val due = cal(2026, 1, 1)
        val result = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.EVERY_N_DAYS, 100, false, today
        )
        // 1/1 + 400 天 = 2027-02-05
        assertEquals("2027-02-05", formatDate(result))
    }

    // ---------------------------------------------------------------
    // 里程碑（extraPeriods 语义：先对齐今天，再推 extra 期）
    // ---------------------------------------------------------------

    @Test
    fun `里程碑推下一期`() {
        val due = cal(2026, 1, 1)
        val result = RepeatResolver.nthOccurrence(
            due, RepeatResolver.RepeatType.EVERY_N_DAYS, 100, 1, false, today
        )
        // 先对齐到第 400 天（2027-02-05），再推 100 天 → 2027-05-16
        assertEquals("2027-05-16", formatDate(result))
    }

    @Test
    fun `里程碑零期等于最近一期`() {
        val due = cal(2026, 1, 1)
        val result = RepeatResolver.nthOccurrence(
            due, RepeatResolver.RepeatType.EVERY_N_DAYS, 100, 0, false, today
        )
        assertEquals("2027-02-05", formatDate(result))
    }

    // ---------------------------------------------------------------
    // 边界
    // ---------------------------------------------------------------

    @Test
    fun `到期日就是今天原样返回`() {
        val result = RepeatResolver.nextOccurrence(
            today, RepeatResolver.RepeatType.MONTHLY, 1, false, today
        )
        assertEquals("2026-12-14", formatDate(result))
    }

    @Test
    fun `到期日在未来原样返回`() {
        val due = cal(2027, 1, 1)
        val result = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.MONTHLY, 1, false, today
        )
        assertEquals("2027-01-01", formatDate(result))
    }

    @Test
    fun `所有重复类型都能返回非空结果`() {
        val due = cal(2026, 6, 1)
        // NONE 语义是「原样返回原日期」，不参与「推进到今天以后」的约束
        RepeatResolver.RepeatType.entries
            .filter { it != RepeatResolver.RepeatType.NONE }
            .forEach { type ->
            val result = RepeatResolver.nextOccurrence(due, type, 1, false, today)
            assertNotNull("${type.label} 返回 null", result)
            assertTrue(
                "${type.label} 结果应不早于今天",
                DateHelper.daysBetween(today, result) >= 0
            )
        }
    }

    // ---------------------------------------------------------------
    // 农历重复
    // ---------------------------------------------------------------

    @Test
    fun `农历每年结果在合法范围`() {
        val due = cal(2026, 2, 17) // 农历正月初一
        val result = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.YEARLY, 1, true, today
        )
        val lunar = LunarCalendar.from(result)
        assertTrue("农历月应在 1..12，实际 ${lunar.month}", lunar.month in 1..12)
        assertTrue("农历日应在 1..30，实际 ${lunar.day}", lunar.day in 1..30)
        assertTrue("农历年应在 1900..2099", lunar.year in 1900..2099)
    }

    @Test
    fun `农历每月结果在合法范围`() {
        val due = cal(2026, 2, 17)
        val result = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.MONTHLY, 1, true, today
        )
        val lunar = LunarCalendar.from(result)
        assertTrue(lunar.month in 1..12)
        assertTrue(lunar.day in 1..30)
    }
}

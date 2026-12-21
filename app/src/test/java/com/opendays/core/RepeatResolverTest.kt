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
        // NONE 语义是「原样返回原日期」，不参与「推进到今天以后」的约束；
        // SOLAR_TERM / FLOATING_SOLAR 需要原始目标日本身是节气 / 浮动节日，单独在下面测试。
        RepeatResolver.RepeatType.entries
            .filter {
                it != RepeatResolver.RepeatType.NONE &&
                    it != RepeatResolver.RepeatType.SOLAR_TERM &&
                    it != RepeatResolver.RepeatType.FLOATING_SOLAR
            }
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
    // 节气 / 按星期浮动的阳历节日（节日推荐页专属重复类型）
    // ---------------------------------------------------------------

    @Test
    fun `节气每年按真实日期推进而不是固定公历日期`() {
        // 2026 冬至 12-22；今天 2026-12-14 → 2026-12-22
        val due = cal(2026, 12, 22)
        val sameYear = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.SOLAR_TERM, 1, false, today
        )
        assertEquals("2026-12-22", formatDate(sameYear))
        // 今天 2026-12-23（冬至已过）→ 下一次 2027-12-22
        val nextYear = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.SOLAR_TERM, 1, false, cal(2026, 12, 23)
        )
        assertEquals("2027-12-22", formatDate(nextYear))
        // 今天 2027-01-01 → 2027-12-22
        val in2027 = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.SOLAR_TERM, 1, false, cal(2027, 1, 1)
        )
        assertEquals("2027-12-22", formatDate(in2027))
        // 今天 2028-01-01 → 2028 冬至是 12-21（不是固定的 12-22）
        val in2028 = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.SOLAR_TERM, 1, false, cal(2028, 1, 1)
        )
        assertEquals("2028-12-21", formatDate(in2028))
        // 当天就是节气 → 返回当天
        val onDay = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.SOLAR_TERM, 1, false, cal(2026, 12, 22)
        )
        assertEquals("2026-12-22", formatDate(onDay))
    }

    @Test
    fun `清明等节气跨年后仍按节气名计算`() {
        val qingming2026 = cal(2026, 4, 5) // 清明
        assertEquals("清明", SolarTerms.nameOf(qingming2026))
        // 今天 2026-12-14 → 2027 清明 04-05
        val next = RepeatResolver.nextOccurrence(
            qingming2026, RepeatResolver.RepeatType.SOLAR_TERM, 1, false, today
        )
        assertEquals("2027-04-05", formatDate(next))
        // 今天 2027-04-06 → 2028 清明 04-04
        val next2 = RepeatResolver.nextOccurrence(
            qingming2026, RepeatResolver.RepeatType.SOLAR_TERM, 1, false, cal(2027, 4, 6)
        )
        assertEquals("2028-04-04", formatDate(next2))
    }

    @Test
    fun `节气重复在非节气目标日时原样返回不崩溃`() {
        val notTerm = cal(2026, 6, 1)
        val result = RepeatResolver.nextOccurrence(
            notTerm, RepeatResolver.RepeatType.SOLAR_TERM, 1, false, today
        )
        assertEquals("2026-06-01", formatDate(result))
    }

    @Test
    fun `母亲节每年按五月第二个周日推进`() {
        // 2026 母亲节 05-10；今天 2026-12-14 → 2027 母亲节 05-09
        val due = cal(2026, 5, 10)
        assertEquals("母亲节", Holidays.solarNameOf(due))
        val next = RepeatResolver.nextOccurrence(
            due, RepeatResolver.RepeatType.FLOATING_SOLAR, 1, false, today
        )
        assertEquals("2027-05-09", formatDate(next))
        // 2028 母亲节是 05-14（闰年才会回到 14 号）
        assertEquals(
            "2028-05-14",
            formatDate(
                RepeatResolver.nextOccurrence(
                    due, RepeatResolver.RepeatType.FLOATING_SOLAR, 1, false, cal(2028, 1, 1)
                )
            )
        )
        // 当天就是母亲节 → 返回当天
        assertEquals(
            "2026-05-10",
            formatDate(
                RepeatResolver.nextOccurrence(
                    due, RepeatResolver.RepeatType.FLOATING_SOLAR, 1, false, cal(2026, 5, 10)
                )
            )
        )
    }

    @Test
    fun `父亲节与感恩节按真实星期日期推进`() {
        // 2026 父亲节 06-21 → 今天 2026-12-14 → 2027 父亲节 06-20
        val father = cal(2026, 6, 21)
        assertEquals("父亲节", Holidays.solarNameOf(father))
        assertEquals(
            "2027-06-20",
            formatDate(
                RepeatResolver.nextOccurrence(
                    father, RepeatResolver.RepeatType.FLOATING_SOLAR, 1, false, today
                )
            )
        )
        // 2028 父亲节 06-18
        assertEquals(
            "2028-06-18",
            formatDate(
                RepeatResolver.nextOccurrence(
                    father, RepeatResolver.RepeatType.FLOATING_SOLAR, 1, false, cal(2028, 1, 1)
                )
            )
        )
        // 2026 感恩节 11-26 → 今天 2026-12-14 → 2027 感恩节 11-25
        val thanks = cal(2026, 11, 26)
        assertEquals("感恩节", Holidays.solarNameOf(thanks))
        assertEquals(
            "2027-11-25",
            formatDate(
                RepeatResolver.nextOccurrence(
                    thanks, RepeatResolver.RepeatType.FLOATING_SOLAR, 1, false, today
                )
            )
        )
    }

    @Test
    fun `浮动节日重复在非浮动节日目标日时原样返回不崩溃`() {
        val notFloating = cal(2026, 6, 1)
        val result = RepeatResolver.nextOccurrence(
            notFloating, RepeatResolver.RepeatType.FLOATING_SOLAR, 1, false, today
        )
        assertEquals("2026-06-01", formatDate(result))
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

package com.opendays.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

/**
 * MonthGrid 测试。
 *
 * 对应原版 com.clover.daysmatter.p019ui.view.CustomCalendarView 的网格计算。
 */
class MonthGridTest {

    private fun today(year: Int, month: Int, day: Int): Calendar =
        GregorianCalendar(year, month - 1, day).apply { DateHelper.zeroTime(this) }

    private val baseToday = today(2026, 12, 14)

    // ---------------------------------------------------------------
    // 网格结构
    // ---------------------------------------------------------------

    @Test
    fun `固定42格`() {
        val month = MonthGrid.build(2026, 12, baseToday)
        assertEquals(42, month.cells.size)
        assertEquals(6, MonthGrid.ROWS)
        assertEquals(7, MonthGrid.COLS)
    }

    @Test
    fun `首格是周日`() {
        val month = MonthGrid.build(2026, 12, baseToday)
        val first = month.cells.first()
        assertEquals(
            "首格必须是周日",
            Calendar.SUNDAY,
            first.date.get(Calendar.DAY_OF_WEEK)
        )
    }

    @Test
    fun `本月日期连续且完整`() {
        val month = MonthGrid.build(2026, 12, baseToday)
        val inMonth = month.cells.filter { it.inCurrentMonth }
        assertEquals("2026 年 12 月应有 31 天", 31, inMonth.size)
        inMonth.forEachIndexed { index, cell ->
            assertEquals(index + 1, cell.day)
            assertEquals(12, cell.month)
            assertEquals(2026, cell.year)
        }
    }

    @Test
    fun `补位格子不属于本月`() {
        val month = MonthGrid.build(2026, 12, baseToday)
        val blanks = month.cells.filter { !it.inCurrentMonth }
        assertTrue("应有补位格", blanks.isNotEmpty())
        blanks.forEach {
            assertEquals(-1, it.dayOfMonthIndex)
            assertTrue("补位格不应标记为今天", !it.isToday || it.date.get(Calendar.MONTH) + 1 != 12)
        }
    }

    // ---------------------------------------------------------------
    // 今天标记
    // ---------------------------------------------------------------

    @Test
    fun `今天被正确标记`() {
        val month = MonthGrid.build(2026, 12, baseToday)
        val todayCell = month.cells.filter { it.isToday }
        assertEquals("应恰好有一个今天", 1, todayCell.size)
        assertEquals(14, todayCell.first().day)
        assertEquals(12, todayCell.first().month)
    }

    @Test
    fun `非本月不标记今天`() {
        val month = MonthGrid.build(2026, 6, baseToday)
        val todayCell = month.cells.filter { it.isToday }
        assertTrue("6 月网格里不应出现 12 月的今天", todayCell.isEmpty())
    }

    // ---------------------------------------------------------------
    // 农历文案
    // ---------------------------------------------------------------

    @Test
    fun `农历初一显示月名`() {
        // 2026-02-17 是农历正月初一
        val month = MonthGrid.build(2026, 2, baseToday)
        val cell = month.cells.first { it.month == 2 && it.day == 17 }
        assertEquals("正月", cell.lunarText)
    }

    @Test
    fun `农历非初一显示日名`() {
        // 2026-02-18 是农历正月初二
        val month = MonthGrid.build(2026, 2, baseToday)
        val cell = month.cells.first { it.month == 2 && it.day == 18 }
        assertEquals("初二", cell.lunarText)
    }

    @Test
    fun `每个格子都有农历文案`() {
        val month = MonthGrid.build(2026, 12, baseToday)
        month.cells.forEach {
            assertTrue("${it.month}-${it.day} 农历文案为空", it.lunarText.isNotEmpty())
        }
    }

    // ---------------------------------------------------------------
    // 跨月 / 跨年
    // ---------------------------------------------------------------

    @Test
    fun `跨年上个月`() {
        assertEquals(2026 to 12, MonthGrid.previous(2027, 1))
        assertEquals(2026 to 11, MonthGrid.previous(2026, 12))
    }

    @Test
    fun `跨年下个月`() {
        assertEquals(2027 to 1, MonthGrid.next(2026, 12))
        assertEquals(2026 to 12, MonthGrid.next(2026, 11))
        assertEquals(2026 to 2, MonthGrid.next(2026, 1))
    }

    @Test
    fun `下界不越界`() {
        val (y, m) = MonthGrid.previous(1900, 1)
        assertEquals(1900, y)
        assertEquals(12, m)
    }

    @Test
    fun `上界不越界`() {
        val (y, m) = MonthGrid.next(2099, 12)
        assertEquals(2099, y)
        assertEquals(1, m)
    }

    @Test
    fun `月份非法值被修正`() {
        val month = MonthGrid.build(2026, 0, baseToday)
        assertEquals(1, month.month)
        val month13 = MonthGrid.build(2026, 13, baseToday)
        assertEquals(12, month13.month)
    }

    // ---------------------------------------------------------------
    // 月度属性
    // ---------------------------------------------------------------

    @Test
    fun `各月天数正确`() {
        assertEquals(31, MonthGrid.build(2026, 1, baseToday).dayCount)
        assertEquals(28, MonthGrid.build(2026, 2, baseToday).dayCount)
        assertEquals(29, MonthGrid.build(2024, 2, baseToday).dayCount)
        assertEquals(30, MonthGrid.build(2026, 4, baseToday).dayCount)
        assertEquals(31, MonthGrid.build(2026, 12, baseToday).dayCount)
    }

    @Test
    fun `标题文案`() {
        assertEquals("2026年12月", MonthGrid.build(2026, 12, baseToday).title())
        assertEquals("2026年1月", MonthGrid.build(2026, 1, baseToday).title())
    }

    @Test
    fun `首末日期正确`() {
        val month = MonthGrid.build(2026, 12, baseToday)
        assertEquals(1, month.firstDay.get(Calendar.DAY_OF_MONTH))
        assertEquals(31, month.lastDay.get(Calendar.DAY_OF_MONTH))
    }

    // ---------------------------------------------------------------
    // 数据分析：每个月的 42 格都应覆盖完整当月
    // ---------------------------------------------------------------

    @Test
    fun `全年12个月网格都完整`() {
        for (m in 1..12) {
            val month = MonthGrid.build(2026, m, baseToday)
            val inMonth = month.cells.count { it.inCurrentMonth }
            assertEquals("2026 年 $m 月天数不符", month.dayCount, inMonth)
            assertFalse("2026 年 $m 月网格为空", month.cells.isEmpty())
        }
    }
}

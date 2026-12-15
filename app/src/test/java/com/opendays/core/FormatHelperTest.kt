package com.opendays.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

/**
 * FormatHelper 测试 —— 对应原版 ny2（FormatHelper）。
 *
 * 核心是验证「今天 / 还有 / 累计 / 已经」四态状态机。
 */
class FormatHelperTest {

    private fun cal(year: Int, month: Int, day: Int): Calendar =
        GregorianCalendar(year, month - 1, day).apply { DateHelper.zeroTime(this) }

    private val today = cal(2026, 12, 14)

    // ---------------------------------------------------------------
    // 状态判定
    // ---------------------------------------------------------------

    @Test
    fun `目标就是今天`() {
        val state = FormatHelper.resolveState(cal(2026, 12, 14), null, false, today)
        assertEquals(FormatHelper.State.TODAY, state)
    }

    @Test
    fun `目标在未来是倒数`() {
        val state = FormatHelper.resolveState(cal(2027, 1, 1), null, false, today)
        assertEquals(FormatHelper.State.UPCOMING, state)
    }

    @Test
    fun `目标在过去是正数`() {
        val state = FormatHelper.resolveState(cal(2026, 1, 1), null, false, today)
        assertEquals(FormatHelper.State.PASSED, state)
    }

    @Test
    fun `区间事件未结束仍是正数`() {
        val state = FormatHelper.resolveState(
            dueDate = cal(2026, 12, 1),
            endDate = cal(2027, 3, 1),
            hasEndDate = true,
            today = today
        )
        assertEquals(FormatHelper.State.PASSED, state)
    }

    @Test
    fun `区间事件已结束是累计`() {
        val state = FormatHelper.resolveState(
            dueDate = cal(2026, 1, 1),
            endDate = cal(2026, 6, 1),
            hasEndDate = true,
            today = today
        )
        assertEquals(FormatHelper.State.ACCUMULATED, state)
    }

    // ---------------------------------------------------------------
    // 文案
    // ---------------------------------------------------------------

    @Test
    fun `今天文案`() {
        assertEquals("今天是生日", FormatHelper.headline("生日", FormatHelper.State.TODAY))
    }

    @Test
    fun `纪念日今天文案`() {
        assertEquals(
            "纪念日就是今天 周年",
            FormatHelper.headline("周年", FormatHelper.State.TODAY, isAnniversary = true)
        )
    }

    @Test
    fun `倒数文案`() {
        assertEquals("距离考试", FormatHelper.headline("考试", FormatHelper.State.UPCOMING))
    }

    @Test
    fun `累计文案`() {
        assertEquals("累计项目", FormatHelper.headline("项目", FormatHelper.State.ACCUMULATED))
    }

    @Test
    fun `正数文案`() {
        assertEquals("相识已经", FormatHelper.headline("相识", FormatHelper.State.PASSED))
    }

    @Test
    fun `包含当天文案`() {
        assertEquals(
            "相识已包含当天",
            FormatHelper.headline("相识", FormatHelper.State.PASSED, includeDueDate = true)
        )
    }

    // ---------------------------------------------------------------
    // 天数
    // ---------------------------------------------------------------

    @Test
    fun `未来天数`() {
        assertEquals(18L, FormatHelper.dayCount(cal(2027, 1, 1), today))
    }

    @Test
    fun `过去天数`() {
        assertEquals(347L, FormatHelper.dayCount(cal(2026, 1, 1), today))
    }

    @Test
    fun `今天天数零`() {
        assertEquals(0L, FormatHelper.dayCount(cal(2026, 12, 14), today))
    }

    @Test
    fun `包含当天加一`() {
        assertEquals(19L, FormatHelper.dayCount(cal(2027, 1, 1), today, includeDueDate = true))
    }

    @Test
    fun `今天包含当天不加一`() {
        assertEquals(0L, FormatHelper.dayCount(cal(2026, 12, 14), today, includeDueDate = true))
    }

    // ---------------------------------------------------------------
    // 日期描述行
    // ---------------------------------------------------------------

    @Test
    fun `未来日期显示开始于`() {
        val line = FormatHelper.dateLine(cal(2027, 1, 1), null, false, false, today = today)
        assertEquals(true, line.startsWith("开始于"))
    }

    @Test
    fun `过去日期显示结束于`() {
        val line = FormatHelper.dateLine(cal(2026, 1, 1), null, false, false, today = today)
        assertEquals(true, line.startsWith("结束于"))
    }

    @Test
    fun `区间显示波浪线`() {
        val line = FormatHelper.dateLine(
            cal(2026, 12, 1), cal(2027, 1, 1), true, false, today = today
        )
        assertEquals(true, line.contains("~"))
    }

    // ---------------------------------------------------------------
    // 中英混排空格
    // ---------------------------------------------------------------

    @Test
    fun `英文两端补空格`() {
        assertEquals(" Hello ", FormatHelper.padForCjk("Hello"))
    }

    @Test
    fun `纯中文不补空格`() {
        assertEquals("你好", FormatHelper.padForCjk("你好"))
    }

    @Test
    fun `空串返回null`() {
        assertEquals(null, FormatHelper.padForCjk(""))
        assertEquals(null, FormatHelper.padForCjk(null))
    }
}

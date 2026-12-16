package com.opendays.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

/**
 * 跨天刷新相关测试：零点推进后，过去日期 +1 天、未来日期 -1 天。
 */
class DayTickerTest {

    private fun cal(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0): Calendar =
        GregorianCalendar(year, month - 1, day, hour, minute, 0)

    @Test
    fun `nextMidnightAfter 返回次日零点`() {
        val now = cal(2026, 12, 16, 9, 30)
        val next = DayTicker.nextMidnightAfter(now)
        val expected = cal(2026, 12, 17).timeInMillis
        assertEquals(expected, next)
    }

    @Test
    fun `跨月零点正确`() {
        val now = cal(2026, 12, 31, 23, 59)
        val next = DayTicker.nextMidnightAfter(now)
        assertEquals(cal(2027, 1, 1).timeInMillis, next)
    }

    @Test
    fun `跨天后未来事件天数减一过去事件天数加一`() {
        val day1 = cal(2026, 12, 16)
        val day2 = cal(2026, 12, 17)
        val future = cal(2026, 12, 25)
        val past = cal(2026, 12, 10)

        val futureBefore = FormatHelper.dayCount(future, day1)
        val futureAfter = FormatHelper.dayCount(future, day2)
        assertEquals(9L, futureBefore)
        assertEquals(8L, futureAfter)

        val pastBefore = FormatHelper.dayCount(past, day1)
        val pastAfter = FormatHelper.dayCount(past, day2)
        assertEquals(6L, pastBefore)
        assertEquals(7L, pastAfter)
    }

    @Test
    fun `toCalendar 还原为当天零点`() {
        val millis = cal(2026, 12, 16).timeInMillis
        val restored = DayTicker.toCalendar(millis)
        assertEquals(16, restored.get(Calendar.DAY_OF_MONTH))
        assertEquals(0, restored.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, restored.get(Calendar.MINUTE))
    }
}

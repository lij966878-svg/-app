package com.opendays.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

class EventScheduleTest {

    private fun cal(year: Int, month: Int, day: Int): Calendar =
        GregorianCalendar(year, month - 1, day).apply { DateHelper.zeroTime(this) }

    private fun date(c: Calendar): String = DateHelper.format(c, DateHelper.DateStyle.ISO_DASH)

    @Test
    fun `不重复事件原样返回`() {
        val due = cal(2026, 12, 25)
        val shown = EventSchedule.displayDue(
            due, RepeatResolver.RepeatType.NONE, 1, false, cal(2026, 12, 16)
        )
        assertEquals("2026-12-25", date(shown))
    }

    @Test
    fun `每年重复的节日跨年后显示下一年`() {
        val due = cal(2026, 12, 25)
        val shown = EventSchedule.displayDue(
            due, RepeatResolver.RepeatType.YEARLY, 1, false, cal(2027, 3, 1)
        )
        assertEquals("2027-12-25", date(shown))
    }

    @Test
    fun `每年重复当天仍是今天`() {
        val due = cal(2020, 12, 25)
        val shown = EventSchedule.displayDue(
            due, RepeatResolver.RepeatType.YEARLY, 1, false, cal(2026, 12, 25)
        )
        assertEquals("2026-12-25", date(shown))
    }

    @Test
    fun `农历每年重复按农历日期推进`() {
        val due = cal(2026, 2, 17) // 2026 春节
        val shown = EventSchedule.displayDue(
            due, RepeatResolver.RepeatType.YEARLY, 1, true, cal(2027, 1, 1)
        )
        // 2027 春节为 2027-02-06
        assertEquals("2027-02-06", date(shown))
    }

    @Test
    fun `区间重复保持区间长度`() {
        val due = cal(2026, 1, 10)
        val end = cal(2026, 1, 15)
        val today = cal(2026, 2, 1)
        val shownDue = EventSchedule.displayDue(
            due, RepeatResolver.RepeatType.YEARLY, 1, false, today
        )
        val shownEnd = EventSchedule.displayEnd(
            due, end, true, RepeatResolver.RepeatType.YEARLY, shownDue
        )!!
        assertEquals("2027-01-10", date(shownDue))
        assertEquals("2027-01-15", date(shownEnd))
        assertEquals(5L, DateHelper.daysBetween(shownDue, shownEnd))
    }

    @Test
    fun `不重复区间结束日原样返回`() {
        val due = cal(2026, 2, 1)
        val end = cal(2026, 2, 5)
        val shownDue = EventSchedule.displayDue(
            due, RepeatResolver.RepeatType.NONE, 1, false, cal(2026, 3, 1)
        )
        val shownEnd = EventSchedule.displayEnd(
            due, end, true, RepeatResolver.RepeatType.NONE, shownDue
        )!!
        assertEquals("2026-02-05", date(shownEnd))
    }

    @Test
    fun `跨夏令时日期差仍然正确`() {
        val original = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/New_York"))
            val march7 = cal(2026, 3, 7)
            val march9 = cal(2026, 3, 9)
            assertEquals(2L, DateHelper.daysBetween(march7, march9))
            val due = cal(2026, 3, 7)
            val shown = EventSchedule.displayDue(
                due, RepeatResolver.RepeatType.EVERY_N_DAYS, 1, false, cal(2026, 3, 8)
            )
            assertEquals("2026-03-08", date(shown))
        } finally {
            java.util.TimeZone.setDefault(original)
        }
    }

    @Test
    fun `datePicker 毫秒往返不偏移`() {
        val original = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Shanghai"))
            val local = cal(2026, 12, 16)
            val picker = DateHelper.toPickerMillis(local)
            val back = DateHelper.fromPickerMillis(picker)
            assertEquals(2026, back.get(Calendar.YEAR))
            assertEquals(Calendar.DECEMBER, back.get(Calendar.MONTH))
            assertEquals(16, back.get(Calendar.DAY_OF_MONTH))
            assertEquals(0, back.get(Calendar.HOUR_OF_DAY))
            assertTrue(back.timeInMillis == local.timeInMillis)
        } finally {
            java.util.TimeZone.setDefault(original)
        }
    }
}

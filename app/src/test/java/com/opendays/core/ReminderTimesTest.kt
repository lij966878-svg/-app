package com.opendays.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

class ReminderTimesTest {

    private fun cal(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0): Calendar =
        GregorianCalendar(year, month - 1, day, hour, minute, 0)

    private fun dateOf(ms: Long): String =
        DateHelper.format(Calendar.getInstance().apply { timeInMillis = ms }, DateHelper.DateStyle.ISO_DASH)

    @Test
    fun `一次性未来事件在当天9点提醒`() {
        val due = cal(2026, 12, 25)
        val now = cal(2026, 12, 16, 10, 0)
        val t = ReminderTimes.nextTriggerMillis(due, RepeatResolver.RepeatType.NONE, 0, false, now, 9)
        assertNotNull(t)
        assertEquals("2026-12-25", dateOf(t!!))
        val c = Calendar.getInstance().apply { timeInMillis = t }
        assertEquals(9, c.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun `一次性过期事件不排提醒`() {
        val due = cal(2026, 12, 10)
        val now = cal(2026, 12, 16, 10, 0)
        assertNull(ReminderTimes.nextTriggerMillis(due, RepeatResolver.RepeatType.NONE, 0, false, now, 9))
    }

    @Test
    fun `每年节日已过目标日后顺延到下一年`() {
        val due = cal(2026, 12, 25)
        val now = cal(2026, 12, 26, 10, 0)
        val t = ReminderTimes.nextTriggerMillis(due, RepeatResolver.RepeatType.YEARLY, 1, false, now, 9)
        assertNotNull(t)
        assertEquals("2027-12-25", dateOf(t!!))
    }

    @Test
    fun `重复事件当天提醒时间已过时推进到下一次而不是取消`() {
        // 每 7 天一次，目标日 2026-12-16；现在是当天 10:00（9 点已过）
        val due = cal(2026, 12, 16)
        val now = cal(2026, 12, 16, 10, 0)
        val t = ReminderTimes.nextTriggerMillis(due, RepeatResolver.RepeatType.WEEKLY, 1, false, now, 9)
        assertNotNull(t)
        assertEquals("2026-12-23", dateOf(t!!))
    }

    @Test
    fun `农历每年春节顺延到下一年`() {
        val due = cal(2026, 2, 17) // 2026 春节
        val now = cal(2027, 1, 1, 8, 0)
        val t = ReminderTimes.nextTriggerMillis(due, RepeatResolver.RepeatType.YEARLY, 1, true, now, 9)
        assertNotNull(t)
        assertEquals("2027-02-06", dateOf(t!!))
    }
}

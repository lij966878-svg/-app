package com.opendays.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

class EventDuplicateTest {

    private fun cal(year: Int, month: Int, day: Int, hour: Int = 0): Calendar =
        GregorianCalendar(year, month - 1, day, hour, 0, 0)

    @Test
    fun `同名同一天视为重复`() {
        assertTrue(
            EventDuplicate.isDuplicate(
                existingId = "a",
                existingName = "圣诞节",
                existingDueDate = cal(2026, 12, 25),
                candidateId = "b",
                candidateName = "圣诞节",
                candidateDueDate = cal(2026, 12, 25)
            )
        )
    }

    @Test
    fun `忽略时分秒比较日期`() {
        assertTrue(
            EventDuplicate.isDuplicate(
                existingId = "a",
                existingName = "圣诞节",
                existingDueDate = cal(2026, 12, 25, 23),
                candidateId = "b",
                candidateName = "圣诞节",
                candidateDueDate = cal(2026, 12, 25, 1)
            )
        )
    }

    @Test
    fun `同一条事件自身不算重复`() {
        assertFalse(
            EventDuplicate.isDuplicate(
                existingId = "a",
                existingName = "圣诞节",
                existingDueDate = cal(2026, 12, 25),
                candidateId = "a",
                candidateName = "圣诞节",
                candidateDueDate = cal(2026, 12, 25)
            )
        )
    }

    @Test
    fun `不同名字不算重复`() {
        assertFalse(
            EventDuplicate.isDuplicate(
                existingId = "a",
                existingName = "圣诞节",
                existingDueDate = cal(2026, 12, 25),
                candidateId = "b",
                candidateName = "平安夜",
                candidateDueDate = cal(2026, 12, 25)
            )
        )
    }

    @Test
    fun `倒数日事件与仅日历事件同一天同名不算重复`() {
        // 12.22 已有一个倒数日事件「朋友聚会」，现在在日历里再加一个同名的仅日历事件：允许
        assertFalse(
            EventDuplicate.isDuplicateForScope(
                existingId = "a",
                existingName = "朋友聚会",
                existingDueDate = cal(2026, 12, 22),
                existingCalendarOnly = false,
                candidateId = "b",
                candidateName = "朋友聚会",
                candidateDueDate = cal(2026, 12, 22),
                candidateCalendarOnly = true
            )
        )
        // 反过来也允许：已有仅日历事件，再在倒数日建同名同天的事件
        assertFalse(
            EventDuplicate.isDuplicateForScope(
                existingId = "a",
                existingName = "朋友聚会",
                existingDueDate = cal(2026, 12, 22),
                existingCalendarOnly = true,
                candidateId = "b",
                candidateName = "朋友聚会",
                candidateDueDate = cal(2026, 12, 22),
                candidateCalendarOnly = false
            )
        )
    }

    @Test
    fun `同一类事件同一天同名仍然判重`() {
        // 两个倒数日事件同名同天 → 重复
        assertTrue(
            EventDuplicate.isDuplicateForScope(
                existingId = "a",
                existingName = "朋友聚会",
                existingDueDate = cal(2026, 12, 22),
                existingCalendarOnly = false,
                candidateId = "b",
                candidateName = "朋友聚会",
                candidateDueDate = cal(2026, 12, 22),
                candidateCalendarOnly = false
            )
        )
        // 两个仅日历事件同名同天 → 重复
        assertTrue(
            EventDuplicate.isDuplicateForScope(
                existingId = "a",
                existingName = "朋友聚会",
                existingDueDate = cal(2026, 12, 22),
                existingCalendarOnly = true,
                candidateId = "b",
                candidateName = "朋友聚会",
                candidateDueDate = cal(2026, 12, 22),
                candidateCalendarOnly = true
            )
        )
    }
}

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
}

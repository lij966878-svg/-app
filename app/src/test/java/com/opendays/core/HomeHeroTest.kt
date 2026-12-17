package com.opendays.core

import com.opendays.data.EventEntity
import com.opendays.data.dueCalendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

/**
 * 首页撕页大卡（方向A）选取规则测试：
 * 取今天起最近的一件；全过去时取最近过去的一件。
 */
class HomeHeroTest {

    private fun cal(year: Int, month: Int, day: Int): Calendar =
        GregorianCalendar(year, month - 1, day).apply { DateHelper.zeroTime(this) }

    private fun event(id: String, name: String, due: Calendar): EventEntity =
        EventEntity(
            eventId = id,
            name = name,
            dueDate = due.timeInMillis,
            dueDateString = DateHelper.format(due, DateHelper.DateStyle.ISO_DASH)
        )

    private fun pick(events: List<EventEntity>, today: Calendar): HomeHero.Model? =
        HomeHero.pick(events, today) { it.dueCalendar() }

    @Test
    fun `没有事件时返回 null`() {
        assertNull(pick(emptyList(), cal(2026, 12, 16)))
    }

    @Test
    fun `取最近的一件未来事件`() {
        val today = cal(2026, 12, 16)
        val events = listOf(
            event("1", "平安夜", cal(2026, 12, 24)),
            event("2", "期末考试", cal(2026, 12, 30)),
            event("3", "圣诞节", cal(2026, 12, 25))
        )
        val model = pick(events, today)!!
        assertEquals("1", model.eventId)
        assertEquals("平安夜", model.name)
        assertEquals(8L, model.days)
        assertEquals(FormatHelper.State.UPCOMING, model.state)
    }

    @Test
    fun `过去的事件不会抢走未来的位置`() {
        val today = cal(2026, 12, 16)
        val events = listOf(
            event("past", "相识", cal(2026, 9, 10)),
            event("future", "平安夜", cal(2026, 12, 24))
        )
        assertEquals("future", pick(events, today)!!.eventId)
    }

    @Test
    fun `当天的事件优先且状态是 TODAY`() {
        val today = cal(2026, 12, 24)
        val events = listOf(
            event("1", "平安夜", cal(2026, 12, 24)),
            event("2", "圣诞节", cal(2026, 12, 25))
        )
        val model = pick(events, today)!!
        assertEquals("1", model.eventId)
        assertEquals(0L, model.days)
        assertEquals(FormatHelper.State.TODAY, model.state)
    }

    @Test
    fun `全部过去时取最近过去的一件`() {
        val today = cal(2026, 12, 16)
        val events = listOf(
            event("older", "相识", cal(2026, 9, 10)),
            event("recent", "猫咪来家", cal(2026, 11, 1))
        )
        val model = pick(events, today)!!
        assertEquals("recent", model.eventId)
        assertEquals(FormatHelper.State.PASSED, model.state)
        assertEquals(45L, model.days)
    }
}

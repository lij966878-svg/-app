package com.opendays.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

class HolidaysTest {

    private fun cal(year: Int, month: Int, day: Int): Calendar =
        GregorianCalendar(year, month - 1, day).apply { DateHelper.zeroTime(this) }

    @Test
    fun `阳历与农历节日分开返回`() {
        val christmas = cal(2026, 12, 25)
        assertEquals("圣诞节", Holidays.solarNameOf(christmas))
        assertEquals(null, Holidays.lunarNameOf(christmas))
    }

    @Test
    fun `春节是农历节日`() {
        // 2026-02-17 是农历正月初一
        val spring = cal(2026, 2, 17)
        assertEquals("春节", Holidays.lunarNameOf(spring))
        assertEquals(null, Holidays.solarNameOf(spring))
    }

    @Test
    fun `除夕按腊月最后一天计算`() {
        // 2027-02-05 是农历丙午年腊月最后一天
        val eve = cal(2027, 2, 5)
        assertEquals("除夕", Holidays.lunarNameOf(eve))
    }

    @Test
    fun `upcoming 按距离今天排序且包含圣诞节`() {
        val from = cal(2026, 12, 16)
        val list = Holidays.upcoming(from, maxDays = 60)
        assertTrue(list.isNotEmpty())
        assertEquals("平安夜", list.first().name)
        assertEquals(8L, list.first().daysUntil)
        list.zipWithNext().forEach { (a, b) ->
            assertTrue("必须按天数升序", a.daysUntil <= b.daysUntil)
        }
        val christmas = list.firstOrNull { it.name == "圣诞节" }
        assertNotNull(christmas)
        assertEquals(9L, christmas!!.daysUntil)
        assertFalse(christmas.lunar)
    }

    @Test
    fun `520 缩写与全名视为同一个节日`() {
        assertTrue(Holidays.sameName("520", "520表白日"))
        assertTrue(Holidays.sameName("521", "521表白日"))
        assertEquals("520", Holidays.canonicalName("520表白日"))
        assertFalse(Holidays.sameName("圣诞节", "平安夜"))
    }
}

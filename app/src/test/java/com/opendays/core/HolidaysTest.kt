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
        val list = Holidays.upcoming(from, maxDays = 400)
        assertTrue(list.isNotEmpty())
        // 2026-12-22 冬至（6 天后）排在 2026-12-24 平安夜（8 天后）之前
        assertEquals("冬至", list.first().name)
        assertEquals(6L, list.first().daysUntil)
        assertTrue(list.first().solarTerm)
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

    // ---------------------------------------------------------------
    // 新增：节气、农历补充节日、按星期浮动的阳历节日
    // ---------------------------------------------------------------

    @Test
    fun `冬至等二十四节气日期按年份精确计算`() {
        // 冬至：2025-12-21、2026-12-22、2027-12-22、2028-12-21
        assertEquals("冬至", Holidays.termNameOf(cal(2026, 12, 22)))
        assertEquals("冬至", Holidays.termNameOf(cal(2025, 12, 21)))
        assertEquals("冬至", Holidays.termNameOf(cal(2027, 12, 22)))
        assertEquals("冬至", Holidays.termNameOf(cal(2028, 12, 21)))
        assertEquals(null, Holidays.termNameOf(cal(2026, 12, 21)))
        // 非节气日返回 null
        assertEquals(null, Holidays.termNameOf(cal(2026, 12, 20)))
        // 清明 2027-04-05、2028-04-04
        assertEquals("清明", Holidays.termNameOf(cal(2027, 4, 5)))
        assertEquals("清明", Holidays.termNameOf(cal(2028, 4, 4)))
    }

    @Test
    fun `补充的农历节日日期正确`() {
        // 龙抬头：2026-03-20（农历二月初二）
        assertEquals("龙抬头", Holidays.lunarNameOf(cal(2026, 3, 20)))
        // 母亲节 2026-05-10（5 月第二个周日）
        assertEquals("母亲节", Holidays.solarNameOf(cal(2026, 5, 10)))
        // 父亲节 2026-06-21（6 月第三个周日），同时是夏至
        assertEquals("父亲节", Holidays.solarNameOf(cal(2026, 6, 21)))
        assertEquals("夏至", Holidays.termNameOf(cal(2026, 6, 21)))
        // 感恩节 2026-11-26（11 月第四个周四）
        assertEquals("感恩节", Holidays.solarNameOf(cal(2026, 11, 26)))
        // 不是当年的浮动节日日期：2026-05-17 不是母亲节
        assertEquals(null, Holidays.solarNameOf(cal(2026, 5, 17)))
    }

    @Test
    fun `多个节日同一天时全部返回且各自独立判定`() {
        // 2026-03-20 是农历二月初二龙抬头，同时也是春分
        val day = cal(2026, 3, 20)
        assertEquals("龙抬头", Holidays.lunarNameOf(day))
        assertEquals("春分", Holidays.termNameOf(day))
        assertEquals("龙抬头", Holidays.nameOf(day)) // 农历优先于节气
        val cells = Holidays.cellNamesOf(day)
        assertTrue(cells.contains("龙抬头"))
        assertTrue(cells.contains("春分"))
        // 2026-06-21 父亲节 + 夏至
        val midSummer = cal(2026, 6, 21)
        val midCells = Holidays.cellNamesOf(midSummer)
        assertTrue(midCells.contains("父亲节"))
        assertTrue(midCells.contains("夏至"))
    }

    @Test
    fun `upcoming 只返回今天及未来且包含全部节气与重要节日`() {
        val from = cal(2026, 12, 21)
        val list = Holidays.upcoming(from, maxDays = 400)
        // 过去日期不会出现（daysUntil 必须 >= 0）
        list.forEach { assertTrue("${it.name} daysUntil=${it.daysUntil}", it.daysUntil >= 0) }
        // 今天：2026-12-21 是冬至的前一天，2026-12-22 冬至
        val winterSolstice = list.firstOrNull { it.name == "冬至" }
        assertNotNull(winterSolstice)
        assertEquals(1L, winterSolstice!!.daysUntil)
        assertTrue(winterSolstice.solarTerm)
        // 一整年内 24 个节气全部出现，且不重复
        val terms = list.filter { it.solarTerm }
        assertEquals(24, terms.size)
        assertEquals(24, terms.map { it.name }.distinct().size)
        // 重要节日存在
        val names = list.map { it.name }.toSet()
        assertTrue(names.contains("春节"))
        assertTrue(names.contains("中秋节"))
        // 清明是节气名不是节日名
        assertFalse(names.contains("清明节"))
        assertTrue(names.contains("清明"))
        assertTrue(names.contains("母亲节"))
        assertTrue(names.contains("父亲节"))
        assertTrue(names.contains("感恩节"))
    }

    @Test
    fun `upcoming 从过去日期起算也不会返回负数天数`() {
        // from 设为 2026-12-25，当天是圣诞节；之前的冬至（12-22）不应出现
        val list = Holidays.upcoming(cal(2026, 12, 25), maxDays = 400)
        assertEquals("圣诞节", list.first().name)
        assertEquals(0L, list.first().daysUntil)
        assertTrue(list.none { it.name == "冬至" && it.daysUntil < 0 })
        // 下一次冬至应是 2027-12-22，天数 = 362 天
        val nextWinter = list.first { it.name == "冬至" }
        assertEquals(cal(2027, 12, 22).timeInMillis, nextWinter.date.timeInMillis)
        assertEquals(362L, nextWinter.daysUntil)
    }
}

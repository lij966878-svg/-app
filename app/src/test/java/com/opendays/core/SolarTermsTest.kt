package com.opendays.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

/**
 * 二十四节气表测试。
 *
 * 日期表由 lunar_python（寿星天文历）对 1900–2099 逐年逐日扫描生成，
 * 这里验证关键年份日期、表结构完整性、边界处理与「下一个节气」查找。
 */
class SolarTermsTest {

    private fun cal(year: Int, month: Int, day: Int): Calendar =
        GregorianCalendar(year, month - 1, day).apply { DateHelper.zeroTime(this) }

    private fun dateText(year: Int, index: Int): String {
        val c = SolarTerms.dateOf(year, index)!!
        return "%d-%02d-%02d".format(
            c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)
        )
    }

    @Test
    fun `二十四节气名称顺序固定`() {
        assertEquals(24, SolarTerms.COUNT)
        assertEquals("小寒", SolarTerms.nameAt(0))
        assertEquals("大寒", SolarTerms.nameAt(1))
        assertEquals("立春", SolarTerms.nameAt(2))
        assertEquals("清明", SolarTerms.nameAt(6))
        assertEquals("夏至", SolarTerms.nameAt(11))
        assertEquals("冬至", SolarTerms.nameAt(23))
        assertNull(SolarTerms.nameAt(24))
        assertNull(SolarTerms.nameAt(-1))
        assertEquals(23, SolarTerms.indexOfName("冬至"))
        assertEquals(6, SolarTerms.indexOfName("清明"))
        assertEquals(-1, SolarTerms.indexOfName("不存在"))
    }

    @Test
    fun `2026 年二十四个节气日期全部正确`() {
        val expected = listOf(
            "2026-01-05", "2026-01-20", "2026-02-04", "2026-02-18",
            "2026-03-05", "2026-03-20", "2026-04-05", "2026-04-20",
            "2026-05-05", "2026-05-21", "2026-06-05", "2026-06-21",
            "2026-07-07", "2026-07-23", "2026-08-07", "2026-08-23",
            "2026-09-07", "2026-09-23", "2026-10-08", "2026-10-23",
            "2026-11-07", "2026-11-22", "2026-12-07", "2026-12-22"
        )
        expected.forEachIndexed { index, date ->
            assertEquals("${SolarTerms.nameAt(index)} 日期", date, dateText(2026, index))
        }
    }

    @Test
    fun `冬至日期在不同年份浮动一天`() {
        assertEquals("2025-12-21", dateText(2025, 23))
        assertEquals("2026-12-22", dateText(2026, 23))
        assertEquals("2027-12-22", dateText(2027, 23))
        assertEquals("2028-12-21", dateText(2028, 23))
    }

    @Test
    fun `立春与清明的年份差异`() {
        assertEquals("2025-02-03", dateText(2025, 2)) // 立春
        assertEquals("2026-02-04", dateText(2026, 2))
        assertEquals("2027-02-04", dateText(2027, 2))
        assertEquals("2025-04-04", dateText(2025, 6)) // 清明
        assertEquals("2026-04-05", dateText(2026, 6))
        assertEquals("2027-04-05", dateText(2027, 6))
        assertEquals("2028-04-04", dateText(2028, 6))
    }

    @Test
    fun `1900 到 2099 每年正好二十四个节气且日期递增`() {
        for (year in 1900..2099) {
            val dates = ArrayList<Calendar>(24)
            for (index in 0 until 24) {
                val date = SolarTerms.dateOf(year, index)
                assertNotNull("$year 年第 $index 个节气缺失", date)
                assertEquals("$year 年 ${SolarTerms.nameAt(index)} 月份", index / 2 + 1, date!!.get(Calendar.MONTH) + 1)
                val day = date.get(Calendar.DAY_OF_MONTH)
                assertTrue("$year 年 ${SolarTerms.nameAt(index)} 日期越界: $day", day in 1..31)
                // 用该日期反查必须能命中同一个节气
                assertEquals(SolarTerms.nameAt(index), SolarTerms.nameOf(date))
                dates.add(date)
            }
            dates.zipWithNext().forEach { (a, b) ->
                assertTrue("$year 年节气日期必须递增", DateHelper.daysBetween(a, b) > 0)
            }
        }
    }

    @Test
    fun `年份或下标越界返回 null 且不崩溃`() {
        assertNull(SolarTerms.dateOf(1899, 0))
        assertNull(SolarTerms.dateOf(2100, 0))
        assertNull(SolarTerms.dateOf(2026, -1))
        assertNull(SolarTerms.dateOf(2026, 24))
        assertNull(SolarTerms.nameOf(cal(1899, 12, 22)))
        assertNull(SolarTerms.nameOf(cal(2100, 12, 22)))
    }

    @Test
    fun `nameOf 只在该日确实是节气时返回名称`() {
        assertEquals("冬至", SolarTerms.nameOf(cal(2026, 12, 22)))
        assertNull(SolarTerms.nameOf(cal(2026, 12, 21)))
        assertNull(SolarTerms.nameOf(cal(2026, 12, 23)))
        assertEquals("立春", SolarTerms.nameOf(cal(2026, 2, 4)))
        assertNull(SolarTerms.nameOf(cal(2026, 2, 3)))
    }

    @Test
    fun `nextDateOnOrAfter 找今天起下一次该节气`() {
        // 今天是 2026-12-23，刚过冬至 → 下一次冬至 2027-12-22
        val nextWinter = SolarTerms.nextDateOnOrAfter(23, cal(2026, 12, 23))
        assertNotNull(nextWinter)
        assertEquals("2027-12-22", dateTextFrom(nextWinter!!))
        // 当天正好是冬至 → 返回当天
        val sameDay = SolarTerms.nextDateOnOrAfter(23, cal(2026, 12, 22))
        assertEquals("2026-12-22", dateTextFrom(sameDay!!))
        // 今天是一月初，小寒（1/5）还没到 → 当年小寒
        val minorCold = SolarTerms.nextDateOnOrAfter(0, cal(2026, 1, 1))
        assertEquals("2026-01-05", dateTextFrom(minorCold!!))
        // 非法下标返回 null
        assertNull(SolarTerms.nextDateOnOrAfter(-1, cal(2026, 1, 1)))
        assertNull(SolarTerms.nextDateOnOrAfter(24, cal(2026, 1, 1)))
    }

    private fun dateTextFrom(c: Calendar): String =
        "%d-%02d-%02d".format(
            c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)
        )
}

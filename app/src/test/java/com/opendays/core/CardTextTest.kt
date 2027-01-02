package com.opendays.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

class CardTextTest {

    private fun cal(year: Int, month: Int, day: Int): Calendar = GregorianCalendar(year, month - 1, day)

    @Test
    fun `过去事件底部显示起始日和星期`() {
        // 2026-11-22 是星期日
        val due = cal(2026, 11, 22)
        assertEquals("星期日", CardText.weekdayFull(due))
        assertEquals(
            "起始日：2026-11-22 星期日",
            CardText.footer(FormatHelper.State.PASSED, due)
        )
    }

    @Test
    fun `未来事件显示目标日，今天显示日期`() {
        assertEquals("目标日：2026-12-25 星期五", CardText.footer(FormatHelper.State.UPCOMING, cal(2026, 12, 25)))
        assertEquals("日期：2026-12-29 星期二", CardText.footer(FormatHelper.State.TODAY, cal(2026, 12, 29)))
        assertEquals("起始日：2026-03-01 星期日", CardText.footer(FormatHelper.State.ACCUMULATED, cal(2026, 3, 1)))
    }

    @Test
    fun `日期固定补零`() {
        assertEquals("2026-01-05", CardText.isoDate(cal(2026, 1, 5)))
        assertEquals("星期一", CardText.weekdayFull(cal(2026, 1, 5)))
    }

    @Test
    fun `结束日说明行`() {
        assertEquals("结束日：2026-12-01 星期二", CardText.endDateLine(cal(2026, 12, 1)))
    }

    @Test
    fun `大数字文案与字号随位数变化`() {
        assertEquals("今天", CardText.numberText(FormatHelper.State.TODAY, 0))
        assertEquals("37", CardText.numberText(FormatHelper.State.PASSED, 37))
        assertEquals("128", CardText.numberText(FormatHelper.State.UPCOMING, 128))
        assertEquals(64f, CardText.numberTextSizeSp("今天"))
        assertEquals(112f, CardText.numberTextSizeSp("37"))
        assertEquals(96f, CardText.numberTextSizeSp("128"))
        assertEquals(76f, CardText.numberTextSizeSp("1024"))
        assertTrue(CardText.numberTextSizeSp("1234567") < 60f)
    }

    @Test
    fun `导出文件名去掉非法字符并带时间戳`() {
        val now = GregorianCalendar(2026, 11, 29, 16, 25, 49)
        val name = CardText.exportFileName("在一起/2026:纪念?", now)
        assertEquals("倒数日_在一起_2026_纪念_20261229_162549.png", name)
        // 空白名字回退 event
        assertEquals("倒数日_event_20261229_162549.png", CardText.exportFileName("   ", now))
        // 超长事件名截断到 20 字
        val long = "一".repeat(40)
        val file = CardText.exportFileName(long, now)
        assertTrue(file.startsWith("倒数日_" + "一".repeat(20) + "_20261229_162549.png"))
    }

    @Test
    fun `分享图顶部日期行按保存当天生成并固定补零`() {
        assertEquals("TODAY 2027 · 01 · 02", CardText.todayLine(cal(2027, 1, 2)))
        assertEquals("TODAY 2026 · 12 · 29", CardText.todayLine(cal(2026, 12, 29)))
    }

    @Test
    fun `分享图超大天数按位数缩小且不会超出卡片`() {
        assertEquals(250f, CardText.posterNumberSizePx("今天"))
        assertEquals(372f, CardText.posterNumberSizePx("41"))
        assertEquals(372f, CardText.posterNumberSizePx("128"))
        assertEquals(330f, CardText.posterNumberSizePx("1024"))
        assertEquals(280f, CardText.posterNumberSizePx("10000"))
        assertTrue(CardText.posterNumberSizePx("123456") < CardText.posterNumberSizePx("12345"))
        assertTrue(CardText.posterNumberSizePx("1234567") < CardText.posterNumberSizePx("123456"))
    }
}

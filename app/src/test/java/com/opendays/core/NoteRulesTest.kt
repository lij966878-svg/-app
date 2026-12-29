package com.opendays.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

class NoteRulesTest {

    @Test
    fun `列表标题优先用标题，空标题取正文第一行`() {
        assertEquals("学期计划", NoteRules.displayTitle("学期计划", "正文"))
        assertEquals("第一行内容", NoteRules.displayTitle("", "\n\n  第一行内容\n第二行"))
        assertEquals("第一行内容", NoteRules.displayTitle("   ", "第一行内容"))
        // 正文第一行过长时截断并加省略号
        val longLine = "字".repeat(50)
        val title = NoteRules.displayTitle("", longLine)
        assertEquals(NoteRules.MAX_TITLE_CHARS + 1, title.length)
        assertTrue(title.endsWith("…"))
    }

    @Test
    fun `标题和正文都为空时显示无标题笔记`() {
        assertEquals(NoteRules.UNTITLED, NoteRules.displayTitle("", ""))
        assertEquals(NoteRules.UNTITLED, NoteRules.displayTitle("  ", "\n  \n"))
    }

    @Test
    fun `正文摘要压成一行并截断`() {
        assertEquals("第一行 第二行 第三行", NoteRules.preview("  第一行\n\n第二行\t第三行  "))
        val long = "字".repeat(NoteRules.MAX_PREVIEW_CHARS + 20)
        val p = NoteRules.preview(long)
        assertEquals(NoteRules.MAX_PREVIEW_CHARS + 1, p.length)
        assertTrue(p.endsWith("…"))
        assertEquals("", NoteRules.preview("   "))
    }

    @Test
    fun `空白判断`() {
        assertTrue(NoteRules.isBlank("", ""))
        assertTrue(NoteRules.isBlank("  ", "\n"))
        assertFalse(NoteRules.isBlank("标题", ""))
        assertFalse(NoteRules.isBlank("", "正文"))
    }

    @Test
    fun `修改时间今天按今天显示，同年按月日，跨年按年月日`() {
        val now = GregorianCalendar(2026, Calendar.DECEMBER, 29, 16, 22, 0).timeInMillis
        val todayEarlier = GregorianCalendar(2026, Calendar.DECEMBER, 29, 9, 5, 0).timeInMillis
        val sameYear = GregorianCalendar(2026, Calendar.DECEMBER, 1, 8, 30, 0).timeInMillis
        val lastYear = GregorianCalendar(2025, Calendar.NOVEMBER, 20, 10, 0, 0).timeInMillis
        assertTrue(NoteRules.formatTime(todayEarlier, now).startsWith("今天 "))
        assertTrue(NoteRules.formatTime(todayEarlier, now).contains("09:05"))
        assertTrue(NoteRules.formatTime(sameYear, now).startsWith("12月1日"))
        assertTrue(NoteRules.formatTime(sameYear, now).contains("08:30"))
        assertEquals("2025年11月20日", NoteRules.formatTime(lastYear, now))
    }

    @Test
    fun `完整时间格式`() {
        val millis = GregorianCalendar(2026, Calendar.DECEMBER, 29, 16, 22, 0).timeInMillis
        assertEquals("2026-12-29 16:22", NoteRules.formatFullTime(millis))
    }
}

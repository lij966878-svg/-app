package com.opendays.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DurationFormat 测试 —— 对应原版 cb6（TimeUtils）。
 *
 * 注意：原版有个边界 bug —— `if (sec > 86400)` 用的是严格大于，
 * 导致正好 86400 秒输出 "24h" 而不是 "1d"。
 * 本重写修正为 `>=`，下面第 2 条用例显式钉住这个新行为。
 */
class DurationFormatTest {

    @Test
    fun `零值`() {
        assertEquals("0s", DurationFormat.format(0))
    }

    @Test
    fun `正好一天应为1d而不是24h（对原版bug的修正）`() {
        assertEquals("1d 0h 0m 0s", DurationFormat.format(86_400_000L))
    }

    @Test
    fun `一天多一小时`() {
        assertEquals("1d 1h 0m 0s", DurationFormat.format(90_000_000L))
    }

    @Test
    fun `不足一天只显示时分秒`() {
        assertEquals("2h 3m 4s", DurationFormat.format((2 * 3600 + 3 * 60 + 4) * 1000L))
    }

    @Test
    fun `只有秒`() {
        assertEquals("45s", DurationFormat.format(45_000L))
    }

    @Test
    fun `只有分`() {
        assertEquals("1m 0s", DurationFormat.format(60_000L))
    }

    @Test
    fun `负值带减号`() {
        val text = DurationFormat.format(-3_600_000L)
        assertTrue("负值应带减号，实际 $text", text.startsWith("-"))
        assertTrue("负值应含 1h，实际 $text", text.contains("1h"))
    }

    @Test
    fun `毫秒被截断`() {
        assertEquals("1s", DurationFormat.format(1_999L))
    }

    // ---------------------------------------------------------------
    // countdown
    // ---------------------------------------------------------------

    @Test
    fun `倒计时含天`() {
        val now = 0L
        val due = 3L * 86_400_000L + 12L * 3_600_000L + 5L * 60_000L + 9_000L
        val text = DurationFormat.countdown(due, now)
        assertTrue("应含 3天，实际 $text", text.contains("3天"))
        assertTrue("应含 12:05:09，实际 $text", text.contains("12:05:09"))
    }

    @Test
    fun `倒计时不足一天`() {
        val text = DurationFormat.countdown(3_600_000L + 60_000L + 1_000L, 0L)
        assertEquals("01:01:01", text)
    }

    @Test
    fun `倒计时已过带前缀`() {
        val text = DurationFormat.countdown(0L, 2L * 86_400_000L)
        assertTrue("已过应带「已过」前缀，实际 $text", text.contains("已过"))
    }

    // ---------------------------------------------------------------
    // relative
    // ---------------------------------------------------------------

    @Test
    fun `一分钟内是刚刚`() {
        assertEquals("刚刚", DurationFormat.relative(30_000L))
    }

    @Test
    fun `分钟级`() {
        assertEquals("5 分钟后", DurationFormat.relative(5 * 60_000L))
        assertEquals("5 分钟前", DurationFormat.relative(-5 * 60_000L))
    }

    @Test
    fun `小时级`() {
        assertEquals("3 小时后", DurationFormat.relative(3 * 3_600_000L))
    }

    @Test
    fun `天级`() {
        assertEquals("7 天后", DurationFormat.relative(7L * 86_400_000L))
    }

    @Test
    fun `月级`() {
        assertEquals("2 个月后", DurationFormat.relative(60L * 86_400_000L))
    }

    @Test
    fun `年级`() {
        assertEquals("2 年后", DurationFormat.relative(730L * 86_400_000L))
    }
}

package com.opendays.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar

class FestivalMatcherTest {

    private fun cal(year: Int, month: Int, day: Int): Calendar =
        GregorianCalendar(year, month - 1, day).apply { DateHelper.zeroTime(this) }

    @Test
    fun `同名每年重复的节日视为已加入`() {
        val existing = cal(2026, 12, 25)
        val festival = cal(2026, 12, 25)
        assertTrue(
            FestivalMatcher.isSameFestival(
                existingName = "圣诞节",
                existingLunar = false,
                existingDueDate = existing,
                existingRepeatType = RepeatResolver.RepeatType.YEARLY.code,
                festivalName = "圣诞节",
                festivalLunar = false,
                festivalDate = festival
            )
        )
    }

    @Test
    fun `往年同名农历节日也视为已加入`() {
        val existing = cal(2025, 1, 29) // 2025 年春节
        val festival = cal(2026, 2, 17) // 2026 年春节
        assertTrue(
            FestivalMatcher.isSameFestival(
                existingName = "春节",
                existingLunar = true,
                existingDueDate = existing,
                existingRepeatType = RepeatResolver.RepeatType.YEARLY.code,
                festivalName = "春节",
                festivalLunar = true,
                festivalDate = festival
            )
        )
    }

    @Test
    fun `同名但不同日期且非重复不算重复`() {
        val existing = cal(2024, 12, 25)
        assertFalse(
            FestivalMatcher.isSameFestival(
                existingName = "圣诞节",
                existingLunar = false,
                existingDueDate = existing,
                existingRepeatType = RepeatResolver.RepeatType.NONE.code,
                festivalName = "圣诞节",
                festivalLunar = false,
                festivalDate = cal(2026, 12, 25)
            )
        )
    }

    @Test
    fun `不同节日不算重复`() {
        assertFalse(
            FestivalMatcher.isSameFestival(
                existingName = "平安夜",
                existingLunar = false,
                existingDueDate = cal(2026, 12, 24),
                existingRepeatType = RepeatResolver.RepeatType.YEARLY.code,
                festivalName = "圣诞节",
                festivalLunar = false,
                festivalDate = cal(2026, 12, 25)
            )
        )
    }

    @Test
    fun `已加入的节气（按节气重复）视为已加入`() {
        assertTrue(
            FestivalMatcher.isSameFestival(
                existingName = "冬至",
                existingLunar = false,
                existingDueDate = cal(2026, 12, 22),
                existingRepeatType = RepeatResolver.RepeatType.SOLAR_TERM.code,
                festivalName = "冬至",
                festivalLunar = false,
                festivalDate = cal(2027, 12, 22)
            )
        )
    }

    @Test
    fun `已加入的浮动阳历节日（按星期重复）视为已加入`() {
        assertTrue(
            FestivalMatcher.isSameFestival(
                existingName = "母亲节",
                existingLunar = false,
                existingDueDate = cal(2026, 5, 10),
                existingRepeatType = RepeatResolver.RepeatType.FLOATING_SOLAR.code,
                festivalName = "母亲节",
                festivalLunar = false,
                festivalDate = cal(2027, 5, 9)
            )
        )
    }

    @Test
    fun `非重复的同名节日日期不同不算已加入`() {
        assertFalse(
            FestivalMatcher.isSameFestival(
                existingName = "冬至",
                existingLunar = false,
                existingDueDate = cal(2025, 12, 21),
                existingRepeatType = RepeatResolver.RepeatType.NONE.code,
                festivalName = "冬至",
                festivalLunar = false,
                festivalDate = cal(2026, 12, 22)
            )
        )
    }
}

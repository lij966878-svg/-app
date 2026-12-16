package com.opendays.core

import java.util.Calendar

/**
 * 事件在界面上的「展示日期」。
 *
 * 对重复事件来说，数据库里保存的是「首次/原始目标日期」；
 * 界面和提醒应该展示「今天起最近一次发生日」，否则跨过年限后
 * 会把每年重复的节日/纪念日永远显示成「已经 N 天」。
 */
object EventSchedule {

    /** 取从今天起最近一次发生日；不重复事件原样返回归零后的目标日期 */
    fun displayDue(
        dueDate: Calendar,
        type: RepeatResolver.RepeatType,
        interval: Int,
        lunar: Boolean,
        today: Calendar = DateHelper.todayZero()
    ): Calendar {
        val base = (dueDate.clone() as Calendar).apply { DateHelper.zeroTime(this) }
        if (type == RepeatResolver.RepeatType.NONE) return base
        return RepeatResolver.nextOccurrence(base, type, interval, lunar, today)
    }

    /**
     * 展示用结束日期。
     *
     * 区间 + 重复的事件，保持原始区间长度，平移到最近一次发生日；
     * 不重复或没有结束日则返回原结束日/ null。
     */
    fun displayEnd(
        dueDate: Calendar,
        endDate: Calendar?,
        hasEndDate: Boolean,
        type: RepeatResolver.RepeatType,
        displayDue: Calendar
    ): Calendar? {
        if (!hasEndDate || endDate == null) return null
        val baseEnd = (endDate.clone() as Calendar).apply { DateHelper.zeroTime(this) }
        if (type == RepeatResolver.RepeatType.NONE) return baseEnd
        val spanDays = DateHelper.daysBetween(dueDate, baseEnd)
        if (spanDays < 0) return baseEnd
        return (displayDue.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, spanDays.toInt())
        }
    }
}

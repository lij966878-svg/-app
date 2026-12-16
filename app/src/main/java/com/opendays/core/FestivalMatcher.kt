package com.opendays.core

import java.util.Calendar

/**
 * 判断一条已有事件是否和「节日推荐」里的某个节日冲突。
 *
 * 冲突规则：
 *  1. 事件名相同，且农历/阳历属性一致 —— 说明这个节日已经加入过（即使目标是往年的日期）；
 *  2. 事件名相同，且目标日期正好是同一天 —— 兼容用户手动添加的同名节日。
 */
object FestivalMatcher {

    fun isSameFestival(
        existingName: String,
        existingLunar: Boolean,
        existingDueDate: Calendar,
        existingRepeatType: Int,
        festivalName: String,
        festivalLunar: Boolean,
        festivalDate: Calendar
    ): Boolean {
        if (!Holidays.sameName(existingName, festivalName)) return false
        // 同一天的手动事件，或已经设为「每年重复」的节日事件，都视为已加入
        if (DateHelper.daysBetween(existingDueDate, festivalDate) == 0L) return true
        if (existingRepeatType == RepeatResolver.RepeatType.YEARLY.code) return true
        return false
    }
}

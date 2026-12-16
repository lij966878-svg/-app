package com.opendays.core

import java.util.Calendar

/**
 * 计算下一次提醒时间（纯函数，便于单元测试）。
 *
 * 规则：提醒时刻是「下一次发生日」的 [remindHour]:00。
 *  - 不重复事件：目标日已过（或当天提醒时刻已过）则不再排；
 *  - 重复事件：到期提醒后自动推进到下一次发生日；如果当天 9:00 已过，
 *    从明天开始找下一次，避免「今天这次已经过了 → 直接返回 null 不再提醒」。
 */
object ReminderTimes {

    fun nextTriggerMillis(
        dueDate: Calendar,
        type: RepeatResolver.RepeatType,
        interval: Int,
        lunar: Boolean,
        now: Calendar,
        remindHour: Int = 9
    ): Long? {
        val nowMillis = now.timeInMillis
        val base = (dueDate.clone() as Calendar).apply { DateHelper.zeroTime(this) }

        fun slot(day: Calendar): Calendar =
            (day.clone() as Calendar).apply {
                DateHelper.zeroTime(this)
                set(Calendar.HOUR_OF_DAY, remindHour)
            }

        if (type == RepeatResolver.RepeatType.NONE) {
            val candidate = slot(base)
            return candidate.timeInMillis.takeIf { it > nowMillis }
        }

        val today = (now.clone() as Calendar).apply { DateHelper.zeroTime(this) }
        var occurrence = RepeatResolver.nextOccurrence(base, type, interval, lunar, today)
        var candidate = slot(occurrence)
        if (candidate.timeInMillis > nowMillis) return candidate.timeInMillis

        // 今天这次已经过了：从明天开始找下一次发生日
        val tomorrow = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
        occurrence = RepeatResolver.nextOccurrence(base, type, interval, lunar, tomorrow)
        candidate = slot(occurrence)
        return candidate.timeInMillis
    }
}

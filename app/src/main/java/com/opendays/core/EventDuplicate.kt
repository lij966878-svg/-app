package com.opendays.core

import java.util.Calendar

/**
 * 事件判重：同名 + 同一天（忽略时分秒）视为重复。
 *
 * 新建/编辑保存前调用，避免用户在节日推荐里加过一次后又在编辑页手动重复添加。
 */
object EventDuplicate {

    fun isDuplicate(
        existingId: String,
        existingName: String,
        existingDueDate: Calendar,
        candidateId: String,
        candidateName: String,
        candidateDueDate: Calendar
    ): Boolean {
        if (existingId == candidateId) return false
        if (existingName.trim() != candidateName.trim()) return false
        return DateHelper.daysBetween(existingDueDate, candidateDueDate) == 0L
    }

    /**
     * 保存前的完整判重语义：同名 + 同一天只阻止「同一种可见范围」的重复。
     *
     *  - 倒数日里的事件（[existingCalendarOnly] = false，会同时显示在日历）与仅日历事件
     *    不是同一类：同一天可以既有倒数日事件，又有仅在日历显示的事件；
     *  - 「仅日历」事件只和「仅日历」事件判重，倒数日事件只和倒数日事件判重；
     *  - 其余规则与 [isDuplicate] 相同（同一条自身不算重复、不同名不算重复）。
     */
    fun isDuplicateForScope(
        existingId: String,
        existingName: String,
        existingDueDate: Calendar,
        existingCalendarOnly: Boolean,
        candidateId: String,
        candidateName: String,
        candidateDueDate: Calendar,
        candidateCalendarOnly: Boolean
    ): Boolean {
        if (existingCalendarOnly != candidateCalendarOnly) return false
        return isDuplicate(
            existingId = existingId,
            existingName = existingName,
            existingDueDate = existingDueDate,
            candidateId = candidateId,
            candidateName = candidateName,
            candidateDueDate = candidateDueDate
        )
    }
}

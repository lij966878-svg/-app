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
}

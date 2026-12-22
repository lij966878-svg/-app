package com.opendays.core

/**
 * 日历里「点某天直接加事件」这个小界面的纯规则（便于单元测试）。
 *
 * 这里创建的事件只属于日历这一天：不进入倒数日、不进提醒，规则与 [com.opendays.data.EventEntity.calendarOnly] 一致。
 */
object QuickAddRules {

    /** 事件名最大长度（与布局 maxLength 保持一致） */
    const val MAX_NAME_LENGTH = 40

    enum class NameError { EMPTY, TOO_LONG }

    /** 校验事件名；通过返回 null，不通过返回对应错误 */
    fun validateName(raw: String): NameError? {
        val name = raw.trim()
        return when {
            name.isEmpty() -> NameError.EMPTY
            name.length > MAX_NAME_LENGTH -> NameError.TOO_LONG
            else -> null
        }
    }

    /** 规范化后的事件名（去掉首尾空白） */
    fun normalizeName(raw: String): String = raw.trim()
}

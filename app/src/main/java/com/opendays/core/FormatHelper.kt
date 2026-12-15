package com.opendays.core

import java.util.Calendar

/**
 * 文案组装 —— 逆向自 com.clover.daysmatter.ny2（FormatHelper）
 *
 * 「倒数日」的核心状态机：同一个事件按今天与目标日期的关系，
 * 在 今天 / 还有 / 累计 / 已经 四种文案间切换。
 */
object FormatHelper {

    /** 事件相对今天的状态 */
    enum class State {
        TODAY,       // 就是今天
        UPCOMING,    // 未来 → 倒数
        PASSED,      // 过去 → 正数
        ACCUMULATED  // 已过结束日 → 累计（区间事件）
    }

    /**
     * 判断状态。
     *
     * @param dueDate     目标日期
     * @param endDate     结束日期（区间事件才有）
     * @param hasEndDate  是否区间事件
     * @param today       基准今天
     */
    fun resolveState(
        dueDate: Calendar,
        endDate: Calendar? = null,
        hasEndDate: Boolean = false,
        today: Calendar = DateHelper.todayZero()
    ): State {
        val diffToDue = DateHelper.daysBetween(today, dueDate)   // 目标 - 今天
        val isToday = diffToDue == 0L

        if (isToday) return State.TODAY

        // 目标在未来
        if (diffToDue > 0) return State.UPCOMING

        // 目标已过：若是区间事件且还没过结束日，仍是 PASSED（天数继续走）
        if (hasEndDate && endDate != null) {
            val diffToEnd = DateHelper.daysBetween(today, endDate)
            if (diffToEnd < 0) return State.ACCUMULATED
        }
        return State.PASSED
    }

    /**
     * 组装标题文案。
     *
     * 对应原版 ny2.OooO00o(title, isToday, isOutOfDate, isOutOfEndDate, includeDueDate, ctx, isAnniversary)
     *
     * @param title          事件名
     * @param state          状态
     * @param includeDueDate 是否把当天算进天数
     * @param isAnniversary  是否纪念日（影响「今天」的措辞）
     */
    fun headline(
        title: String,
        state: State,
        includeDueDate: Boolean = false,
        isAnniversary: Boolean = false
    ): String {
        val t = title.trim()
        return when (state) {
            State.TODAY -> if (isAnniversary) "纪念日就是今天 $t" else "今天是$t"
            State.UPCOMING -> "距离$t"
            State.ACCUMULATED -> "累计$t"
            State.PASSED -> if (includeDueDate) "${t}已包含当天" else "${t}已经"
        }
    }

    /**
     * 数字部分（天数/年月周天）的展示值。
     *
     * 原版规则：
     *   - 今天        → 0（只显示「今天」）
     *   - 未来        → 距今天数（正数，前面配「还有」）
     *   - 过去        → 已过天数（正数，正数模式）
     *   - includeDueDate → 天数 +1
     */
    fun dayCount(
        dueDate: Calendar,
        today: Calendar = DateHelper.todayZero(),
        includeDueDate: Boolean = false
    ): Long {
        // daysBetween(today, due)：未来为正、过去为负；取绝对值即天数
        var days = kotlin.math.abs(DateHelper.daysBetween(today, dueDate))
        if (includeDueDate && days > 0) days += 1
        return days
    }

    /**
     * 日期描述行。
     *
     * 对应原版 ny2.OooO0O0(cal, endCal, hasEnd, showRange, lunar, ctx)
     */
    fun dateLine(
        dueDate: Calendar,
        endDate: Calendar? = null,
        hasEndDate: Boolean = false,
        lunar: Boolean = false,
        style: DateHelper.DateStyle = DateHelper.DateStyle.CN_MONTH_DAY_YEAR,
        today: Calendar = DateHelper.todayZero()
    ): String {
        val isFuture = DateHelper.daysBetween(today, dueDate) >= 0
        val dueText = DateHelper.format(dueDate, style, lunar)

        if (!hasEndDate || endDate == null) {
            return if (isFuture) "开始于 $dueText" else "结束于 $dueText"
        }
        val endText = DateHelper.format(endDate, style, lunar)
        return "$dueText ~ $endText"
    }

    /**
     * 中英文混排空格处理。
     *
     * 对应原版 ny2.OooO0o(context, title)，原版按 CN/HK/TW 与其他语言分支。
     * 规则：中文环境下只在首/尾是 ASCII 字母时补空格，不做整体 trim。
     */
    fun padForCjk(text: String?, chinese: Boolean = true): String? {
        if (text.isNullOrEmpty()) return null
        if (!chinese) return " ${text.trim()} "

        var s = text
        if (isAsciiLetter(s.first())) s = " $s"
        if (isAsciiLetter(s.last())) s = "$s "
        return s
    }

    private fun isAsciiLetter(c: Char) = c in 'a'..'z' || c in 'A'..'Z'

    /**
     * 顶部统计文案：总数 / 本周到期 / 已过期，用于列表页头部。
     */
    fun summary(events: List<EventSummary>, today: Calendar = DateHelper.todayZero()): String {
        if (events.isEmpty()) return "还没有事件"
        var thisWeek = 0
        var passed = 0
        for (e in events) {
            val d = DateHelper.daysBetween(today, e.dueDate)
            if (d > 0 && d <= 7) thisWeek++
            if (d < 0) passed++
        }
        return buildString {
            append(events.size).append(" 个事件")
            if (thisWeek > 0) append(" · 本周 ").append(thisWeek)
            if (passed > 0) append(" · 已过 ").append(passed)
        }
    }

    /** 极小的事件投影，避免 summary 依赖完整实体 */
    data class EventSummary(val name: String, val dueDate: Calendar)
}

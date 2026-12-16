package com.opendays.core

import java.util.Calendar

/**
 * 重复事件在某段时间内的「所有发生日」。
 *
 * 日历月视图需要这个：一个「每周三」的事件，在本月应该标出 4~5 天，
 * 而不是只标下次发生的那一天。
 *
 * 复用了 [RepeatResolver.nextOccurrence] 的推进逻辑，不另写一套规则 ——
 * 保证日历上的日期和列表里显示的天数完全一致。
 */
object Occurrences {

    /** 防止异常参数导致死循环 */
    private const val MAX_ITERATIONS = 400

    /**
     * 列出事件在 [from, to] 区间内的所有发生日（含端点，日期均已归零）。
     *
     * @param dueDate   事件原始目标日期
     * @param type      重复类型
     * @param interval  重复间隔（0 视为 1）
     * @param lunar     是否农历
     * @param from      区间开始（0 点）
     * @param to        区间结束（0 点）
     * @return 升序排列的发生日列表；不重复事件若落在区间内则只返回它自己
     */
    fun inRange(
        dueDate: Calendar,
        type: RepeatResolver.RepeatType,
        interval: Int,
        lunar: Boolean,
        from: Calendar,
        to: Calendar
    ): List<Calendar> {
        val start = (from.clone() as Calendar).apply { DateHelper.zeroTime(this) }
        val end = (to.clone() as Calendar).apply { DateHelper.zeroTime(this) }
        // daysBetween(from, to) = to - from
        if (DateHelper.daysBetween(start, end) < 0) return emptyList()

        val due = (dueDate.clone() as Calendar).apply { DateHelper.zeroTime(this) }

        // 不重复：只看它自己是否在区间内
        if (type == RepeatResolver.RepeatType.NONE) {
            val inRange = DateHelper.daysBetween(start, due) >= 0 &&
                    DateHelper.daysBetween(due, end) >= 0
            return if (inRange) listOf(due) else emptyList()
        }

        val result = ArrayList<Calendar>()

        // 从「不早于区间开始」的第一期开始推
        var cursor = RepeatResolver.nextOccurrence(due, type, interval, lunar, start)

        // 极端情况：无风/非法参数下可能推不出来，直接兜底
        var guard = 0
        while (DateHelper.daysBetween(cursor, end) >= 0 && guard++ < MAX_ITERATIONS) {
            // cursor <= end；cursor >= start 时计入
            if (DateHelper.daysBetween(start, cursor) >= 0) {
                result.add(cursor.clone() as Calendar)
            }
            val next = RepeatResolver.nextOccurrence(
                dueDate = cursor,
                type = type,
                interval = interval,
                lunar = lunar,
                today = (cursor.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
            )
            // 没推进就退出，防止死循环
            if (DateHelper.daysBetween(cursor, next) <= 0) break
            cursor = next
        }

        return result
    }

    /**
     * 按「日」把区间内的事件归并成 map。
     *
     * @return key = "yyyy-M-d"（归零后的日级键），value = 该日发生的事件 key 列表
     */
    fun groupByDay(
        events: List<Spec>,
        from: Calendar,
        to: Calendar
    ): Map<String, List<String>> {
        val map = LinkedHashMap<String, MutableList<String>>()
        events.forEach { spec ->
            inRange(spec.dueDate, spec.type, spec.interval, spec.lunar, from, to).forEach { day ->
                val key = dayKey(day)
                map.getOrPut(key) { ArrayList() }.add(spec.id)
            }
        }
        return map
    }

    /** 日级键：yyyy-M-d（不带补零，和业务日志一致） */
    fun dayKey(day: Calendar): String =
        "${day.get(Calendar.YEAR)}-${day.get(Calendar.MONTH) + 1}-${day.get(Calendar.DAY_OF_MONTH)}"

    /** 供 [groupByDay] 使用的事件投影 */
    data class Spec(
        val id: String,
        val dueDate: Calendar,
        val type: RepeatResolver.RepeatType,
        val interval: Int,
        val lunar: Boolean
    )
}

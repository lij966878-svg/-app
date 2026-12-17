package com.opendays.core

/**
 * 首页顶部「撕页」卡片的数据（方向A 纸本年历）。
 *
 * 规则：取「离今天最近、还没有过去」的那件事作为主卡；
 * 如果所有事件都已过去，就取最近过去的一件，文案改为「已经 N 天」。
 *
 * 纯 Kotlin，不依赖 Android，可直接单元测试。
 */
object HomeHero {

    data class Model(
        /** 事件 ID（点击主卡时用来打开编辑页） */
        val eventId: String,
        /** 事件名 */
        val name: String,
        /** 状态：UPCOMING / TODAY / PASSED */
        val state: FormatHelper.State,
        /** 天数（非负） */
        val days: Long,
        /** 目标日期（用于显示 2026-12-24 / 12月24日 周四） */
        val dueDate: java.util.Calendar,
        /** 是否重复事件（用于小标签） */
        val repeating: Boolean
    )

    /**
     * 从已经排好序的事件里选出主卡。
     *
     * @param events 首页可见事件（已过滤分类、已排除回收站）
     * @param today 今天 0 点
     * @param dueOf 取某个事件「今天起最近一次发生日」
     */
    fun pick(
        events: List<com.opendays.data.EventEntity>,
        today: java.util.Calendar,
        dueOf: (com.opendays.data.EventEntity) -> java.util.Calendar
    ): Model? {
        if (events.isEmpty()) return null

        val upcoming = events
            .map { it to dueOf(it) }
            .map { (entity, due) ->
                val diff = DateHelper.daysBetween(today, due) // due - today
                Triple(entity, due, diff)
            }
            .filter { it.third >= 0 }
            .minByOrNull { it.third }

        if (upcoming != null) {
            val (entity, due, diff) = upcoming
            return Model(
                eventId = entity.eventId,
                name = entity.name,
                state = if (diff == 0L) FormatHelper.State.TODAY else FormatHelper.State.UPCOMING,
                days = kotlin.math.abs(diff),
                dueDate = due,
                repeating = entity.repeat != RepeatResolver.RepeatType.NONE
            )
        }

        // 全都过去了：取最近过去的一件
        val past = events
            .map { it to dueOf(it) }
            .map { (entity, due) -> Triple(entity, due, DateHelper.daysBetween(today, due)) }
            .filter { it.third < 0 }
            .maxByOrNull { it.third }
            ?: return null
        val (entity, due, diff) = past
        return Model(
            eventId = entity.eventId,
            name = entity.name,
            state = FormatHelper.State.PASSED,
            days = kotlin.math.abs(diff),
            dueDate = due,
            repeating = entity.repeat != RepeatResolver.RepeatType.NONE
        )
    }
}

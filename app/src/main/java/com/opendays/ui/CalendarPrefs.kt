package com.opendays.ui

import android.content.Context

/**
 * 日历页的显示偏好（与业务数据分开存储，纯展示设置）。
 *
 *  - hiddenEventIds：在「管理日历事件」里被取消勾选的事件
 *  - filterTarget / filterMilestone / filterRepeat：日历顶部三个筛选开关
 *  - source：首页事件 / 置顶事件
 */
object CalendarPrefs {

    private const val PREFS = "calendar_prefs"
    private const val KEY_HIDDEN = "hidden_event_ids"
    private const val KEY_FILTER_TARGET = "filter_target"
    private const val KEY_FILTER_MILESTONE = "filter_milestone"
    private const val KEY_FILTER_REPEAT = "filter_repeat"
    private const val KEY_SOURCE = "source"

    fun hiddenIds(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY_HIDDEN, emptySet())
            ?.toSet()
            .orEmpty()

    fun setHiddenIds(context: Context, ids: Set<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_HIDDEN, ids.toSet())
            .apply()
    }

    fun setEventHidden(context: Context, eventId: String, hidden: Boolean) {
        val current = hiddenIds(context).toMutableSet()
        if (hidden) current.add(eventId) else current.remove(eventId)
        setHiddenIds(context, current)
    }

    fun isEventHidden(context: Context, eventId: String): Boolean =
        eventId in hiddenIds(context)

    fun filterTarget(context: Context): Boolean = prefs(context).getBoolean(KEY_FILTER_TARGET, true)
    fun filterMilestone(context: Context): Boolean = prefs(context).getBoolean(KEY_FILTER_MILESTONE, true)
    fun filterRepeat(context: Context): Boolean = prefs(context).getBoolean(KEY_FILTER_REPEAT, true)
    fun source(context: Context): CalendarSource =
        if (prefs(context).getString(KEY_SOURCE, null) == CalendarSource.PINNED.name) {
            CalendarSource.PINNED
        } else {
            CalendarSource.HOME
        }

    fun setFilterTarget(context: Context, value: Boolean) = edit(context).putBoolean(KEY_FILTER_TARGET, value).apply()
    fun setFilterMilestone(context: Context, value: Boolean) = edit(context).putBoolean(KEY_FILTER_MILESTONE, value).apply()
    fun setFilterRepeat(context: Context, value: Boolean) = edit(context).putBoolean(KEY_FILTER_REPEAT, value).apply()
    fun setSource(context: Context, value: CalendarSource) = edit(context).putString(KEY_SOURCE, value.name).apply()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun edit(context: Context) = prefs(context).edit()
}

/** 日历事件来源：首页全部事件 / 仅置顶事件 */
enum class CalendarSource { HOME, PINNED }

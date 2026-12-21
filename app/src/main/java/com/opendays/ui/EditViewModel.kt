package com.opendays.ui

import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.opendays.R
import com.opendays.core.DateHelper
import com.opendays.core.EventDuplicate
import com.opendays.core.Holidays
import com.opendays.core.RepeatResolver
import com.opendays.core.SolarTerms
import com.opendays.data.EventEntity
import com.opendays.data.EventRepository
import com.opendays.data.dueCalendar
import com.opendays.data.endCalendar
import java.util.Calendar
import java.util.UUID
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val MINUTE_MILLIS = 60_000L
private const val HOUR_MILLIS = 3_600_000L
private const val INTERVAL_MIN = 1
private const val INTERVAL_MAX = 365

/** 把毫秒时间戳转成本地时区、当天 0 点的 Calendar */
internal fun Long.toZeroedCalendar(): Calendar =
    Calendar.getInstance().apply {
        timeInMillis = this@toZeroedCalendar
        DateHelper.zeroTime(this)
    }

/** 复制成当天 0 点的新实例（不改动调用方） */
internal fun Calendar.zeroed(): Calendar =
    (clone() as Calendar).apply { DateHelper.zeroTime(this) }

/**
 * 重复类型 → 界面文案。
 *
 * 不用 RepeatType.label（那是 core 里的中文字面量），保证所有 UI 文案都能走资源文件。
 */
@StringRes
internal fun RepeatResolver.RepeatType.textRes(): Int = when (this) {
    RepeatResolver.RepeatType.NONE -> R.string.repeat_none
    RepeatResolver.RepeatType.WEEKLY -> R.string.repeat_weekly
    RepeatResolver.RepeatType.MONTHLY -> R.string.repeat_monthly
    RepeatResolver.RepeatType.YEARLY -> R.string.repeat_yearly
    RepeatResolver.RepeatType.EVERY_N_DAYS -> R.string.repeat_every_n_days
    RepeatResolver.RepeatType.SOLAR_TERM -> R.string.repeat_solar_term
    RepeatResolver.RepeatType.FLOATING_SOLAR -> R.string.repeat_floating_solar
}

/**
 * 编辑页的全部可编辑状态。
 *
 * 说明：
 *  - dueDate / endDate 只保存「日期」，时间部分始终归零；精确时间单独放在
 *    preciseHour / preciseMinute，保存时合成 preciseTimeOffset。
 *  - dateStyle 不是 EventEntity 字段（原版存在外观配置里，本项目不做换肤），
 *    它只影响日期文案的渲染，持久化在 SharedPreferences。
 */
data class EditUiState(
    val eventId: String,
    val name: String = "",
    val dueDate: Calendar = DateHelper.todayZero(),
    val hasEndDate: Boolean = false,
    val endDate: Calendar? = null,
    val lunar: Boolean = false,
    val repeatType: RepeatResolver.RepeatType = RepeatResolver.RepeatType.NONE,
    val interval: Int = 1,
    val precise: Boolean = false,
    val preciseHour: Int = 0,
    val preciseMinute: Int = 0,
    val includeDueDate: Boolean = false,
    val alwaysOnTop: Boolean = false,
    /** true = 仅在日历中显示（不进入倒数日列表、提醒与小组件） */
    val calendarOnly: Boolean = false,
    /** 是否展示「仅在日历中显示」开关：只有从日历里新建 / 编辑仅日历事件时才显示 */
    val calendarOnlyOption: Boolean = false,
    val dateStyle: DateHelper.DateStyle = EditViewModel.DEFAULT_DATE_STYLE,
    val loaded: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false,
    /** 保存成功时的毫秒时间戳；界面用它判断是否已经处理过这次保存 */
    val savedAt: Long = 0L
)

/**
 * 编辑页 ViewModel。
 *
 * 职责：加载已有事件 → 维护表单状态 → 校验 → 组装 EventEntity → 交给仓库保存。
 * 这里只输出「资源 id」，不产出任何文案；文案由 Activity 从 resources 取。
 */
class EditViewModel(
    private val repository: EventRepository,
    private val editingEventId: String?,
    private val initialStyle: DateHelper.DateStyle,
    /** 新建时是否默认「仅在日历中显示」（在日历里点某一天新建时为 true） */
    private val initialCalendarOnly: Boolean = false,
    /** 新建时预填的目标日期（在日历里点某一天新建时为所点的那天） */
    private val initialDueDate: Calendar? = null
) : ViewModel() {

    /** true = 新建，false = 编辑已有事件 */
    val isNew: Boolean = editingEventId == null

    private val _state = MutableStateFlow(
        EditUiState(
            eventId = editingEventId ?: UUID.randomUUID().toString(),
            dueDate = initialDueDate?.zeroed() ?: DateHelper.todayZero(),
            calendarOnly = editingEventId == null && initialCalendarOnly,
            calendarOnlyOption = editingEventId == null && initialCalendarOnly,
            dateStyle = initialStyle
        )
    )
    val state: StateFlow<EditUiState> = _state.asStateFlow()

    private val _messages = Channel<Int>(Channel.BUFFERED)
    val messages: Flow<Int> = _messages.receiveAsFlow()

    /** 编辑模式下的原始实体；保存时以它为基底 copy，未做 UI 的字段原样保留 */
    private var original: EventEntity? = null

    init {
        val id = editingEventId
        if (id == null) {
            _state.update { it.copy(loaded = true) }
        } else {
            load(id)
        }
    }

    // -----------------------------------------------------------------
    // 加载
    // -----------------------------------------------------------------

    private fun load(id: String) {
        viewModelScope.launch {
            val entity = try {
                repository.get(id)
            } catch (e: Exception) {
                null
            }
            if (entity == null) {
                _messages.trySend(R.string.edit_error_load_failed)
                _state.update { it.copy(loaded = true) }
                return@launch
            }
            original = entity
            val offset = entity.preciseTimeOffset.coerceAtLeast(0L)
            _state.update { current ->
                current.copy(
                    eventId = entity.eventId,
                    name = entity.name,
                    dueDate = entity.dueCalendar(),
                    hasEndDate = entity.hasEndDate,
                    endDate = entity.endCalendar(),
                    lunar = entity.lunarCalendar,
                    repeatType = entity.repeat,
                    interval = entity.interval.coerceIn(INTERVAL_MIN, INTERVAL_MAX),
                    precise = entity.isPrecise,
                    preciseHour = (offset / HOUR_MILLIS).toInt().coerceIn(0, 23),
                    preciseMinute = ((offset % HOUR_MILLIS) / MINUTE_MILLIS).toInt().coerceIn(0, 59),
                    includeDueDate = entity.includeDueDate,
                    alwaysOnTop = entity.alwaysOnTop,
                    calendarOnly = entity.calendarOnly,
                    calendarOnlyOption = entity.calendarOnly,
                    loaded = true
                )
            }
        }
    }

    // -----------------------------------------------------------------
    // 表单事件
    // -----------------------------------------------------------------

    fun onNameChanged(name: String) = _state.update { it.copy(name = name) }

    fun onDueDatePicked(date: Calendar) = _state.update { current ->
        val picked = date.zeroed()
        val keepEnd = current.endDate?.let { end ->
            // 结束日期早于新的目标日期时自动拉到同一天，避免留下非法组合
            if (DateHelper.daysBetween(picked, end) < 0) picked.zeroed() else end
        }
        // 「节气」「按星期节日」重复依赖目标日本身是该节气/该浮动节日：
        // 改了目标日后不再满足时，退回「不重复」，避免解析不到下一次日期。
        val repeat = when (current.repeatType) {
            RepeatResolver.RepeatType.SOLAR_TERM ->
                if (SolarTerms.nameOf(picked) != null) current.repeatType
                else RepeatResolver.RepeatType.NONE
            RepeatResolver.RepeatType.FLOATING_SOLAR ->
                if (Holidays.floatingSolarNameOf(picked) != null) current.repeatType
                else RepeatResolver.RepeatType.NONE
            else -> current.repeatType
        }
        current.copy(dueDate = picked, endDate = keepEnd, repeatType = repeat)
    }

    fun onEndDatePicked(date: Calendar) = _state.update {
        it.copy(endDate = date.zeroed(), hasEndDate = true)
    }

    fun onLunarToggled(lunar: Boolean) = _state.update { it.copy(lunar = lunar) }

    fun onHasEndDateToggled(hasEndDate: Boolean) = _state.update { current ->
        current.copy(
            hasEndDate = hasEndDate,
            endDate = if (hasEndDate) current.endDate ?: current.dueDate.zeroed() else null
        )
    }

    fun onRepeatPicked(type: RepeatResolver.RepeatType, interval: Int) = _state.update {
        it.copy(repeatType = type, interval = interval.coerceIn(INTERVAL_MIN, INTERVAL_MAX))
    }

    fun onPreciseToggled(precise: Boolean) = _state.update { it.copy(precise = precise) }

    fun onPreciseTimePicked(hour: Int, minute: Int) = _state.update {
        it.copy(
            precise = true,
            preciseHour = hour.coerceIn(0, 23),
            preciseMinute = minute.coerceIn(0, 59)
        )
    }

    fun onIncludeDueDateToggled(include: Boolean) = _state.update { it.copy(includeDueDate = include) }

    fun onAlwaysOnTopToggled(onTop: Boolean) = _state.update { it.copy(alwaysOnTop = onTop) }

    fun onCalendarOnlyToggled(onlyInCalendar: Boolean) = _state.update { current ->
        // 倒数日里创建的事件永远同时显示在日历中，不提供改成「仅日历」的入口
        if (!current.calendarOnlyOption) current else current.copy(calendarOnly = onlyInCalendar)
    }

    fun onDateStyleSelected(index: Int) {
        val style = DATE_STYLE_OPTIONS.getOrNull(index) ?: return
        _state.update { it.copy(dateStyle = style) }
    }

    // -----------------------------------------------------------------
    // 保存
    // -----------------------------------------------------------------

    fun save() {
        val current = _state.value
        if (current.saving || current.saved) return

        if (current.name.isBlank()) {
            _messages.trySend(R.string.edit_error_name_empty)
            return
        }
        if (current.hasEndDate) {
            val end = current.endDate
            if (end == null) {
                _messages.trySend(R.string.edit_error_end_missing)
                return
            }
            // daysBetween(due, end) < 0 表示 end 早于 due
            if (DateHelper.daysBetween(current.dueDate, end) < 0) {
                _messages.trySend(R.string.edit_error_end_before_due)
                return
            }
        }

        val dueZero = current.dueDate.zeroed()
        val endZero = if (current.hasEndDate) current.endDate?.zeroed() else null
        val now = System.currentTimeMillis()

        val interval = when (current.repeatType) {
            RepeatResolver.RepeatType.NONE -> 0
            RepeatResolver.RepeatType.EVERY_N_DAYS ->
                current.interval.coerceIn(INTERVAL_MIN, INTERVAL_MAX)
            else -> 1
        }

        val base = original ?: EventEntity(
            eventId = current.eventId,
            name = "",
            dueDate = 0L,
            createAt = now,
            lastModified = now
        )

        val entity = base.copy(
            eventId = current.eventId,
            name = current.name.trim(),
            dueDate = dueZero.timeInMillis,
            dueDateString = DateHelper.format(dueZero, DateHelper.DateStyle.ISO),
            hasEndDate = current.hasEndDate,
            endDate = endZero?.timeInMillis,
            endDateString = endZero?.let { DateHelper.format(it, DateHelper.DateStyle.ISO) },
            lunarCalendar = current.lunar,
            repeatType = current.repeatType.code,
            interval = interval,
            isPrecise = current.precise,
            preciseTimeOffset = if (current.precise) {
                current.preciseHour * HOUR_MILLIS + current.preciseMinute * MINUTE_MILLIS
            } else {
                0L
            },
            includeDueDate = current.includeDueDate,
            alwaysOnTop = current.alwaysOnTop,
            calendarOnly = current.calendarOnlyOption && current.calendarOnly,
            lastModified = now
        )

        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                // 同名 + 同日期的事件只保留一条，避免重复添加；
                // 但「倒数日事件」与「仅在日历显示的事件」是两类，同一天互不冲突，可各有一条。
                val duplicate = repository.calendarSnapshot().any { existing ->
                    EventDuplicate.isDuplicateForScope(
                        existingId = existing.eventId,
                        existingName = existing.name,
                        existingDueDate = existing.dueCalendar(),
                        existingCalendarOnly = existing.calendarOnly,
                        candidateId = entity.eventId,
                        candidateName = entity.name,
                        candidateDueDate = dueZero,
                        candidateCalendarOnly = entity.calendarOnly
                    )
                }
                if (duplicate) {
                    _state.update { it.copy(saving = false) }
                    _messages.trySend(R.string.edit_error_duplicate)
                    return@launch
                }
                repository.save(entity)
                original = entity
                _state.update { it.copy(saving = false, saved = true, savedAt = System.currentTimeMillis()) }
            } catch (e: Exception) {
                _state.update { it.copy(saving = false) }
                _messages.trySend(R.string.edit_error_save_failed)
            }
        }
    }

    companion object {

        /** Intent extra：编辑已有事件时传它的 eventId；不传 = 新建 */
        const val EXTRA_EVENT_ID = "com.opendays.ui.extra.EVENT_ID"

        /** 日期格式是纯显示偏好，不入库，存在这里 */
        const val PREFS_NAME = "com.opendays.ui.prefs"
        const val KEY_DATE_STYLE = "date_style"

        val DEFAULT_DATE_STYLE: DateHelper.DateStyle = DateHelper.DateStyle.CN_FULL

        /**
         * 编辑页下拉里提供的 6 种常用格式。
         * 顺序必须与 R.array.edit_date_style_labels 一致。
         */
        val DATE_STYLE_OPTIONS: List<DateHelper.DateStyle> = listOf(
            DateHelper.DateStyle.ISO_DASH,
            DateHelper.DateStyle.CN_FULL,
            DateHelper.DateStyle.DOT,
            DateHelper.DateStyle.CN_MONTH_DAY,
            DateHelper.DateStyle.DOT_WEEKDAY,
            DateHelper.DateStyle.LUNAR_OR_WEEKDAY
        )

        fun factory(
            repository: EventRepository,
            eventId: String?,
            initialStyle: DateHelper.DateStyle = DEFAULT_DATE_STYLE,
            initialCalendarOnly: Boolean = false,
            initialDueDate: Calendar? = null
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                EditViewModel(
                    repository, eventId, initialStyle,
                    initialCalendarOnly = initialCalendarOnly,
                    initialDueDate = initialDueDate
                )
            }
        }
    }
}

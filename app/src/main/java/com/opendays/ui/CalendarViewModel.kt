package com.opendays.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.opendays.App
import com.opendays.core.DateHelper
import com.opendays.core.FormatHelper
import com.opendays.core.MonthGrid
import com.opendays.core.Occurrences
import com.opendays.data.EventEntity
import com.opendays.data.EventRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.util.Calendar

/**
 * 日历月视图的状态持有者。
 *
 * 对应原版 com.clover.daysmatter.p019ui.activity.CalendarActivity。
 *
 * 两件事：
 *  1. 用 [MonthGrid] 算出 42 个格子
 *  2. 用 [Occurrences] 算出每个格子当天有哪些事件（**含重复事件的所有发生日**）
 *
 * 不写死任何界面文案，Adapter 只负责渲染。
 */
class CalendarViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: EventRepository = (application as App).repository

    /** 当前正在展示的年月 */
    private val cursor = MutableStateFlow(DateHelper.todayZero().let {
        it.get(Calendar.YEAR) to it.get(Calendar.MONTH) + 1
    })

    /** 选中日期（日级 0 点）；null 表示没选 */
    private val selected = MutableStateFlow(DateHelper.todayZero())

    data class CellUi(
        val cell: MonthGrid.Cell,
        /** 当天有几个事件（用于画圆点） */
        val eventCount: Int,
        val selected: Boolean
    )

    data class DayEventUi(
        val entity: EventEntity,
        val headline: String,
        val dateLine: String,
        val dayCount: Long,
        val isToday: Boolean,
        val repeatText: String?
    )

    data class CalendarUiState(
        val year: Int = 0,
        val month: Int = 0,
        val title: String = "",
        val cells: List<CellUi> = emptyList(),
        val selectedDayLabel: String = "",
        val selectedDayEvents: List<DayEventUi> = emptyList(),
        val monthEventCount: Int = 0,
        val loaded: Boolean = false
    )

    val uiState: StateFlow<CalendarUiState> =
        combine(cursor, selected, repository.observeActive()) { (year, month), sel, events ->
            buildState(year, month, sel, events)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT),
            initialValue = CalendarUiState()
        )

    // ------------------------------------------------------------------

    fun previousMonth() {
        val (y, m) = cursor.value
        cursor.value = MonthGrid.previous(y, m)
    }

    fun nextMonth() {
        val (y, m) = cursor.value
        cursor.value = MonthGrid.next(y, m)
    }

    fun goToToday() {
        val today = DateHelper.todayZero()
        cursor.value = today.get(Calendar.YEAR) to today.get(Calendar.MONTH) + 1
        selected.value = today
    }

    fun selectDay(year: Int, month: Int, day: Int) {
        selected.value = Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day)
        }
        // 点补位格时自动跳到那个月
        cursor.value = year to month
    }

    // ------------------------------------------------------------------

    private fun buildState(
        year: Int,
        month: Int,
        selectedDay: Calendar,
        events: List<EventEntity>
    ): CalendarUiState {
        val grid = MonthGrid.build(year, month)

        // 日级索引：该月区间内每个日期有哪些事件
        val monthStart = grid.firstDay
        val monthEnd = grid.lastDay
        val specs = events.map {
            Occurrences.Spec(
                id = it.eventId,
                dueDate = Calendar.getInstance().apply { timeInMillis = it.dueDate },
                type = it.repeat,
                interval = it.interval,
                lunar = it.lunarCalendar
            )
        }
        // 覆盖范围要包含补位格，否则月初/月末的补位格不会显示事件
        val rangeStart = grid.cells.first().date
        val rangeEnd = grid.cells.last().date
        val byDay = Occurrences.groupByDay(specs, rangeStart, rangeEnd)

        val selKey = Occurrences.dayKey(selectedDay)

        val cells = grid.cells.map { cell ->
            val key = Occurrences.dayKey(cell.date)
            CellUi(
                cell = cell,
                eventCount = byDay[key]?.size ?: 0,
                selected = key == selKey
            )
        }

        // 选中日的事件明细
        val selectedIds = byDay[selKey].orEmpty().toSet()
        val today = DateHelper.todayZero()
        val dayEvents = events
            .filter { it.eventId in selectedIds }
            .sortedBy { it.name }
            .map { entity ->
                val due = Calendar.getInstance().apply { timeInMillis = entity.dueDate }
                val state = FormatHelper.resolveState(
                    dueDate = due,
                    endDate = entity.endDate?.let { Calendar.getInstance().apply { timeInMillis = it } },
                    hasEndDate = entity.hasEndDate,
                    today = today
                )
                DayEventUi(
                    entity = entity,
                    headline = FormatHelper.headline(entity.name, state, entity.includeDueDate),
                    dateLine = FormatHelper.dateLine(due, null, false, entity.lunarCalendar, today = today),
                    dayCount = FormatHelper.dayCount(due, today, entity.includeDueDate),
                    isToday = state == FormatHelper.State.TODAY,
                    repeatText = repeatLabel(getApplication(), entity.repeat, entity.interval)
                )
            }

        // 本月事件总数（按发生次数计）
        val monthCount = byDay
            .filterKeys { key ->
                val parts = key.split('-')
                parts.size == 3 && parts[0].toIntOrNull() == grid.year &&
                        parts[1].toIntOrNull() == grid.month
            }
            .values.sumOf { it.size }

        val lunarDay = com.opendays.core.LunarCalendar.from(selectedDay)

        return CalendarUiState(
            year = grid.year,
            month = grid.month,
            title = grid.title(),
            cells = cells,
            selectedDayLabel = String.format(
                java.util.Locale.CHINA, "%d月%d日 · %s",
                selectedDay.get(Calendar.MONTH) + 1,
                selectedDay.get(Calendar.DAY_OF_MONTH),
                lunarDay.shortText()
            ),
            selectedDayEvents = dayEvents,
            monthEventCount = monthCount,
            loaded = true
        )
    }

    private companion object {
        const val STOP_TIMEOUT = 5_000L
    }
}

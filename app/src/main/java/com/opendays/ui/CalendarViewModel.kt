package com.opendays.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.opendays.App
import com.opendays.core.DateHelper
import com.opendays.core.DayTicker
import com.opendays.core.FormatHelper
import com.opendays.core.Holidays
import com.opendays.core.LunarCalendar
import com.opendays.core.MonthGrid
import com.opendays.core.Occurrences
import com.opendays.core.RepeatResolver
import com.opendays.data.EventEntity
import com.opendays.data.EventRepository
import com.opendays.data.dueCalendar
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale

/**
 * 新版日历页状态。
 *
 * 以 7 列周一开头的月历块纵向排列（上月 / 本月 / 下月），
 * 每天显示：公历日、农历、周六/周日、阳历/阴历节日、我的事件胶囊、里程碑。
 */
class CalendarViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: EventRepository = (application as App).repository

    /** 当前展示的月份（取该月 1 号 0 点作为游标） */
    private val cursor = MutableStateFlow(DateHelper.todayZero())

    /** 今天 0 点的毫秒时间戳；由 DayTicker 驱动，跨天后自动更新 */
    private val todayStart = MutableStateFlow(DateHelper.todayZero().timeInMillis)

    /** 设置变更（事件显示开关 / 隐藏事件 / 筛选）递增此值触发重算 */
    private val reloadTick = MutableStateFlow(0)

    enum class TagStyle { BLUE, ORANGE }

    data class TagUi(val text: String, val style: TagStyle)

    data class CellUi(
        val year: Int,
        val month: Int,
        val day: Int,
        val inCurrentMonth: Boolean,
        val isToday: Boolean,
        val lunarText: String,
        val weekendText: String?,
        val tags: List<TagUi>
    )

    data class MonthUi(
        val year: Int,
        val month: Int,
        val titleNumber: String,
        val titleEnglish: String,
        val yearText: String,
        val eventCount: Int,
        val rows: Int,
        val cells: List<CellUi>
    )

    data class DayDetailUi(
        val dateLabel: String,
        val lunarLabel: String,
        val solarFestival: String?,
        val lunarFestival: String?,
        val termFestival: String?,
        val events: List<DayEventUi>
    )

    /** 某天详情弹窗里的一条用户事件（可点击编辑 / 删除） */
    data class DayEventUi(
        val eventId: String,
        val name: String,
        /** true = 仅在日历显示（不进倒数日） */
        val calendarOnly: Boolean = false
    )

    data class CalendarUiState(
        val months: List<MonthUi> = emptyList(),
        val source: CalendarSource = CalendarSource.HOME,
        val filterTarget: Boolean = true,
        val filterMilestone: Boolean = true,
        val filterRepeat: Boolean = true,
        val currentIndex: Int = CURRENT_INDEX,
        val loaded: Boolean = false
    )

    val uiState: StateFlow<CalendarUiState> =
        combine(
            cursor,
            // 日历显示全部未删除事件：倒数日事件 + 仅在日历显示的事件
            repository.observeCalendarActive(),
            reloadTick,
            todayStart
        ) { cur, events, _, dayStartMillis ->
            buildState(cur, events, DayTicker.toCalendar(dayStartMillis))
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT),
            initialValue = CalendarUiState()
        )

    init {
        viewModelScope.launch {
            DayTicker.todayStarts().collect { millis ->
                val previous = DayTicker.toCalendar(todayStart.value)
                val current = DayTicker.toCalendar(millis)
                todayStart.value = millis

                // 如果用户正停留在「上一天所在的那个月」，跨月后自动跳到新的当前月
                val cur = cursor.value
                val wasOnOldMonth = cur.get(Calendar.YEAR) == previous.get(Calendar.YEAR) &&
                        cur.get(Calendar.MONTH) == previous.get(Calendar.MONTH)
                val monthChanged = current.get(Calendar.YEAR) != previous.get(Calendar.YEAR) ||
                        current.get(Calendar.MONTH) != previous.get(Calendar.MONTH)
                if (monthChanged && wasOnOldMonth) {
                    cursor.value = current
                }
            }
        }
    }

    fun refresh() {
        reloadTick.value += 1
    }

    fun previousMonth() = shiftMonth(-1)
    fun nextMonth() = shiftMonth(+1)

    private fun shiftMonth(delta: Int) {
        cursor.value = (cursor.value.clone() as Calendar).apply {
            DateHelper.zeroTime(this)
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, delta)
        }
    }

    fun goToToday() {
        cursor.value = DayTicker.toCalendar(todayStart.value)
    }

    /** 某天详情（点击格子时弹窗展示） */
    suspend fun dayDetail(year: Int, month: Int, day: Int): DayDetailUi {
        // 日历显示全部未删除事件：倒数日事件 + 仅在日历显示的事件
        val events = repository.observeCalendarActive().first()
        val cal = Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day)
        }
        DateHelper.zeroTime(cal)
        val lunar = LunarCalendar.from(cal)
        val today = DayTicker.toCalendar(todayStart.value)
        val visible = filterEvents(events, today)
        val dayEvents = visible
            .sortedWith(EVENT_DISPLAY_ORDER)
            .filter { entity ->
                val due = entity.dueCalendar()
                when {
                    entity.repeat == RepeatResolver.RepeatType.NONE ->
                        DateHelper.daysBetween(due, cal) == 0L
                    else -> occurrencesContain(entity, due, cal, CalendarPrefs.filterRepeat(this@CalendarViewModel.getApplication()))
                }
            }
            .map { DayEventUi(eventId = it.eventId, name = it.name, calendarOnly = it.calendarOnly) }

        return DayDetailUi(
            dateLabel = String.format(
                Locale.CHINA, "%d年%d月%d日 %s",
                year, month, day, DateHelper.weekdayName(cal)
            ),
            lunarLabel = "农历${lunar.ganZhi()}年${lunar.monthName()}${lunar.dayName()}",
            solarFestival = Holidays.solarNameOf(cal),
            lunarFestival = Holidays.lunarNameOf(cal),
            termFestival = Holidays.termNameOf(cal),
            // 内置节日 / 节气已在上面的专属行展示，这里只列用户事件（同一天多个事件全部列出）
            events = dayEvents
        )
    }

    /** 删除（移到回收站）一条日历里的事件；成功后 Room 流会自动刷新日历 */
    fun moveEventToTrash(eventId: String) {
        viewModelScope.launch {
            runCatching { repository.moveToTrash(eventId) }
        }
    }

    /**
     * 在日历的某一天直接添加一条「仅日历」事件（不进入倒数日、不进提醒）。
     *
     * @param onResult true = 已写入（或这一天已有同名仅日历事件）；false = 写入失败
     */
    fun addCalendarOnlyEvent(
        year: Int,
        month: Int,
        day: Int,
        name: String,
        onResult: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val result = runCatching {
                repository.addCalendarOnlyEvent(year, month, day, name)
            }
            onResult(result.isSuccess)
        }
    }

    // ------------------------------------------------------------------

    private fun filterEvents(events: List<EventEntity>, today: Calendar): List<EventEntity> {
        val context = getApplication<App>()
        val hidden = CalendarPrefs.hiddenIds(context)
        val source = CalendarPrefs.source(context)
        return events.filter { e ->
            e.eventId !in hidden &&
                    (source == CalendarSource.HOME || e.alwaysOnTop) &&
                    !e.inTrash
        }
    }

    private fun occurrencesContain(
        entity: EventEntity,
        due: Calendar,
        day: Calendar,
        showRepeat: Boolean
    ): Boolean {
        if (!showRepeat) {
            return DateHelper.daysBetween(due, day) == 0L
        }
        if (DateHelper.daysBetween(due, day) == 0L) return true
        if (DateHelper.daysBetween(due, day) < 0) return false
        return com.opendays.core.Occurrences.inRange(
            dueDate = due,
            type = entity.repeat,
            interval = entity.interval,
            lunar = entity.lunarCalendar,
            from = day,
            to = day
        ).isNotEmpty()
    }

    private fun buildState(
        cur: Calendar,
        events: List<EventEntity>,
        today: Calendar
    ): CalendarUiState {
        val context = getApplication<App>()
        val baseYear = cur.get(Calendar.YEAR)
        val baseMonth = cur.get(Calendar.MONTH) + 1
        val source = CalendarPrefs.source(context)
        val fTarget = CalendarPrefs.filterTarget(context)
        val fMilestone = CalendarPrefs.filterMilestone(context)
        val fRepeat = CalendarPrefs.filterRepeat(context)

        val visible = filterEvents(events, today)

        // 纵向月份流：当前月往前 6 个月、往后 18 个月，便于上下滑动浏览
        val months = (-MONTHS_BEFORE..MONTHS_AFTER).map { offset ->
            var (y, m) = baseYear to baseMonth
            repeat(kotlin.math.abs(offset)) {
                if (offset < 0) {
                    val p = MonthGrid.previous(y, m); y = p.first; m = p.second
                } else {
                    val n = MonthGrid.next(y, m); y = n.first; m = n.second
                }
            }
            buildMonth(y, m, today, visible, fTarget, fMilestone, fRepeat)
        }

        return CalendarUiState(
            months = months,
            source = source,
            filterTarget = fTarget,
            filterMilestone = fMilestone,
            filterRepeat = fRepeat,
            currentIndex = CURRENT_INDEX,
            loaded = true
        )
    }

    private fun buildMonth(
        year: Int,
        month: Int,
        today: Calendar,
        events: List<EventEntity>,
        fTarget: Boolean,
        fMilestone: Boolean,
        fRepeat: Boolean
    ): MonthUi {
        val grid = MonthGrid.buildCompact(year, month, today)
        val start = grid.cells.first().date
        val end = grid.cells.last().date

        /** 某个事件在某天的展示项：eventId 唯一（同名事件也各自保留）、名称、是否已过 */
        data class DayEvent(
            val eventId: String,
            val name: String,
            val passed: Boolean,
            val calendarOnly: Boolean
        )

        // 每个事件的发生日 map：key=dayKey, value=当天的事件列表（按事件创建顺序排列）
        val dayEvents = HashMap<String, MutableList<DayEvent>>()
        val dayMilestones = HashMap<String, MutableList<String>>()

        // daysBetween(day, today) = today - day：结果 > 0 说明这一天已经过去
        fun isPassed(day: Calendar): Boolean = DateHelper.daysBetween(day, today) > 0

        // 同一天多个事件：先创建的在上，后添加的在下（稳定排序）
        events.sortedWith(EVENT_DISPLAY_ORDER).forEach { e ->
            val due = e.dueCalendar()
            DateHelper.zeroTime(due)
            val duePassed = isPassed(due)

            if (e.repeat == RepeatResolver.RepeatType.NONE) {
                if (fTarget && DateHelper.daysBetween(start, due) >= 0 &&
                    DateHelper.daysBetween(due, end) >= 0
                ) {
                    dayEvents.getOrPut(Occurrences.dayKey(due)) { ArrayList() }
                        .add(DayEvent(e.eventId, e.name, duePassed, e.calendarOnly))
                }
            } else {
                if (fRepeat) {
                    Occurrences.inRange(
                        dueDate = due,
                        type = e.repeat,
                        interval = e.interval,
                        lunar = e.lunarCalendar,
                        from = start,
                        to = end
                    ).forEach { day ->
                        dayEvents.getOrPut(Occurrences.dayKey(day)) { ArrayList() }
                            .add(DayEvent(e.eventId, e.name, isPassed(day), e.calendarOnly))
                    }
                } else if (fTarget && DateHelper.daysBetween(start, due) >= 0 &&
                    DateHelper.daysBetween(due, end) >= 0
                ) {
                    dayEvents.getOrPut(Occurrences.dayKey(due)) { ArrayList() }
                        .add(DayEvent(e.eventId, e.name, duePassed, e.calendarOnly))
                }
            }

            // 里程碑：每 100 天
            if (fMilestone) {
                val totalToStart = DateHelper.daysBetween(due, start)
                val totalToEnd = DateHelper.daysBetween(due, end)
                if (totalToEnd >= 100) {
                    var k = if (totalToStart <= 0) 1L else (totalToStart + 99) / 100
                    var guard = 0
                    while (k * 100 <= totalToEnd && guard++ < 50) {
                        val day = (due.clone() as Calendar).apply {
                            add(Calendar.DAY_OF_YEAR, (k * 100).toInt())
                        }
                        dayMilestones.getOrPut(Occurrences.dayKey(day)) { ArrayList() }
                            .add("${k * 100}天")
                        k++
                    }
                }
            }
        }

        val cells = grid.cells.map { c ->
            val key = Occurrences.dayKey(c.date)
            val tags = ArrayList<TagUi>()
            val seen = HashSet<String>()
            fun push(text: String, style: TagStyle, dedupeKey: String = Holidays.canonicalName(text)) {
                // 同一个格子里同名标签只显示一次（节日 + 同名用户事件、重复事件）
                if (seen.add(dedupeKey)) {
                    tags.add(TagUi(text, style))
                }
            }
            val eventsToday = dayEvents[key].orEmpty()
            val eventNameKeys = eventsToday.map { Holidays.canonicalName(it.name) }.toSet()
            // 节日 / 节气标签：阳历节日、农历节日、节气可同时出现（如父亲节 + 夏至）；
            // 若当天用户已有同名事件，由下面的事件标签代表，不再重复放一枚内置节日标签。
            Holidays.cellNamesOf(c.date)
                .filterNot { Holidays.canonicalName(it) in eventNameKeys }
                .forEach { push(it, TagStyle.BLUE) }
            // 用户事件全部保留、不再截断：同一天多个事件按添加顺序依次显示在下面（后加的在下方）；
            // 每个事件用自己的 eventId 去重，同名但不同的两个事件也会各占一行。
            eventsToday.forEach { event ->
                push(
                    event.name,
                    if (event.passed) TagStyle.ORANGE else TagStyle.BLUE,
                    dedupeKey = "event:${event.eventId}"
                )
            }
            dayMilestones[key]?.forEach { text ->
                push(text, TagStyle.BLUE)
            }
            val weekend = when (c.date.get(Calendar.DAY_OF_WEEK)) {
                Calendar.SATURDAY -> "星期六"
                Calendar.SUNDAY -> "星期日"
                else -> null
            }
            CellUi(
                year = c.year,
                month = c.month,
                day = c.day,
                inCurrentMonth = c.inCurrentMonth,
                isToday = c.isToday,
                lunarText = c.lunarText,
                weekendText = if (c.inCurrentMonth) weekend else null,
                tags = tags
            )
        }

        // 事件数：当月有事件（含重复、里程碑）的格子数
        val monthEventCount = grid.cells.count { c ->
            c.inCurrentMonth && !dayEvents[Occurrences.dayKey(c.date)].isNullOrEmpty()
        }

        return MonthUi(
            year = year,
            month = month,
            titleNumber = "${month}月",
            titleEnglish = MONTH_EN[(month - 1).coerceIn(0, 11)],
            yearText = year.toString(),
            eventCount = monthEventCount,
            rows = (cells.size + 6) / 7,
            cells = cells
        )
    }

    private companion object {
        const val STOP_TIMEOUT = 5_000L
        const val MONTHS_BEFORE = 6
        const val MONTHS_AFTER = 18
        /** 同一天多个事件的展示顺序：先创建的在上，后添加的在下 */
        val EVENT_DISPLAY_ORDER: Comparator<EventEntity> =
            compareBy<EventEntity> { it.createAt }.thenBy { it.eventId }
        /** 当前月份在列表中的下标，供界面初始定位 */
        const val CURRENT_INDEX = MONTHS_BEFORE
        val MONTH_EN = arrayOf(
            "January", "February", "March", "April", "May", "June",
            "July", "August", "September", "October", "November", "December"
        )
    }
}

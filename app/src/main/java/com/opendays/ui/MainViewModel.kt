package com.opendays.ui

import android.app.Application
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.opendays.App
import com.opendays.R
import com.opendays.core.DateHelper
import com.opendays.core.DayTicker
import com.opendays.core.EventSchedule
import com.opendays.core.FormatHelper
import com.opendays.core.HomeHero
import com.opendays.core.RepeatResolver
import com.opendays.data.EventEntity
import com.opendays.data.EventRepository
import com.opendays.data.dueCalendar
import com.opendays.data.endCalendar
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs

/**
 * 列表里的一行：要么是分组头，要么是一张事件卡片。
 *
 * Adapter 用 sealed 分支决定 ViewType，DiffUtil 用 [HeaderTitle] / eventId 判等。
 */
sealed interface ListRow {

    /** 首页顶部撕页大卡（方向A）。 */
    data class Hero(val hero: HomeHeroUi) : ListRow

    data class Header(val title: HeaderTitle) : ListRow

    data class Event(val row: EventRow) : ListRow
}

/** 分组头类型，真正的文字在绑定时从 strings.xml 取 */
enum class HeaderTitle { PINNED, OTHERS }

/**
 * 分类筛选 Chip 的数据。
 *
 * 内置分类给 [labelRes]（走 strings.xml），自定义分类暂时直接拿 categoryId 当名字。
 * 数据层没有分类仓库之前，只能这样从事件里聚合。
 */
data class CategoryChip(
    val id: String?,
    @StringRes val labelRes: Int? = null,
    val label: String? = null
)

/**
 * 一张卡片的全部展示数据。
 *
 * 文案与天数的计算都放在 ViewModel 里做，Adapter 只负责 setText —— 这样 DiffUtil
 * 判等时不会牵扯 Calendar（Calendar 没有值语义的 equals）。
 */
data class EventRow(
    val entity: EventEntity,
    val state: FormatHelper.State,
    val headline: String,
    val dateLine: String,
    val dayCount: Long,
    val isToday: Boolean,
    val repeat: RepeatResolver.RepeatType,
    val repeatInterval: Int,
    /** 今天 - 目标日期；负数=未来，0=今天，正数=已过。只用于排序 */
    val dayOffset: Long,
    /** 卡片头部文案：事件名 + 还有/已经/就是今天 */
    val headerText: String = "",
    /** 卡片底部日期文案：yyyy-MM-dd 星期X */
    val dateText: String = "",
    /** 方向A 纸本列表：序号（从 1 开始） */
    val position: Int = 0,
    /** 方向A 纸本列表：右侧「还有/已经」前缀 */
    val countPrefix: String = ""
)

/**
 * 首页顶部撕页大卡的展示数据（方向A）。文案在 ViewModel 组装，Adapter 只负责显示。
 */
data class HomeHeroUi(
    val eventId: String,
    val name: String,
    val state: FormatHelper.State,
    val days: Long,
    val dateText: String,
    val weekdayText: String,
    /** 完整标题：距离平安夜 / 平安夜已经 / 平安夜就是今天 */
    val headline: String,
    /** 星期 + 重复说明，如「周四」「周四，每年重复」 */
    val metaText: String,
    /** 朱砂印章上的一个字：今 / 待 / 过 */
    val sealText: String,
    /** 撕页底部：今天 12月16日 周三，农历冬月初八 */
    val todayFooter: String,
    /** 下一个节日提示；没有则为空串 */
    val nextFestivalText: String,
    /** 是否是今天 */
    val isToday: Boolean
)

/** 主列表页完整状态 */
data class MainUiState(
    val rows: List<ListRow> = emptyList(),
    val categories: List<CategoryChip> = listOf(CategoryChip(id = null, labelRes = R.string.chip_all)),
    val selectedCategoryId: String? = null,
    /** 首页顶部撕页大卡；没有事件时为 null */
    val hero: HomeHeroUi? = null,
    /** 顶部「今天」行文案 */
    val todayLine: String = "",
    /** 首帧 Flow 还没来之前为 false，避免空状态文案闪一下 */
    val loaded: Boolean = false
) {
    val isEmpty: Boolean get() = loaded && rows.none { it is ListRow.Event }
}

/**
 * 数据层的可选扩展能力（已由 [EventRepository.restore] 取代，保留仅为向后兼容）。
 *
 * @deprecated 直接用 [EventRepository.restore]。
 */
@Deprecated("Use EventRepository.restore instead")
interface TrashRestorable {
    suspend fun restoreFromTrash(id: String)
}

/**
 * 主列表页的状态持有者。
 *
 * 只做三件事：订阅 [EventRepository.observeActive]、按分类过滤 + 排序、把事件预算成 [EventRow]。
 * 本类不写死任何界面文案（重复标签、空状态、菜单都在 View 层取 strings.xml）。
 */
class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repository: EventRepository = (application as App).repository

    private val selectedCategory = MutableStateFlow<String?>(null)

    val uiState: StateFlow<MainUiState> =
        combine(
            repository.observeActive(),
            selectedCategory,
            DayTicker.todayStarts()
        ) { events, categoryId, dayStartMillis ->
            buildState(events, categoryId, DayTicker.toCalendar(dayStartMillis))
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = MainUiState()
        )

    // ------------------------------------------------------------------
    // 用户操作 —— 全部转给数据层，异常不往 UI 线程抛
    // ------------------------------------------------------------------

    fun setCategoryFilter(categoryId: String?) {
        selectedCategory.value = categoryId
    }

    fun setOnTop(eventId: String, onTop: Boolean) = guarded {
        repository.setOnTop(eventId, onTop)
    }

    fun moveToTrash(eventId: String) = guarded {
        repository.moveToTrash(eventId)
    }

    /** 撤销「移到回收站」。数据层有 [EventRepository.restore]，直接调用即可 */
    fun undoMoveToTrash(eventId: String) = guarded {
        repository.restore(eventId)
    }

    // ------------------------------------------------------------------
    // 状态组装
    // ------------------------------------------------------------------

    private fun buildState(
        events: List<EventEntity>,
        categoryId: String?,
        today: Calendar
    ): MainUiState {
        // 一次发射只取一次「今天」，避免跨零点时同一屏内前后不一致
        val categories = buildCategories(events)
        val visible = if (categoryId == null) events else events.filter { it.categoryId == categoryId }
        val rows = visible.map { it.toRow(today) }.sortedWith(ROW_ORDER)
            .mapIndexed { index, row -> row.copy(position = index + 1) }

        val pinned = rows.filter { it.entity.alwaysOnTop }
        val others = rows.filterNot { it.entity.alwaysOnTop }
        val hero = buildHero(visible, today)

        // 新界面（纸本列表）不显示分组头，置顶的排前面即可
        val listRows: List<ListRow> = buildList {
            if (hero != null) add(ListRow.Hero(hero))
            pinned.forEach { add(ListRow.Event(it)) }
            others.forEach { add(ListRow.Event(it)) }
        }

        val todayLine = getApplication<Application>().getString(
            R.string.home_today_line_fmt,
            today.get(Calendar.YEAR),
            today.get(Calendar.MONTH) + 1,
            today.get(Calendar.DAY_OF_MONTH),
            DateHelper.weekdayName(today),
            com.opendays.core.LunarCalendar.from(today).shortText()
        )

        return MainUiState(
            rows = listRows,
            categories = categories,
            selectedCategoryId = categoryId,
            hero = hero,
            todayLine = todayLine,
            loaded = true
        )
    }

    /** 方向A 首页撕页大卡：取今天起最近的一件事 */
    private fun buildHero(events: List<EventEntity>, today: Calendar): HomeHeroUi? {
        val model = HomeHero.pick(events, today) { entity ->
            EventSchedule.displayDue(
                dueDate = entity.dueCalendar(),
                type = entity.repeat,
                interval = entity.interval,
                lunar = entity.lunarCalendar,
                today = today
            )
        } ?: return null

        val headline = FormatHelper.headline(
            title = model.name,
            state = model.state,
            includeDueDate = false,
            isAnniversary = false
        )
        val dateText = DateHelper.format(model.dueDate, DateHelper.DateStyle.ISO_DASH)
        val weekdayText = DateHelper.weekdayName(model.dueDate)
        val app = getApplication<Application>()
        val metaText = weekdayText + if (model.repeating) {
            app.getString(R.string.home_repeat_yearly_suffix)
        } else {
            ""
        }
        val sealText = when (model.state) {
            FormatHelper.State.TODAY -> app.getString(R.string.home_seal_today)
            FormatHelper.State.UPCOMING -> app.getString(R.string.home_seal_upcoming)
            FormatHelper.State.PASSED,
            FormatHelper.State.ACCUMULATED -> app.getString(R.string.home_seal_passed)
        }
        val todayFooter = app.getString(
            R.string.home_today_footer_fmt,
            today.get(Calendar.MONTH) + 1,
            today.get(Calendar.DAY_OF_MONTH),
            DateHelper.weekdayName(today),
            com.opendays.core.LunarCalendar.from(today).shortText()
        )
        val nextFestival = com.opendays.core.Holidays.upcoming(today).firstOrNull()?.let { occ ->
            if (occ.daysUntil == 0L) {
                app.getString(R.string.home_next_festival_today_fmt, occ.name)
            } else {
                app.getString(R.string.home_next_festival_days_fmt, occ.name, occ.daysUntil)
            }
        } ?: ""

        return HomeHeroUi(
            eventId = model.eventId,
            name = model.name,
            state = model.state,
            days = model.days,
            dateText = dateText,
            weekdayText = weekdayText,
            headline = headline,
            metaText = metaText,
            sealText = sealText,
            todayFooter = todayFooter,
            nextFestivalText = nextFestival,
            isToday = model.state == FormatHelper.State.TODAY,
        )
    }

    /**
     * 分类 Chip：全部 + 当前活跃事件里出现过的分类。
     *
     * TODO(data): 分类名目前靠内置 id 猜 + 自定义 id 原样显示，
     * 等 CategoryRepository（CategoryEntity 已有实体）落地后换成真实 name。
     */
    private fun buildCategories(events: List<EventEntity>): List<CategoryChip> = buildList {
        add(CategoryChip(id = null, labelRes = R.string.chip_all))
        events.mapNotNull { it.categoryId }.distinct().forEach { id ->
            val labelRes = builtInCategoryLabel(id)
            add(CategoryChip(id = id, labelRes = labelRes, label = if (labelRes == null) id else null))
        }
    }

    @StringRes
    private fun builtInCategoryLabel(categoryId: String): Int? = when (categoryId.lowercase(Locale.ROOT)) {
        "birthday", "birth" -> R.string.category_birthday
        "anniversary", "memorial" -> R.string.category_anniversary
        "exam", "test" -> R.string.category_exam
        "countdown" -> R.string.category_countdown
        "upcount", "countup" -> R.string.category_upcount
        else -> null
    }

    private fun EventEntity.toRow(today: Calendar): EventRow {
        // 重复事件显示「今天起最近一次发生日」，避免旧的原始日期变成永远已过
        val rawDue = dueCalendar()
        val rawEnd = endCalendar()
        val due = EventSchedule.displayDue(
            dueDate = rawDue,
            type = repeat,
            interval = interval,
            lunar = lunarCalendar,
            today = today
        )
        val end = EventSchedule.displayEnd(
            dueDate = rawDue,
            endDate = rawEnd,
            hasEndDate = hasEndDate,
            type = repeat,
            displayDue = due
        )

        val state = FormatHelper.resolveState(
            dueDate = due,
            endDate = end,
            hasEndDate = hasEndDate,
            today = today
        )

        val app = getApplication<Application>()
        val suffix = when (state) {
            FormatHelper.State.TODAY -> app.getString(R.string.event_today_label)
            FormatHelper.State.UPCOMING -> app.getString(R.string.event_prefix_upcoming)
            FormatHelper.State.PASSED,
            FormatHelper.State.ACCUMULATED -> app.getString(R.string.event_prefix_passed)
        }

        return EventRow(
            entity = this,
            state = state,
            // EventEntity 没有「纪念日」标记字段，isAnniversary 先固定 false，由数据层补齐后再传
            headline = FormatHelper.headline(
                title = name,
                state = state,
                includeDueDate = includeDueDate,
                isAnniversary = false
            ),
            dateLine = FormatHelper.dateLine(
                dueDate = due,
                endDate = end,
                hasEndDate = hasEndDate,
                lunar = lunarCalendar,
                today = today
            ),
            dayCount = FormatHelper.dayCount(
                dueDate = due,
                today = today,
                includeDueDate = includeDueDate
            ),
            isToday = state == FormatHelper.State.TODAY,
            repeat = repeat,
            repeatInterval = if (interval <= 0) 1 else interval,
            dayOffset = DateHelper.daysBetween(due, today),
            headerText = name + suffix,
            dateText = DateHelper.format(due, DateHelper.DateStyle.ISO_DASH) + " " +
                    DateHelper.weekdayName(due),
            countPrefix = suffix
        )
    }

    private fun guarded(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (t: Throwable) {
                Log.w(TAG, "repository call failed", t)
            }
        }
    }

    companion object {
        private const val TAG = "MainViewModel"
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        /** 过去的日期排到未来之后：给加了这段偏移 */
        private const val PAST_BUCKET_OFFSET = 1_000_000L

        /**
         * 置顶优先；组内「离今天最近」优先 —— 今天 / 最近未来 / … / 最近过去 / 更早的过去。
         */
        private val ROW_ORDER: Comparator<EventRow> =
            compareByDescending<EventRow> { it.entity.alwaysOnTop }
                .thenBy { abs(it.dayOffset) + if (it.dayOffset > 0) PAST_BUCKET_OFFSET else 0L }
                .thenBy { it.entity.sortOrder }
                .thenBy { it.entity.name }
    }
}

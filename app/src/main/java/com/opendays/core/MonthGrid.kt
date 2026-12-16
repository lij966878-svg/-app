package com.opendays.core

import java.util.Calendar
import java.util.Locale

/**
 * 月视图网格计算（纯函数，无 Android 依赖）。
 *
 * 对应原版 com.clover.daysmatter.p019ui.view.CustomCalendarView 的网格部分，
 * 但把「算格子」和「画格子」彻底拆开 —— 这里只算数据，渲染交给 Adapter。
 *
 * 布局：7 列，首列是周一。旧版月视图用固定 6 行 × 7 列 = 42 格；
 * 新版日历使用 [buildCompact]，按当月实际周数生成 4~6 行（不含下月补位）。
 */
object MonthGrid {

    const val ROWS = 6
    const val COLS = 7
    const val CELL_COUNT = ROWS * COLS

    /** 一个格子 */
    data class Cell(
        /** 该格代表的日期（已归零到当天 0 点） */
        val date: Calendar,
        /** 年 */
        val year: Int,
        /** 月（1–12） */
        val month: Int,
        /** 日 */
        val day: Int,
        /** 是否属于当前展示的月份（否则是上/下月的补位） */
        val inCurrentMonth: Boolean,
        /** 是否今天 */
        val isToday: Boolean,
        /** 农历文案：初一显示月名（如「正月」），否则显示日名（如「十五」） */
        val lunarText: String,
        /** 该格是本月第几个自然日（用于外部按天索引），非本月为 -1 */
        val dayOfMonthIndex: Int,
        /** 节日简称（如「中秋」「圣诞」），没有则为 null */
        val holidayText: String? = null
    )

    /** 一个月的完整网格 */
    data class Month(
        val year: Int,
        val month: Int,
        val cells: List<Cell>
    ) {
        /** 本月第一天 */
        val firstDay: Calendar
            get() = Calendar.getInstance().apply {
                clear()
                set(year, month - 1, 1)
            }

        /** 本月最后一天 */
        val lastDay: Calendar
            get() = (firstDay.clone() as Calendar).apply {
                set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
            }

        /** 本月天数 */
        val dayCount: Int
            get() = firstDay.getActualMaximum(Calendar.DAY_OF_MONTH)

        /** 标题文案：「2026年12月」 */
        fun title(): String = String.format(Locale.CHINA, "%d年%d月", year, month)
    }

    /**
     * 计算某年某月的网格。
     *
     * @param year   年份
     * @param month  月份（1–12）
     * @param today  基准「今天」，默认取系统当前日期
     */
    fun build(year: Int, month: Int, today: Calendar = DateHelper.todayZero()): Month =
        buildInternal(year, month, today, rows = ROWS, mondayFirst = false)

    /**
     * 按当月实际周数生成网格（4~6 行），首列周一。
     * 用于新日历页的纵向月份流：不显示下月补位，月份之间更紧凑。
     */
    fun buildCompact(year: Int, month: Int, today: Calendar = DateHelper.todayZero()): Month {
        val safeMonth = month.coerceIn(1, 12)
        val safeYear = year.coerceIn(1900, 2099)
        val firstOfMonth = Calendar.getInstance().apply {
            clear()
            set(safeYear, safeMonth - 1, 1)
        }
        val leading = leadingBlanks(firstOfMonth)
        val days = firstOfMonth.getActualMaximum(Calendar.DAY_OF_MONTH)
        val rows = (leading + days + 6) / 7
        return buildInternal(year, month, today, rows = rows, mondayFirst = true)
    }

    /** 周一为首列时的前置空格数：周一=0 … 周日=6 */
    private fun leadingBlanks(firstOfMonth: Calendar): Int =
        (firstOfMonth.get(Calendar.DAY_OF_WEEK) + 5) % 7

    /** 周日为首列时的前置空格数：周日=0 … 周六=6 */
    private fun leadingBlanksSunday(firstOfMonth: Calendar): Int =
        firstOfMonth.get(Calendar.DAY_OF_WEEK) - 1

    private fun buildInternal(
        year: Int,
        month: Int,
        today: Calendar,
        rows: Int,
        mondayFirst: Boolean
    ): Month {
        val safeMonth = month.coerceIn(1, 12)
        val safeYear = year.coerceIn(1900, 2099)

        val firstOfMonth = Calendar.getInstance().apply {
            clear()
            set(safeYear, safeMonth - 1, 1)
        }
        val leadingBlanks = if (mondayFirst) {
            leadingBlanks(firstOfMonth)
        } else {
            // 旧版月视图：首列周日（Calendar.SUNDAY=1 → 0）
            leadingBlanksSunday(firstOfMonth)
        }

        val gridStart = (firstOfMonth.clone() as Calendar).apply {
            add(Calendar.DAY_OF_MONTH, -leadingBlanks)
        }

        val todayZero = (today.clone() as Calendar).apply { DateHelper.zeroTime(this) }

        val cellCount = rows * COLS
        val cells = ArrayList<Cell>(cellCount)
        for (i in 0 until cellCount) {
            val date = (gridStart.clone() as Calendar).apply {
                add(Calendar.DAY_OF_MONTH, i)
                DateHelper.zeroTime(this)
            }
            val y = date.get(Calendar.YEAR)
            val m = date.get(Calendar.MONTH) + 1
            val d = date.get(Calendar.DAY_OF_MONTH)
            val inMonth = (y == safeYear && m == safeMonth)

            val lunar = LunarCalendar.from(date)
            // 农历初一显示月名（原版 CustomCalendarView 的约定），其余显示日名
            val lunarText = if (lunar.day == 1) lunar.monthName() else lunar.dayName()

            cells.add(
                Cell(
                    date = date,
                    year = y,
                    month = m,
                    day = d,
                    inCurrentMonth = inMonth,
                    isToday = DateHelper.daysBetween(date, todayZero) == 0L,
                    lunarText = lunarText,
                    dayOfMonthIndex = if (inMonth) d else -1,
                    holidayText = if (inMonth) Holidays.shortOf(date) else null
                )
            )
        }

        return Month(safeYear, safeMonth, cells)
    }

    /** 上一个月（跨年安全） */
    fun previous(year: Int, month: Int): Pair<Int, Int> =
        if (month <= 1) (year - 1).coerceAtLeast(1900) to 12 else year to (month - 1)

    /** 下一个月（跨年安全） */
    fun next(year: Int, month: Int): Pair<Int, Int> =
        if (month >= 12) (year + 1).coerceAtMost(2099) to 1 else year to (month + 1)
}

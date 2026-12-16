package com.opendays.core

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 日期工具 —— 逆向自 com.clover.daysmatter.nv1（DateHelper）
 *
 * 原版是 R8 混淆后的静态方法集合，这里重写为 Kotlin object，语义逐条对齐。
 */
object DateHelper {

    private const val MILLIS_PER_DAY = 86_400_000L

    /** 把 Calendar 的时间部分抹到 00:00:00.000 */
    fun zeroTime(cal: Calendar) {
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
    }

    /**
     * 两个日期相差多少「天」。
     *
     * 关键：必须先把双方归零到当天 0 点再相减。
     * 直接 (a - b) / 86400000 在跨夏令时、跨时区、以及「今天 23:00 到明天 01:00」
     * 这类场景会算错一天 —— 原版就是这么处理的（nv1.OooO00o）。
     */
    fun daysBetween(from: Calendar, to: Calendar): Long {
        // 用「年/月/日」字段在 UTC 下重新组装再相减，避免夏令时切换日
        // （当地当天只有 23 或 25 小时）被毫秒除法算成 0 天或 2 天。
        val utc = TimeZone.getTimeZone("UTC")
        val a = Calendar.getInstance(utc).apply {
            clear()
            set(
                from.get(Calendar.YEAR),
                from.get(Calendar.MONTH),
                from.get(Calendar.DAY_OF_MONTH)
            )
        }
        val b = Calendar.getInstance(utc).apply {
            clear()
            set(
                to.get(Calendar.YEAR),
                to.get(Calendar.MONTH),
                to.get(Calendar.DAY_OF_MONTH)
            )
        }
        // 返回 to - from：to 在 from 之后为正数，之前为负数
        return (b.timeInMillis - a.timeInMillis) / MILLIS_PER_DAY
    }

    fun daysBetween(from: Date, to: Date): Long {
        val a = Calendar.getInstance().apply { time = from }
        val b = Calendar.getInstance().apply { time = to }
        return daysBetween(a, b)
    }

    /** 今天的 0 点 */
    fun todayZero(): Calendar = Calendar.getInstance().apply { zeroTime(this) }

    /**
     * 本地日期 → MaterialDatePicker 需要的 UTC 毫秒值。
     * 直接用本地零点毫秒传给选择器，在 UTC+8 会被当成前一天 16:00 UTC，显示成前一天。
     */
    fun toPickerMillis(localDate: Calendar): Long {
        val utc = TimeZone.getTimeZone("UTC")
        val c = Calendar.getInstance(utc).apply {
            clear()
            set(
                localDate.get(Calendar.YEAR),
                localDate.get(Calendar.MONTH),
                localDate.get(Calendar.DAY_OF_MONTH)
            )
        }
        return c.timeInMillis
    }

    /** MaterialDatePicker 返回的 UTC 毫秒 → 本地当天 0 点 */
    fun fromPickerMillis(pickerMillis: Long): Calendar {
        val utc = TimeZone.getTimeZone("UTC")
        val c = Calendar.getInstance(utc).apply { timeInMillis = pickerMillis }
        return Calendar.getInstance().apply {
            clear()
            set(
                c.get(Calendar.YEAR),
                c.get(Calendar.MONTH),
                c.get(Calendar.DAY_OF_MONTH)
            )
        }
    }

    fun endOfToday(): Calendar = Calendar.getInstance().apply {
        time = Date()
        set(Calendar.HOUR_OF_DAY, 23)
        set(Calendar.MINUTE, 59)
        set(Calendar.SECOND, 59)
        set(Calendar.MILLISECOND, 999)
    }

    // ---------------------------------------------------------------
    // 年月周天拆分（原版 nv1.OooO0OO）
    // ---------------------------------------------------------------

    /**
     * 把两个日期之间的间隔拆成三种表述，返回列表（从粗到细）。
     * 例如 400 天 → ["1年1月4天", "13月4天", "57周1天"]
     *
     * @param from 起点（通常是目标日期或今天）
     * @param to   终点，null 时用今天
     * @param reverse 是否反向（用于「纪念日」把方向倒过来）
     */
    fun breakdown(from: Calendar, to: Calendar?, reverse: Boolean = false): List<String> {
        val today = todayZero()
        val end = if (to == null || (reverse && to.after(today))) today else to

        var start = from
        if (reverse) {
            start = if (start.after(end)) {
                Calendar.getInstance().apply { time = from.time; add(Calendar.DAY_OF_YEAR, 1) }
            } else {
                Calendar.getInstance().apply { time = from.time; add(Calendar.DAY_OF_YEAR, -1) }
            }
        }

        val days = daysBetween(start, end)
        val out = ArrayList<String>(3)

        // ① 年 + 月 + 天
        val ymd = splitYmd(start, end)
        if (ymd.isNotEmpty()) out.add(0, ymd.text)

        // ② 总月数 + 天（只有跨年时才给）
        if (ymd.totalYears != 0) {
            val totalMonths = splitTotalMonths(start, end)
            if (totalMonths.isNotEmpty()) out.add(0, totalMonths)
        }

        // ③ 周 + 天
        val absDays = kotlin.math.abs(days)
        val weeks = (absDays / 7).toInt()
        val rest = (absDays - weeks * 7L).toInt()
        val wd = buildString {
            if (weeks > 0) append(weeks).append("周")
            if (rest > 0) append(rest).append("天")
        }
        if (wd.isNotEmpty()) out.add(0, wd)

        return out
    }

    /** 结果容器：文本 + 年数（用于决定要不要给「总月数」表述） */
    private class YmdResult(val text: String, val totalYears: Int) {
        fun isNotEmpty() = text.isNotEmpty()
    }

    private fun splitYmd(start: Calendar, end: Calendar): YmdResult {
        val s = start.clone() as Calendar
        val e = end.clone() as Calendar
        zeroTime(s); zeroTime(e)

        val (from, to) = if (s.after(e)) e to s else s to e

        var years = to.get(Calendar.YEAR) - from.get(Calendar.YEAR)
        var months = to.get(Calendar.MONTH) - from.get(Calendar.MONTH)
        var days = to.get(Calendar.DAY_OF_MONTH) - from.get(Calendar.DAY_OF_MONTH)

        if (days < 0) {
            months--
            val prev = (to.clone() as Calendar).apply { add(Calendar.MONTH, -1) }
            days += prev.getActualMaximum(Calendar.DAY_OF_MONTH)
        }
        if (months < 0) {
            years--
            months += 12
        }

        val text = buildString {
            if (years > 0) append(years).append("年")
            if (months > 0) append(months).append("月")
            if (days > 0 && isNotEmpty()) append(days).append("天")
        }
        return YmdResult(text, years)
    }

    private fun splitTotalMonths(start: Calendar, end: Calendar): String {
        val s = start.clone() as Calendar
        val e = end.clone() as Calendar
        zeroTime(s); zeroTime(e)
        val (from, to) = if (s.after(e)) e to s else s to e

        var total = (to.get(Calendar.YEAR) - from.get(Calendar.YEAR)) * 12 +
                (to.get(Calendar.MONTH) - from.get(Calendar.MONTH))
        var dayDiff = to.get(Calendar.DAY_OF_MONTH) - from.get(Calendar.DAY_OF_MONTH)
        if (dayDiff < 0) {
            total--
            val prev = (to.clone() as Calendar).apply { add(Calendar.MONTH, -1) }
            dayDiff += prev.getActualMaximum(Calendar.DAY_OF_MONTH)
        }
        return buildString {
            if (total > 0) append(total).append("月")
            if (dayDiff > 0 && isNotEmpty()) append(dayDiff).append("天")
        }
    }

    // ---------------------------------------------------------------
    // 日期显示格式（原版 nv1.OooO0Oo，共 23 种）
    // ---------------------------------------------------------------

    enum class DateStyle(val code: Int) {
        ISO(0), ERA_WEEKDAY(1), LUNAR_OR_WEEKDAY(2), YEAR(3), MONTH(4), DAY(5),
        DATETIME_DOT(6), FILENAME(7), DOT_WEEKDAY(8), MONTH_DAY_EN(9), MONTH_DAY_DOT(10),
        MONTH_DAY_FULL(11), CN_MONTH_DAY(12), ISO_DASH(13), CN_YEAR_MONTH(14),
        MONTH_YEAR_EN(15), CN_MONTH_DAY_YEAR(16), MONTH_DAY_YEAR_EN(17), DOT(18),
        CN_FULL(19), MONTH_DAY_YEAR_FULL_EN(20), DOT_WEEKDAY_FULL_EN(21),
        DOT_WEEKDAY_NEWLINE_EN(22), DOT_WEEKDAY_SHORT_EN(23);

        companion object {
            fun of(code: Int) = entries.firstOrNull { it.code == code } ?: ISO
        }
    }

    /**
     * 按样式格式化日期。
     * @param lunar 是否用农历显示（只对 LUNAR_OR_WEEKDAY / DOT_WEEKDAY 生效）
     */
    fun format(cal: Calendar, style: DateStyle, lunar: Boolean = false, locale: Locale = Locale.CHINA): String {
        val week = weekdayName(cal, locale)
        val weekShort = weekdayShort(cal, locale)
        val t = cal.time
        return when (style) {
            DateStyle.ISO -> fmt("yyyy-M-d", t)
            DateStyle.ERA_WEEKDAY -> "公元 " + fmt("yyyy-M-d ", t) + week
            DateStyle.LUNAR_OR_WEEKDAY ->
                if (lunar) LunarCalendar.from(cal).toString()
                else fmt("yyyy-M-d ", t) + week
            DateStyle.YEAR -> fmt("yyyy", t)
            DateStyle.MONTH -> fmt("MM", t)
            DateStyle.DAY -> fmt("dd", t)
            DateStyle.DATETIME_DOT -> fmt("yyyy.MM.dd HH:mm", t)
            DateStyle.FILENAME -> fmt("yyyy_MM_dd_HH:mm", t)
            DateStyle.DOT_WEEKDAY -> {
                val base = fmt("yyyy.M.d ", t) + weekShort
                if (lunar) LunarCalendar.from(cal).toString() + " / " + base else base
            }
            DateStyle.MONTH_DAY_EN -> fmt("MMM d", t)
            DateStyle.MONTH_DAY_DOT -> if (lunar) {
                val l = LunarCalendar.from(cal)
                l.monthName() + " ･ " + l.dayName()
            } else fmt("MM･d", t)
            DateStyle.MONTH_DAY_FULL -> fmt("MMMM d", t)
            DateStyle.CN_MONTH_DAY -> fmt("M月d日", t)
            DateStyle.ISO_DASH -> fmt("yyyy-MM-dd", t)
            DateStyle.CN_YEAR_MONTH -> fmt("yyyy 年 M 月", t)
            DateStyle.MONTH_YEAR_EN -> fmt("MMM yyyy", t)
            DateStyle.CN_MONTH_DAY_YEAR -> fmt("M月d日,yyyy", t)
            DateStyle.MONTH_DAY_YEAR_EN -> SimpleDateFormat("MMM d,yyyy", Locale.ENGLISH).format(t)
            DateStyle.DOT -> fmt("yyyy.M.d", t)
            DateStyle.CN_FULL -> fmt("yyyy年M月d日", t)
            DateStyle.MONTH_DAY_YEAR_FULL_EN -> fmt("MMMM d, yyyy", t)
            DateStyle.DOT_WEEKDAY_FULL_EN -> SimpleDateFormat("yyyy.M.d EEEE", Locale.ENGLISH).format(t)
            DateStyle.DOT_WEEKDAY_NEWLINE_EN -> SimpleDateFormat("yyyy.M.d\nEEEE", Locale.ENGLISH).format(t)
            DateStyle.DOT_WEEKDAY_SHORT_EN -> SimpleDateFormat("yyyy.M.d EEE", Locale.ENGLISH).format(t)
        }
    }

    private fun fmt(pattern: String, date: Date) = SimpleDateFormat(pattern, Locale.CHINA).format(date)

    private val WEEK_CN = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")
    private val WEEK_SHORT_CN = arrayOf("日", "一", "二", "三", "四", "五", "六")

    /** Calendar.SUNDAY=1 … SATURDAY=7 → 周X */
    fun weekdayName(cal: Calendar, locale: Locale = Locale.CHINA): String {
        val idx = cal.get(Calendar.DAY_OF_WEEK) - 1
        return when (locale.language) {
            "zh" -> WEEK_CN[idx]
            else -> cal.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.LONG, locale) ?: WEEK_CN[idx]
        }
    }

    fun weekdayShort(cal: Calendar, locale: Locale = Locale.CHINA): String {
        val idx = cal.get(Calendar.DAY_OF_WEEK) - 1
        return when (locale.language) {
            "zh" -> WEEK_SHORT_CN[idx]
            else -> cal.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.SHORT, locale) ?: WEEK_SHORT_CN[idx]
        }
    }
}

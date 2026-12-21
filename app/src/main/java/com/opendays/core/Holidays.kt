package com.opendays.core

import java.util.Calendar

/**
 * 常用节日与二十四节气（公历固定日期 + 农历传统节日 + 阳历浮动节日 + 节气），全部离线计算。
 */
object Holidays {

    private data class Fixed(val month: Int, val day: Int, val name: String)

    private val SOLAR = listOf(
        Fixed(1, 1, "元旦"),
        Fixed(2, 14, "情人节"),
        Fixed(3, 8, "妇女节"),
        Fixed(3, 12, "植树节"),
        Fixed(4, 1, "愚人节"),
        Fixed(5, 1, "劳动节"),
        Fixed(5, 4, "青年节"),
        Fixed(5, 20, "520表白日"),
        Fixed(5, 21, "521表白日"),
        Fixed(6, 1, "儿童节"),
        Fixed(7, 1, "建党节"),
        Fixed(8, 1, "建军节"),
        Fixed(9, 10, "教师节"),
        Fixed(10, 1, "国庆节"),
        Fixed(10, 31, "万圣节"),
        Fixed(12, 24, "平安夜"),
        Fixed(12, 25, "圣诞节")
    )

    private val LUNAR = mapOf(
        (1 to 1) to "春节",
        (1 to 15) to "元宵节",
        (2 to 2) to "龙抬头",
        (5 to 5) to "端午节",
        (7 to 7) to "七夕节",
        (7 to 15) to "中元节",
        (8 to 15) to "中秋节",
        (9 to 9) to "重阳节",
        (12 to 8) to "腊八节",
        (12 to 23) to "小年"
    )

    /** 某月第 [nth] 个星期 [dayOfWeek] 的日期（0 点）；[nth] 从 1 开始 */
    private fun nthWeekday(year: Int, month: Int, dayOfWeek: Int, nth: Int): Calendar {
        val first = Calendar.getInstance().apply {
            clear()
            set(year, month - 1, 1)
        }
        val offset = (dayOfWeek - first.get(Calendar.DAY_OF_WEEK) + 7) % 7
        return (first.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, offset + (nth - 1) * 7)
            DateHelper.zeroTime(this)
        }
    }

    private fun sameDate(a: Calendar, b: Calendar): Boolean =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
                a.get(Calendar.MONTH) == b.get(Calendar.MONTH) &&
                a.get(Calendar.DAY_OF_MONTH) == b.get(Calendar.DAY_OF_MONTH)

    /** 按星期计算的阳历浮动节日：母亲节（5 月第二个周日）、父亲节（6 月第三个周日）、感恩节（11 月第四个周四） */
    private fun dynamicSolarNameOf(cal: Calendar): String? {
        val year = cal.get(Calendar.YEAR)
        return when (cal.get(Calendar.MONTH) + 1) {
            5 -> if (sameDate(cal, nthWeekday(year, 5, Calendar.SUNDAY, 2))) "母亲节" else null
            6 -> if (sameDate(cal, nthWeekday(year, 6, Calendar.SUNDAY, 3))) "父亲节" else null
            11 -> if (sameDate(cal, nthWeekday(year, 11, Calendar.THURSDAY, 4))) "感恩节" else null
            else -> null
        }
    }

    /** 某天若是按星期浮动的阳历节日（母亲节 / 父亲节 / 感恩节），返回节日名；否则返回 null */
    fun floatingSolarNameOf(cal: Calendar): String? = dynamicSolarNameOf(cal)

    /** 某个按星期浮动的阳历节日在 [year] 年的日期；未知节日或年份越界返回 null */
    fun floatingSolarDateOf(name: String, year: Int): Calendar? {
        if (year !in 1900..2099) return null
        return when (name) {
            "母亲节" -> nthWeekday(year, 5, Calendar.SUNDAY, 2)
            "父亲节" -> nthWeekday(year, 6, Calendar.SUNDAY, 3)
            "感恩节" -> nthWeekday(year, 11, Calendar.THURSDAY, 4)
            else -> null
        }
    }

    /** 是否是按星期浮动的阳历节日名（母亲节 / 父亲节 / 感恩节） */
    fun isFloatingSolarName(name: String): Boolean =
        name == "母亲节" || name == "父亲节" || name == "感恩节"

    /** 不早于 [from]（按日期比较）的下一次该浮动节日日期；找不到返回 null */
    fun nextFloatingSolarDateOnOrAfter(name: String, from: Calendar): Calendar? {
        if (!isFloatingSolarName(name)) return null
        val start = (from.clone() as Calendar).apply { DateHelper.zeroTime(this) }
        var year = start.get(Calendar.YEAR).coerceAtLeast(1900)
        while (year <= 2099) {
            val date = floatingSolarDateOf(name, year)
            if (date != null && DateHelper.daysBetween(start, date) >= 0) return date
            year++
        }
        return null
    }

    /** 公历节日（阳历固定日期 + 按星期浮动的节日）；没有则返回 null */
    fun solarNameOf(cal: Calendar): String? {
        val m = cal.get(Calendar.MONTH) + 1
        val d = cal.get(Calendar.DAY_OF_MONTH)

        return SOLAR.firstOrNull { it.month == m && it.day == d }?.name
            ?: dynamicSolarNameOf(cal)
    }

    /** 农历传统节日（阴历，含除夕）；没有则返回 null */
    fun lunarNameOf(cal: Calendar): String? {
        val lunar = LunarCalendar.from(cal)
        // 除夕：腊月最后一天
        if (lunar.month == 12 &&
            lunar.day == LunarCalendar.monthLen(lunar.year, 12, lunar.isLeapMonth)
        ) {
            return "除夕"
        }
        return LUNAR[lunar.month to lunar.day]
    }

    /** 某天的节气名（如「冬至」「清明」）；不是节气返回 null */
    fun termNameOf(cal: Calendar): String? = SolarTerms.nameOf(cal)

    /** 某天的节日全名（阳历节日优先，其次农历节日，最后节气）；没有则返回 null */
    fun nameOf(cal: Calendar): String? =
        solarNameOf(cal) ?: lunarNameOf(cal) ?: termNameOf(cal)

    private fun cellName(name: String): String =
        when (name) {
            "520表白日" -> "520"
            "521表白日" -> "521"
            else -> name
        }

    /**
     * 某天所有内置节日/节气的日历胶囊文案（阳历节日、农历节日、节气都可能同时出现）。
     *
     * 例如 2026-06-21 既是父亲节又是夏至，2026-03-20 既是龙抬头又是春分。
     */
    fun cellNamesOf(cal: Calendar): List<String> {
        val names = ArrayList<String>(3)
        solarNameOf(cal)?.let { names.add(cellName(it)) }
        lunarNameOf(cal)?.let { names.add(cellName(it)) }
        termNameOf(cal)?.let { names.add(cellName(it)) }
        return names.distinctBy { canonicalName(it) }
    }

    /** 日历格子里的第一个节日胶囊文案（没有则为 null） */
    fun cellNameOf(cal: Calendar): String? = cellNamesOf(cal).firstOrNull()

    /** 节日简称（日历格子下面显示的短名） */
    fun shortOf(cal: Calendar): String? {
        val name = nameOf(cal) ?: return null
        return when (name) {
            "520表白日" -> "520"
            "521表白日" -> "521"
            "元宵节" -> "元宵"
            "端午节" -> "端午"
            "七夕节" -> "七夕"
            "中秋节" -> "中秋"
            "重阳节" -> "重阳"
            "腊八节" -> "腊八"
            "圣诞节" -> "圣诞"
            "劳动节" -> "劳动"
            "国庆节" -> "国庆"
            "情人节" -> "情人"
            "儿童节" -> "儿童"
            "妇女节" -> "妇女"
            "教师节" -> "教师"
            "建党节" -> "建党"
            "建军节" -> "建军"
            "植树节" -> "植树"
            "青年节" -> "青年"
            "愚人节" -> "愚人"
            "万圣节" -> "万圣"
            "龙抬头" -> "龙抬头"
            "母亲节" -> "母亲"
            "父亲节" -> "父亲"
            "感恩节" -> "感恩"
            else -> name.take(2)
        }
    }

    fun isHoliday(cal: Calendar): Boolean = nameOf(cal) != null

    /**
     * 节日名的规范形式：
     *  - 日历格子为了省空间把「520表白日 / 521表白日」缩写成 520 / 521
     *  - 其余节日保持全名
     * 用于判断「用户事件」和「内置节日」是否同名，避免日历里重复显示。
     */
    fun canonicalName(name: String): String = when (name.trim()) {
        "520表白日", "520" -> "520"
        "521表白日", "521" -> "521"
        else -> name.trim()
    }

    /** 两个名字是否指同一个节日（忽略 520 / 521 的缩写差异） */
    fun sameName(a: String, b: String): Boolean =
        canonicalName(a) == canonicalName(b)

    /**
     * 从节日推荐页加入倒数日时，该节日应使用的重复类型：
     *  - 节气 → 按节气真实日期每年（每年可能差 1 天）；
     *  - 按星期浮动的阳历节日 → 按真实星期日期每年；
     *  - 固定阳历 / 农历节日 → 每年（农历节日配合 lunarCalendar=true 按农历推进）。
     */
    fun repeatTypeOf(occurrence: Occurrence): RepeatResolver.RepeatType = when {
        occurrence.solarTerm -> RepeatResolver.RepeatType.SOLAR_TERM
        !occurrence.lunar && isFloatingSolarName(occurrence.name) ->
            RepeatResolver.RepeatType.FLOATING_SOLAR
        else -> RepeatResolver.RepeatType.YEARLY
    }

    /** 即将到来的节日 / 节气，按距离今天由近到远排序 */
    data class Occurrence(
        val name: String,
        val date: Calendar,
        val daysUntil: Long,
        /** true = 农历节日，false = 阳历节日（固定日期或按星期浮动）/ 节气 */
        val lunar: Boolean,
        /** true = 二十四节气（真实日期每年浮动 1 天左右，由 [SolarTerms] 精确计算） */
        val solarTerm: Boolean = false
    )

    /**
     * 从 [from] 起接下来 [maxDays] 天内（含 [from] 当天，不含第 maxDays 天）的节日与节气。
     *
     *  - 包含：阳历固定节日、农历传统节日（含除夕）、按星期浮动的母亲节 / 父亲节 / 感恩节、二十四节气；
     *  - 已经过去的日期（daysUntil < 0）永远不会返回，因此节日推荐里不会出现「已过 N 天」；
     *  - 同一个节日 / 节气在窗口内出现两次时（农历年约 354 天），只保留最近的一次；
     *  - 默认窗口 400 天：足以保证每个节日（含闰年日期会跳动的母亲节等浮动节日）都至少出现一次。
     */
    fun upcoming(
        from: Calendar = DateHelper.todayZero(),
        maxDays: Int = 400
    ): List<Occurrence> {
        val start = (from.clone() as Calendar).apply { DateHelper.zeroTime(this) }
        val result = ArrayList<Occurrence>()
        val seen = HashSet<String>()
        // 同一个节日在窗口内可能遇到两次（农历年约 354 天），只保留最近的一次
        val seenNames = HashSet<String>()
        fun add(occurrence: Occurrence) {
            val key = "${occurrence.name}@${Occurrences.dayKey(occurrence.date)}"
            if (seen.add(key) && seenNames.add(occurrence.name)) result.add(occurrence)
        }
        for (i in 0 until maxDays.coerceAtLeast(0)) {
            val cal = (start.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, i)
                DateHelper.zeroTime(this)
            }
            solarNameOf(cal)?.let {
                add(Occurrence(it, cal.clone() as Calendar, i.toLong(), lunar = false))
            }
            termNameOf(cal)?.let {
                add(
                    Occurrence(
                        it, cal.clone() as Calendar, i.toLong(),
                        lunar = false, solarTerm = true
                    )
                )
            }
            lunarNameOf(cal)?.let {
                add(Occurrence(it, cal.clone() as Calendar, i.toLong(), lunar = true))
            }
        }
        return result.sortedWith(
            compareBy<Occurrence> { it.daysUntil }
                .thenBy { it.lunar }
                .thenBy { it.solarTerm }
                .thenBy { it.name }
        )
    }
}

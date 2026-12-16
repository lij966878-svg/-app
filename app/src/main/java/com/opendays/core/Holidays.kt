package com.opendays.core

import java.util.Calendar

/**
 * 常用节日（公历固定日期 + 农历传统节日），全部离线计算。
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
        (5 to 5) to "端午节",
        (7 to 7) to "七夕节",
        (7 to 15) to "中元节",
        (8 to 15) to "中秋节",
        (9 to 9) to "重阳节",
        (12 to 8) to "腊八节",
        (12 to 23) to "小年"
    )

    /** 公历固定节日（阳历）；没有则返回 null */
    fun solarNameOf(cal: Calendar): String? {
        val m = cal.get(Calendar.MONTH) + 1
        val d = cal.get(Calendar.DAY_OF_MONTH)

        return SOLAR.firstOrNull { it.month == m && it.day == d }?.name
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

    /** 某天的节日全名（阳历优先，其次农历）；没有则返回 null */
    fun nameOf(cal: Calendar): String? = solarNameOf(cal) ?: lunarNameOf(cal)

    /** 日历格子里的节日胶囊文案：去掉「情人节」等长名里的冗余后缀 */
    fun cellNameOf(cal: Calendar): String? {
        val name = nameOf(cal) ?: return null
        return when (name) {
            "520表白日" -> "520"
            "521表白日" -> "521"
            else -> name
        }
    }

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

    /** 即将到来的节日（阳历固定节日 + 农历传统节日），按距离今天由近到远排序 */
    data class Occurrence(
        val name: String,
        val date: Calendar,
        val daysUntil: Long,
        /** true = 农历节日，false = 阳历固定节日 */
        val lunar: Boolean
    )

    fun upcoming(
        from: Calendar = DateHelper.todayZero(),
        maxDays: Int = 400
    ): List<Occurrence> {
        val start = (from.clone() as Calendar).apply { DateHelper.zeroTime(this) }
        val result = ArrayList<Occurrence>()
        for (i in 0..maxDays) {
            val cal = (start.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, i)
                DateHelper.zeroTime(this)
            }
            solarNameOf(cal)?.let { result.add(Occurrence(it, cal, i.toLong(), lunar = false)) }
            lunarNameOf(cal)?.let { result.add(Occurrence(it, cal, i.toLong(), lunar = true)) }
        }
        return result.sortedWith(
            compareBy<Occurrence> { it.daysUntil }
                .thenBy { it.lunar }
                .thenBy { it.name }
        )
    }
}

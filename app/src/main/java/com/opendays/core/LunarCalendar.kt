package com.opendays.core

import java.util.Calendar

/**
 * 农历 —— 逆向自 com.clover.daysmatter.d84（LunarCalendar）
 *
 * 原版是自包含实现：一张 1900–2099 的编码表 + 逐年扣减算法，不依赖任何第三方库。
 *
 * 表编码（每年一个 int）—— 位布局已用春节/中秋/端午日期实测验证：
 *   bits 20–23 : 闰月月份（0 = 无闰月）
 *   bits 19..7 : 按「日历顺序」排列的 13 个月槽位，闰月占一个槽位
 *                第 k 个槽位 → bit (19-k)，1 表示 30 天、0 表示 29 天
 *
 * 月份 m 的槽位序号 = (m-1) + (m > 闰月 ? 1 : 0)
 * 闰月 L 的槽位序号 = L
 *
 * 验证脚本见 tools/verify_lunar.py（24 项全部通过）。
 */
class LunarCalendar internal constructor(
    val year: Int,
    val month: Int,      // 1–12
    val day: Int,        // 1–30
    val isLeapMonth: Boolean
) {

    fun monthName(): String {
        val idx = (month - 1).coerceIn(0, 11)
        return if (isLeapMonth) LEAP_MONTHS[idx] else MONTHS[idx]
    }

    fun dayName(): String = DAYS[(day - 1).coerceIn(0, 29)]

    /** 干支纪年，如「甲辰」 */
    fun ganZhi(): String {
        val i = year - 1864
        return STEMS[((i % 10) + 10) % 10] + BRANCHES[((i % 12) + 12) % 12]
    }

    /** 转成公历 Calendar（当天 0 点） */
    fun toCalendar(): Calendar =
        (BASE.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, offsetFromBase()) }

    /** 完整文案：「农历甲辰年正月初一」 */
    fun fullText(): String = "农历${ganZhi()}年${monthName()}${dayName()}"

    /** 简短文案：「正月初一」 */
    fun shortText(): String = "${monthName()}${dayName()}"

    override fun toString(): String = fullText()

    override fun equals(other: Any?): Boolean =
        other is LunarCalendar && other.year == year && other.month == month &&
                other.day == day && other.isLeapMonth == isLeapMonth

    override fun hashCode(): Int =
        (((year * 31 + month) * 31 + day) * 31) + if (isLeapMonth) 1 else 0

    // -----------------------------------------------------------------

    /** 从 1900-01-31（农历正月初一）到本农历日期的天数偏移 */
    private fun offsetFromBase(): Int {
        var days = 0
        val y = year.coerceIn(MIN_YEAR, MAX_YEAR)

        // 1) 整年
        for (yy in MIN_YEAR until y) days += yearDays(yy)

        // 2) 该年本月初之前的所有月（含闰月）
        val leap = leapMonth(y)
        var m = 1
        var leapDone = false
        while (m < month) {
            days += monthLen(y, m, false)
            if (leap == m && !leapDone) {
                days += monthLen(y, m, true)
                leapDone = true
            }
            m++
        }
        // 3) 若本月份之后的闰月也在本月之前——已在上面的循环处理
        // 4) 若是闰月本身，先跨过同月的普通月
        if (isLeapMonth) {
            days += monthLen(y, month, false)
        }
        // 5) 当月之前的天数
        days += day - 1
        return days
    }

    companion object {
        private const val MIN_YEAR = 1900
        private const val MAX_YEAR = 2099
        private const val LEAP_MASK_SHIFT = 20

        /** 1900-01-31 = 农历 1900 年正月初一 */
        private val BASE: Calendar = Calendar.getInstance().apply {
            clear()
            set(1900, Calendar.JANUARY, 31)
        }

        private val MONTHS = listOf(
            "正月", "二月", "三月", "四月", "五月", "六月",
            "七月", "八月", "九月", "十月", "冬月", "腊月"
        )
        private val LEAP_MONTHS = MONTHS.map { "闰$it" }
        private val DAYS = listOf(
            "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "初十",
            "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
            "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十"
        )
        private val STEMS = arrayOf("甲", "乙", "丙", "丁", "戊", "己", "庚", "辛", "壬", "癸")
        private val BRANCHES = arrayOf("子", "丑", "寅", "卯", "辰", "巳", "午", "未", "申", "酉", "戌", "亥")

        /** 1900–2099 农历编码表，与原版 d84.OooO 完全一致（200 项） */
        private val TABLE = intArrayOf(
            8697535, 306771, 677704, 5580477, 861776, 890180, 4631225, 354893, 634178, 2404022,
            306762, 6966718, 675154, 861510, 6116026, 742478, 879171, 2714935, 613195, 7642049,
            300884, 674632, 5973436, 435536, 447557, 4905656, 177741, 612162, 2398135, 300874,
            6703934, 870993, 959814, 5690554, 372046, 177732, 3749688, 601675, 8165055, 824659,
            870984, 7185723, 742735, 354885, 4894137, 154957, 601410, 2921910, 693578, 8080061,
            445009, 742726, 5593787, 318030, 678723, 3484600, 338764, 9082175, 955730, 436808,
            7001404, 701775, 308805, 4871993, 677709, 337474, 4100917, 890185, 7711422, 354897,
            617798, 5549755, 306511, 675139, 5056183, 861515, 9261759, 742482, 748103, 6909244,
            613200, 301893, 4869049, 674637, 11216322, 435540, 447561, 7002685, 702033, 612166,
            5543867, 300879, 412484, 3581239, 959818, 8827583, 371795, 702023, 5846716, 601680,
            824901, 5065400, 870988, 894273, 2468534, 354889, 8039869, 154962, 601415, 6067642,
            693582, 739907, 4937015, 709962, 9788095, 309843, 678728, 6630332, 338768, 693061,
            4672185, 436812, 709953, 2415286, 308810, 6969149, 675409, 861766, 6198074, 873293,
            371267, 3585335, 617803, 11841215, 306515, 675144, 7153084, 861519, 873028, 6138424,
            744012, 355649, 2403766, 301898, 8014782, 674641, 697670, 5984954, 447054, 711234,
            3496759, 603979, 8689601, 300883, 412488, 6726972, 959823, 436804, 4896312, 699980,
            601666, 3970869, 824905, 8211133, 870993, 894277, 5614266, 354894, 683331, 4533943,
            339275, 9082303, 693587, 739911, 7034171, 709967, 350789, 4873528, 678732, 338754,
            3838902, 430921, 7809469, 436817, 709958, 5561018, 308814, 677699, 4532024, 861770,
            9343806, 873042, 895559, 6731067, 355663, 306757, 4869817, 675148, 857409, 2986677
        )

        /** 某年的闰月（1–12），0 表示无闰月 */
        fun leapMonth(year: Int): Int {
            val y = year.coerceIn(MIN_YEAR, MAX_YEAR)
            return (TABLE[y - MIN_YEAR] shr LEAP_MASK_SHIFT) and 0xF
        }

        /** 第 slot 个槽位（0 起）是否 30 天 */
        private fun slotIs30(year: Int, slot: Int): Boolean {
            val y = year.coerceIn(MIN_YEAR, MAX_YEAR)
            return ((TABLE[y - MIN_YEAR] shr (19 - slot)) and 1) == 1
        }

        /** 某年总天数（354 / 384 等） */
        fun yearDays(year: Int): Int {
            val lp = leapMonth(year)
            var total = if (lp != 0) 377 else 348
            // 13 个槽位对应 bit19..bit7
            for (slot in 0..12) if (slotIs30(year, slot)) total++
            return total
        }

        /**
         * 某年某月（含闰月）的天数。
         * 槽位序号：普通月 = (m-1) + (m > 闰月 ? 1 : 0)；闰月 = m
         */
        fun monthLen(year: Int, month: Int, isLeap: Boolean): Int {
            val lp = leapMonth(year)
            val slot = if (isLeap) {
                month
            } else {
                (month - 1) + if (lp != 0 && month > lp) 1 else 0
            }
            return if (slotIs30(year, slot)) 30 else 29
        }

        /** 公历 Calendar → 农历 */
        fun from(cal: Calendar): LunarCalendar {
            val target = cal.clone() as Calendar
            DateHelper.zeroTime(target)

            var offset = DateHelper.daysBetween(target, BASE).toInt()
            if (offset < 0) return LunarCalendar(MIN_YEAR, 1, 1, false)

            var y = MIN_YEAR
            while (y <= MAX_YEAR) {
                val yd = yearDays(y)
                if (offset < yd) break
                offset -= yd
                y++
            }
            if (y > MAX_YEAR) y = MAX_YEAR

            val lp = leapMonth(y)
            var m = 1
            var isLeap = false
            while (m <= 12) {
                val len = monthLen(y, m, isLeap)
                if (offset < len) break
                offset -= len
                // 本月之后若有闰月，先走闰月再进下一个月
                if (lp == m && !isLeap) {
                    isLeap = true
                } else {
                    if (isLeap) isLeap = false
                    m++
                }
            }
            if (m > 12) m = 12
            return LunarCalendar(y, m, offset + 1, isLeap)
        }
    }
}

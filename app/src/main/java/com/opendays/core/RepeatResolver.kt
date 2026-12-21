package com.opendays.core

import java.util.Calendar

/**
 * 重复日期解析 —— 逆向自 com.clover.daysmatter.bx1.Oooo00O
 *
 * 给定「原始目标日期 + 重复类型 + 间隔」，算出「相对今天而言，下一次该事件的日期」。
 * 这是整个 App 最核心的算法，原版被 R8 混淆成 Oooo00O，这里完整还原语义。
 *
 * 三个必须保留的细节（原版踩过的坑）：
 *   1. type=4（每 N 天）且 step=1 时返回「今天」，不是加 0 天 —— 否则 while 死循环
 *   2. 原日期 > 28 号时，月/年推进后要钳制到当月最大日，否则 1/31 + 1 月会溢出成 3/3
 *   3. 「每周」用 DAY_OF_YEAR += step*7，不用 WEEK_OF_YEAR += step（跨年会错）
 */
object RepeatResolver {

    /** 重复类型 */
    enum class RepeatType(val code: Int, val label: String) {
        NONE(0, "不重复"),
        WEEKLY(1, "每周"),
        MONTHLY(2, "每月"),
        YEARLY(3, "每年"),
        EVERY_N_DAYS(4, "每 N 天"),
        /** 节气：按节气名每年取当年准确日期（节气日期每年浮动 1 天左右） */
        SOLAR_TERM(5, "节气"),
        /** 按星期浮动的阳历节日（母亲节 / 父亲节 / 感恩节）：每年按真实星期日期计算 */
        FLOATING_SOLAR(6, "按星期节日");

        companion object {
            fun of(code: Int) = entries.firstOrNull { it.code == code } ?: NONE
        }
    }

    /**
     * 求「下一次」日期。
     *
     * @param dueDate  原始目标日期
     * @param type     重复类型
     * @param interval 重复间隔，0 视为 1
     * @param lunar    是否农历事件
     * @param today    基准「今天」，默认取系统当前日期（归零到 0 点）
     * @return 从今天起算的下一次日期（Calendar，0 点）
     */
    fun nextOccurrence(
        dueDate: Calendar,
        type: RepeatType,
        interval: Int,
        lunar: Boolean,
        today: Calendar = DateHelper.todayZero()
    ): Calendar = resolve(today, dueDate, type, interval, extraPeriods = 0, lunar = lunar)

    /**
     * 求「第 N 次里程碑」日期（原版的 extraPeriods 参数）。
     * 例如 100 天纪念日：type=EVERY_N_DAYS, interval=100, extraPeriods=1 → 第 200 天
     */
    fun nthOccurrence(
        dueDate: Calendar,
        type: RepeatType,
        interval: Int,
        periodsAhead: Int,
        lunar: Boolean,
        today: Calendar = DateHelper.todayZero()
    ): Calendar = resolve(today, dueDate, type, interval, periodsAhead, lunar)

    /**
     * 核心：把 dueDate 沿重复规则推进，直到不早于 today。
     *
     * 对应原版 bx1.Oooo00O(todayDate, dueCal, type, interval, extra, lunar)
     */
    private fun resolve(
        today: Calendar,
        dueCal: Calendar,
        type: RepeatType,
        interval: Int,
        extraPeriods: Int,
        lunar: Boolean
    ): Calendar {
        val cur = (dueCal.clone() as Calendar).apply { DateHelper.zeroTime(this) }

        // 不重复，或间隔非法 → 原样返回
        if (type == RepeatType.NONE || interval < 0) return cur

        val step = if (interval == 0) 1 else interval

        // ---------------------------------------------------------
        // 节气分支：按 dueDate 当天的节气名，找今天起下一次真实节气日期
        // ---------------------------------------------------------
        if (type == RepeatType.SOLAR_TERM) {
            val termName = SolarTerms.nameOf(cur) ?: return cur
            val index = SolarTerms.indexOfName(termName)
            if (index < 0) return cur
            val todayZero = (today.clone() as Calendar).apply { DateHelper.zeroTime(this) }
            var found = SolarTerms.nextDateOnOrAfter(index, todayZero)
            repeat(if (extraPeriods > 0) step * extraPeriods else 0) {
                val after = (found?.clone() as? Calendar)?.apply { add(Calendar.DAY_OF_YEAR, 1) }
                found = after?.let { SolarTerms.nextDateOnOrAfter(index, it) }
            }
            return found ?: cur
        }

        // ---------------------------------------------------------
        // 按星期浮动的阳历节日分支：母亲节 / 父亲节 / 感恩节
        // dueDate 当天必须正好是某个浮动节日（节日页加入的事件满足这一点）
        // ---------------------------------------------------------
        if (type == RepeatType.FLOATING_SOLAR) {
            val festivalName = Holidays.floatingSolarNameOf(cur) ?: return cur
            val todayZero = (today.clone() as Calendar).apply { DateHelper.zeroTime(this) }
            var found = Holidays.nextFloatingSolarDateOnOrAfter(festivalName, todayZero)
            repeat(if (extraPeriods > 0) step * extraPeriods else 0) {
                found = found?.let {
                    Holidays.floatingSolarDateOf(festivalName, it.get(Calendar.YEAR) + 1)
                }
            }
            return found ?: cur
        }

        // ---------------------------------------------------------
        // 农历分支：只处理「每月 / 每年」
        // ---------------------------------------------------------
        if (lunar) {
            if (type == RepeatType.MONTHLY || type == RepeatType.YEARLY) {
                val todayZero = (today.clone() as Calendar).apply { DateHelper.zeroTime(this) }
                var lunarDate = LunarCalendar.from(cur)

                // 一直推到不早于今天
                var guard = 0
                while (DateHelper.daysBetween(lunarDate.toCalendar(), todayZero) > 0 && guard++ < 4000) {
                    repeat(step) {
                        lunarDate = if (type == RepeatType.MONTHLY) {
                            advanceLunarMonth(lunarDate)
                        } else {
                            advanceLunarYear(lunarDate)
                        }
                    }
                }
                // 里程碑额外推
                if (extraPeriods > 0) {
                    repeat(step * extraPeriods) {
                        lunarDate = if (type == RepeatType.MONTHLY) {
                            advanceLunarMonth(lunarDate)
                        } else {
                            advanceLunarYear(lunarDate)
                        }
                    }
                }
                return lunarDate.toCalendar()
            }
        }

        // ---------------------------------------------------------
        // 公历分支
        // ---------------------------------------------------------
        val originalDayOfMonth = cur.get(Calendar.DAY_OF_MONTH)

        val field = when (type) {
            RepeatType.WEEKLY -> Calendar.WEEK_OF_YEAR   // 3，下面会转成天
            RepeatType.MONTHLY -> Calendar.MONTH          // 2
            RepeatType.YEARLY -> Calendar.YEAR            // 1
            RepeatType.EVERY_N_DAYS -> Calendar.DAY_OF_YEAR // 6
            RepeatType.NONE -> -1
            RepeatType.SOLAR_TERM -> -1
            RepeatType.FLOATING_SOLAR -> -1
        }
        if (field == -1) return cur

        var guard = 0
        while (DateHelper.daysBetween(cur, today) > 0 && guard++ < 10000) {
            // 细节 ①：每 1 天 → 就是今天，直接跳出
            if (field == Calendar.DAY_OF_YEAR && step == 1) {
                // 必须用调用方传入的 today（而不是系统时间），否则测试与计算都会错位
                cur.timeInMillis = today.timeInMillis
                DateHelper.zeroTime(cur)
                break
            }
            if (field == Calendar.WEEK_OF_YEAR) {
                // 细节 ③：每周用「天」推进
                cur.add(Calendar.DAY_OF_YEAR, step * 7)
            } else {
                cur.add(field, step)
                // 细节 ②：月/年推进后钳制大小月
                if (field == Calendar.MONTH || field == Calendar.YEAR) {
                    if (originalDayOfMonth > 28) {
                        cur.set(
                            Calendar.DAY_OF_MONTH,
                            minOf(originalDayOfMonth, cur.getActualMaximum(Calendar.DAY_OF_MONTH))
                        )
                    }
                }
            }
        }

        // 里程碑：在已对齐的基础上再推 extra 期
        if (extraPeriods > 0) {
            if (field == Calendar.WEEK_OF_YEAR) {
                cur.add(Calendar.DAY_OF_YEAR, step * 7 * extraPeriods)
                return cur
            }
            cur.add(field, step * extraPeriods)
            if ((field == Calendar.MONTH || field == Calendar.YEAR) && originalDayOfMonth > 28) {
                cur.set(
                    Calendar.DAY_OF_MONTH,
                    minOf(originalDayOfMonth, cur.getActualMaximum(Calendar.DAY_OF_MONTH))
                )
            }
        }

        return cur
    }

    // -----------------------------------------------------------------
    // 农历推进
    // -----------------------------------------------------------------

    /** 农历前进 1 个月（自动跳过不存在的闰月） */
    private fun advanceLunarMonth(l: LunarCalendar): LunarCalendar {
        var y = l.year
        var m = l.month
        val leap = l.isLeapMonth
        val leapMonth = LunarCalendar.leapMonth(y)

        return when {
            // 当前是闰月 → 回到同月（非闰）
            leap -> LunarCalendar(y, m, 1, false)
            // 本月之后紧跟闰月 → 进闰月
            leapMonth == m -> LunarCalendar(y, m, 1, true)
            else -> {
                m++
                if (m > 12) {
                    y = (y + 1).coerceAtMost(2099)
                    m = 1
                }
                LunarCalendar(y, m, 1, false)
            }
        }
    }

    /** 农历前进 1 年（同月同日，闰月尽量保留，日超出则钳制） */
    private fun advanceLunarYear(l: LunarCalendar): LunarCalendar {
        val y = (l.year + 1).coerceAtMost(2099)
        val leapMonth = LunarCalendar.leapMonth(y)
        val keepLeap = l.isLeapMonth && leapMonth == l.month
        val maxDay = LunarCalendar.monthLen(y, l.month, keepLeap)
        val d = minOf(l.day, maxDay)
        return LunarCalendar(y, l.month, d, keepLeap)
    }

    private inline fun repeat(times: Int, block: () -> Unit) {
        for (i in 0 until times) block()
    }
}

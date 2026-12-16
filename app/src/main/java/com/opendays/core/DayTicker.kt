package com.opendays.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import java.util.Calendar

/**
 * 日期变化节拍器。
 *
 * 页面打开期间跨过本地零点后，倒计时天数需要自动刷新：
 * 过去的日期 +1 天、未来的日期 -1 天、节日剩余天数同步变化。
 *
 * 每轮先立刻发射「今天 0 点」的毫秒时间戳，再等到下一个本地零点之后 0.5 秒发射新一天；
 * 同时最多每 30 秒重新检查一次，确保用户手动改系统时间、切换时区或夏令时切换后也能及时刷新。
 * 使用 Long（而不是 Calendar）作为值，distinctUntilChanged 才能可靠去重。
 */
object DayTicker {

    fun todayStarts(): Flow<Long> = flow {
        var last = Long.MIN_VALUE
        while (true) {
            val today = DateHelper.todayZero()
            val todayStart = today.timeInMillis
            if (todayStart != last) {
                last = todayStart
                emit(todayStart)
            }
            val next = nextMidnightAfter(today)
            val now = System.currentTimeMillis()
            val waitToMidnight = (next - now + 500L).coerceAtLeast(1_000L)
            // 最多睡 30 秒，兼顾零点及时性与手动改时间/时区变化
            delay(minOf(waitToMidnight, 30_000L))
        }
    }.distinctUntilChanged()

    /** 把 todayStarts() 发射的毫秒值还原为当天 0 点的 Calendar */
    fun toCalendar(dayStartMillis: Long): Calendar =
        Calendar.getInstance().apply {
            timeInMillis = dayStartMillis
            DateHelper.zeroTime(this)
        }

    /** 给定时刻之后的下一个本地零点（毫秒时间戳），便于单测 */
    fun nextMidnightAfter(now: Calendar): Long {
        val next = (now.clone() as Calendar).apply {
            DateHelper.zeroTime(this)
            add(Calendar.DAY_OF_YEAR, 1)
        }
        return next.timeInMillis
    }
}

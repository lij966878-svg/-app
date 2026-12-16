package com.opendays.data

import com.opendays.core.DateHelper
import java.util.Calendar

/**
 * 从事件里取「用户当初选择的那一天」。
 *
 * 数据库里 dueDate 存的是当地零点的时间戳；用户跨时区旅行/修改时区后，
 * 直接按新时区还原毫秒会偏移一天。`dueDateString` 记录的是保存时的本地日期，
 * 优先按它解析，解析不出来再退回毫秒。
 */
fun EventEntity.dueCalendar(): Calendar = EventDateParser.decode(dueDateString, dueDate)

fun EventEntity.endCalendar(): Calendar? =
    endDate?.let { EventDateParser.decode(endDateString, it) }

object EventDateParser {

    /** 支持 2026-3-5 / 2026-03-05 / 2026.3.5 / 2026/3/5 / 2026年3月5日 */
    private val DATE_REGEX = Regex("""(\d{4})\D{1,4}(\d{1,2})\D{1,4}(\d{1,2})""")

    fun decode(text: String?, fallbackMillis: Long): Calendar {
        if (!text.isNullOrBlank()) {
            val match = DATE_REGEX.find(text)
            if (match != null) {
                val year = match.groupValues[1].toIntOrNull()
                val month = match.groupValues[2].toIntOrNull()
                val day = match.groupValues[3].toIntOrNull()
                if (year != null && month != null && day != null &&
                    month in 1..12 && day in 1..31
                ) {
                    return Calendar.getInstance().apply {
                        clear()
                        set(year, month - 1, day)
                        DateHelper.zeroTime(this)
                    }
                }
            }
        }
        return Calendar.getInstance().apply {
            timeInMillis = fallbackMillis
            DateHelper.zeroTime(this)
        }
    }
}

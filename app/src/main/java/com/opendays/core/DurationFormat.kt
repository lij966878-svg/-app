package com.opendays.core

/**
 * 时长格式化 —— 逆向自 com.clover.daysmatter.cb6（TimeUtils）
 *
 * 输出 `[+|-]Xd Xh Xm Xs`，高位为 0 则省略。
 *
 * 原版有个边界行为：`if (sec > 86400)` 用的是严格大于，
 * 所以正好 86400 秒会输出 `24h` 而不是 `1d`。这里修正为 `>=`，
 * 并在 unit test 里显式覆盖这个用例。
 */
object DurationFormat {

    fun format(millis: Long): String {
        if (millis == 0L) return "0s"

        val negative = millis < 0
        var v = if (negative) -millis else millis

        val days = v / 86_400_000L
        v -= days * 86_400_000L
        val hours = v / 3_600_000L
        v -= hours * 3_600_000L
        val minutes = v / 60_000L
        v -= minutes * 60_000L
        val seconds = v / 1000L

        val sb = StringBuilder()
        if (negative) sb.append('-')
        if (days > 0) sb.append(days).append('d').append(' ')
        if (hours > 0 || days > 0) sb.append(hours).append('h').append(' ')
        if (minutes > 0 || hours > 0 || days > 0) sb.append(minutes).append('m').append(' ')
        sb.append(seconds).append('s')

        return sb.toString().trim()
    }

    /**
     * 精确到秒的倒计时表述：`3天 12:05:09`
     * 用于「精确时间」事件的详情页。
     */
    fun countdown(dueMillis: Long, nowMillis: Long = System.currentTimeMillis()): String {
        var diff = dueMillis - nowMillis
        val negative = diff < 0
        if (negative) diff = -diff

        val days = diff / 86_400_000L
        val rest = diff - days * 86_400_000L
        val h = rest / 3_600_000L
        val m = (rest - h * 3_600_000L) / 60_000L
        val s = (rest - h * 3_600_000L - m * 60_000L) / 1000L

        val core = String.format(java.util.Locale.CHINA, "%02d:%02d:%02d", h, m, s)
        return when {
            days > 0 -> "${if (negative) "已过 " else ""}${days}天 $core"
            else -> (if (negative) "-" else "") + core
        }
    }

    /** 人类可读的「三天前 / 2 小时后」 */
    fun relative(millis: Long): String {
        val abs = kotlin.math.abs(millis)
        val suffix = if (millis < 0) "前" else "后"
        return when {
            abs < 60_000L -> "刚刚"
            abs < 3_600_000L -> "${abs / 60_000L} 分钟$suffix"
            abs < 86_400_000L -> "${abs / 3_600_000L} 小时$suffix"
            abs < 30L * 86_400_000L -> "${abs / 86_400_000L} 天$suffix"
            abs < 365L * 86_400_000L -> "${abs / (30L * 86_400_000L)} 个月$suffix"
            else -> "${abs / (365L * 86_400_000L)} 年$suffix"
        }
    }
}

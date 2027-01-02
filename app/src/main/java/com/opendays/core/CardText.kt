package com.opendays.core

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * 倒数日「大卡片」展示页 / 保存图片用的文案与文件名规则（纯 Kotlin，便于单元测试）。
 *
 * 页面结构对应参考图：顶部彩色标题条（如「在一起已经」）+ 中间大数字 + 底部「起始日：2026-11-22 星期日」。
 */
object CardText {

    private val WEEK_FULL_CN = arrayOf("星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六")

    /** 星期日 … 星期六（完整「星期X」写法） */
    fun weekdayFull(cal: Calendar): String {
        val idx = (cal.get(Calendar.DAY_OF_WEEK) - 1).coerceIn(0, 6)
        return WEEK_FULL_CN[idx]
    }

    /** yyyy-MM-dd（固定补零，方便和星期一起展示） */
    fun isoDate(cal: Calendar): String = String.format(
        Locale.US, "%04d-%02d-%02d",
        cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH)
    )

    /**
     * 卡片底部日期行：
     *  - 已过去 / 累计 → 「起始日：2026-11-22 星期日」
     *  - 未来倒数     → 「目标日：2026-12-25 星期五」
     *  - 就是今天     → 「日期：2026-12-29 星期二」
     */
    fun footer(state: FormatHelper.State, dueDate: Calendar): String {
        val label = when (state) {
            FormatHelper.State.UPCOMING -> "目标日"
            FormatHelper.State.TODAY -> "日期"
            FormatHelper.State.PASSED, FormatHelper.State.ACCUMULATED -> "起始日"
        }
        return "$label：${isoDate(dueDate)} ${weekdayFull(dueDate)}"
    }

    /** 区间事件的结束日说明行（卡片下方小字） */
    fun endDateLine(endDate: Calendar): String =
        "结束日：${isoDate(endDate)} ${weekdayFull(endDate)}"

    /** 大数字区域文字：今天显示「今天」，其余显示天数数字 */
    fun numberText(state: FormatHelper.State, dayCount: Long): String =
        if (state == FormatHelper.State.TODAY) "今天" else dayCount.toString()

    /** 大数字字号（sp）：位数越多字号越小；「今天」用中等字号 */
    fun numberTextSizeSp(text: String): Float = when {
        text == "今天" -> 64f
        text.length <= 2 -> 112f
        text.length == 3 -> 96f
        text.length == 4 -> 76f
        text.length == 5 -> 62f
        else -> 52f
    }

    /**
     * 保存图片顶部日期行：`TODAY 2027 · 01 · 02`（按保存当天生成，格式与常见倒数日分享图一致）。
     */
    fun todayLine(now: Calendar = Calendar.getInstance()): String = String.format(
        Locale.US, "TODAY %04d · %02d · %02d",
        now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH)
    )

    /**
     * 保存图片里超大天数的字号（px，画布宽 1200）：位数越多字号越小；「今天」用中等字号。
     * 2~3 位数字用同一档（3 位也放得下卡片宽度），4 位以上逐档缩小，保证不会被卡片裁掉。
     */
    fun posterNumberSizePx(text: String): Float = when {
        text == "今天" -> 250f
        text.length <= 3 -> 372f
        text.length == 4 -> 330f
        text.length == 5 -> 280f
        text.length == 6 -> 240f
        else -> 200f
    }

    /** 导出图片文件名：倒数日_事件名_yyyyMMdd_HHmmss.png（去掉文件名非法字符，事件名最多 20 字，避免部分文件系统路径过长） */
    fun exportFileName(eventName: String, now: Calendar = Calendar.getInstance()): String {
        val safe = eventName.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
            .trim('_', '.')
            .take(20)
            .ifBlank { "event" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(now.time)
        return "倒数日_${safe}_$stamp.png"
    }
}

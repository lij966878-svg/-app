package com.opendays.core

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * 笔记列表的展示规则（纯 Kotlin，便于单元测试）：
 *  - 标题为空时用正文第一行 / 「无标题笔记」兜底；
 *  - 正文摘要在列表里压成一行并截断；
 *  - 修改时间按 今天 / 今年 / 更早 三种格式显示。
 */
object NoteRules {

    const val UNTITLED = "无标题笔记"
    const val MAX_TITLE_CHARS = 30
    const val MAX_PREVIEW_CHARS = 100

    /** 列表里显示的标题：优先标题；空标题取正文第一行；都没有返回「无标题笔记」 */
    fun displayTitle(title: String, content: String): String {
        val t = title.trim()
        if (t.isNotEmpty()) return t
        val firstLine = content.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        if (firstLine.isEmpty()) return UNTITLED
        return if (firstLine.length > MAX_TITLE_CHARS) firstLine.take(MAX_TITLE_CHARS) + "…" else firstLine
    }

    /** 列表里的正文摘要：所有空白压成单个空格，过长截断 */
    fun preview(content: String): String {
        val oneLine = content.replace(Regex("\\s+"), " ").trim()
        return if (oneLine.length > MAX_PREVIEW_CHARS) oneLine.take(MAX_PREVIEW_CHARS) + "…" else oneLine
    }

    /** 标题和正文都为空时不应保存/不应在列表显示 */
    fun isBlank(title: String, content: String): Boolean =
        title.isBlank() && content.isBlank()

    /**
     * 修改时间的展示：
     *  - 今天：`今天 HH:mm`
     *  - 同年：`M月d日 HH:mm`
     *  - 更早：`yyyy年M月d日`
     */
    fun formatTime(updateAt: Long, now: Long = System.currentTimeMillis()): String {
        val d = Calendar.getInstance().apply { timeInMillis = updateAt }
        val n = Calendar.getInstance().apply { timeInMillis = now }
        val sameYear = d.get(Calendar.YEAR) == n.get(Calendar.YEAR)
        val sameDay = sameYear && d.get(Calendar.DAY_OF_YEAR) == n.get(Calendar.DAY_OF_YEAR)
        return when {
            sameDay -> "今天 " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(d.time)
            sameYear -> SimpleDateFormat("M月d日 HH:mm", Locale.getDefault()).format(d.time)
            else -> SimpleDateFormat("yyyy年M月d日", Locale.getDefault()).format(d.time)
        }
    }

    /** 编辑页顶部显示的「最后修改」时间：yyyy-MM-dd HH:mm */
    fun formatFullTime(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(java.util.Date(millis))
}

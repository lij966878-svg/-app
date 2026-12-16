package com.opendays.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import com.opendays.App
import com.opendays.R
import com.opendays.core.DateHelper
import com.opendays.core.EventSchedule
import com.opendays.core.FormatHelper
import com.opendays.data.dueCalendar
import com.opendays.data.endCalendar
import com.opendays.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * 小组件数据刷新。
 *
 * 用 goAsync 的等价写法（进程级协程 + 读一次 Flow）避免 onUpdate 里阻塞主线程。
 * 每天 0 点用 AlarmManager 触发一次，跨天后天数才会变。
 */
object WidgetUpdater {

    private const val REQ_MIDNIGHT = 0x5701

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 拉一次数据并写进所有小组件实例 */
    fun enqueueUpdate(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            val repository = (appContext as? App)?.repository ?: return@launch
            val events = runCatching { repository.observeActive().first() }.getOrDefault(emptyList())

            val today = DateHelper.todayZero()
            // 置顶优先 → 其次「距今最近」（重复事件按最近一次发生日算）
            val target = events
                .sortedWith(
                    compareByDescending<com.opendays.data.EventEntity> { it.alwaysOnTop }
                        .thenBy { kotlin.math.abs(DateHelper.daysBetween(
                            EventSchedule.displayDue(
                                dueDate = it.dueCalendar(),
                                type = it.repeat,
                                interval = it.interval,
                                lunar = it.lunarCalendar,
                                today = today
                            ),
                            today
                        )) }
                )
                .firstOrNull()

            val views = RemoteViews(appContext.packageName, R.layout.widget_countdown)

            if (target == null) {
                views.setTextViewText(R.id.widgetDayCount, "—")
                views.setTextViewText(R.id.widgetName, appContext.getString(R.string.widget_empty))
                views.setTextViewText(R.id.widgetDateLine, "")
            } else {
                val due = EventSchedule.displayDue(
                    dueDate = target.dueCalendar(),
                    type = target.repeat,
                    interval = target.interval,
                    lunar = target.lunarCalendar,
                    today = today
                )
                val end = EventSchedule.displayEnd(
                    dueDate = target.dueCalendar(),
                    endDate = target.endCalendar(),
                    hasEndDate = target.hasEndDate,
                    type = target.repeat,
                    displayDue = due
                )
                val state = FormatHelper.resolveState(
                    dueDate = due,
                    endDate = end,
                    hasEndDate = target.hasEndDate,
                    today = today
                )
                val isToday = state == FormatHelper.State.TODAY
                views.setTextViewText(
                    R.id.widgetDayCount,
                    if (isToday) appContext.getString(R.string.detail_today)
                    else FormatHelper.dayCount(due, today, target.includeDueDate).toString()
                )
                views.setTextViewText(R.id.widgetName, target.name)
                views.setTextViewText(
                    R.id.widgetDateLine,
                    FormatHelper.dateLine(due, null, false, target.lunarCalendar, today = today)
                )
            }

            // 点击打开 App
            val openIntent = Intent(appContext, MainActivity::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
            val pending = PendingIntent.getActivity(appContext, 0, openIntent, flags)
            views.setOnClickPendingIntent(R.id.widgetRoot, pending)

            val manager = AppWidgetManager.getInstance(appContext)
            val ids = manager.getAppWidgetIds(
                ComponentName(appContext, CountdownWidget::class.java)
            )
            ids.forEach { manager.updateAppWidget(it, views) }
        }
    }

    // ---------------------------------------------------------------
    // 每日 0 点刷新
    // ---------------------------------------------------------------

    fun scheduleNextMidnight(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pending = midnightPendingIntent(context)

        val next = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 1)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        // Android 12+ 需要精确闹钟权限；没有就降级为非精确，最多晚几分钟
        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else true

        runCatching {
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP, next.timeInMillis, pending
                )
            } else {
                alarmManager.set(AlarmManager.RTC_WAKEUP, next.timeInMillis, pending)
            }
        }.onFailure {
            // 极端情况下（厂商 ROM 限制）降级为普通 set，不抛
            runCatching { alarmManager.set(AlarmManager.RTC_WAKEUP, next.timeInMillis, pending) }
        }
    }

    fun cancelMidnight(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(midnightPendingIntent(context))
    }

    private fun midnightPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, CountdownWidget::class.java).apply {
            action = CountdownWidget.ACTION_MIDNIGHT
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        return PendingIntent.getBroadcast(context, REQ_MIDNIGHT, intent, flags)
    }
}

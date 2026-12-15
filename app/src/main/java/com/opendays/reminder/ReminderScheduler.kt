package com.opendays.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.opendays.App
import com.opendays.core.DateHelper
import com.opendays.core.RepeatResolver
import com.opendays.data.EventEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * 提醒调度。
 *
 * 对应原版 EditAlarmActivity + AlarmReceiver 的调度部分。
 *
 * 简化策略：每个事件只挂「下一个到期日的 9:00」这一个闹钟，
 * 不用原版的多段提醒（提前 1 天 / 当天 / 自定义列表）。
 * 存活的闹钟由 [BootReceiver] 在开机后重排。
 */
object ReminderScheduler {

    private const val REMIND_HOUR = 9

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 给单个事件排闹钟（保存事件后调用） */
    fun schedule(context: Context, event: EventEntity) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        val target = nextTriggerMillis(event) ?: run {
            cancel(appContext, event.eventId)
            return
        }

        val pending = pendingIntent(appContext, event.eventId, event.name)

        val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager.canScheduleExactAlarms()
        } else true

        runCatching {
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, target, pending)
            } else {
                alarmManager.set(AlarmManager.RTC_WAKEUP, target, pending)
            }
        }.onFailure {
            runCatching { alarmManager.set(AlarmManager.RTC_WAKEUP, target, pending) }
        }
    }

    fun cancel(context: Context, eventId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(pendingIntent(context.applicationContext, eventId, ""))
    }

    /** 开机后重排所有仍有效的事件 */
    fun rescheduleAll(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            val repository = (appContext as? App)?.repository ?: return@launch
            val events = runCatching { repository.observeActive().first() }.getOrDefault(emptyList())
            events.forEach { schedule(appContext, it) }
        }
    }

    // ---------------------------------------------------------------

    /**
     * 下一次触发时间：到期日的 9:00；若已过则按重复规则推下一次。
     * 已过期且不重复 → null（不排闹钟）。
     */
    private fun nextTriggerMillis(event: EventEntity): Long? {
        val due = Calendar.getInstance().apply { timeInMillis = event.dueDate }
        val now = System.currentTimeMillis()

        var candidate = (due.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, REMIND_HOUR)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        if (event.repeat == RepeatResolver.RepeatType.NONE) {
            return candidate.timeInMillis.takeIf { it > now }
        }

        // 重复事件：用 RepeatResolver 推下一次，再挂到当天 9:00
        var guard = 0
        while (candidate.timeInMillis <= now && guard++ < 400) {
            val next = RepeatResolver.nextOccurrence(
                dueDate = Calendar.getInstance().apply { timeInMillis = candidate.timeInMillis },
                type = event.repeat,
                interval = event.interval,
                lunar = event.lunarCalendar,
                today = Calendar.getInstance().apply {
                    timeInMillis = now
                    DateHelper.zeroTime(this)
                }
            )
            val advanced = (next.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, REMIND_HOUR)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (advanced.timeInMillis <= candidate.timeInMillis) break
            candidate = advanced
        }
        return candidate.timeInMillis.takeIf { it > now }
    }

    private fun pendingIntent(context: Context, eventId: String, name: String): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = AlarmReceiver.ACTION_FIRE
            putExtra(AlarmReceiver.EXTRA_EVENT_ID, eventId)
            putExtra(AlarmReceiver.EXTRA_EVENT_NAME, name)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        return PendingIntent.getBroadcast(context, eventId.hashCode(), intent, flags)
    }
}

package com.opendays.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.opendays.App
import com.opendays.core.ReminderTimes
import com.opendays.data.EventEntity
import com.opendays.data.dueCalendar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 提醒调度。
 *
 * 每个事件只挂「下一次发生日的 9:00」一个闹钟（按本地日期计算，跨时区/手动改时间时
 * 在应用回到前台后重排）；提醒触发后会由 [AlarmReceiver] 自动重排下一次。
 * 闹钟在重启/覆盖安装后由 [BootReceiver] 重排。
 */
object ReminderScheduler {

    private const val REMIND_HOUR = 9
    private const val PREFS = "reminder_scheduler_prefs"
    private const val KEY_SCHEDULED_IDS = "scheduled_ids"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 给单个事件排闹钟（保存事件后调用） */
    fun schedule(context: Context, event: EventEntity) {
        val appContext = context.applicationContext
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        val target = ReminderTimes.nextTriggerMillis(
            dueDate = event.dueCalendar(),
            type = event.repeat,
            interval = event.interval,
            lunar = event.lunarCalendar,
            now = java.util.Calendar.getInstance(),
            remindHour = REMIND_HOUR
        ) ?: run {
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
        rememberScheduled(appContext, event.eventId)
    }

    fun cancel(context: Context, eventId: String) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(pendingIntent(context.applicationContext, eventId, ""))
        forgetScheduled(context.applicationContext, eventId)
    }

    /**
     * 重排所有仍有效的事件，并取消已经不在有效列表里的旧闹钟
     * （删除、移入回收站、导入覆盖后调用）。
     */
    fun rescheduleAll(context: Context) {
        val appContext = context.applicationContext
        scope.launch {
            val repository = (appContext as? App)?.repository ?: return@launch
            val events = runCatching { repository.observeActive().first() }.getOrDefault(emptyList())
            val activeIds = events.map { it.eventId }.toSet()
            val previous = scheduledIds(appContext)
            (previous - activeIds).forEach { staleId ->
                val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                alarmManager.cancel(pendingIntent(appContext, staleId, ""))
            }
            saveScheduledIds(appContext, activeIds)
            events.forEach { schedule(appContext, it) }
        }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun scheduledIds(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_SCHEDULED_IDS, emptySet())?.toSet().orEmpty()

    private fun saveScheduledIds(context: Context, ids: Set<String>) {
        prefs(context).edit().putStringSet(KEY_SCHEDULED_IDS, ids.toSet()).apply()
    }

    private fun rememberScheduled(context: Context, id: String) {
        saveScheduledIds(context, scheduledIds(context) + id)
    }

    private fun forgetScheduled(context: Context, id: String) {
        saveScheduledIds(context, scheduledIds(context) - id)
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

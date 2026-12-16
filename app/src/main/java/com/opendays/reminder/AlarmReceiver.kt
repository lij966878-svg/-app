package com.opendays.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.opendays.App
import com.opendays.R
import com.opendays.core.DateHelper
import com.opendays.core.EventSchedule
import com.opendays.core.FormatHelper
import com.opendays.data.dueCalendar
import com.opendays.data.endCalendar
import com.opendays.ui.DetailActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 提醒广播：触发时显示通知，并立刻为重复事件/后续事件重排下一次闹钟。
 */
class AlarmReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_FIRE = "com.opendays.action.REMIND"
        const val EXTRA_EVENT_ID = "com.opendays.extra.REMIND_EVENT_ID"
        const val EXTRA_EVENT_NAME = "com.opendays.extra.REMIND_EVENT_NAME"

        private const val CHANNEL_ID = "reminder"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE) return

        val eventId = intent.getStringExtra(EXTRA_EVENT_ID).orEmpty()
        val eventName = intent.getStringExtra(EXTRA_EVENT_NAME).orEmpty()
        if (eventId.isEmpty()) return

        ensureChannel(context)

        val pending = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val repository = (appContext as App).repository
                val event = runCatching { repository.get(eventId) }.getOrNull()

                val title: String
                val text: String
                if (event == null) {
                    title = eventName.ifEmpty { appContext.getString(R.string.app_name) }
                    text = appContext.getString(R.string.reminder_generic)
                } else {
                    val today = DateHelper.todayZero()
                    val due = EventSchedule.displayDue(
                        dueDate = event.dueCalendar(),
                        type = event.repeat,
                        interval = event.interval,
                        lunar = event.lunarCalendar,
                        today = today
                    )
                    val end = EventSchedule.displayEnd(
                        dueDate = event.dueCalendar(),
                        endDate = event.endCalendar(),
                        hasEndDate = event.hasEndDate,
                        type = event.repeat,
                        displayDue = due
                    )
                    val state = FormatHelper.resolveState(
                        dueDate = due,
                        endDate = end,
                        hasEndDate = event.hasEndDate,
                        today = today
                    )
                    title = event.name
                    text = FormatHelper.headline(event.name, state, event.includeDueDate) + " · " +
                            FormatHelper.dayCount(due, today, event.includeDueDate) + " 天"
                }

                notify(appContext, eventId, title, text)

                // 触发后重排下一次（重复事件推进到下一次发生日；一次性事件已过则取消）
                if (event != null) {
                    ReminderScheduler.schedule(appContext, event)
                }
            } finally {
                pending.finish()
            }
        }
    }

    private fun notify(context: Context, eventId: String, title: String, text: String) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && !NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return
        }

        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val contentIntent = PendingIntent.getActivity(
            context,
            eventId.hashCode(),
            DetailActivity.intent(context, eventId),
            flags
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(contentIntent)
            .build()

        runCatching { manager.notify(eventId.hashCode(), notification) }
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.reminder_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.reminder_channel_description)
        }
        manager.createNotificationChannel(channel)
    }
}

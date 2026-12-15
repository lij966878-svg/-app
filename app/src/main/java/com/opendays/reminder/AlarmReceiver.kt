package com.opendays.reminder

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.opendays.App
import com.opendays.R
import com.opendays.core.DateHelper
import com.opendays.core.FormatHelper
import com.opendays.ui.DetailActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.Calendar

/**
 * 提醒广播。
 *
 * 对应原版 AlarmReceiver，但去掉：按 categoryId 分流的不同提醒样式、
 * 通知里的快捷操作（标记完成 / 稍后提醒）——原版这两项依赖 Pro 与云同步。
 *
 * 每次触发只做一件事：把该事件的当前文案推一条通知。
 */
class AlarmReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_FIRE = "com.opendays.action.REMIND"
        const val EXTRA_EVENT_ID = "com.opendays.extra.REMIND_EVENT_ID"
        const val EXTRA_EVENT_NAME = "com.opendays.extra.REMIND_EVENT_NAME"

        private const val CHANNEL_ID = "reminder"
        private const val CHANNEL_NAME = "事件提醒"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_FIRE) return

        val eventId = intent.getStringExtra(EXTRA_EVENT_ID).orEmpty()
        val eventName = intent.getStringExtra(EXTRA_EVENT_NAME).orEmpty()
        if (eventId.isEmpty()) return

        ensureChannel(context)

        // 通知文案需要读事件详情，用协程异步补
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
                    val due = Calendar.getInstance().apply { timeInMillis = event.dueDate }
                    val today = DateHelper.todayZero()
                    val state = FormatHelper.resolveState(
                        dueDate = due,
                        endDate = event.endDate?.let { Calendar.getInstance().apply { timeInMillis = it } },
                        hasEndDate = event.hasEndDate,
                        today = today
                    )
                    title = event.name
                    text = FormatHelper.headline(event.name, state, event.includeDueDate) + " · " +
                            FormatHelper.dayCount(due, today, event.includeDueDate) + " 天"
                }

                notify(appContext, eventId, title, text)
            } finally {
                pending.finish()
            }
        }
    }

    private fun notify(context: Context, eventId: String, title: String, text: String) {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val contentIntent = PendingIntent.getActivity(
            context,
            eventId.hashCode(),
            Intent(context, DetailActivity::class.java),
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

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(eventId.hashCode(), notification)
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "倒数日事件到期提醒"
        }
        manager.createNotificationChannel(channel)
    }
}

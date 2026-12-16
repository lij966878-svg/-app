package com.opendays.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.opendays.widget.WidgetUpdater

/**
 * 开机广播。
 *
 * 对应原版 RestartReceiver（Manifest 里 `enabled=false` 的那个）：
 * AlarmManager 的闹钟在重启后会丢，小组件的 0 点刷新也会丢，这里统一重排。
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                ReminderScheduler.rescheduleAll(context)
                WidgetUpdater.enqueueUpdate(context)
                WidgetUpdater.scheduleNextMidnight(context)
            }
        }
    }
}

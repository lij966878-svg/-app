package com.opendays.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import com.opendays.R

/**
 * 桌面小组件（4×2）。
 *
 * 对应原版 AndroidWidget / Widget / WidgetInfo 三套模型 —— 原版支持 6 种尺寸 + 自定义皮肤，
 * 这里只保留一个固定布局，数据取「置顶优先、其次最近到期」的那一条。
 */
class CountdownWidget : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        // 每日 0 点的自定义刷新（AlarmManager 发出，不带 APPWIDGET_UPDATE action）
        if (intent.action == ACTION_MIDNIGHT) {
            WidgetUpdater.enqueueUpdate(context)
            WidgetUpdater.scheduleNextMidnight(context)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        appWidgetIds.forEach { widgetId ->
            val views = RemoteViews(context.packageName, R.layout.widget_countdown)
            // 占位：真实数据由 WidgetUpdater 异步填充，先画「加载中」
            views.setTextViewText(R.id.widgetDayCount, "…")
            views.setTextViewText(R.id.widgetName, context.getString(R.string.widget_loading))
            views.setTextViewText(R.id.widgetDateLine, "")
            appWidgetManager.updateAppWidget(widgetId, views)
        }
        WidgetUpdater.enqueueUpdate(context)
        WidgetUpdater.scheduleNextMidnight(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        WidgetUpdater.enqueueUpdate(context)
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WidgetUpdater.scheduleNextMidnight(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        WidgetUpdater.cancelMidnight(context)
    }

    companion object {
        const val ACTION_MIDNIGHT = "com.opendays.action.WIDGET_MIDNIGHT"

        /** 供外部（编辑/删除事件后）主动刷新 */
        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, CountdownWidget::class.java))
            if (ids.isNotEmpty()) {
                WidgetUpdater.enqueueUpdate(context)
            }
        }
    }
}

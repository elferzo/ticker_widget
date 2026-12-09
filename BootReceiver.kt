package com.example.ticker

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * После перезагрузки телефона и после обновления APK будит виджет:
 * обычный broadcast APPWIDGET_UPDATE, системный onUpdate() сам нарисует кэш,
 * запустит один запрос к серверу и поставит следующий будильник.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
            "android.intent.action.HTC_QUICKBOOT_POWERON" -> wakeWidgets(context)
            else -> return
        }
    }

    private fun wakeWidgets(context: Context) {
        try {
            val awm = AppWidgetManager.getInstance(context)
            val ids = awm.getAppWidgetIds(ComponentName(context, TickerWidget::class.java))
            if (ids.isEmpty()) return

            val update = Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).apply {
                setClass(context, TickerWidget::class.java)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
            }
            context.sendBroadcast(update)
            Log.i(TAG, "разбужено виджетов: ${ids.size}")
        } catch (e: Exception) {
            Log.e(TAG, "${e.javaClass.simpleName}: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "BootReceiver"
    }
}

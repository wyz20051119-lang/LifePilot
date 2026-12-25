package cn.shixu.lifepilot

/*
 * 桌面“今日摘要”小组件（`AppWidget`）与本地快照缓存。
 * 缓存待办总数与最近一条安排，点击卡片主体直达今日总览，点击快捷按钮直达信息收集箱。
 */

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

object TodayWidgetCache {
    private const val PREF = "lifepilot_widget_cache"
    private const val KEY_PENDING = "pending_count"
    private const val KEY_TITLE = "next_title"
    private const val KEY_META = "next_meta"

    fun saveAndRefresh(context: Context?, pendingCount: Int, nextTitle: String, nextMeta: String) {
        val appCtx = context?.applicationContext ?: return
        appCtx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putInt(KEY_PENDING, pendingCount.coerceAtLeast(0))
            .putString(KEY_TITLE, nextTitle)
            .putString(KEY_META, nextMeta)
            .apply()
        notifyWidgets(appCtx)
    }

    fun clearAndRefresh(context: Context?) {
        val appCtx = context?.applicationContext ?: return
        appCtx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().clear().apply()
        notifyWidgets(appCtx)
    }

    fun read(context: Context): Triple<Int, String, String> {
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val pending = prefs.getInt(KEY_PENDING, 0)
        val title = prefs.getString(KEY_TITLE, "打开拾序查看今日时间线与待办") ?: "打开拾序查看今日时间线与待办"
        val meta = prefs.getString(KEY_META, "支持任意应用划词与截图收集") ?: "支持任意应用划词与截图收集"
        return Triple(pending, title, meta)
    }

    private fun notifyWidgets(context: Context) {
        runCatching {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, TodayWidgetProvider::class.java))
            if (ids.isNotEmpty()) {
                TodayWidgetProvider.updateAll(context, manager, ids)
            }
        }
    }
}

class TodayWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAll(context, appWidgetManager, appWidgetIds)
    }

    companion object {
        const val ACTION_OPEN_TAB = "cn.shixu.lifepilot.ACTION_OPEN_TAB"
        const val EXTRA_TAB = "extra_tab"

        fun updateAll(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val (pendingCount, nextTitle, nextMeta) = TodayWidgetCache.read(context)
            val todayIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_OPEN_TAB
                putExtra(EXTRA_TAB, "today")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val inboxIntent = Intent(context, MainActivity::class.java).apply {
                action = ACTION_OPEN_TAB
                putExtra(EXTRA_TAB, "inbox")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val openTodayPending = PendingIntent.getActivity(context, 1001, todayIntent, flags)
            val openInboxPending = PendingIntent.getActivity(context, 1002, inboxIntent, flags)

            ids.forEach { widgetId ->
                val views = RemoteViews(context.packageName, R.layout.widget_today_summary).apply {
                    setTextViewText(R.id.widget_badge, "待办 $pendingCount 项")
                    setTextViewText(R.id.widget_next_title, nextTitle)
                    setTextViewText(R.id.widget_next_meta, nextMeta)
                    setOnClickPendingIntent(R.id.widget_root, openTodayPending)
                    setOnClickPendingIntent(R.id.widget_quick_inbox, openInboxPending)
                }
                manager.updateAppWidget(widgetId, views)
            }
        }
    }
}

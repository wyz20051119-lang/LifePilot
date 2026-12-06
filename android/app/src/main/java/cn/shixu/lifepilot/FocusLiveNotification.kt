package cn.shixu.lifepilot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Fluid-Cloud / Live-Activity style ongoing system notification for Focus Sessions.
 * Supports one-tap "Done" and "+15m Extend" directly from the Android notification shade.
 */
object FocusLiveNotification {
    const val CHANNEL_ID = "lifepilot_focus_live"
    const val NOTIFICATION_ID = 4201
    const val ACTION_FOCUS_DONE = "cn.shixu.lifepilot.ACTION_FOCUS_DONE"
    const val ACTION_FOCUS_EXTEND = "cn.shixu.lifepilot.ACTION_FOCUS_EXTEND"

    @Volatile
    var onRemoteAction: ((String) -> Unit)? = null

    private fun ensureChannel(context: Context): NotificationManager? {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "拾序专注实时状态",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "在通知栏持续显示当前专注倒计时，支持快捷完成或顺延 15 分钟"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
        return manager
    }

    fun showOrUpdate(
        context: Context?,
        title: String,
        remainingSeconds: Int,
        totalSeconds: Int,
        paused: Boolean
    ) {
        if (context == null) return
        runCatching {
            val manager = ensureChannel(context) ?: return
            val mins = remainingSeconds / 60
            val secs = remainingSeconds % 60
            val timeStr = String.format("%02d:%02d", mins, secs)
            val statusPrefix = if (paused) "已暂停" else "专注中"
            val elapsed = (totalSeconds - remainingSeconds).coerceIn(0, totalSeconds.coerceAtLeast(1))

            val openIntent = PendingIntent.getActivity(
                context,
                100,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val donePending = PendingIntent.getBroadcast(
                context,
                101,
                Intent(context, FocusNotificationReceiver::class.java).setAction(ACTION_FOCUS_DONE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val extendPending = PendingIntent.getBroadcast(
                context,
                102,
                Intent(context, FocusNotificationReceiver::class.java).setAction(ACTION_FOCUS_EXTEND),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(context, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(context)
            }

            val notification = builder
                .setSmallIcon(R.drawable.ic_shortcut_today)
                .setContentTitle("$statusPrefix · $title")
                .setContentText("剩余 $timeStr · 点击可回到拾序或直接快捷处理")
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openIntent)
                .setProgress(totalSeconds.coerceAtLeast(1), elapsed, false)
                .addAction(Notification.Action.Builder(null, "✓ 已完成", donePending).build())
                .addAction(Notification.Action.Builder(null, "+15分顺延", extendPending).build())
                .build()

            manager.notify(NOTIFICATION_ID, notification)
        }
    }

    fun cancel(context: Context?) {
        if (context == null) return
        runCatching {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.cancel(NOTIFICATION_ID)
        }
    }
}

class FocusNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val handler = FocusLiveNotification.onRemoteAction
        if (handler != null) {
            handler(action)
        } else {
            FocusLiveNotification.cancel(context)
        }
    }
}

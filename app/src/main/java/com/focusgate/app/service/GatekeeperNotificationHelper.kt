package com.focusgate.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.focusgate.app.MainActivity

object GatekeeperNotificationHelper {
    const val CHANNEL_TIMER = "focusgate_timer"
    const val CHANNEL_KEEPALIVE = "focusgate_keepalive"
    const val CHANNEL_ALERTS = "focusgate_alerts"
    const val NOTIFICATION_ID_TIMER = 4201
    const val NOTIFICATION_ID_KEEPALIVE = 4200
    const val NOTIFICATION_ID_ALERT = 4202
    const val NOTIFICATION_ID_RESUME = 4204

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val timerChannel = NotificationChannel(
                CHANNEL_TIMER,
                "Active Limit Countdown",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows remaining daily time while inside a limited app or website."
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
            }
            val keepAliveChannel = NotificationChannel(
                CHANNEL_KEEPALIVE,
                "Background Guard Status",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = "Silent minimal notification that keeps FocusGate active after swiping it from Recents."
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_SECRET
            }
            val alertChannel = NotificationChannel(
                CHANNEL_ALERTS,
                "Limit Reached Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Fallback alert if Display over other apps is disabled in Bank-Safe Mode."
                setShowBadge(false)
            }
            nm.createNotificationChannel(timerChannel)
            nm.createNotificationChannel(keepAliveChannel)
            nm.createNotificationChannel(alertChannel)
        }
    }

    fun showLimitReachedAlert(
        context: Context,
        targetId: String,
        targetName: String
    ) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val intent = Intent(context, com.focusgate.app.GatekeeperActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(com.focusgate.app.GatekeeperActivity.EXTRA_TARGET_ID, targetId)
            putExtra(com.focusgate.app.GatekeeperActivity.EXTRA_IS_BROWSER_SITE, false)
        }
        val pi = PendingIntent.getActivity(
            context,
            4203,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Daily limit reached · $targetName")
            .setContentText("Tap to explain why you need extra time.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { nm.notify(NOTIFICATION_ID_ALERT, n) }
    }

    fun showResumeGuardNotification(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val intent = Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val pi = PendingIntent.getActivity(
            context,
            4205,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle("Done banking? Resume Browser Guard")
            .setContentText("Tap to turn FocusGate Accessibility back on.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { nm.notify(NOTIFICATION_ID_RESUME, n) }
    }

    fun clearResumeGuardNotification(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { nm.cancel(NOTIFICATION_ID_RESUME) }
    }

    fun buildKeepAliveNotification(context: Context): Notification {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            1,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_KEEPALIVE)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle("FocusGate Guard active")
            .setContentText("Running silently in background · tap to open")
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
            .setContentIntent(pi)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    fun showOrUpdateTimerNotification(
        context: Context,
        targetName: String,
        remainingSeconds: Int,
        isTempPass: Boolean
    ) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val label = if (isTempPass) "AI Pass · $targetName" else "Time Left · $targetName"
        val formatted = StatusBarTimerOverlay.formatCompactTime(remainingSeconds)
        val notification: Notification = NotificationCompat.Builder(context, CHANNEL_TIMER)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(label)
            .setContentText(if (isTempPass) "$formatted left on temporary pass" else "$formatted remaining today")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(pi)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setWhen(System.currentTimeMillis() + remainingSeconds.coerceAtLeast(0) * 1000L)
            .build()

        runCatching { nm.notify(NOTIFICATION_ID_TIMER, notification) }
    }

    fun clearTimerNotification(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { nm.cancel(NOTIFICATION_ID_TIMER) }
    }
}

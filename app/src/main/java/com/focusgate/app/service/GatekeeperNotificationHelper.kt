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
    const val NOTIFICATION_ID_TIMER = 4201

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_TIMER,
                "Active Limit Countdown",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows remaining daily time while inside a limited app or website."
                setShowBadge(false)
                enableLights(false)
                enableVibration(false)
            }
            nm.createNotificationChannel(channel)
        }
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

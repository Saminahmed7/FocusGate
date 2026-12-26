package com.focusgate.app.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import com.focusgate.app.FocusGateApp
import com.focusgate.app.data.usage.UsageDiscoveryManager

/**
 * Ultra-lightweight sticky foreground service (0% polling, no WakeLock) that keeps FocusGate's
 * process alive when the user swipes the app card away from Recents on Android 8–15+.
 * Automatically stops itself if the user disables Accessibility Guard.
 */
class FocusGuardKeepAliveService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        GatekeeperNotificationHelper.ensureChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val enabled = (application as? FocusGateApp)?.preferences?.current?.keepAliveServiceEnabled ?: true
        if (!enabled || !UsageDiscoveryManager.isAccessibilityEnabled(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = GatekeeperNotificationHelper.buildKeepAliveNotification(this)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    GatekeeperNotificationHelper.NOTIFICATION_ID_KEEPALIVE,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(
                    GatekeeperNotificationHelper.NOTIFICATION_ID_KEEPALIVE,
                    notification
                )
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // On OEM ROMs (Xiaomi/OPPO/Realme/Vivo/Samsung) that kill the task on swipe-away,
        // schedule a quick restart so Accessibility Guard & timers stay active.
        val enabled = (application as? FocusGateApp)?.preferences?.current?.keepAliveServiceEnabled ?: true
        if (enabled && UsageDiscoveryManager.isAccessibilityEnabled(this)) {
            runCatching {
                val restartIntent = Intent(applicationContext, FocusGuardKeepAliveService::class.java)
                val pi = PendingIntent.getService(
                    applicationContext,
                    4209,
                    restartIntent,
                    PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
                )
                val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
                am.set(
                    AlarmManager.ELAPSED_REALTIME,
                    SystemClock.elapsedRealtime() + 1000L,
                    pi
                )
            }
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        super.onDestroy()
    }

    companion object {
        fun startIfEnabled(context: Context) {
            val enabled = (context.applicationContext as? FocusGateApp)?.preferences?.current?.keepAliveServiceEnabled ?: true
            if (!enabled || !UsageDiscoveryManager.isAccessibilityEnabled(context)) return
            val intent = Intent(context, FocusGuardKeepAliveService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, FocusGuardKeepAliveService::class.java))
            }
        }
    }
}

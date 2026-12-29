package com.focusgate.app.service

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import com.focusgate.app.FocusGateApp
import com.focusgate.app.GatekeeperActivity
import com.focusgate.app.data.model.FocusRule
import com.focusgate.app.data.model.PolicyStatus
import com.focusgate.app.data.usage.UsageDiscoveryManager
import com.focusgate.app.diag.DiagnosticsLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

/**
 * Dual-purpose service:
 * 1. When Accessibility Guard is ON: sleeps with 0% polling, purely keeping the process alive
 *    after swiping FocusGate from Recents.
 * 2. When Accessibility Guard is OFF (Bank-Safe Mode): runs a lightweight UsageStatsManager
 *    fallback monitor (zero Accessibility API!) so banking apps work normally while ALL
 *    time-limited apps (Messenger, Discord, Instagram, etc.) stay tracked and blocked!
 *    If "Display over other apps" is granted, also shows the top-left timer pill ONLY inside
 *    limited apps (never on banking/essential/home screens).
 */
class FocusGuardKeepAliveService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: FocusGateApp
    private var fallbackOverlay: StatusBarTimerOverlay? = null
    private var fallbackShield: BlockingShieldOverlay? = null
    private var monitorJob: Job? = null

    @Volatile
    private var isScreenInteractive = true
    @Volatile
    private var rulesCache: Map<String, FocusRule> = emptyMap()
    @Volatile
    private var launcherPackagesCache: Set<String> = emptySet()
    @Volatile
    private var imePackagesCache: Set<String> = emptySet()
    @Volatile
    private var currentFallbackPkg: String? = null

    private val unsavedSeconds = ConcurrentHashMap<String, Int>()
    private val persistedUsedCache = ConcurrentHashMap<String, Int>()
    private var lastCacheDateKey = ""
    private var lastFlushMs = 0L
    private var lastGateTargetId: String? = null
    private var lastGateLaunchMs = 0L
    private var leftBankAppSinceMs = 0L
    private var resumeNotifPosted = false
    private var a11yDisconnectedSinceMs = 0L
    private var lastAutoRebindAttemptMs = 0L

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    flushUnsaved()
                    fallbackOverlay?.hide()
                    fallbackShield?.hide()
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                    val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                    isScreenInteractive = pm.isInteractive && !km.isKeyguardLocked
                }
                Intent.ACTION_DATE_CHANGED -> {
                    persistedUsedCache.clear()
                    lastCacheDateKey = LocalDate.now().toString()
                    refreshFallbackRules()
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        app = applicationContext as FocusGateApp
        GatekeeperNotificationHelper.ensureChannels(this)
        fallbackOverlay = StatusBarTimerOverlay(this, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        fallbackShield = BlockingShieldOverlay(this, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        launcherPackagesCache = UsageDiscoveryManager.getDefaultLauncherPackages(this)
        imePackagesCache = runCatching {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.enabledInputMethodList.mapNotNull { it.packageName }.toSet()
        }.getOrDefault(emptySet())
        lastCacheDateKey = LocalDate.now().toString()

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        isScreenInteractive = pm.isInteractive && !km.isKeyguardLocked

        registerReceiver(
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_DATE_CHANGED)
            }
        )

        ServiceStateHolder.onRulesChangedCallback = {
            refreshFallbackRules()
        }
        refreshFallbackRules()
        startFallbackCoordinator()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val enabled = shouldKeepRunning(this)
        if (!enabled) {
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
        refreshFallbackRules()
        startFallbackCoordinator()
        return START_STICKY
    }

    private fun refreshFallbackRules() {
        serviceScope.launch {
            flushUnsavedNow()
            rulesCache = app.repository.getAllRules().associateBy { it.id }
            persistedUsedCache.clear()
        }
    }

    private fun startFallbackCoordinator() {
        if (monitorJob?.isActive == true) return
        monitorJob = serviceScope.launch {
            var lastTickMs = System.currentTimeMillis()
            while (isActive) {
                // Only sleep when Accessibility Guard is ACTUALLY connected and running!
                // (On Xiaomi HyperOS/MIUI, OneKeyClean can kill the process while leaving the
                // Settings toggle "true", so checking isAccessibilityEnabled() alone leaves both guards dead.)
                if (ServiceStateHolder.isAccessibilityRunning.value) {
                    flushUnsavedNow()
                    fallbackOverlay?.hide()
                    fallbackShield?.hide()
                    currentFallbackPkg = null
                    leftBankAppSinceMs = 0L
                    a11yDisconnectedSinceMs = 0L
                    if (resumeNotifPosted) {
                        resumeNotifPosted = false
                        GatekeeperNotificationHelper.clearResumeGuardNotification(this@FocusGuardKeepAliveService)
                    }
                    delay(3000L)
                    lastTickMs = System.currentTimeMillis()
                    continue
                }

                // Auto-rebind if Android Settings says Accessibility is ON, but the service died
                // (e.g., HyperOS OneKeyClean killed it) and WRITE_SECURE_SETTINGS is available.
                val a11ySettingOn = UsageDiscoveryManager.isAccessibilityEnabled(this@FocusGuardKeepAliveService)
                val nowCheck = System.currentTimeMillis()
                if (a11ySettingOn && app.preferences.current.pausedForBankingPkg.isNullOrBlank()) {
                    if (a11yDisconnectedSinceMs == 0L) {
                        a11yDisconnectedSinceMs = nowCheck
                    } else if (nowCheck - a11yDisconnectedSinceMs >= 5_000L &&
                        nowCheck - lastAutoRebindAttemptMs >= 30_000L &&
                        UsageDiscoveryManager.hasWriteSecureSettings(this@FocusGuardKeepAliveService)
                    ) {
                        lastAutoRebindAttemptMs = nowCheck
                        DiagnosticsLogger.logWarn("A11Y_AUTO_REBIND", "Accessibility setting ON but service disconnected (likely OneKeyClean) — rebinding", context = this@FocusGuardKeepAliveService)
                        UsageDiscoveryManager.setOwnAccessibilityEnabled(this@FocusGuardKeepAliveService, false)
                        delay(350L)
                        UsageDiscoveryManager.setOwnAccessibilityEnabled(this@FocusGuardKeepAliveService, true)
                        delay(1500L)
                        lastTickMs = System.currentTimeMillis()
                        continue
                    }
                } else {
                    a11yDisconnectedSinceMs = 0L
                }

                // Bank-Safe Mode requires Usage Access
                if (!UsageDiscoveryManager.isUsageAccessGranted(this@FocusGuardKeepAliveService)) {
                    fallbackOverlay?.hide()
                    delay(4000L)
                    lastTickMs = System.currentTimeMillis()
                    continue
                }

                if (!isScreenInteractive) {
                    flushUnsavedNow()
                    fallbackOverlay?.hide()
                    delay(2000L)
                    lastTickMs = System.currentTimeMillis()
                    continue
                }

                val now = System.currentTimeMillis()
                val elapsedSec = ((now - lastTickMs) / 1000L).toInt().coerceIn(1, 5)
                lastTickMs = now

                runCatching { processBankSafeTick(elapsedSec, now) }
                delay(1500L)
            }
        }
    }

    private suspend fun processBankSafeTick(elapsedSec: Int, now: Long) {
        val today = LocalDate.now().toString()
        if (today != lastCacheDateKey) {
            lastCacheDateKey = today
            app.repository.ensureDayRollover()
            persistedUsedCache.clear()
            rulesCache = app.repository.getAllRules().associateBy { it.id }
        }

        // Pull latest foreground app event since last check (zero Accessibility API!)
        val detected = UsageDiscoveryManager.queryLatestForegroundPackage(this, lookbackMs = 12_000L)
        if (!detected.isNullOrBlank() && !isIgnoredPackage(detected)) {
            if (detected != currentFallbackPkg) {
                flushUnsavedNow()
                currentFallbackPkg = detected
            }
        }

        val pkg = currentFallbackPkg ?: return

        // Auto-resume Full Guard (Accessibility) once the user EXITS their banking app!
        val settings = app.preferences.current
        if (!settings.pausedForBankingPkg.isNullOrBlank()) {
            val stillInBankOrAuth = pkg in settings.bankingPackages ||
                pkg.lowercase().contains("biometric") ||
                pkg.lowercase().contains("permissioncontroller") ||
                pkg == "com.google.android.gms"
            if (stillInBankOrAuth) {
                leftBankAppSinceMs = 0L
                fallbackOverlay?.hide()
                return
            }
            if (leftBankAppSinceMs == 0L) {
                leftBankAppSinceMs = now
                return
            }
            // Wait ~1.5s after leaving the bank app before restoring Accessibility cleanly
            if (now - leftBankAppSinceMs >= 1_500L) {
                if (UsageDiscoveryManager.hasWriteSecureSettings(this)) {
                    val resumed = UsageDiscoveryManager.setOwnAccessibilityEnabled(this, true)
                    if (resumed) {
                        DiagnosticsLogger.logEvent("BANK_RESUME", "Auto-resumed Accessibility after exiting banking app", this)
                        app.preferences.update { it.copy(pausedForBankingPkg = null) }
                        GatekeeperNotificationHelper.clearResumeGuardNotification(this)
                        resumeNotifPosted = false
                        leftBankAppSinceMs = 0L
                        return
                    } else {
                        DiagnosticsLogger.logError("BANK_RESUME_FAIL", "setOwnAccessibilityEnabled returned false", context = this)
                    }
                } else if (!resumeNotifPosted) {
                    resumeNotifPosted = true
                    GatekeeperNotificationHelper.showResumeGuardNotification(this)
                }
            }
        }

        if (ServiceStateHolder.isOwnActivityVisible || pkg == packageName || isHomeLauncher(pkg)) {
            fallbackOverlay?.hide()
            fallbackShield?.hide()
            ServiceStateHolder.updateActiveSession(ActiveSessionStatus())
            return
        }

        val targetId = FocusRule.appId(pkg)
        val rule = rulesCache[targetId]
        if (rule == null || rule.status != PolicyStatus.LIMITED) {
            // Banking apps, essential apps, etc. -> NEVER show overlay or touch them!
            fallbackOverlay?.hide()
            fallbackShield?.hide()
            ServiceStateHolder.updateActiveSession(
                ActiveSessionStatus(
                    targetId = targetId,
                    displayName = rule?.displayName ?: pkg,
                    isBrowserSite = false,
                    isLimited = false
                )
            )
            return
        }

        unsavedSeconds.merge(rule.id, elapsedSec, Int::plus)
        val persistedUsed = persistedUsedCache[rule.id] ?: run {
            val loaded = app.repository.getUsageSecondsToday(rule.id)
            persistedUsedCache[rule.id] = loaded
            loaded
        }
        val pendingUsed = unsavedSeconds[rule.id] ?: 0
        val remainingDaily = rule.dailyLimitSeconds - (persistedUsed + pendingUsed)

        val activePass = app.repository.getValidActivePass(rule.id)
        val isOnPass = activePass != null
        val displayRemaining = if (isOnPass) {
            ((activePass!!.expiresAtMs - now) / 1000L).toInt().coerceAtLeast(0)
        } else {
            remainingDaily.coerceAtLeast(0)
        }

        val activeSettings = app.preferences.current
        if (isOnPass || remainingDaily > 0) {
            ServiceStateHolder.updateActiveSession(
                ActiveSessionStatus(
                    targetId = rule.id,
                    displayName = rule.displayName,
                    isBrowserSite = false,
                    isLimited = true,
                    isOnTempPass = isOnPass,
                    remainingSeconds = displayRemaining,
                    dailyLimitSeconds = rule.dailyLimitSeconds
                )
            )
            if (activeSettings.timerOverlayEnabled && UsageDiscoveryManager.canDrawOverlays(this)) {
                fallbackOverlay?.showOrUpdate(displayRemaining, isOnPass, activeSettings, isPreview = false)
            } else {
                fallbackOverlay?.hide()
            }
            fallbackShield?.hide()
            if (now - lastFlushMs >= 10_000L) {
                flushUnsaved()
                lastFlushMs = now
            }
            return
        }

        // Limit reached in Bank-Safe Mode -> lock solidly with opaque full-screen shield!
        // (No automatic Activity bounce-loop; direct user tap opens GatekeeperActivity reliably.)
        fallbackOverlay?.hide()
        val canDraw = UsageDiscoveryManager.canDrawOverlays(this)
        if (canDraw) {
            fallbackShield?.show(
                targetId = rule.id,
                displayName = rule.displayName,
                dailyLimitMinutes = rule.dailyLimitMinutes,
                isBrowserSite = false,
                onConvinceAi = {
                    val i = Intent(this, GatekeeperActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        putExtra(GatekeeperActivity.EXTRA_TARGET_ID, rule.id)
                        putExtra(GatekeeperActivity.EXTRA_IS_BROWSER_SITE, false)
                    }
                    runCatching { startActivity(i) }
                },
                onSwitchTab = {},
                onSafePage = {},
                onLeaveApp = {
                    val home = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    runCatching { startActivity(home) }
                }
            )
        }
        if (lastGateTargetId == rule.id && now - lastGateLaunchMs < 3_000L) return

        flushUnsavedNow()
        app.repository.incrementBlockedAttempt(rule.id)
        lastGateTargetId = rule.id
        lastGateLaunchMs = now

        if (!canDraw) {
            GatekeeperNotificationHelper.showLimitReachedAlert(
                context = this,
                targetId = rule.id,
                targetName = rule.displayName
            )
        }
    }

    private fun isIgnoredPackage(pkg: String): Boolean {
        val lower = pkg.lowercase()
        return pkg == "com.android.systemui" ||
            pkg == "android" ||
            pkg in imePackagesCache ||
            lower.contains("inputmethod") ||
            lower.contains("honeyboard") ||
            lower.contains("globalactions") ||
            lower.contains("powermenu") ||
            lower.contains("cocktailbarservice")
    }

    private fun isHomeLauncher(pkg: String): Boolean {
        if (pkg in launcherPackagesCache) return true
        val lower = pkg.lowercase()
        return lower.contains("launcher") ||
            lower == "com.miui.home" ||
            lower == "com.sec.android.app.launcher" ||
            lower == "com.oneplus.launcher" ||
            lower == "com.oplus.launcher"
    }

    private fun flushUnsaved() {
        val snap = drainUnsaved()
        if (snap.isEmpty()) return
        serviceScope.launch {
            for ((id, secs) in snap) app.repository.recordUsageSeconds(id, secs)
        }
    }

    private suspend fun flushUnsavedNow() {
        val snap = drainUnsaved()
        if (snap.isEmpty()) return
        for ((id, secs) in snap) app.repository.recordUsageSeconds(id, secs)
    }

    private fun drainUnsaved(): Map<String, Int> {
        if (unsavedSeconds.isEmpty()) return emptyMap()
        val snap = HashMap<String, Int>()
        for ((k, v) in unsavedSeconds) {
            if (v > 0 && unsavedSeconds.remove(k, v)) {
                snap[k] = v
                persistedUsedCache.computeIfPresent(k) { _, old -> old + v }
            }
        }
        return snap
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        DiagnosticsLogger.logEvent("TASK_REMOVED", "FocusGate swiped from Recents; scheduling keep-alive restart", this)
        if (shouldKeepRunning(this)) {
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
        runCatching { unregisterReceiver(screenReceiver) }
        ServiceStateHolder.onRulesChangedCallback = null
        fallbackOverlay?.hide()
        fallbackShield?.hide()
        flushUnsaved()
        monitorJob?.cancel()
        serviceScope.cancel()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        super.onDestroy()
    }

    companion object {
        private fun shouldKeepRunning(context: Context): Boolean {
            val enabled = (context.applicationContext as? FocusGateApp)?.preferences?.current?.keepAliveServiceEnabled ?: true
            if (!enabled) return false
            return UsageDiscoveryManager.isAccessibilityEnabled(context) ||
                UsageDiscoveryManager.isUsageAccessGranted(context)
        }

        fun startIfEnabled(context: Context) {
            if (!shouldKeepRunning(context)) return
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

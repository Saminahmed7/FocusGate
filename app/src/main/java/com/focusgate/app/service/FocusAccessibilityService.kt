package com.focusgate.app.service

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import com.focusgate.app.FocusGateApp
import com.focusgate.app.GatekeeperActivity
import com.focusgate.app.data.model.ActivePass
import com.focusgate.app.data.model.FocusRule
import com.focusgate.app.data.model.PolicyStatus
import com.focusgate.app.data.model.TargetType
import com.focusgate.app.data.usage.DomainNormalizer
import com.focusgate.app.data.usage.UsageDiscoveryManager
import com.focusgate.app.diag.DiagnosticsLogger
import kotlinx.coroutines.CancellationException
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
 * Battery-conscious accessibility monitor:
 * - Zero polling while the screen is off or locked (driven by SCREEN_OFF / SCREEN_ON / USER_PRESENT).
 * - Zero polling while inside essential / unlimited non-browser apps.
 * - Subscribes only to TYPE_WINDOW_STATE_CHANGED (no scroll/content-change event storms).
 * - Caches installed browsers & rules in memory (never hits PackageManager or SQLite in a loop).
 * - Batches Room SQLite writes every 30s, on app switch, on screen off, and before gating.
 * - Native Android chronometer notification ticks inside SystemUI without waking this service.
 */
class FocusAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var app: FocusGateApp
    private lateinit var timerOverlay: StatusBarTimerOverlay
    private lateinit var blockingShield: BlockingShieldOverlay

    private var tickerJob: Job? = null
    @Volatile
    private var rulesCache: Map<String, FocusRule> = emptyMap()
    @Volatile
    private var websiteRulesCache: List<FocusRule> = emptyList()
    @Volatile
    private var browserPackagesCache: Set<String> = UsageDiscoveryManager.knownBrowserPackages
    @Volatile
    private var launcherPackagesCache: Set<String> = emptySet()
    @Volatile
    private var imePackagesCache: Set<String> = emptySet()

    @Volatile
    private var isScreenInteractive: Boolean = true
    @Volatile
    private var foregroundPackage: String? = null
    @Volatile
    private var activeBrowserDomain: String? = null
    @Volatile
    private var activeBrowserPackage: String? = null
    @Volatile
    private var hasVisibleLimitedSecondaryWindow: Boolean = false

    private val unsavedSeconds = ConcurrentHashMap<String, Int>()
    private val unsavedDomains = ConcurrentHashMap<String, String>()
    private val persistedUsedCache = ConcurrentHashMap<String, Int>()
    private val activePassExpiryCache = ConcurrentHashMap<String, Long>()
    private val suppressedUntilMs = ConcurrentHashMap<String, Long>()
    private var lastCacheDateKey: String = ""
    private var lastGateLaunchMs = 0L
    private var lastGateTargetId: String? = null
    private var lastNotifiedTargetId: String? = null
    private var lastNotifiedIsPass: Boolean = false
    private var lastNotifiedEndMs: Long = 0L
    private var lastFlushMs: Long = 0L

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    stopTicker()
                    flushAllUnsavedUsage()
                    hideIndicators()
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                    val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
                    isScreenInteractive = pm.isInteractive && !km.isKeyguardLocked
                    if (isScreenInteractive) {
                        ensureTickerIfNeeded()
                    }
                }
                Intent.ACTION_DATE_CHANGED -> {
                    serviceScope.launch {
                        app.repository.ensureDayRollover()
                        persistedUsedCache.clear()
                        lastCacheDateKey = LocalDate.now().toString()
                        refreshRulesCache(refreshBrowsers = false)
                    }
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        app = applicationContext as FocusGateApp
        timerOverlay = StatusBarTimerOverlay(this)
        blockingShield = BlockingShieldOverlay(this)
        ServiceStateHolder.attachService(this)

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        isScreenInteractive = pm.isInteractive && !km.isKeyguardLocked
        lastCacheDateKey = LocalDate.now().toString()

        launcherPackagesCache = UsageDiscoveryManager.getDefaultLauncherPackages(this)
        imePackagesCache = detectInstalledImePackages()
        browserPackagesCache = UsageDiscoveryManager.detectInstalledBrowsers(this) +
            app.preferences.current.extraBrowserPackages

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_DATE_CHANGED)
        }
        registerReceiver(screenReceiver, filter)

        // Start silent sticky foreground service so swiping FocusGate from Recents won't kill it
        FocusGuardKeepAliveService.startIfEnabled(this)
        GatekeeperNotificationHelper.clearResumeGuardNotification(this)
        if (app.preferences.current.pausedForBankingPkg != null) {
            app.preferences.update { it.copy(pausedForBankingPkg = null) }
        }
        DiagnosticsLogger.logEvent("A11Y_CONNECTED", "Accessibility Guard connected", this)

        // Reconcile foregroundPackage asynchronously on Dispatchers.IO inside refreshRulesCache
        // (never call win.root / rootInActiveWindow on the Main Thread!).
        refreshRulesCache(refreshBrowsers = false)
    }

    private var windowsCheckJob: Job? = null

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !isScreenInteractive) return

        // NEVER call win.root / rootInActiveWindow synchronously on the Main Thread!
        // On Android, querying our own Activity window's accessibility tree on the Main Thread
        // causes a guaranteed ANR deadlock ("FocusGate isn't responding").
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
            if (ServiceStateHolder.isOwnActivityVisible) {
                hideIndicators()
                return
            }
            if (windowsCheckJob?.isActive == true) return
            windowsCheckJob = serviceScope.launch {
                delay(180L)
                if (ServiceStateHolder.isOwnActivityVisible || !isScreenInteractive) return@launch
                val topApp = findTopApplicationPackage()
                val secondaryLimited = findVisibleLimitedSecondaryApps(topApp)
                hasVisibleLimitedSecondaryWindow = secondaryLimited.isNotEmpty()
                if (topApp != null && topApp != foregroundPackage && !isTransientOverlayPackage(topApp, "")) {
                    flushAllUnsavedUsage()
                    foregroundPackage = topApp
                    if (topApp !in getAllBrowserPackages()) {
                        activeBrowserDomain = null
                        activeBrowserPackage = null
                    }
                }
                if ((topApp == packageName || (topApp != null && isHomeLauncher(topApp))) && secondaryLimited.isEmpty()) {
                    hideIndicators()
                    ServiceStateHolder.updateActiveSession(ActiveSessionStatus())
                    if (!ServiceStateHolder.previewOverlayActive.value) {
                        stopTicker()
                    }
                } else if (shouldRunTicker()) {
                    ensureTickerIfNeeded()
                }
            }
            return
        }

        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString().orEmpty()

        // Ignore transient system UI, power menus, keyboards, toasts, and our own overlay windows!
        if (isTransientOverlayPackage(pkg, cls)) {
            return
        }
        if (pkg == packageName) {
            if (cls.contains("MainActivity") || cls.contains("GatekeeperActivity")) {
                foregroundPackage = pkg
                hideIndicators()
                ServiceStateHolder.updateActiveSession(ActiveSessionStatus())
                if (!ServiceStateHolder.previewOverlayActive.value) {
                    stopTicker()
                }
            }
            return
        }

        // Auto-pause Accessibility cleanly when opening a designated banking app
        // (never allowed if the package is marked LIMITED, preventing loopholes).
        val settings = app.preferences.current
        if (settings.autoPauseForBanking && pkg in settings.bankingPackages) {
            val rule = rulesCache[FocusRule.appId(pkg)]
            if (rule == null || rule.status != PolicyStatus.LIMITED) {
                app.preferences.update { it.copy(pausedForBankingPkg = pkg) }
                FocusGuardKeepAliveService.startIfEnabled(this)
                DiagnosticsLogger.logEvent("BANK_PAUSE", "Auto-paused Accessibility for $pkg", this)
                pauseForBanking()
                return
            }
        }

        if (pkg != foregroundPackage) {
            flushAllUnsavedUsage()
            foregroundPackage = pkg
            if (pkg !in getAllBrowserPackages()) {
                activeBrowserDomain = null
                activeBrowserPackage = null
            }
            if (isHomeLauncher(pkg)) {
                if (!hasVisibleLimitedSecondaryWindow) {
                    hideIndicators()
                    ServiceStateHolder.updateActiveSession(ActiveSessionStatus())
                    if (!ServiceStateHolder.previewOverlayActive.value) {
                        stopTicker()
                    }
                    return
                }
            }

            // Instant zero-flash shield for already-blocked LIMITED apps (skip if on a valid AI pass!)
            val instantRule = rulesCache[FocusRule.appId(pkg)]
            if (instantRule != null && instantRule.status == PolicyStatus.LIMITED) {
                val nowMs = System.currentTimeMillis()
                val passExpiry = activePassExpiryCache[instantRule.id] ?: 0L
                val cachedUsed = (persistedUsedCache[instantRule.id] ?: 0) + (unsavedSeconds[instantRule.id] ?: 0)
                if (passExpiry <= nowMs && cachedUsed >= instantRule.dailyLimitSeconds) {
                    showSolidBlockShield(
                        rule = instantRule,
                        isBrowserSite = false,
                        browserPackage = null
                    )
                }
            }
            ensureTickerIfNeeded()
        }
    }

    override fun onInterrupt() {
        DiagnosticsLogger.logWarn("A11Y_INTERRUPT", "Accessibility Guard interrupted by system", context = this)
        stopTicker()
        timerOverlay.hide()
        GatekeeperNotificationHelper.clearTimerNotification(this)
    }

    override fun onDestroy() {
        DiagnosticsLogger.logEvent("A11Y_DESTROYED", "Accessibility Guard destroyed", this)
        runCatching { unregisterReceiver(screenReceiver) }
        flushAllUnsavedUsage()
        stopTicker()
        serviceScope.cancel()
        if (::timerOverlay.isInitialized) {
            timerOverlay.hide()
        }
        if (::blockingShield.isInitialized) {
            blockingShield.hide()
        }
        GatekeeperNotificationHelper.clearTimerNotification(this)
        ServiceStateHolder.detachService()
        // Keep FocusGuardKeepAliveService running in Bank-Safe Mode when Usage Access is granted!
        if (!UsageDiscoveryManager.isAccessibilityEnabled(this) &&
            !UsageDiscoveryManager.isUsageAccessGranted(this)
        ) {
            FocusGuardKeepAliveService.stop(this)
        }
        super.onDestroy()
    }

    fun refreshRulesCache(refreshBrowsers: Boolean = false) {
        serviceScope.launch {
            flushAllUnsavedUsageNow()
            val all = app.repository.getAllRules()
            rulesCache = all.associateBy { it.id }
            websiteRulesCache = all.filter { it.type == TargetType.WEBSITE }
            persistedUsedCache.clear()
            if (refreshBrowsers) {
                browserPackagesCache = UsageDiscoveryManager.detectInstalledBrowsers(this@FocusAccessibilityService) +
                    app.preferences.current.extraBrowserPackages
            }
            if (!ServiceStateHolder.isOwnActivityVisible) {
                val top = findTopApplicationPackage()
                if (!top.isNullOrBlank()) {
                    foregroundPackage = top
                }
            }
            // Refresh active pass expiry cache for instant zero-flash app gating
            for (r in all) {
                if (r.status == PolicyStatus.LIMITED) {
                    val pass = app.repository.getValidActivePass(r.id)
                    if (pass != null) {
                        activePassExpiryCache[r.id] = pass.expiresAtMs
                    } else {
                        activePassExpiryCache.remove(r.id)
                    }
                }
            }
            ensureTickerIfNeeded()
        }
    }

    fun refreshTimerOverlayNow() {
        val settings = app.preferences.current
        if (ServiceStateHolder.previewOverlayActive.value) {
            timerOverlay.showOrUpdate(
                remainingSeconds = 29 * 60 + 45,
                isTempPass = false,
                settings = settings,
                isPreview = true
            )
            return
        }
        val status = ServiceStateHolder.activeSession.value
        if (status.isLimited && settings.timerOverlayEnabled && status.remainingSeconds > 0) {
            timerOverlay.showOrUpdate(
                remainingSeconds = status.remainingSeconds,
                isTempPass = status.isOnTempPass,
                settings = settings,
                isPreview = false
            )
        } else {
            timerOverlay.hide()
        }
    }

    fun suppressTarget(targetId: String, durationMs: Long) {
        suppressedUntilMs[targetId] = System.currentTimeMillis() + durationMs
    }

    fun pauseForBanking() {
        flushAllUnsavedUsage()
        hideIndicators()
        // Official Android API: cleanly disables ONLY FocusGate's own AccessibilityService
        // so banking apps run with zero accessibility services active.
        val disabledViaSecure = UsageDiscoveryManager.setOwnAccessibilityEnabled(this, false)
        if (!disabledViaSecure) {
            disableSelf()
        }
    }

    fun openBrowserTabSwitcher(browserPackage: String?) {
        val targetPkg = browserPackage ?: activeBrowserPackage ?: return
        lastGateTargetId?.let { suppressTarget(it, 1_500L) }

        val launch = packageManager.getLaunchIntentForPackage(targetPkg)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        }
        if (launch != null) {
            runCatching { startActivity(launch) }
        }
        serviceScope.launch {
            delay(300L)
            if (ServiceStateHolder.isOwnActivityVisible) return@launch
            val root = findBrowserWindowRoot(targetPkg)
            BrowserUrlDetector.clickTabSwitcher(root, targetPkg)
        }
    }

    private fun getAllBrowserPackages(): Set<String> {
        val extra = app.preferences.current.extraBrowserPackages
        return if (extra.isEmpty()) browserPackagesCache else browserPackagesCache + extra
    }

    private fun shouldRunTicker(): Boolean {
        if (ServiceStateHolder.previewOverlayActive.value) return true
        if (!isScreenInteractive) return false
        if (hasVisibleLimitedSecondaryWindow) return true
        val pkg = foregroundPackage ?: return false
        if (pkg == packageName || isHomeLauncher(pkg)) {
            return false
        }
        if (pkg in getAllBrowserPackages()) return true
        val rule = rulesCache[FocusRule.appId(pkg)]
        return rule != null && rule.status == PolicyStatus.LIMITED
    }

    @Synchronized
    private fun ensureTickerIfNeeded() {
        if (!shouldRunTicker()) {
            hideIndicators()
            ServiceStateHolder.updateActiveSession(ActiveSessionStatus())
            stopTicker()
            return
        }
        if (tickerJob?.isActive == true) return
        tickerJob = serviceScope.launch {
            var lastTickTimeMs = System.currentTimeMillis()
            while (isActive) {
                val now = System.currentTimeMillis()
                val elapsedSec = ((now - lastTickTimeMs) / 1000L).toInt().coerceIn(1, 5)
                lastTickTimeMs = now

                val nextDelayMs = try {
                    processTick(elapsedSec, now)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (err: Exception) {
                    DiagnosticsLogger.logError("A11Y_TICK_FAIL", "${err.javaClass.simpleName}: ${err.message}", context = this@FocusAccessibilityService)
                    1000L
                }
                if (nextDelayMs <= 0L) {
                    break
                }
                delay(nextDelayMs)
            }
        }
    }

    @Synchronized
    private fun stopTicker() {
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun detectInstalledImePackages(): Set<String> {
        return runCatching {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.enabledInputMethodList.mapNotNull { it.packageName }.toSet()
        }.getOrDefault(emptySet())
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

    private fun isTransientOverlayPackage(pkg: String, cls: String): Boolean {
        val pkgLower = pkg.lowercase()
        val clsLower = cls.lowercase()
        return pkg == "com.android.systemui" ||
            pkg == "android" ||
            pkg in imePackagesCache ||
            pkgLower.contains("inputmethod") ||
            pkgLower.contains("honeyboard") ||
            pkgLower.contains("cocktailbarservice") ||
            pkgLower.contains("globalactions") ||
            pkgLower.contains("powermenu") ||
            pkgLower.contains("shutdown") ||
            pkgLower.contains("screenshot") ||
            pkgLower.contains("volume") ||
            pkgLower.contains("biometric") ||
            clsLower.contains("toast") ||
            clsLower.contains("popupwindow") ||
            clsLower.contains("globalactions")
    }

    /**
     * Checks TYPE_APPLICATION windows FIRST (never short-circuiting on rootInActiveWindow),
     * so system overlays like the Power Menu, volume bar, or notification shade cannot
     * masquerade as the active foreground app.
     */
    private fun findTopApplicationPackage(): String? {
        // NEVER query accessibility windows while FocusGate's own UI is visible
        if (ServiceStateHolder.isOwnActivityVisible) return packageName
        val winList = runCatching { windows }.getOrNull()
        if (!winList.isNullOrEmpty()) {
            val appWindows = winList.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            val ordered = appWindows.sortedByDescending {
                (if (it.isActive) 2 else 0) + (if (it.isFocused) 1 else 0)
            }
            for (win in ordered) {
                val pkg = runCatching { win.root?.packageName?.toString() }.getOrNull()
                if (!pkg.isNullOrBlank() && !isTransientOverlayPackage(pkg, "")) {
                    return pkg
                }
            }
        }
        val activeRootPkg = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
        if (!activeRootPkg.isNullOrBlank() &&
            !isTransientOverlayPackage(activeRootPkg, "") &&
            activeRootPkg != packageName
        ) {
            return activeRootPkg
        }
        return null
    }

    /**
     * Finds LIMITED apps currently visible in Picture-in-Picture (e.g., minimized YouTube Premium)
     * or secondary floating / split-screen windows, excluding the primary foreground app so we
     * never double-count.
     */
    private fun findVisibleLimitedSecondaryApps(excludePkg: String?): List<FocusRule> {
        if (ServiceStateHolder.isOwnActivityVisible) return emptyList()
        val winList = runCatching { windows }.getOrNull() ?: return emptyList()
        val found = LinkedHashMap<String, FocusRule>()
        val bounds = android.graphics.Rect()
        for (win in winList) {
            if (win.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            win.getBoundsInScreen(bounds)
            if (bounds.isEmpty && !win.isInPictureInPictureMode) continue
            val pkg = runCatching { win.root?.packageName?.toString() }.getOrNull() ?: continue
            if (pkg == excludePkg || pkg == packageName || isHomeLauncher(pkg) || isTransientOverlayPackage(pkg, "")) continue
            val rule = rulesCache[FocusRule.appId(pkg)]
            if (rule != null && rule.status == PolicyStatus.LIMITED) {
                found[rule.id] = rule
            }
        }
        return found.values.toList()
    }

    /**
     * Returns next sleep duration in ms, or 0L to put the service completely to sleep.
     */
    private suspend fun processTick(elapsedSec: Int, now: Long): Long {
        val settings = app.preferences.current

        if (ServiceStateHolder.previewOverlayActive.value) {
            timerOverlay.showOrUpdate(29 * 60 + 45, false, settings, isPreview = true)
            return 1000L
        }

        if (ServiceStateHolder.isOwnActivityVisible) {
            hideIndicators()
            ServiceStateHolder.updateActiveSession(ActiveSessionStatus())
            return 0L
        }

        if (!isScreenInteractive) {
            flushAllUnsavedUsage()
            hideIndicators()
            return 0L
        }

        val today = LocalDate.now().toString()
        if (today != lastCacheDateKey) {
            lastCacheDateKey = today
            app.repository.ensureDayRollover()
            persistedUsedCache.clear()
        }

        // Reconcile foreground app against the real topmost TYPE_APPLICATION window
        val topAppPkg = findTopApplicationPackage()
        if (!topAppPkg.isNullOrBlank() &&
            topAppPkg != foregroundPackage &&
            topAppPkg !in imePackagesCache &&
            topAppPkg != "com.android.systemui" &&
            topAppPkg != "android"
        ) {
            flushAllUnsavedUsage()
            foregroundPackage = topAppPkg
            if (topAppPkg !in getAllBrowserPackages()) {
                activeBrowserDomain = null
                activeBrowserPackage = null
            }
        }

        val currentPkg = foregroundPackage ?: return 0L
        val secondaryLimitedRules = findVisibleLimitedSecondaryApps(excludePkg = currentPkg)
        hasVisibleLimitedSecondaryWindow = secondaryLimitedRules.isNotEmpty()

        // Always accumulate active time for minimized PiP / floating / split-screen LIMITED apps!
        var secondaryBlockedRule: FocusRule? = null
        var secondaryTimerCandidate: FocusRule? = null
        for (secRule in secondaryLimitedRules) {
            unsavedSeconds.merge(secRule.id, elapsedSec, Int::plus)
            val usedSec = getPersistedUsedCached(secRule.id) + (unsavedSeconds[secRule.id] ?: 0)
            val pass = app.repository.getValidActivePass(secRule.id)
            if (pass != null) {
                activePassExpiryCache[secRule.id] = pass.expiresAtMs
            } else {
                activePassExpiryCache.remove(secRule.id)
            }
            if (pass == null && usedSec >= secRule.dailyLimitSeconds) {
                secondaryBlockedRule = secRule
            } else if (secondaryTimerCandidate == null) {
                secondaryTimerCandidate = secRule
            }
        }

        if (currentPkg == packageName || isHomeLauncher(currentPkg)) {
            if (secondaryBlockedRule != null) {
                showSolidBlockShield(secondaryBlockedRule, isBrowserSite = false, browserPackage = null)
                return 1000L
            }
            if (secondaryTimerCandidate != null) {
                handleLimitedTarget(
                    rule = secondaryTimerCandidate,
                    isBrowserSite = false,
                    browserPackage = null,
                    now = now
                )
                return 1000L
            }
            flushAllUnsavedUsage()
            hideIndicators()
            ServiceStateHolder.updateActiveSession(ActiveSessionStatus())
            return 0L
        }

        val isBrowser = currentPkg in getAllBrowserPackages()
        var nextDelayMs = 1000L
        var primaryHandledLimited = false

        if (isBrowser) {
            val root = findBrowserWindowRoot(currentPkg)
            val screenHeight = resources.displayMetrics.heightPixels
            when (val urlState = BrowserUrlDetector.inspectBrowser(root, currentPkg, screenHeight)) {
                is UrlBarState.Domain -> {
                    if (activeBrowserDomain != null && activeBrowserDomain != urlState.domain) {
                        flushAllUnsavedUsage()
                    }
                    activeBrowserDomain = urlState.domain
                }
                UrlBarState.SafeOrNewTab -> {
                    if (activeBrowserDomain != null) {
                        flushAllUnsavedUsage()
                    }
                    activeBrowserDomain = null
                }
                UrlBarState.ToolbarHidden, UrlBarState.Editing -> {
                    // Brave/Chrome auto-hide the top URL bar while scrolling — KEEP activeBrowserDomain
                    // so the countdown pill stays visible and time keeps accumulating accurately!
                }
            }
            activeBrowserPackage = currentPkg
            val domain = activeBrowserDomain

            if (domain == null) {
                hideIndicators()
                ServiceStateHolder.updateActiveSession(ActiveSessionStatus())
                return 650L
            }

            val siteTargetId = FocusRule.webId(domain)
            val matchedRule = findMatchingWebsiteRuleCached(domain)
            val effectiveTargetId = matchedRule?.id ?: siteTargetId

            if (matchedRule == null || matchedRule.status != PolicyStatus.ESSENTIAL) {
                unsavedSeconds.merge(effectiveTargetId, elapsedSec, Int::plus)
                if (matchedRule == null) {
                    unsavedDomains[effectiveTargetId] = domain
                }
            }

            if (matchedRule != null && matchedRule.status == PolicyStatus.LIMITED) {
                primaryHandledLimited = true
                handleLimitedTarget(
                    rule = matchedRule,
                    isBrowserSite = true,
                    browserPackage = currentPkg,
                    now = now
                )
                nextDelayMs = 1000L
            } else {
                if (secondaryBlockedRule != null) {
                    showSolidBlockShield(secondaryBlockedRule, isBrowserSite = false, browserPackage = null)
                    nextDelayMs = 650L
                } else if (secondaryTimerCandidate != null) {
                    handleLimitedTarget(
                        rule = secondaryTimerCandidate,
                        isBrowserSite = false,
                        browserPackage = null,
                        now = now
                    )
                    nextDelayMs = 650L
                } else {
                    hideIndicators()
                    ServiceStateHolder.updateActiveSession(
                        ActiveSessionStatus(
                            targetId = effectiveTargetId,
                            displayName = matchedRule?.displayName ?: DomainNormalizer.prettyName(domain),
                            isBrowserSite = true,
                            isLimited = false,
                            currentBrowserDomain = domain
                        )
                    )
                    nextDelayMs = 650L
                }
            }
        } else {
            activeBrowserDomain = null
            val appTargetId = FocusRule.appId(currentPkg)
            val rule = rulesCache[appTargetId]
            if (rule == null || rule.status != PolicyStatus.LIMITED) {
                // If a minimized PiP / floating LIMITED app (e.g., YouTube Premium PiP) is visible,
                // keep tracking and showing its timer/block shield right over this essential app!
                if (secondaryBlockedRule != null) {
                    showSolidBlockShield(secondaryBlockedRule, isBrowserSite = false, browserPackage = null)
                    return 1000L
                }
                if (secondaryTimerCandidate != null) {
                    handleLimitedTarget(
                        rule = secondaryTimerCandidate,
                        isBrowserSite = false,
                        browserPackage = null,
                        now = now
                    )
                    return 1000L
                }
                // Essential or unreviewed non-browser app with no PiP -> go completely idle (0% CPU)!
                hideIndicators()
                ServiceStateHolder.updateActiveSession(
                    ActiveSessionStatus(
                        targetId = appTargetId,
                        displayName = rule?.displayName ?: currentPkg,
                        isBrowserSite = false,
                        isLimited = false
                    )
                )
                return 0L
            }

            primaryHandledLimited = true
            unsavedSeconds.merge(rule.id, elapsedSec, Int::plus)
            handleLimitedTarget(
                rule = rule,
                isBrowserSite = false,
                browserPackage = null,
                now = now
            )
            nextDelayMs = 1000L
        }

        if (primaryHandledLimited && secondaryBlockedRule != null) {
            showSolidBlockShield(secondaryBlockedRule, isBrowserSite = false, browserPackage = null)
        }

        // Flush SQLite every 10s while actively inside a limited target so Dashboard stays accurate
        if (now - lastFlushMs >= 10_000L) {
            flushAllUnsavedUsage()
            lastFlushMs = now
        }

        return nextDelayMs
    }

    private fun findBrowserWindowRoot(browserPackage: String): AccessibilityNodeInfo? {
        val active = runCatching { rootInActiveWindow }.getOrNull()
        if (active != null && active.packageName?.toString() == browserPackage) {
            return active
        }
        val winList = runCatching { windows }.getOrNull() ?: return null
        for (w in winList) {
            if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                val r = runCatching { w.root }.getOrNull()
                if (r != null && r.packageName?.toString() == browserPackage) {
                    return r
                }
            }
        }
        return null
    }

    private suspend fun getPersistedUsedCached(targetId: String): Int {
        persistedUsedCache[targetId]?.let { return it }
        val loaded = app.repository.getUsageSecondsToday(targetId)
        persistedUsedCache[targetId] = loaded
        return loaded
    }

    private suspend fun handleLimitedTarget(
        rule: FocusRule,
        isBrowserSite: Boolean,
        browserPackage: String?,
        now: Long
    ) {
        val settings = app.preferences.current
        val persistedUsed = getPersistedUsedCached(rule.id)
        val pendingUsed = unsavedSeconds[rule.id] ?: 0
        val totalUsedSeconds = persistedUsed + pendingUsed
        val dailyLimitSeconds = rule.dailyLimitSeconds
        val remainingDaily = dailyLimitSeconds - totalUsedSeconds

        val activePass: ActivePass? = app.repository.getValidActivePass(rule.id)
        if (activePass != null) {
            activePassExpiryCache[rule.id] = activePass.expiresAtMs
        } else {
            activePassExpiryCache.remove(rule.id)
        }
        val isOnPass = activePass != null
        val displayRemaining = if (isOnPass) {
            ((activePass!!.expiresAtMs - now) / 1000L).toInt().coerceAtLeast(0)
        } else {
            remainingDaily.coerceAtLeast(0)
        }

        if (isOnPass || remainingDaily > 0) {
            ServiceStateHolder.updateActiveSession(
                ActiveSessionStatus(
                    targetId = rule.id,
                    displayName = rule.displayName,
                    isBrowserSite = isBrowserSite,
                    isLimited = true,
                    isOnTempPass = isOnPass,
                    remainingSeconds = displayRemaining,
                    dailyLimitSeconds = dailyLimitSeconds,
                    currentBrowserDomain = if (isBrowserSite) activeBrowserDomain else null
                )
            )
            if (settings.timerOverlayEnabled) {
                timerOverlay.showOrUpdate(displayRemaining, isOnPass, settings, isPreview = false)
            } else {
                timerOverlay.hide()
            }
            if (settings.ongoingNotificationEnabled) {
                val targetEndMs = now + displayRemaining * 1000L
                val needsPost = lastNotifiedTargetId != rule.id ||
                    lastNotifiedIsPass != isOnPass ||
                    kotlin.math.abs(lastNotifiedEndMs - targetEndMs) > 15_000L
                if (needsPost) {
                    lastNotifiedTargetId = rule.id
                    lastNotifiedIsPass = isOnPass
                    lastNotifiedEndMs = targetEndMs
                    GatekeeperNotificationHelper.showOrUpdateTimerNotification(
                        context = this,
                        targetName = rule.displayName,
                        remainingSeconds = displayRemaining,
                        isTempPass = isOnPass
                    )
                }
            } else if (lastNotifiedTargetId != null) {
                lastNotifiedTargetId = null
                GatekeeperNotificationHelper.clearTimerNotification(this)
            }
            return
        }

        // Limit reached & no active pass -> lock solidly with an opaque full-screen shield!
        // (No automatic Activity bounce-loop; user taps "Convince AI to Unlock" or leaves cleanly.)
        if (::timerOverlay.isInitialized) {
            timerOverlay.hide()
        }
        if (lastNotifiedTargetId != null) {
            lastNotifiedTargetId = null
            lastNotifiedEndMs = 0L
            GatekeeperNotificationHelper.clearTimerNotification(this)
        }
        ServiceStateHolder.updateActiveSession(
            ActiveSessionStatus(
                targetId = rule.id,
                displayName = rule.displayName,
                isBrowserSite = isBrowserSite,
                isLimited = true,
                isOnTempPass = false,
                remainingSeconds = 0,
                dailyLimitSeconds = dailyLimitSeconds,
                currentBrowserDomain = if (isBrowserSite) activeBrowserDomain else null
            )
        )

        val suppressedUntil = suppressedUntilMs[rule.id] ?: 0L
        if (now < suppressedUntil) {
            if (::blockingShield.isInitialized) blockingShield.hide()
            return
        }

        val shouldCountAttempt = !(lastGateTargetId == rule.id && now - lastGateLaunchMs < 3_000L)
        if (shouldCountAttempt) {
            flushAllUnsavedUsage()
            app.repository.incrementBlockedAttempt(rule.id)
            lastGateTargetId = rule.id
            lastGateLaunchMs = now
        }

        showSolidBlockShield(rule, isBrowserSite, browserPackage)
    }

    private fun showSolidBlockShield(
        rule: FocusRule,
        isBrowserSite: Boolean,
        browserPackage: String?
    ) {
        if (!::blockingShield.isInitialized) return
        blockingShield.show(
            targetId = rule.id,
            displayName = rule.displayName,
            dailyLimitMinutes = rule.dailyLimitMinutes,
            isBrowserSite = isBrowserSite,
            onConvinceAi = {
                val intent = Intent(this, GatekeeperActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                    putExtra(GatekeeperActivity.EXTRA_TARGET_ID, rule.id)
                    putExtra(GatekeeperActivity.EXTRA_IS_BROWSER_SITE, isBrowserSite)
                    putExtra(GatekeeperActivity.EXTRA_BROWSER_PACKAGE, browserPackage)
                }
                runCatching { startActivity(intent) }.onFailure { err ->
                    DiagnosticsLogger.logError("GATE_LAUNCH_FAIL", "Could not open GatekeeperActivity for ${rule.displayName}: ${err.javaClass.simpleName}: ${err.message}", context = this)
                }
            },
            onSwitchTab = {
                suppressTarget(rule.id, 1_500L)
                openBrowserTabSwitcher(browserPackage)
            },
            onSafePage = {
                suppressTarget(rule.id, 1_800L)
                BrowserUrlDetector.openSafePageInBrowser(this, browserPackage)
            },
            onLeaveApp = {
                suppressTarget(rule.id, 800L)
                performGlobalAction(GLOBAL_ACTION_HOME)
            }
        )
    }

    private fun findMatchingWebsiteRuleCached(normalizedDomain: String): FocusRule? {
        return websiteRulesCache.firstOrNull { it.identifier == normalizedDomain }
            ?: websiteRulesCache
                .filter { DomainNormalizer.matches(normalizedDomain, it.identifier) }
                .maxByOrNull { it.identifier.length }
    }

    private fun hideIndicators() {
        if (::timerOverlay.isInitialized) {
            timerOverlay.hide()
        }
        if (::blockingShield.isInitialized) {
            blockingShield.hide()
        }
        if (lastNotifiedTargetId != null) {
            lastNotifiedTargetId = null
            lastNotifiedEndMs = 0L
            GatekeeperNotificationHelper.clearTimerNotification(this)
        }
    }

    private fun flushAllUnsavedUsage() {
        val snapshot = drainUnsavedSeconds()
        if (snapshot.isEmpty()) return
        serviceScope.launch {
            persistSnapshot(snapshot)
        }
    }

    private suspend fun flushAllUnsavedUsageNow() {
        val snapshot = drainUnsavedSeconds()
        if (snapshot.isEmpty()) return
        persistSnapshot(snapshot)
    }

    private fun drainUnsavedSeconds(): Map<String, Int> {
        if (unsavedSeconds.isEmpty()) return emptyMap()
        val snapshot = HashMap<String, Int>()
        for ((k, v) in unsavedSeconds) {
            if (v > 0 && unsavedSeconds.remove(k, v)) {
                snapshot[k] = v
                persistedUsedCache.computeIfPresent(k) { _, old -> old + v }
            }
        }
        return snapshot
    }

    private suspend fun persistSnapshot(snapshot: Map<String, Int>) {
        for ((targetId, secs) in snapshot) {
            val domain = unsavedDomains.remove(targetId)
            app.repository.recordUsageSeconds(targetId, secs, domain)
        }
    }
}

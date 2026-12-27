package com.focusgate.app.data.usage

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import android.provider.Settings
import com.focusgate.app.data.model.FocusRule
import com.focusgate.app.data.model.PolicyStatus
import com.focusgate.app.data.model.TargetType
import java.util.concurrent.TimeUnit

data class DiscoveredApp(
    val packageName: String,
    val label: String,
    val total7DayMs: Long,
    val avgDailyMinutes: Int,
    val lastTimeUsedMs: Long,
    val isBrowser: Boolean
)

data class StarterSitePreset(
    val domain: String,
    val displayName: String,
    val suggestedMinutes: Int,
    val defaultSelected: Boolean
)

object UsageDiscoveryManager {
    val starterSites = listOf(
        StarterSitePreset("reddit.com", "Reddit", 30, true),
        StarterSitePreset("youtube.com", "YouTube", 45, false),
        StarterSitePreset("instagram.com", "Instagram", 20, false),
        StarterSitePreset("x.com", "X (Twitter)", 20, false),
        StarterSitePreset("tiktok.com", "TikTok", 15, false),
        StarterSitePreset("facebook.com", "Facebook", 20, false),
        StarterSitePreset("twitch.tv", "Twitch", 30, false),
        StarterSitePreset("threads.net", "Threads", 15, false),
        StarterSitePreset("netflix.com", "Netflix", 45, false)
    )

    val knownBrowserPackages = setOf(
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary",
        "com.brave.browser",
        "com.brave.browser_beta",
        "com.brave.browser_nightly",
        "org.mozilla.firefox",
        "org.mozilla.firefox_beta",
        "org.mozilla.fenix",
        "org.mozilla.focus",
        "com.microsoft.emmx",
        "com.sec.android.app.sbrowser",
        "com.sec.android.app.sbrowser.beta",
        "com.opera.browser",
        "com.opera.gx",
        "com.opera.mini.native",
        "com.vivaldi.browser",
        "com.duckduckgo.mobile.android",
        "com.kiwibrowser.browser",
        "org.cromite.cromite",
        "app.vanadium.browser",
        "org.torproject.torbrowser",
        "mark.via.gp"
    )

    private val systemNoisePackages = setOf(
        "com.android.systemui",
        "com.android.settings",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.google.android.inputmethod.latin",
        "com.samsung.android.honeyboard",
        "com.android.documentsui",
        "com.google.android.documentsui",
        "android"
    )

    fun isUsageAccessGranted(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun canDrawOverlays(context: Context): Boolean {
        return Settings.canDrawOverlays(context)
    }

    fun hasWriteSecureSettings(context: Context): Boolean {
        return context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED
    }

    /**
     * Enables or disables ONLY FocusGate's own AccessibilityService component while preserving
     * any other enabled accessibility services. Requires WRITE_SECURE_SETTINGS granted once
     * by the device owner via ADB.
     */
    fun setOwnAccessibilityEnabled(context: Context, enable: Boolean): Boolean {
        if (!hasWriteSecureSettings(context)) return false
        val component = "${context.packageName}/com.focusgate.app.service.FocusAccessibilityService"
        val shortComponent = "${context.packageName}/.service.FocusAccessibilityService"
        return runCatching {
            val cr = context.contentResolver
            val current = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                .orEmpty()
                .split(':')
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .filterNot {
                    it.equals(component, ignoreCase = true) ||
                        it.equals(shortComponent, ignoreCase = true)
                }
                .toMutableList()

            if (enable) {
                current.add(component)
            }
            Settings.Secure.putString(
                cr,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                current.joinToString(":")
            )
            if (enable) {
                Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            }
            true
        }.getOrDefault(false)
    }

    /**
     * Queries UsageStatsManager events to detect the latest foreground app package
     * without requiring AccessibilityService (used in Bank-Safe Mode).
     */
    fun queryLatestForegroundPackage(context: Context, lookbackMs: Long = 10_000L): String? {
        if (!isUsageAccessGranted(context)) return null
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val end = System.currentTimeMillis()
        val start = end - lookbackMs
        val events = runCatching { usm.queryEvents(start, end) }.getOrNull() ?: return null
        val event = android.app.usage.UsageEvents.Event()
        var latestPkg: String? = null
        var latestTime = 0L
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            @Suppress("DEPRECATION")
            val isResume = event.eventType == android.app.usage.UsageEvents.Event.MOVE_TO_FOREGROUND ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    event.eventType == android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED)
            if (isResume && event.timeStamp >= latestTime && !event.packageName.isNullOrBlank()) {
                latestTime = event.timeStamp
                latestPkg = event.packageName
            }
        }
        return latestPkg
    }

    fun isAccessibilityEnabled(context: Context): Boolean {
        val expectedComponent = "${context.packageName}/com.focusgate.app.service.FocusAccessibilityService"
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabledServices.split(':').any {
            it.equals(expectedComponent, ignoreCase = true) ||
                it.contains("${context.packageName}/.service.FocusAccessibilityService", ignoreCase = true)
        }
    }

    fun getDefaultLauncherPackages(context: Context): Set<String> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return pm.queryIntentActivities(intent, 0)
            .mapNotNull { it.activityInfo?.packageName }
            .toSet()
    }

    fun detectInstalledBrowsers(context: Context): Set<String> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
        val resolved = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .mapNotNull { it.activityInfo?.packageName }
            .toSet()
        return knownBrowserPackages + resolved
    }

    fun queryMostUsedApps(
        context: Context,
        days: Int = 7,
        includeZeroUsageInstalled: Boolean = true
    ): List<DiscoveredApp> {
        val pm = context.packageManager
        val launchers = getDefaultLauncherPackages(context)
        val browsers = detectInstalledBrowsers(context)

        // All launchable apps visible to user
        val launchIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val launchableMap = pm.queryIntentActivities(launchIntent, 0)
            .mapNotNull { resolveInfo ->
                val pkg = resolveInfo.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName || pkg in launchers || pkg in systemNoisePackages) return@mapNotNull null
                val label = resolveInfo.loadLabel(pm)?.toString()?.ifBlank { pkg } ?: pkg
                pkg to label
            }
            .toMap()

        val usageByPkg = mutableMapOf<String, Pair<Long, Long>>() // totalMs, lastUsedMs
        if (isUsageAccessGranted(context)) {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val endTime = System.currentTimeMillis()
            val startTime = endTime - TimeUnit.DAYS.toMillis(days.toLong())
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startTime, endTime)
            if (stats != null) {
                for (entry in stats) {
                    val pkg = entry.packageName ?: continue
                    if (pkg == context.packageName || pkg in launchers || pkg in systemNoisePackages) continue
                    val time = entry.totalTimeInForeground
                    if (time <= 0L) continue
                    val existing = usageByPkg[pkg]
                    val newTotal = (existing?.first ?: 0L) + time
                    val newLast = maxOf(existing?.second ?: 0L, entry.lastTimeUsed)
                    usageByPkg[pkg] = newTotal to newLast
                }
            }
        }

        val keys = if (includeZeroUsageInstalled) {
            launchableMap.keys + usageByPkg.keys
        } else {
            usageByPkg.keys
        }

        return keys
            .mapNotNull { pkg ->
                val label = launchableMap[pkg] ?: runCatching {
                    val ai = pm.getApplicationInfo(pkg, 0)
                    pm.getApplicationLabel(ai).toString()
                }.getOrNull() ?: return@mapNotNull null

                // Only include non-launchable packages if they actually have significant usage
                if (pkg !in launchableMap && (usageByPkg[pkg]?.first ?: 0L) < 60_000L) return@mapNotNull null

                val (totalMs, lastUsed) = usageByPkg[pkg] ?: (0L to 0L)
                val avgDailyMin = ((totalMs / days.coerceAtLeast(1)) / 60_000L).toInt()
                DiscoveredApp(
                    packageName = pkg,
                    label = label,
                    total7DayMs = totalMs,
                    avgDailyMinutes = avgDailyMin,
                    lastTimeUsedMs = lastUsed,
                    isBrowser = pkg in browsers
                )
            }
            .sortedWith(compareByDescending<DiscoveredApp> { it.total7DayMs }.thenBy { it.label.lowercase() })
    }

    fun queryTodayAppUsageSeconds(context: Context): Map<String, Int> {
        if (!isUsageAccessGranted(context)) return emptyMap()
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val startTime = cal.timeInMillis
        val endTime = System.currentTimeMillis()
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startTime, endTime) ?: return emptyMap()
        val result = mutableMapOf<String, Long>()
        for (s in stats) {
            if (s.totalTimeInForeground <= 0L) continue
            if (s.firstTimeStamp >= startTime - TimeUnit.HOURS.toMillis(2)) {
                result[s.packageName] = (result[s.packageName] ?: 0L) + s.totalTimeInForeground
            }
        }
        return result.mapValues { (it.value / 1000L).toInt() }
    }

    fun loadAppIcon(context: Context, packageName: String): Drawable? {
        return runCatching { context.packageManager.getApplicationIcon(packageName) }.getOrNull()
    }

    fun defaultRuleForDiscoveredApp(app: DiscoveredApp): FocusRule {
        return FocusRule(
            id = FocusRule.appId(app.packageName),
            type = TargetType.APP,
            identifier = app.packageName,
            displayName = app.label,
            status = if (app.isBrowser) PolicyStatus.ESSENTIAL else PolicyStatus.UNREVIEWED,
            dailyLimitMinutes = if (app.isBrowser) 0 else suggestDailyLimit(app.avgDailyMinutes),
            discoveredTotalMs = app.total7DayMs,
            lastSeenAt = app.lastTimeUsedMs,
            isUserCreated = false
        )
    }

    fun suggestDailyLimit(avgDailyMinutes: Int): Int {
        return when {
            avgDailyMinutes >= 120 -> 45
            avgDailyMinutes >= 60 -> 30
            avgDailyMinutes >= 30 -> 20
            avgDailyMinutes >= 15 -> 15
            else -> 30
        }
    }
}

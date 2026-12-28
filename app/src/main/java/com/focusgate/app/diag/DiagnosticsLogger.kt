package com.focusgate.app.diag

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.PowerManager
import com.focusgate.app.BuildConfig
import com.focusgate.app.data.usage.UsageDiscoveryManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class DiagSeverity(val label: String) {
    CRASH("CRASH/ANR"),
    ERROR("ERROR"),
    WARN("WARN"),
    INFO("EVENT")
}

data class DiagEntry(
    val timestampMs: Long,
    val severity: DiagSeverity,
    val tag: String,
    val message: String,
    val detail: String = ""
)

/**
 * 100% local, privacy-safe crash, ANR, and silent-failure recorder.
 * - Never uploads anything automatically.
 * - Never logs API keys, PINs, chat excuses, or visited URLs/browsing history.
 * - Reads OS-recorded process exits (ANRs, crashes, OOM, MIUI kills) via zero-battery
 *   ActivityManager.getHistoricalProcessExitReasons() on Android 11+.
 */
object DiagnosticsLogger {
    private const val FILE_NAME = "diagnostics_log.json"
    private const val LAST_EXIT_KEY = "diag_last_exit_ts"
    private const val PREFS_NAME = "focusgate_diag_prefs"
    private const val MAX_ENTRIES = 160
    private val lock = Any()

    @Volatile
    private var appContext: Context? = null
    @Volatile
    private var installedHandler = false

    fun init(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        installCrashHandler(ctx)
        importHistoricalExitReasons(ctx)
    }

    private fun installCrashHandler(context: Context) {
        if (installedHandler) return
        installedHandler = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val stack = sanitize(sw.toString().take(2500))
                recordSync(
                    context = context,
                    severity = DiagSeverity.CRASH,
                    tag = "UNCAUGHT_CRASH",
                    message = "${throwable.javaClass.simpleName}: ${sanitize(throwable.message ?: "no message")} (thread=${thread.name})",
                    detail = stack
                )
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun log(
        severity: DiagSeverity,
        tag: String,
        message: String,
        detail: String = "",
        context: Context? = null
    ) {
        val ctx = context?.applicationContext ?: appContext ?: return
        recordSync(ctx, severity, tag, sanitize(message), sanitize(detail.take(1800)))
    }

    fun logCrash(tag: String, message: String, throwable: Throwable, context: Context? = null) {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        log(DiagSeverity.CRASH, tag, "$message: ${throwable.javaClass.simpleName}: ${throwable.message}", sw.toString(), context)
    }

    fun logError(tag: String, message: String, detail: String = "", context: Context? = null) {
        log(DiagSeverity.ERROR, tag, message, detail, context)
    }

    fun logWarn(tag: String, message: String, detail: String = "", context: Context? = null) {
        log(DiagSeverity.WARN, tag, message, detail, context)
    }

    fun logEvent(tag: String, message: String, context: Context? = null) {
        log(DiagSeverity.INFO, tag, message, "", context)
    }

    /**
     * Pulls OS-recorded ANRs, crashes, low-memory kills, and vendor kills on Android 11+.
     * Zero background polling cost.
     */
    fun importHistoricalExitReasons(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        runCatching {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val lastSeenTs = prefs.getLong(LAST_EXIT_KEY, 0L)
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val reasons = am.getHistoricalProcessExitReasons(context.packageName, 0, 15)
            var maxTs = lastSeenTs

            for (info in reasons.sortedBy { it.timestamp }) {
                if (info.timestamp <= lastSeenTs) continue
                if (info.timestamp > maxTs) maxTs = info.timestamp

                val (sev, label) = when (info.reason) {
                    ApplicationExitInfo.REASON_ANR -> DiagSeverity.CRASH to "OS_ANR"
                    ApplicationExitInfo.REASON_CRASH -> DiagSeverity.CRASH to "OS_CRASH"
                    ApplicationExitInfo.REASON_CRASH_NATIVE -> DiagSeverity.CRASH to "OS_NATIVE_CRASH"
                    ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> DiagSeverity.ERROR to "OS_RESOURCE_KILL"
                    ApplicationExitInfo.REASON_LOW_MEMORY -> DiagSeverity.WARN to "OS_LOW_MEM_KILL"
                    ApplicationExitInfo.REASON_PERMISSION_CHANGE -> DiagSeverity.INFO to "OS_PERM_CHANGE"
                    ApplicationExitInfo.REASON_USER_REQUESTED -> DiagSeverity.INFO to "OS_USER_STOP"
                    else -> DiagSeverity.INFO to "OS_EXIT_${info.reason}"
                }

                val desc = info.description?.toString().orEmpty()
                val traceSnippet = if (info.reason == ApplicationExitInfo.REASON_ANR) {
                    runCatching {
                        info.traceInputStream?.bufferedReader()?.use { reader ->
                            reader.readText().take(2200)
                        }.orEmpty()
                    }.getOrDefault("")
                } else {
                    ""
                }

                recordSync(
                    context = context,
                    severity = sev,
                    tag = label,
                    message = "Process exit: $label${if (desc.isNotBlank()) " · $desc" else ""} (imp=${info.importance})",
                    detail = sanitize(traceSnippet),
                    overrideTimestampMs = info.timestamp
                )
            }
            if (maxTs > lastSeenTs) {
                prefs.edit().putLong(LAST_EXIT_KEY, maxTs).apply()
            }
        }
    }

    fun getEntries(context: Context): List<DiagEntry> {
        importHistoricalExitReasons(context)
        return synchronized(lock) {
            readEntriesLocked(context).sortedByDescending { it.timestampMs }
        }
    }

    fun countRecentIssues(context: Context): Pair<Int, Int> {
        val entries = getEntries(context)
        val crashes = entries.count { it.severity == DiagSeverity.CRASH }
        val errors = entries.count { it.severity == DiagSeverity.ERROR }
        return crashes to errors
    }

    fun clear(context: Context) {
        synchronized(lock) {
            runCatching { logFile(context).delete() }
        }
    }

    fun buildExportText(context: Context): String {
        val entries = getEntries(context)
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignoringBattery = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

        return buildString {
            appendLine("=== FocusGate Diagnostic Report ===")
            appendLine("App: v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT})")
            appendLine("Permissions:")
            appendLine("  Accessibility Guard: ${UsageDiscoveryManager.isAccessibilityEnabled(context)}")
            appendLine("  Usage Access: ${UsageDiscoveryManager.isUsageAccessGranted(context)}")
            appendLine("  Display Over Apps: ${UsageDiscoveryManager.canDrawOverlays(context)}")
            appendLine("  WRITE_SECURE_SETTINGS: ${UsageDiscoveryManager.hasWriteSecureSettings(context)}")
            appendLine("  Ignoring Battery Opt: $ignoringBattery")
            appendLine("Entries: ${entries.size}")
            appendLine()
            if (entries.isEmpty()) {
                appendLine("(No events or crashes recorded.)")
            } else {
                for (e in entries) {
                    appendLine("[${fmt.format(Date(e.timestampMs))}] ${e.severity.label} | ${e.tag}: ${e.message}")
                    if (e.detail.isNotBlank()) {
                        appendLine(e.detail.trim())
                        appendLine("---")
                    }
                }
            }
        }
    }

    private fun recordSync(
        context: Context,
        severity: DiagSeverity,
        tag: String,
        message: String,
        detail: String,
        overrideTimestampMs: Long = System.currentTimeMillis()
    ) {
        synchronized(lock) {
            runCatching {
                val list = readEntriesLocked(context).toMutableList()
                list.add(
                    DiagEntry(
                        timestampMs = overrideTimestampMs,
                        severity = severity,
                        tag = tag,
                        message = message.take(400),
                        detail = detail.take(2500)
                    )
                )
                val trimmed = if (list.size > MAX_ENTRIES) {
                    list.takeLast(MAX_ENTRIES)
                } else {
                    list
                }
                val arr = JSONArray()
                for (e in trimmed) {
                    arr.put(
                        JSONObject().apply {
                            put("ts", e.timestampMs)
                            put("sev", e.severity.name)
                            put("tag", e.tag)
                            put("msg", e.message)
                            if (e.detail.isNotBlank()) put("det", e.detail)
                        }
                    )
                }
                logFile(context).writeText(arr.toString())
            }
        }
    }

    private fun readEntriesLocked(context: Context): List<DiagEntry> {
        val file = logFile(context)
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val sev = runCatching { DiagSeverity.valueOf(obj.optString("sev")) }
                        .getOrDefault(DiagSeverity.INFO)
                    add(
                        DiagEntry(
                            timestampMs = obj.optLong("ts", 0L),
                            severity = sev,
                            tag = obj.optString("tag"),
                            message = obj.optString("msg"),
                            detail = obj.optString("det")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun logFile(context: Context): File = File(context.filesDir, FILE_NAME)

    private fun sanitize(input: String): String {
        return input
            .replace(Regex("AIza[0-9A-Za-z_-]{10,}"), "[REDACTED_KEY]")
            .replace(Regex("ghp_[0-9A-Za-z]{10,}"), "[REDACTED_TOKEN]")
            .replace(Regex("gho_[0-9A-Za-z]{10,}"), "[REDACTED_TOKEN]")
            .replace(Regex("sk-[0-9A-Za-z]{10,}"), "[REDACTED_KEY]")
            .replace(Regex("https?://\\S+"), "[URL_REDACTED]")
    }
}

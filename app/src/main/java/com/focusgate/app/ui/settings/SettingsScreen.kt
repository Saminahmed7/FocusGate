package com.focusgate.app.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.focusgate.app.BuildConfig
import com.focusgate.app.FocusGateApp
import com.focusgate.app.GatekeeperActivity
import com.focusgate.app.ai.GateRequestType
import com.focusgate.app.data.model.AiProvider
import com.focusgate.app.data.model.FocusRule
import com.focusgate.app.data.model.FocusSettings
import com.focusgate.app.data.model.PolicyStatus
import com.focusgate.app.data.model.StrictnessLevel
import com.focusgate.app.data.model.TargetType
import com.focusgate.app.data.usage.UsageDiscoveryManager
import com.focusgate.app.diag.DiagnosticsLogger
import com.focusgate.app.service.FocusGuardKeepAliveService
import com.focusgate.app.service.GatekeeperNotificationHelper
import com.focusgate.app.service.ServiceStateHolder
import com.focusgate.app.ui.components.FocusSectionHeader
import com.focusgate.app.ui.components.OutlinedActionButton
import com.focusgate.app.ui.components.TargetIcon
import com.focusgate.app.ui.theme.FocusColors
import com.focusgate.app.update.AppUpdater
import com.focusgate.app.update.DownloadResult
import com.focusgate.app.update.ReleaseInfo
import com.focusgate.app.update.UpdateCheckResult
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    app: FocusGateApp,
    rules: List<FocusRule>,
    settings: FocusSettings,
    requirePinIfSet: (() -> Unit) -> Unit,
    onSetupOrChangePin: () -> Unit,
    onRemovePin: () -> Unit,
    onRerunOnboarding: () -> Unit,
    onResetTodayUsage: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val previewOn by ServiceStateHolder.previewOverlayActive.collectAsState()
    var testResult by remember { mutableStateOf<String?>(null) }
    var testSuccess by remember { mutableStateOf<Boolean?>(null) }
    var isTesting by remember { mutableStateOf(false) }
    var extraBrowserDraft by remember { mutableStateOf("") }

    var isCheckingUpdate by remember { mutableStateOf(false) }
    var isDownloadingUpdate by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf(0f) }
    var availableRelease by remember { mutableStateOf<ReleaseInfo?>(null) }
    var downloadedApkFile by remember { mutableStateOf<File?>(null) }
    var updateStatusText by remember { mutableStateOf<String?>(null) }
    var updateStatusIsError by remember { mutableStateOf(false) }
    var showRepoConfig by remember { mutableStateOf(false) }
    var showBankingPicker by remember { mutableStateOf(false) }
    var showDiagnostics by remember { mutableStateOf(false) }
    val issueCounts = remember(showDiagnostics) { DiagnosticsLogger.countRecentIssues(context) }
    val clipboard = LocalClipboardManager.current

    val pm = remember { context.getSystemService(PowerManager::class.java) }
    val ignoringBattery = remember(pm) { pm?.isIgnoringBatteryOptimizations(context.packageName) ?: false }

    DisposableEffect(Unit) {
        onDispose { ServiceStateHolder.setPreviewOverlay(false) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(FocusColors.Background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Settings", style = MaterialTheme.typography.headlineMedium, color = FocusColors.TextPrimary)
            Text("Clock-adjacent timer, AI gatekeeper & anti-bypass controls", style = MaterialTheme.typography.bodyMedium, color = FocusColors.TextSecondary)
        }

        // Section 1: Top-Left Status Bar Timer
        item { FocusSectionHeader("Top-Left Clock Timer") }
        item {
            Surface(
                color = FocusColors.Surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, FocusColors.SurfaceBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToggleRow(
                        title = "Timer beside status-bar clock",
                        subtitle = "Shows remaining MM:SS right in the top-left blank area while inside a limited app or site.",
                        checked = settings.timerOverlayEnabled,
                        onCheckedChange = { enabled ->
                            app.preferences.update { it.copy(timerOverlayEnabled = enabled) }
                            ServiceStateHolder.refreshOverlayConfig()
                        }
                    )
                    ToggleRow(
                        title = "Live Preview beside clock",
                        subtitle = "Keep a sample 29:45 pill visible while calibrating position.",
                        checked = previewOn,
                        onCheckedChange = { ServiceStateHolder.setPreviewOverlay(it) }
                    )
                    SliderControl("Horizontal offset (X)", "${settings.timerOffsetXdp.toInt()} dp", settings.timerOffsetXdp, 0f..260f) { v ->
                        app.preferences.update { it.copy(timerOffsetXdp = v) }
                        ServiceStateHolder.refreshOverlayConfig()
                    }
                    SliderControl("Vertical offset (Y)", "${settings.timerOffsetYdp.toInt()} dp", settings.timerOffsetYdp, 0f..60f) { v ->
                        app.preferences.update { it.copy(timerOffsetYdp = v) }
                        ServiceStateHolder.refreshOverlayConfig()
                    }
                    SliderControl("Font size", "${settings.timerFontSizeSp.toInt()} sp", settings.timerFontSizeSp, 8f..17f) { v ->
                        app.preferences.update { it.copy(timerFontSizeSp = v) }
                        ServiceStateHolder.refreshOverlayConfig()
                    }
                    SliderControl("Opacity", "${(settings.timerOpacity * 100).toInt()}%", settings.timerOpacity, 0.4f..1f) { v ->
                        app.preferences.update { it.copy(timerOpacity = v) }
                        ServiceStateHolder.refreshOverlayConfig()
                    }
                    ToggleRow(
                        title = "Pill background & border",
                        subtitle = "Off renders crisp floating text with subtle shadow.",
                        checked = settings.timerShowBgPill,
                        onCheckedChange = { enabled ->
                            app.preferences.update { it.copy(timerShowBgPill = enabled) }
                            ServiceStateHolder.refreshOverlayConfig()
                        }
                    )
                    ToggleRow(
                        title = "Ongoing shade countdown",
                        subtitle = "Optional notification-bar countdown (off by default to keep the top-left area clean behind your timer).",
                        checked = settings.ongoingNotificationEnabled,
                        onCheckedChange = { enabled ->
                            app.preferences.update { it.copy(ongoingNotificationEnabled = enabled) }
                            if (!enabled) {
                                GatekeeperNotificationHelper.clearTimerNotification(context)
                            }
                        }
                    )
                }
            }
        }

        // Section 2: AI Gatekeeper
        item { FocusSectionHeader("AI Gatekeeper") }
        item {
            Surface(
                color = FocusColors.Surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, FocusColors.SurfaceBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Provider", style = MaterialTheme.typography.titleMedium, color = FocusColors.TextPrimary)
                    Text(
                        text = when (settings.aiProvider) {
                            AiProvider.LOCAL_ONLY -> "100% private: zero internet traffic, runs entirely on your phone with built-in reasoning rules."
                            AiProvider.GEMINI -> "Cloud AI: sends only the blocked app/site name, daily counts, and the excuse you type (with store=false). Note: Google's free tier may review prompts; use Offline or self-hosted Ollama for strict privacy."
                            AiProvider.OPENAI_COMPAT -> "Custom HTTPS API: point to any OpenAI-compatible provider (Groq, OpenRouter, etc.) using your own key."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (settings.aiProvider == AiProvider.LOCAL_ONLY) FocusColors.Emerald else FocusColors.TextSecondary
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        AiProvider.entries.forEach { provider ->
                            val selected = settings.aiProvider == provider
                            Surface(
                                color = if (selected) FocusColors.IndigoDim else FocusColors.SurfaceElevated,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, if (selected) FocusColors.Indigo else FocusColors.SurfaceBorder),
                                modifier = Modifier.clickable {
                                    app.preferences.update { it.copy(aiProvider = provider) }
                                    testResult = null
                                }
                            ) {
                                Text(
                                    provider.displayName,
                                    color = if (selected) FocusColors.Indigo else FocusColors.TextSecondary,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }

                    if (settings.aiProvider == AiProvider.GEMINI) {
                        OutlinedTextField(
                            value = settings.geminiApiKey,
                            onValueChange = { k -> app.preferences.update { it.copy(geminiApiKey = k) } },
                            label = { Text("Gemini API Key") },
                            placeholder = { Text("AIza...") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("Model presets", style = MaterialTheme.typography.labelSmall, color = FocusColors.TextMuted)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("gemini-3.5-flash-lite", "gemini-3.8-flash", "gemini-4-hydrogen").forEach { model ->
                                val selected = settings.geminiModel == model
                                Surface(
                                    color = if (selected) FocusColors.SkyDim else FocusColors.SurfaceElevated,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, if (selected) FocusColors.Sky else FocusColors.SurfaceBorder),
                                    modifier = Modifier.clickable { app.preferences.update { it.copy(geminiModel = model) } }
                                ) {
                                    Text(
                                        model,
                                        color = if (selected) FocusColors.Sky else FocusColors.TextSecondary,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = settings.geminiModel,
                            onValueChange = { m -> app.preferences.update { it.copy(geminiModel = m) } },
                            label = { Text("Gemini model ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else if (settings.aiProvider == AiProvider.OPENAI_COMPAT) {
                        OutlinedTextField(
                            value = settings.openAiBaseUrl,
                            onValueChange = { u -> app.preferences.update { it.copy(openAiBaseUrl = u) } },
                            label = { Text("Base URL") },
                            placeholder = { Text("https://api.groq.com/openai/v1") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = settings.openAiApiKey,
                            onValueChange = { k -> app.preferences.update { it.copy(openAiApiKey = k) } },
                            label = { Text("API Key") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = settings.openAiModel,
                            onValueChange = { m -> app.preferences.update { it.copy(openAiModel = m) } },
                            label = { Text("Model name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Button(
                        onClick = {
                            isTesting = true
                            testResult = null
                            scope.launch {
                                val res = app.aiEngine.testConnection()
                                testSuccess = res.success
                                testResult = res.message
                                isTesting = false
                            }
                        },
                        enabled = !isTesting,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = FocusColors.Indigo)
                    ) {
                        Text(if (isTesting) "Testing…" else "Test AI Connection", color = Color(0xFF0A0D24))
                    }
                    testResult?.let {
                        Text(
                            it,
                            color = if (testSuccess == true) FocusColors.Emerald else FocusColors.Coral,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }

                    Spacer(Modifier.height(4.dp))
                    Text("Strictness", style = MaterialTheme.typography.titleMedium, color = FocusColors.TextPrimary)
                    StrictnessLevel.entries.forEach { level ->
                        val selected = settings.strictness == level
                        Surface(
                            color = if (selected) FocusColors.IndigoDim else FocusColors.SurfaceElevated,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (selected) FocusColors.Indigo else FocusColors.SurfaceBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (level.ordinal < settings.strictness.ordinal) {
                                        // Loosening strictness requires convincing the AI Gatekeeper!
                                        GatekeeperActivity.launchRuleChange(
                                            context = context,
                                            requestType = GateRequestType.LOOSEN_STRICTNESS,
                                            targetId = "settings",
                                            changeLabel = "Loosen AI strictness from ${settings.strictness.displayName} to ${level.displayName}",
                                            requestedString = level.name
                                        )
                                    } else {
                                        app.preferences.update { it.copy(strictness = level) }
                                    }
                                }
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(level.displayName, color = if (selected) FocusColors.Indigo else FocusColors.TextPrimary, style = MaterialTheme.typography.labelLarge)
                                Text(level.shortHint, color = FocusColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    var draftMaxPass by remember(settings.maxPassMinutes) { mutableStateOf(settings.maxPassMinutes.toFloat()) }
                    SliderControl(
                        label = "Max AI-granted pass",
                        valueLabel = "${draftMaxPass.toInt()} min",
                        value = draftMaxPass,
                        range = 5f..30f,
                        onChange = { draftMaxPass = it },
                        onChangeFinished = {
                            val chosen = draftMaxPass.toInt().coerceIn(5, 30)
                            if (chosen > settings.maxPassMinutes) {
                                GatekeeperActivity.launchRuleChange(
                                    context = context,
                                    requestType = GateRequestType.INCREASE_MAX_PASS,
                                    targetId = "settings",
                                    changeLabel = "Increase max AI pass from ${settings.maxPassMinutes}m to ${chosen}m",
                                    requestedMinutes = chosen
                                )
                                draftMaxPass = settings.maxPassMinutes.toFloat()
                            } else {
                                app.preferences.update { it.copy(maxPassMinutes = chosen) }
                            }
                        }
                    )
                    var draftCooldown by remember(settings.cooldownMinutes) { mutableStateOf(settings.cooldownMinutes.toFloat()) }
                    SliderControl(
                        label = "Denial cooldown",
                        valueLabel = "${draftCooldown.toInt()} min",
                        value = draftCooldown,
                        range = 1f..30f,
                        onChange = { draftCooldown = it },
                        onChangeFinished = {
                            val chosen = draftCooldown.toInt().coerceIn(1, 30)
                            if (chosen < settings.cooldownMinutes) {
                                GatekeeperActivity.launchRuleChange(
                                    context = context,
                                    requestType = GateRequestType.DECREASE_COOLDOWN,
                                    targetId = "settings",
                                    changeLabel = "Shorten denial cooldown from ${settings.cooldownMinutes}m to ${chosen}m",
                                    requestedMinutes = chosen
                                )
                                draftCooldown = settings.cooldownMinutes.toFloat()
                            } else {
                                app.preferences.update { it.copy(cooldownMinutes = chosen) }
                            }
                        }
                    )
                }
            }
        }

        // Section 3: Protection & Browsers
        item { FocusSectionHeader("Protection & Browsers") }
        item {
            Surface(
                color = FocusColors.Surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, FocusColors.SurfaceBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Settings PIN Lock", color = FocusColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (settings.isPinEnabled) "Active — protects limits & strictness from impulsive edits." else "Optional PIN to prevent changing limits in a weak moment.",
                                color = FocusColors.TextSecondary,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        if (settings.isPinEnabled) {
                            OutlinedActionButton("Remove", onRemovePin, accent = FocusColors.Coral)
                        } else {
                            OutlinedActionButton("Set PIN", onSetupOrChangePin, accent = FocusColors.Emerald)
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            runCatching {
                                val intent = Intent(
                                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    Uri.parse("package:${context.packageName}")
                                )
                                context.startActivity(intent)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (ignoringBattery) FocusColors.Emerald.copy(alpha = 0.4f) else FocusColors.Amber.copy(alpha = 0.45f))
                    ) {
                        Text(
                            if (ignoringBattery) "Battery Optimization Disabled (Good)" else "Exempt from Battery Optimization",
                            color = if (ignoringBattery) FocusColors.Emerald else FocusColors.Amber
                        )
                    }
                    ToggleRow(
                        title = "Keep-alive background service",
                        subtitle = "Keeps FocusGate alive if swiped from Recents and powers Bank-Safe Mode (app limits via UsageStats when Accessibility is off).",
                        checked = settings.keepAliveServiceEnabled,
                        onCheckedChange = { enabled ->
                            app.preferences.update { it.copy(keepAliveServiceEnabled = enabled) }
                            if (enabled) {
                                FocusGuardKeepAliveService.startIfEnabled(context)
                            } else {
                                FocusGuardKeepAliveService.stop(context)
                            }
                        }
                    )
                    val a11yRunning by ServiceStateHolder.isAccessibilityRunning.collectAsState()
                    val a11yOn = a11yRunning || UsageDiscoveryManager.isAccessibilityEnabled(context)
                    val overlayOk = UsageDiscoveryManager.canDrawOverlays(context)
                    OutlinedButton(
                        onClick = {
                            if (a11yOn) {
                                val paused = ServiceStateHolder.pauseAccessibilityForBanking()
                                FocusGuardKeepAliveService.startIfEnabled(context)
                                if (paused) {
                                    android.widget.Toast.makeText(
                                        context,
                                        "Bank-Safe Mode ON · banking works, app limits stay active",
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                }
                            } else {
                                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (a11yOn) FocusColors.Amber.copy(alpha = 0.5f) else FocusColors.Emerald.copy(alpha = 0.5f))
                    ) {
                        Text(
                            if (a11yOn) "Pause Accessibility for Banking" else "Re-enable Full Guard (Accessibility)",
                            color = if (a11yOn) FocusColors.Amber else FocusColors.Emerald
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            val openedMiui = runCatching {
                                val miuiIntent = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
                                    setClassName(
                                        "com.miui.securitycenter",
                                        "com.miui.permcenter.permissions.PermissionsEditorActivity"
                                    )
                                    putExtra("extra_pkgname", context.packageName)
                                }
                                context.startActivity(miuiIntent)
                                true
                            }.getOrDefault(false)
                            if (!openedMiui) {
                                runCatching {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                    )
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, FocusColors.Indigo.copy(alpha = 0.45f))
                    ) {
                        Text(
                            "Allow Background Pop-ups (Xiaomi / MIUI / HyperOS)",
                            color = FocusColors.Indigo
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                                context.startActivity(intent)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (overlayOk) FocusColors.Emerald.copy(alpha = 0.4f) else FocusColors.Sky.copy(alpha = 0.45f))
                    ) {
                        Text(
                            if (overlayOk) "Display Over Other Apps Enabled (Bank-Safe)" else "Enable Display Over Apps (for Bank-Safe Mode)",
                            color = if (overlayOk) FocusColors.Emerald else FocusColors.Sky
                        )
                    }
                    val hasSecureSettings = UsageDiscoveryManager.hasWriteSecureSettings(context)
                    ToggleRow(
                        title = "Auto-pause Accessibility for banking apps",
                        subtitle = "Genuinely turns Accessibility OFF when you open selected bank apps (keeps Brave Secure DNS + other VPNs working!) and auto-resumes right after you exit.",
                        checked = settings.autoPauseForBanking,
                        onCheckedChange = { enabled ->
                            app.preferences.update { it.copy(autoPauseForBanking = enabled) }
                        }
                    )
                    OutlinedButton(
                        onClick = { showBankingPicker = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, FocusColors.Emerald.copy(alpha = 0.45f))
                    ) {
                        Text(
                            "Select Banking Apps (${settings.bankingPackages.size} selected)",
                            color = FocusColors.Emerald
                        )
                    }
                    Surface(
                        color = if (hasSecureSettings) FocusColors.EmeraldDim else FocusColors.AmberDim,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(
                            1.dp,
                            if (hasSecureSettings) FocusColors.Emerald.copy(alpha = 0.4f) else FocusColors.Amber.copy(alpha = 0.4f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = if (hasSecureSettings) {
                                    "Auto-Resume ACTIVE · Full Guard turns back on automatically when you exit your bank app."
                                } else {
                                    "Optional 1-time ADB command for automatic re-enable (otherwise you get a 1-tap reminder notification after banking):"
                                },
                                color = if (hasSecureSettings) FocusColors.Emerald else FocusColors.Amber,
                                style = MaterialTheme.typography.labelSmall
                            )
                            if (!hasSecureSettings) {
                                val cmd = "adb shell pm grant com.focusgate.app android.permission.WRITE_SECURE_SETTINGS"
                                Text(
                                    text = cmd,
                                    color = FocusColors.TextPrimary,
                                    style = MaterialTheme.typography.labelSmall
                                )
                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(cmd))
                                        android.widget.Toast.makeText(context, "Copied ADB command", android.widget.Toast.LENGTH_SHORT).show()
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, FocusColors.Amber.copy(alpha = 0.5f))
                                ) {
                                    Text("Copy Command", color = FocusColors.Amber, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }

                    Text(
                        text = "Tip: If an ultra-fast bank catches Accessibility on the very first splash frame, reopen it once after the instant pause or use the \"FocusGate\" Quick Settings tile. Limited apps can't be added to Banking Apps.",
                        style = MaterialTheme.typography.labelSmall,
                        color = FocusColors.TextMuted
                    )
                    OutlinedButton(
                        onClick = {
                            runCatching {
                                val intent = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                    putExtra(Settings.EXTRA_CHANNEL_ID, GatekeeperNotificationHelper.CHANNEL_KEEPALIVE)
                                }
                                context.startActivity(intent)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, FocusColors.Sky.copy(alpha = 0.45f))
                    ) {
                        Text(
                            "Hide \"FocusGate Guard active\" notification",
                            color = FocusColors.Sky
                        )
                    }
                    Text(
                        text = "Tip: Turning off just the \"Background Guard Status\" channel hides the pill completely while keeping swipe-away protection active. On Xiaomi/HyperOS, OPPO/Realme, OnePlus, or Vivo, also lock FocusGate in Recents and enable Autostart.",
                        style = MaterialTheme.typography.labelSmall,
                        color = FocusColors.TextMuted
                    )

                    Text("Extra browser package names (optional)", style = MaterialTheme.typography.labelSmall, color = FocusColors.TextMuted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = extraBrowserDraft,
                            onValueChange = { extraBrowserDraft = it },
                            placeholder = { Text("com.example.browser") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val pkg = extraBrowserDraft.trim()
                                if (pkg.contains(".")) {
                                    app.preferences.update { it.copy(extraBrowserPackages = it.extraBrowserPackages + pkg) }
                                    ServiceStateHolder.notifyRulesChanged(refreshBrowsers = true)
                                    extraBrowserDraft = ""
                                }
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Add")
                        }
                    }
                    if (settings.extraBrowserPackages.isNotEmpty()) {
                        Text(
                            "Added: ${settings.extraBrowserPackages.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = FocusColors.TextSecondary
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedActionButton(
                            text = "Re-run Setup Wizard",
                            onClick = onRerunOnboarding,
                            modifier = Modifier.weight(1f),
                            accent = FocusColors.Sky
                        )
                        OutlinedActionButton(
                            text = "Reset Today",
                            onClick = onResetTodayUsage,
                            modifier = Modifier.weight(1f),
                            accent = FocusColors.Coral
                        )
                    }
                }
            }
        }

        // Section 4: App Updates (GitHub Releases)
        item { FocusSectionHeader("App Updates (GitHub)") }
        item {
            Surface(
                color = FocusColors.Surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, FocusColors.SurfaceBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "FocusGate v${BuildConfig.VERSION_NAME}",
                                color = FocusColors.TextPrimary,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                "Source: ${settings.updateRepo}",
                                color = FocusColors.TextMuted,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        Text(
                            text = if (showRepoConfig) "Hide repo" else "Configure",
                            color = FocusColors.Sky,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.clickable { showRepoConfig = !showRepoConfig }
                        )
                    }

                    if (showRepoConfig) {
                        OutlinedTextField(
                            value = settings.updateRepo,
                            onValueChange = { r -> app.preferences.update { it.copy(updateRepo = r) } },
                            label = { Text("GitHub repo (owner/repo)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = settings.updateGithubToken,
                            onValueChange = { t -> app.preferences.update { it.copy(updateGithubToken = t) } },
                            label = { Text("GitHub token (only if repo is private)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Button(
                        onClick = {
                            isCheckingUpdate = true
                            availableRelease = null
                            downloadedApkFile = null
                            updateStatusText = null
                            updateStatusIsError = false
                            scope.launch {
                                when (val res = AppUpdater.checkForUpdate(settings.updateRepo, settings.updateGithubToken)) {
                                    is UpdateCheckResult.UpToDate -> {
                                        updateStatusText = "You're up to date (v${res.currentVersion})."
                                        updateStatusIsError = false
                                    }
                                    is UpdateCheckResult.Available -> {
                                        availableRelease = res.release
                                        val sizeMb = "%.1f".format(res.release.apkSizeBytes / (1024.0 * 1024.0))
                                        updateStatusText = "Update ${res.release.versionTag} available ($sizeMb MB)."
                                        updateStatusIsError = false
                                    }
                                    is UpdateCheckResult.Error -> {
                                        updateStatusText = res.message
                                        updateStatusIsError = true
                                    }
                                }
                                isCheckingUpdate = false
                            }
                        },
                        enabled = !isCheckingUpdate && !isDownloadingUpdate,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = FocusColors.Sky)
                    ) {
                        Text(
                            text = if (isCheckingUpdate) "Checking GitHub…" else "Check for Updates",
                            color = Color(0xFF041C2B)
                        )
                    }

                    updateStatusText?.let { msg ->
                        Text(
                            text = msg,
                            color = if (updateStatusIsError) FocusColors.Coral else FocusColors.Emerald,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }

                    availableRelease?.let { release ->
                        Surface(
                            color = FocusColors.SurfaceElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, FocusColors.Sky.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = release.releaseNotes,
                                    color = FocusColors.TextSecondary,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                if (isDownloadingUpdate) {
                                    LinearProgressIndicator(
                                        progress = { downloadProgress },
                                        modifier = Modifier.fillMaxWidth(),
                                        color = FocusColors.Emerald,
                                        trackColor = FocusColors.Surface
                                    )
                                    Text(
                                        text = "Downloading… ${(downloadProgress * 100).toInt()}%",
                                        color = FocusColors.TextMuted,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                } else {
                                    Button(
                                        onClick = {
                                            val readyFile = downloadedApkFile
                                            if (readyFile != null && readyFile.exists()) {
                                                if (!AppUpdater.canInstallPackages(context)) {
                                                    updateStatusText = "Enable 'Allow from this source', then tap Install Update again."
                                                    updateStatusIsError = false
                                                    AppUpdater.openInstallUnknownAppsSettings(context)
                                                } else {
                                                    AppUpdater.launchApkInstaller(context, readyFile)
                                                }
                                                return@Button
                                            }
                                            isDownloadingUpdate = true
                                            downloadProgress = 0f
                                            updateStatusText = null
                                            scope.launch {
                                                when (val dl = AppUpdater.downloadApk(
                                                    context = context,
                                                    release = release,
                                                    githubToken = settings.updateGithubToken,
                                                    onProgress = { pct -> downloadProgress = pct }
                                                )) {
                                                    is DownloadResult.Success -> {
                                                        downloadedApkFile = dl.apkFile
                                                        if (!AppUpdater.canInstallPackages(context)) {
                                                            updateStatusText = "Downloaded! Enable 'Allow from this source', then tap Install Update."
                                                            updateStatusIsError = false
                                                            AppUpdater.openInstallUnknownAppsSettings(context)
                                                        } else {
                                                            updateStatusText = "Ready — opening Android installer…"
                                                            updateStatusIsError = false
                                                            AppUpdater.launchApkInstaller(context, dl.apkFile)
                                                        }
                                                    }
                                                    is DownloadResult.Error -> {
                                                        updateStatusText = dl.message
                                                        updateStatusIsError = true
                                                    }
                                                }
                                                isDownloadingUpdate = false
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = FocusColors.Emerald)
                                    ) {
                                        Text(
                                            text = if (downloadedApkFile != null) "Install Update" else "Download & Install ${release.versionTag}",
                                            color = Color(0xFF042218)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Section 5: Diagnostics & Crash Reports
        item { FocusSectionHeader("Diagnostics") }
        item {
            val (crashes, errors) = issueCounts
            Surface(
                color = FocusColors.Surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(
                    1.dp,
                    when {
                        crashes > 0 -> FocusColors.Coral.copy(alpha = 0.45f)
                        errors > 0 -> FocusColors.Amber.copy(alpha = 0.45f)
                        else -> FocusColors.SurfaceBorder
                    }
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = when {
                            crashes > 0 -> "$crashes crash/ANR report(s) recorded"
                            errors > 0 -> "$errors failure/warning event(s) recorded"
                            else -> "No crashes or ANRs recorded"
                        },
                        color = when {
                            crashes > 0 -> FocusColors.Coral
                            errors > 0 -> FocusColors.Amber
                            else -> FocusColors.Emerald
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Automatically captures crashes, OS ANR traces, overlay failures, AI timeouts, and banking pause/resume events locally on your phone (zero data uploaded; keys, chats & URLs redacted).",
                        color = FocusColors.TextSecondary,
                        style = MaterialTheme.typography.labelSmall
                    )
                    OutlinedButton(
                        onClick = { showDiagnostics = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, FocusColors.Indigo.copy(alpha = 0.5f))
                    ) {
                        Text("View & Share Crash Report", color = FocusColors.Indigo)
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showDiagnostics) {
        DiagnosticsDialog(onDismiss = { showDiagnostics = false })
    }

    if (showBankingPicker) {
        BankingAppsPickerDialog(
            appRules = rules.filter { it.type == TargetType.APP && it.status != PolicyStatus.LIMITED }
                .sortedBy { it.displayName.lowercase() },
            selectedPackages = settings.bankingPackages,
            onDismiss = { showBankingPicker = false },
            onSave = { picked ->
                app.preferences.update { it.copy(bankingPackages = picked) }
                // Ensure selected banking apps stay Essential (never limited)
                scope.launch {
                    picked.forEach { pkg ->
                        val rule = app.repository.getRuleById(FocusRule.appId(pkg))
                        if (rule != null && rule.status == PolicyStatus.UNREVIEWED) {
                            app.repository.setRulePolicy(rule.id, PolicyStatus.ESSENTIAL, 0)
                        }
                    }
                    ServiceStateHolder.notifyRulesChanged()
                }
                showBankingPicker = false
            }
        )
    }
}

@Composable
private fun BankingAppsPickerDialog(
    appRules: List<FocusRule>,
    selectedPackages: Set<String>,
    onDismiss: () -> Unit,
    onSave: (Set<String>) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf(selectedPackages) }
    val filtered = remember(appRules, search) {
        if (search.isBlank()) appRules
        else appRules.filter {
            it.displayName.contains(search, ignoreCase = true) ||
                it.identifier.contains(search, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FocusColors.Surface,
        title = { Text("Select Banking Apps", color = FocusColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "FocusGate turns Accessibility completely OFF while these apps are open, and restores it afterward. Limited apps are hidden to prevent loopholes.",
                    style = MaterialTheme.typography.labelSmall,
                    color = FocusColors.TextSecondary
                )
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Search apps (e.g. bKash, Nagad, Bank)…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(filtered.size) { idx ->
                        val rule = filtered[idx]
                        val checked = rule.identifier in draft
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    draft = if (checked) draft - rule.identifier else draft + rule.identifier
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TargetIcon(rule.identifier, rule.displayName, TargetType.APP, size = 32.dp)
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 10.dp)
                            ) {
                                Text(rule.displayName, color = FocusColors.TextPrimary, style = MaterialTheme.typography.bodyMedium)
                                Text(rule.identifier, color = FocusColors.TextMuted, style = MaterialTheme.typography.labelSmall)
                            }
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { isOn ->
                                    draft = if (isOn) draft + rule.identifier else draft - rule.identifier
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(draft) },
                colors = ButtonDefaults.buttonColors(containerColor = FocusColors.Emerald)
            ) {
                Text("Save (${draft.size})", color = Color(0xFF042218))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = FocusColors.TextSecondary)
            }
        }
    )
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = FocusColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, color = FocusColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SliderControl(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChangeFinished: (() -> Unit)? = null,
    onChange: (Float) -> Unit
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = FocusColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
            Text(valueLabel, color = FocusColors.Emerald, style = MaterialTheme.typography.labelLarge)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            onValueChangeFinished = onChangeFinished,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = FocusColors.Emerald,
                activeTrackColor = FocusColors.Emerald,
                inactiveTrackColor = FocusColors.SurfaceElevated
            )
        )
    }
}

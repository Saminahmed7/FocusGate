package com.focusgate.app.ui.onboarding

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.focusgate.app.FocusGateApp
import com.focusgate.app.GatekeeperActivity
import com.focusgate.app.ai.GateRequestType
import com.focusgate.app.data.model.AiProvider
import com.focusgate.app.data.model.FocusRule
import com.focusgate.app.data.model.FocusSettings
import com.focusgate.app.data.model.PolicyStatus
import com.focusgate.app.data.model.StrictnessLevel
import com.focusgate.app.data.model.TargetType
import com.focusgate.app.data.usage.DomainNormalizer
import com.focusgate.app.data.usage.UsageDiscoveryManager
import com.focusgate.app.service.ServiceStateHolder
import com.focusgate.app.ui.components.FormatUtils
import com.focusgate.app.ui.components.LimitPickerDialog
import com.focusgate.app.ui.components.TargetIcon
import com.focusgate.app.ui.theme.FocusColors
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(
    app: FocusGateApp,
    rules: List<FocusRule>,
    settings: FocusSettings,
    onFinish: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var step by remember { mutableIntStateOf(0) }
    val totalSteps = 5

    var usageGranted by remember { mutableStateOf(UsageDiscoveryManager.isUsageAccessGranted(context)) }
    var a11yGranted by remember { mutableStateOf(UsageDiscoveryManager.isAccessibilityEnabled(context)) }
    var notifGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notifGranted = it
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                usageGranted = UsageDiscoveryManager.isUsageAccessGranted(context)
                a11yGranted = UsageDiscoveryManager.isAccessibilityEnabled(context)
                if (usageGranted) {
                    scope.launch { app.repository.syncDiscoveredApps() }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            ServiceStateHolder.setPreviewOverlay(false)
        }
    }

    // Toggle live status-bar timer preview automatically on Step 3 (position timer)
    LaunchedEffect(step) {
        if (step == 1) {
            app.repository.syncDiscoveredApps()
        }
        ServiceStateHolder.setPreviewOverlay(step == 3)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FocusColors.Background)
            .statusBarsPadding()
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        // Step progress
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "FocusGate Setup",
                style = MaterialTheme.typography.titleMedium,
                color = FocusColors.Emerald
            )
            Text(
                text = "Step ${step + 1} of $totalSteps",
                style = MaterialTheme.typography.labelSmall,
                color = FocusColors.TextMuted
            )
        }
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { (step + 1).toFloat() / totalSteps },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CircleShape),
            color = FocusColors.Emerald,
            trackColor = FocusColors.SurfaceElevated
        )
        Spacer(Modifier.height(18.dp))

        Box(modifier = Modifier.weight(1f)) {
            when (step) {
                0 -> PermissionsStep(
                    usageGranted = usageGranted,
                    a11yGranted = a11yGranted,
                    notifGranted = notifGranted,
                    onOpenUsage = {
                        context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    },
                    onOpenA11y = {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    onRequestNotif = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                )

                1 -> ClassifyAppsStep(
                    app = app,
                    appRules = rules.filter { it.type == TargetType.APP }
                        .sortedByDescending { it.discoveredTotalMs }
                        .take(30)
                )

                2 -> BrowserSitesStep(
                    app = app,
                    siteRules = rules.filter { it.type == TargetType.WEBSITE }
                        .sortedBy { it.displayName }
                )

                3 -> TimerCalibrationStep(
                    app = app,
                    settings = settings,
                    a11yGranted = a11yGranted
                )

                4 -> AiSetupStep(
                    app = app,
                    settings = settings
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (step > 0) {
                OutlinedButton(
                    onClick = { step-- },
                    modifier = Modifier.weight(0.38f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, FocusColors.SurfaceBorder)
                ) {
                    Text("Back", color = FocusColors.TextSecondary)
                }
            }
            Button(
                onClick = {
                    if (step < totalSteps - 1) {
                        step++
                    } else {
                        ServiceStateHolder.setPreviewOverlay(false)
                        app.preferences.update { it.copy(onboardingComplete = true) }
                        ServiceStateHolder.notifyRulesChanged()
                        onFinish()
                    }
                },
                modifier = Modifier.weight(if (step > 0) 0.62f else 1f),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = FocusColors.Emerald)
            ) {
                Text(
                    text = if (step < totalSteps - 1) "Continue" else "Start Focusing",
                    color = Color(0xFF042218),
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun PermissionsStep(
    usageGranted: Boolean,
    a11yGranted: Boolean,
    notifGranted: Boolean,
    onOpenUsage: () -> Unit,
    onOpenA11y: () -> Unit,
    onRequestNotif: () -> Unit
) {
    Column {
        Text("Take back your attention", style = MaterialTheme.typography.headlineLarge, color = FocusColors.TextPrimary)
        Spacer(Modifier.height(6.dp))
        Text(
            "FocusGate sees what eats your time, asks what's essential, pauses only wasted apps and browser sites, puts a live timer right beside your clock, and makes you convince an AI before unlocking extra time.",
            style = MaterialTheme.typography.bodyMedium,
            color = FocusColors.TextSecondary
        )
        Spacer(Modifier.height(20.dp))

        PermissionCard(
            icon = Icons.Rounded.BarChart,
            title = "Usage Access",
            description = "Reads your last 7 days of app usage locally so we can ask which apps are essential.",
            granted = usageGranted,
            buttonLabel = "Enable Usage",
            onClick = onOpenUsage
        )
        Spacer(Modifier.height(12.dp))
        PermissionCard(
            icon = Icons.Rounded.AccessibilityNew,
            title = "Accessibility Guard",
            description = "Needed to block individual browser sites (like reddit.com) without closing your browser, and to draw the live timer beside your top-left clock.",
            granted = a11yGranted,
            buttonLabel = "Enable Service",
            onClick = onOpenA11y
        )
        Spacer(Modifier.height(12.dp))
        PermissionCard(
            icon = Icons.Rounded.Notifications,
            title = "Countdown Notification (optional)",
            description = "Shows a subtle live countdown in your notification shade when inside a limited app or site.",
            granted = notifGranted,
            buttonLabel = "Allow",
            onClick = onRequestNotif
        )
    }
}

@Composable
private fun PermissionCard(
    icon: ImageVector,
    title: String,
    description: String,
    granted: Boolean,
    buttonLabel: String,
    onClick: () -> Unit
) {
    Surface(
        color = FocusColors.Surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            1.dp,
            if (granted) FocusColors.Emerald.copy(alpha = 0.5f) else FocusColors.SurfaceBorder
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (granted) FocusColors.EmeraldDim else FocusColors.SurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
                    contentDescription = null,
                    tint = if (granted) FocusColors.Emerald else FocusColors.Sky
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = FocusColors.TextPrimary)
                Spacer(Modifier.height(2.dp))
                Text(description, style = MaterialTheme.typography.bodyMedium, color = FocusColors.TextSecondary)
                if (!granted) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        onClick = onClick,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)
                    ) {
                        Text("$buttonLabel →", color = FocusColors.Emerald, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun ClassifyAppsStep(
    app: FocusGateApp,
    appRules: List<FocusRule>
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var editingRule by remember { mutableStateOf<FocusRule?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        Text("Which apps are essential?", style = MaterialTheme.typography.headlineMedium, color = FocusColors.TextPrimary)
        Spacer(Modifier.height(4.dp))
        Text(
            "Ranked by your recent phone usage. Essential apps stay completely unrestricted; Limited apps get a daily timer + AI Gatekeeper.",
            style = MaterialTheme.typography.bodyMedium,
            color = FocusColors.TextSecondary
        )
        Spacer(Modifier.height(12.dp))

        if (appRules.isEmpty()) {
            Surface(
                color = FocusColors.Surface,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "Enable Usage Access in Step 1 to automatically detect your most-used apps. You can also configure apps anytime in the Rules tab.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = FocusColors.TextSecondary,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(appRules, key = { it.id }) { rule ->
                    val avgMin = ((rule.discoveredTotalMs / 7L) / 60_000L).toInt()
                    Surface(
                        color = FocusColors.Surface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, FocusColors.SurfaceBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TargetIcon(rule.identifier, rule.displayName, rule.type, size = 38.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rule.displayName, style = MaterialTheme.typography.titleMedium, color = FocusColors.TextPrimary)
                                Text(
                                    text = if (avgMin > 0) "Avg ${avgMin}m/day" else "Installed app",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = FocusColors.TextMuted
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                PolicyChip(
                                    label = "Essential",
                                    selected = rule.status == PolicyStatus.ESSENTIAL,
                                    selectedColor = FocusColors.Emerald,
                                    onClick = {
                                        if (rule.status == PolicyStatus.LIMITED) {
                                            GatekeeperActivity.launchRuleChange(
                                                context = context,
                                                requestType = GateRequestType.MAKE_ESSENTIAL,
                                                targetId = rule.id,
                                                changeLabel = "Make ${rule.displayName} unlimited (Essential)"
                                            )
                                        } else {
                                            scope.launch {
                                                app.repository.setRulePolicy(rule.id, PolicyStatus.ESSENTIAL, 0)
                                                ServiceStateHolder.notifyRulesChanged()
                                            }
                                        }
                                    }
                                )
                                PolicyChip(
                                    label = if (rule.status == PolicyStatus.LIMITED) "${rule.dailyLimitMinutes}m" else "Limit",
                                    selected = rule.status == PolicyStatus.LIMITED,
                                    selectedColor = FocusColors.Amber,
                                    onClick = {
                                        editingRule = rule
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    editingRule?.let { target ->
        val lockedCurrent = if (target.status == PolicyStatus.LIMITED) target.dailyLimitMinutes else null
        LimitPickerDialog(
            title = "Daily limit for ${target.displayName}",
            initialMinutes = if (target.dailyLimitMinutes > 0) target.dailyLimitMinutes else 30,
            lockedCurrentMinutes = lockedCurrent,
            onDismiss = { editingRule = null },
            onConfirm = { mins ->
                editingRule = null
                if (lockedCurrent != null && mins > lockedCurrent) {
                    GatekeeperActivity.launchRuleChange(
                        context = context,
                        requestType = GateRequestType.INCREASE_LIMIT,
                        targetId = target.id,
                        changeLabel = "Raise ${target.displayName} from ${lockedCurrent}m to ${mins}m/day",
                        requestedMinutes = mins
                    )
                } else {
                    scope.launch {
                        app.repository.setRulePolicy(target.id, PolicyStatus.LIMITED, mins)
                        ServiceStateHolder.notifyRulesChanged()
                    }
                }
            }
        )
    }
}

@Composable
private fun BrowserSitesStep(
    app: FocusGateApp,
    siteRules: List<FocusRule>
) {
    val scope = rememberCoroutineScope()
    var newDomain by remember { mutableStateOf("") }
    var editingRule by remember { mutableStateOf<FocusRule?>(null) }
    val context = LocalContext.current

    Column(modifier = Modifier.fillMaxSize()) {
        Text("Block sites, keep your browser", style = MaterialTheme.typography.headlineMedium, color = FocusColors.TextPrimary)
        Spacer(Modifier.height(4.dp))
        Text(
            "When a site's daily time runs out, FocusGate pauses only that tab — switching to Docs, Wikipedia, or another tab keeps working normally.",
            style = MaterialTheme.typography.bodyMedium,
            color = FocusColors.TextSecondary
        )
        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = newDomain,
                onValueChange = { newDomain = it },
                placeholder = { Text("e.g. reddit.com or x.com") },
                singleLine = true,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp)
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = {
                    val norm = DomainNormalizer.normalize(newDomain)
                    if (norm != null) {
                        val existing = siteRules.firstOrNull { it.identifier == norm }
                        if (existing != null && existing.status == PolicyStatus.LIMITED && 30 > existing.dailyLimitMinutes) {
                            GatekeeperActivity.launchRuleChange(
                                context = context,
                                requestType = GateRequestType.INCREASE_LIMIT,
                                targetId = existing.id,
                                changeLabel = "Raise ${existing.displayName} from ${existing.dailyLimitMinutes}m to 30m/day",
                                requestedMinutes = 30
                            )
                        } else {
                            scope.launch {
                                app.repository.addOrUpdateWebsiteRule(norm, null, PolicyStatus.LIMITED, 30)
                                ServiceStateHolder.notifyRulesChanged()
                            }
                        }
                        newDomain = ""
                    }
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = FocusColors.Sky)
            ) {
                Icon(Icons.Rounded.Add, null, tint = Color(0xFF041C2B))
            }
        }
        Spacer(Modifier.height(12.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(siteRules, key = { it.id }) { rule ->
                val isLimited = rule.status == PolicyStatus.LIMITED
                Surface(
                    color = FocusColors.Surface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(
                        1.dp,
                        if (isLimited) FocusColors.Amber.copy(alpha = 0.45f) else FocusColors.SurfaceBorder
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TargetIcon(rule.identifier, rule.displayName, TargetType.WEBSITE, size = 36.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rule.displayName, style = MaterialTheme.typography.titleMedium, color = FocusColors.TextPrimary)
                            Text(rule.identifier, style = MaterialTheme.typography.labelSmall, color = FocusColors.TextMuted)
                        }
                        PolicyChip(
                            label = if (isLimited) "${rule.dailyLimitMinutes}m/day" else "Limit",
                            selected = isLimited,
                            selectedColor = FocusColors.Amber,
                            onClick = {
                                if (isLimited) {
                                    editingRule = rule
                                } else {
                                    scope.launch {
                                        app.repository.setRulePolicy(rule.id, PolicyStatus.LIMITED, rule.dailyLimitMinutes.coerceAtLeast(15))
                                        ServiceStateHolder.notifyRulesChanged()
                                    }
                                }
                            }
                        )
                        if (isLimited) {
                            Spacer(Modifier.width(6.dp))
                            PolicyChip(
                                label = "Off",
                                selected = false,
                                selectedColor = FocusColors.TextSecondary,
                                onClick = {
                                    GatekeeperActivity.launchRuleChange(
                                        context = context,
                                        requestType = GateRequestType.MAKE_ESSENTIAL,
                                        targetId = rule.id,
                                        changeLabel = "Remove daily limit for ${rule.displayName}"
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    editingRule?.let { target ->
        val lockedCurrent = if (target.status == PolicyStatus.LIMITED) target.dailyLimitMinutes else null
        LimitPickerDialog(
            title = "Daily limit for ${target.identifier}",
            initialMinutes = target.dailyLimitMinutes,
            lockedCurrentMinutes = lockedCurrent,
            onDismiss = { editingRule = null },
            onConfirm = { mins ->
                editingRule = null
                if (lockedCurrent != null && mins > lockedCurrent) {
                    GatekeeperActivity.launchRuleChange(
                        context = context,
                        requestType = GateRequestType.INCREASE_LIMIT,
                        targetId = target.id,
                        changeLabel = "Raise ${target.displayName} from ${lockedCurrent}m to ${mins}m/day",
                        requestedMinutes = mins
                    )
                } else {
                    scope.launch {
                        app.repository.setRulePolicy(target.id, PolicyStatus.LIMITED, mins)
                        ServiceStateHolder.notifyRulesChanged()
                    }
                }
            }
        )
    }
}

@Composable
private fun TimerCalibrationStep(
    app: FocusGateApp,
    settings: FocusSettings,
    a11yGranted: Boolean
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Timer, null, tint = FocusColors.Emerald)
            Spacer(Modifier.width(8.dp))
            Text("Position your clock timer", style = MaterialTheme.typography.headlineMedium, color = FocusColors.TextPrimary)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (a11yGranted) {
                "Look right beside the clock at the top-left of your screen! Slide the controls until the live 29:45 pill sits perfectly in your blank space."
            } else {
                "Once you enable Accessibility Guard, a live 29:45 countdown pill appears right beside your top-left clock whenever you open a limited app or site."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = FocusColors.TextSecondary
        )
        Spacer(Modifier.height(16.dp))

        Surface(
            color = FocusColors.Surface,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, FocusColors.SurfaceBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Show timer beside clock", color = FocusColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
                    Switch(
                        checked = settings.timerOverlayEnabled,
                        onCheckedChange = { enabled ->
                            app.preferences.update { it.copy(timerOverlayEnabled = enabled) }
                            ServiceStateHolder.refreshOverlayConfig()
                        }
                    )
                }

                SliderRow("Horizontal position (X)", "${settings.timerOffsetXdp.toInt()} dp", settings.timerOffsetXdp, 0f..220f) { v ->
                    app.preferences.update { it.copy(timerOffsetXdp = v) }
                    ServiceStateHolder.refreshOverlayConfig()
                }
                SliderRow("Vertical position (Y)", "${settings.timerOffsetYdp.toInt()} dp", settings.timerOffsetYdp, 0f..60f) { v ->
                    app.preferences.update { it.copy(timerOffsetYdp = v) }
                    ServiceStateHolder.refreshOverlayConfig()
                }
                SliderRow("Text size", "${settings.timerFontSizeSp.toInt()} sp", settings.timerFontSizeSp, 8f..16f) { v ->
                    app.preferences.update { it.copy(timerFontSizeSp = v) }
                    ServiceStateHolder.refreshOverlayConfig()
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Pill background border", color = FocusColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = settings.timerShowBgPill,
                        onCheckedChange = { enabled ->
                            app.preferences.update { it.copy(timerShowBgPill = enabled) }
                            ServiceStateHolder.refreshOverlayConfig()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AiSetupStep(
    app: FocusGateApp,
    settings: FocusSettings
) {
    val scope = rememberCoroutineScope()
    var testMessage by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = FocusColors.Indigo)
            Spacer(Modifier.width(8.dp))
            Text("Set up your AI Gatekeeper", style = MaterialTheme.typography.headlineMedium, color = FocusColors.TextPrimary)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Defaults to the offline Smart Coach (zero network). To enable full AI reasoning right on your phone, tap Gemini and paste a key from aistudio.google.com/apikey — it's encrypted with Android Keystore and only called when you hit a limit.",
            style = MaterialTheme.typography.bodyMedium,
            color = FocusColors.TextSecondary
        )
        Spacer(Modifier.height(14.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AiProvider.entries.forEach { provider ->
                val selected = settings.aiProvider == provider
                PolicyChip(
                    label = when (provider) {
                        AiProvider.GEMINI -> "Gemini"
                        AiProvider.OPENAI_COMPAT -> "Custom API"
                        AiProvider.LOCAL_ONLY -> "Offline"
                    },
                    selected = selected,
                    selectedColor = FocusColors.Indigo,
                    onClick = { app.preferences.update { it.copy(aiProvider = provider) } }
                )
            }
        }
        Spacer(Modifier.height(12.dp))

        if (settings.aiProvider == AiProvider.GEMINI) {
            OutlinedTextField(
                value = settings.geminiApiKey,
                onValueChange = { key -> app.preferences.update { it.copy(geminiApiKey = key) } },
                label = { Text("Gemini API Key (optional)") },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    testing = true
                    testMessage = null
                    scope.launch {
                        val res = app.aiEngine.testConnection()
                        testMessage = res.message
                        testing = false
                    }
                },
                enabled = !testing,
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(if (testing) "Testing…" else "Test Connection", color = FocusColors.Indigo)
            }
            testMessage?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, style = MaterialTheme.typography.labelSmall, color = FocusColors.TextSecondary)
            }
        }

        Spacer(Modifier.height(16.dp))
        Text("How tough should the AI be?", style = MaterialTheme.typography.titleMedium, color = FocusColors.TextPrimary)
        Spacer(Modifier.height(8.dp))
        StrictnessLevel.entries.forEach { level ->
            val selected = settings.strictness == level
            Surface(
                color = if (selected) FocusColors.IndigoDim else FocusColors.Surface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, if (selected) FocusColors.Indigo else FocusColors.SurfaceBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .clickable { app.preferences.update { it.copy(strictness = level) } }
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(level.displayName, color = if (selected) FocusColors.Indigo else FocusColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
                    Text(level.shortHint, color = FocusColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun PolicyChip(
    label: String,
    selected: Boolean,
    selectedColor: Color,
    onClick: () -> Unit
) {
    Surface(
        color = if (selected) selectedColor.copy(alpha = 0.16f) else FocusColors.SurfaceElevated,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (selected) selectedColor else FocusColors.SurfaceBorder),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            color = if (selected) selectedColor else FocusColors.TextSecondary,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = FocusColors.TextSecondary)
            Text(valueText, style = MaterialTheme.typography.labelLarge, color = FocusColors.Emerald)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = FocusColors.Emerald,
                activeTrackColor = FocusColors.Emerald,
                inactiveTrackColor = FocusColors.SurfaceElevated
            )
        )
    }
}

package com.focusgate.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.automirrored.rounded.Rule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.focusgate.app.ai.GateRequestType
import com.focusgate.app.data.model.FocusRule
import com.focusgate.app.data.model.PolicyStatus
import com.focusgate.app.data.usage.DomainNormalizer
import com.focusgate.app.data.usage.UsageDiscoveryManager
import com.focusgate.app.service.FocusGuardKeepAliveService
import com.focusgate.app.service.ServiceStateHolder
import com.focusgate.app.ui.components.LimitPickerDialog
import com.focusgate.app.ui.components.PinPromptDialog
import com.focusgate.app.ui.dashboard.DashboardScreen
import com.focusgate.app.ui.history.HistoryLogScreen
import com.focusgate.app.ui.onboarding.OnboardingScreen
import com.focusgate.app.ui.rules.RuleFilter
import com.focusgate.app.ui.rules.RulesScreen
import com.focusgate.app.ui.settings.SettingsScreen
import com.focusgate.app.ui.theme.FocusColors
import com.focusgate.app.ui.theme.FocusGateTheme
import kotlinx.coroutines.launch

private enum class MainTab(val route: String, val label: String, val icon: ImageVector) {
    TODAY("today", "Today", Icons.Rounded.Dashboard),
    RULES("rules", "Rules", Icons.AutoMirrored.Rounded.Rule),
    LOG("log", "AI Log", Icons.Rounded.History),
    SETTINGS("settings", "Settings", Icons.Rounded.Settings)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as FocusGateApp

        setContent {
            FocusGateTheme {
                FocusGateRoot(app)
            }
        }
    }
}

@Composable
private fun FocusGateRoot(app: FocusGateApp) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val settings by app.preferences.settings.collectAsState()
    val rules by app.repository.observeAllRules().collectAsState(initial = emptyList())
    val todayUsage by app.repository.observeTodayUsage().collectAsState(initial = emptyList())
    val activePasses by app.repository.observeActivePasses().collectAsState(initial = emptyList())
    val logs by app.repository.observeLogs().collectAsState(initial = emptyList())

    var usageAccessGranted by remember { mutableStateOf(UsageDiscoveryManager.isUsageAccessGranted(context)) }
    var a11yGranted by remember { mutableStateOf(UsageDiscoveryManager.isAccessibilityEnabled(context)) }
    val a11yRunning by ServiceStateHolder.isAccessibilityRunning.collectAsState()
    var overlayGranted by remember { mutableStateOf(UsageDiscoveryManager.canDrawOverlays(context)) }
    var showOnboarding by remember(settings.onboardingComplete) { mutableStateOf(!settings.onboardingComplete) }

    var editingRule by remember { mutableStateOf<FocusRule?>(null) }
    var initialRuleFilter by remember { mutableStateOf(RuleFilter.ALL) }

    var pendingPinAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showSetPinDialog by remember { mutableStateOf(false) }
    var pinUnlockedThisSession by remember { mutableStateOf(false) }

    fun runWithPinCheck(action: () -> Unit) {
        if (!settings.isPinEnabled || pinUnlockedThisSession) {
            action()
        } else {
            pendingPinAction = action
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                ServiceStateHolder.isOwnActivityVisible = false
                pinUnlockedThisSession = false
            }
            if (event == Lifecycle.Event.ON_RESUME) {
                ServiceStateHolder.isOwnActivityVisible = true
                usageAccessGranted = UsageDiscoveryManager.isUsageAccessGranted(context)
                a11yGranted = UsageDiscoveryManager.isAccessibilityEnabled(context)
                overlayGranted = UsageDiscoveryManager.canDrawOverlays(context)
                if (a11yGranted || usageAccessGranted) {
                    FocusGuardKeepAliveService.startIfEnabled(context)
                }
                // Self-heal if HyperOS OneKeyClean killed the service while the Settings toggle stayed ON
                if (a11yGranted &&
                    !ServiceStateHolder.isAccessibilityRunning.value &&
                    settings.pausedForBankingPkg.isNullOrBlank() &&
                    UsageDiscoveryManager.hasWriteSecureSettings(context)
                ) {
                    scope.launch {
                        UsageDiscoveryManager.setOwnAccessibilityEnabled(context, false)
                        kotlinx.coroutines.delay(350L)
                        UsageDiscoveryManager.setOwnAccessibilityEnabled(context, true)
                    }
                }
                scope.launch {
                    app.repository.ensureDayRollover()
                    if (usageAccessGranted) {
                        app.repository.syncDiscoveredApps()
                    }
                    ServiceStateHolder.notifyRulesChanged()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (showOnboarding) {
        OnboardingScreen(
            app = app,
            rules = rules,
            settings = settings,
            onFinish = { showOnboarding = false }
        )
    } else {
        val navController = rememberNavController()
        val backStack by navController.currentBackStackEntryAsState()
        val currentRoute = backStack?.destination?.route ?: MainTab.TODAY.route

        Scaffold(
            containerColor = FocusColors.Background,
            bottomBar = {
                NavigationBar(
                    containerColor = FocusColors.Surface,
                    contentColor = FocusColors.TextPrimary
                ) {
                    MainTab.entries.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                if (tab == MainTab.RULES && currentRoute != MainTab.RULES.route) {
                                    initialRuleFilter = RuleFilter.ALL
                                }
                                navController.navigate(tab.route) {
                                    popUpTo(MainTab.TODAY.route) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = FocusColors.Emerald,
                                selectedTextColor = FocusColors.Emerald,
                                indicatorColor = FocusColors.EmeraldDim,
                                unselectedIconColor = FocusColors.TextMuted,
                                unselectedTextColor = FocusColors.TextMuted
                            )
                        )
                    }
                }
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = MainTab.TODAY.route,
                modifier = Modifier.padding(innerPadding)
            ) {
                composable(MainTab.TODAY.route) {
                    DashboardScreen(
                        rules = rules,
                        todayUsage = todayUsage,
                        activePasses = activePasses,
                        logs = logs,
                        usageAccessGranted = usageAccessGranted,
                        a11yGranted = a11yGranted,
                        a11yRunning = a11yRunning,
                        overlayGranted = overlayGranted,
                        todayKey = app.repository.todayKey(),
                        onNavigateToReview = {
                            initialRuleFilter = RuleFilter.REVIEW
                            navController.navigate(MainTab.RULES.route) {
                                launchSingleTop = true
                            }
                        },
                        onEditRuleLimit = { rule ->
                            runWithPinCheck { editingRule = rule }
                        },
                        onQuickClassify = { rule, status, mins ->
                            runWithPinCheck {
                                scope.launch {
                                    app.repository.setRulePolicy(rule.id, status, mins)
                                    ServiceStateHolder.notifyRulesChanged()
                                }
                            }
                        }
                    )
                }

                composable(MainTab.RULES.route) {
                    RulesScreen(
                        rules = rules,
                        initialFilter = initialRuleFilter,
                        onRescanApps = {
                            scope.launch {
                                app.repository.syncDiscoveredApps()
                                ServiceStateHolder.notifyRulesChanged()
                            }
                        },
                        onSetPolicy = { rule, status, mins ->
                            if (rule.status == PolicyStatus.LIMITED && status != PolicyStatus.LIMITED) {
                                GatekeeperActivity.launchRuleChange(
                                    context = context,
                                    requestType = GateRequestType.MAKE_ESSENTIAL,
                                    targetId = rule.id,
                                    changeLabel = "Make ${rule.displayName} unlimited (Essential)"
                                )
                            } else {
                                scope.launch {
                                    app.repository.setRulePolicy(rule.id, status, mins)
                                    ServiceStateHolder.notifyRulesChanged()
                                }
                            }
                        },
                        onOpenLimitEditor = { rule ->
                            editingRule = rule
                        },
                        onAddWebsite = { domain, mins ->
                            val normalized = DomainNormalizer.normalize(domain) ?: return@RulesScreen
                            val existing = rules.firstOrNull { it.id == FocusRule.webId(normalized) }
                            if (existing != null && existing.status == PolicyStatus.LIMITED && mins > existing.dailyLimitMinutes) {
                                GatekeeperActivity.launchRuleChange(
                                    context = context,
                                    requestType = GateRequestType.INCREASE_LIMIT,
                                    targetId = existing.id,
                                    changeLabel = "Raise ${existing.displayName} from ${existing.dailyLimitMinutes}m to ${mins}m/day",
                                    requestedMinutes = mins
                                )
                            } else {
                                scope.launch {
                                    app.repository.addOrUpdateWebsiteRule(domain, null, PolicyStatus.LIMITED, mins)
                                    ServiceStateHolder.notifyRulesChanged()
                                }
                            }
                        },
                        onDeleteWebsite = { rule ->
                            if (rule.status == PolicyStatus.LIMITED) {
                                GatekeeperActivity.launchRuleChange(
                                    context = context,
                                    requestType = GateRequestType.DELETE_RULE,
                                    targetId = rule.id,
                                    changeLabel = "Delete limit rule for ${rule.displayName}"
                                )
                            } else {
                                scope.launch {
                                    app.repository.deleteRule(rule.id)
                                    ServiceStateHolder.notifyRulesChanged()
                                }
                            }
                        }
                    )
                }

                composable(MainTab.LOG.route) {
                    HistoryLogScreen(
                        logs = logs,
                        onClearLogs = {
                            runWithPinCheck {
                                scope.launch { app.repository.clearOlderLogs() }
                            }
                        }
                    )
                }

                composable(MainTab.SETTINGS.route) {
                    SettingsScreen(
                        app = app,
                        rules = rules,
                        settings = settings,
                        requirePinIfSet = ::runWithPinCheck,
                        onSetupOrChangePin = { showSetPinDialog = true },
                        onRemovePin = {
                            runWithPinCheck { app.preferences.setPin(null) }
                        },
                        onRerunOnboarding = { showOnboarding = true },
                        onResetTodayUsage = {
                            GatekeeperActivity.launchRuleChange(
                                context = context,
                                requestType = GateRequestType.RESET_TODAY,
                                targetId = "settings",
                                changeLabel = "Reset all of today's tracked usage back to 0m"
                            )
                        }
                    )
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
                    // Increasing an existing limit ALWAYS requires convincing the AI Gatekeeper!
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

    pendingPinAction?.let { action ->
        PinPromptDialog(
            title = "Enter PIN",
            subtitle = "Confirm your PIN to change this FocusGate protection.",
            onDismiss = { pendingPinAction = null },
            onVerifyOrSave = { entered ->
                if (app.preferences.verifyPin(entered)) {
                    pinUnlockedThisSession = true
                    action()
                    true
                } else {
                    false
                }
            }
        )
    }

    if (showSetPinDialog) {
        PinPromptDialog(
            title = "Set FocusGate PIN",
            subtitle = "Locks limit changes, rule deletions, and strictness settings.",
            isSettingNewPin = true,
            onDismiss = { showSetPinDialog = false },
            onVerifyOrSave = { newPin ->
                app.preferences.setPin(newPin)
                true
            }
        )
    }
}

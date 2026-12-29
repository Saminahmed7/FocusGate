package com.focusgate.app.ui.dashboard

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusgate.app.data.model.ActivePass
import com.focusgate.app.data.model.DailyUsageRecord
import com.focusgate.app.data.model.FocusRule
import com.focusgate.app.data.model.GateLogEntry
import com.focusgate.app.data.model.PolicyStatus
import com.focusgate.app.ui.components.FocusSectionHeader
import com.focusgate.app.ui.components.FormatUtils
import com.focusgate.app.ui.components.StatusPill
import com.focusgate.app.ui.components.TargetIcon
import com.focusgate.app.ui.theme.FocusColors
import kotlinx.coroutines.delay

@Composable
fun DashboardScreen(
    rules: List<FocusRule>,
    todayUsage: List<DailyUsageRecord>,
    activePasses: List<ActivePass>,
    logs: List<GateLogEntry>,
    usageAccessGranted: Boolean,
    a11yGranted: Boolean,
    a11yRunning: Boolean,
    overlayGranted: Boolean,
    todayKey: String,
    onNavigateToReview: () -> Unit,
    onEditRuleLimit: (FocusRule) -> Unit,
    onQuickClassify: (FocusRule, PolicyStatus, Int) -> Unit
) {
    val context = LocalContext.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(activePasses) {
        while (activePasses.isNotEmpty()) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val usageMap = remember(todayUsage) { todayUsage.associateBy { it.targetId } }
    val limitedRules = remember(rules) {
        rules.filter { it.status == PolicyStatus.LIMITED }
            .sortedByDescending { usageMap[it.id]?.usedSeconds ?: 0 }
    }
    val essentialCount = remember(rules) { rules.count { it.status == PolicyStatus.ESSENTIAL } }
    val unreviewedWithUsage = remember(rules) {
        rules.filter { it.status == PolicyStatus.UNREVIEWED && it.discoveredTotalMs >= 90_000L }
            .sortedByDescending { it.discoveredTotalMs }
    }
    val validPasses = activePasses.filter { it.expiresAtMs > nowMs }
    val todayLogs = remember(logs, todayKey) { logs.filter { it.dateKey == todayKey } }
    val grantedToday = todayLogs.count { it.decision == "GRANTED" }
    val deniedToday = todayLogs.count { it.decision == "DENIED" }
    val totalBlockedAttempts = todayUsage.sumOf { it.blockedAttempts }
    val totalLimitedBudgetSec = limitedRules.sumOf { it.dailyLimitSeconds }
    val totalLimitedUsedSec = limitedRules.sumOf { usageMap[it.id]?.usedSeconds ?: 0 }
    val remainingBudgetSec = (totalLimitedBudgetSec - totalLimitedUsedSec).coerceAtLeast(0)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(FocusColors.Background),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("FocusGate", style = MaterialTheme.typography.headlineLarge, color = FocusColors.TextPrimary)
                    Text(
                        text = when {
                            a11yGranted && a11yRunning && usageAccessGranted -> "Full Guard active · apps + sites + clock timer"
                            a11yGranted && !a11yRunning -> "Guard disconnected (system cleaner) · reconnecting"
                            usageAccessGranted && overlayGranted -> "Bank-Safe Mode · banking works, app limits active"
                            usageAccessGranted -> "Bank-Safe Mode · grant Display over apps to block"
                            else -> "Setup needed to protect you"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = when {
                            a11yGranted && a11yRunning && usageAccessGranted -> FocusColors.Emerald
                            a11yGranted && !a11yRunning -> FocusColors.Amber
                            usageAccessGranted && overlayGranted -> FocusColors.Sky
                            else -> FocusColors.Amber
                        }
                    )
                }
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(if (a11yGranted && usageAccessGranted) FocusColors.EmeraldDim else FocusColors.AmberDim),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (a11yGranted && usageAccessGranted) Icons.Rounded.Shield else Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = if (a11yGranted && usageAccessGranted) FocusColors.Emerald else FocusColors.Amber
                    )
                }
            }
        }

        // Permission / Disconnect / Bank-Safe Mode banner
        if (!a11yGranted || !a11yRunning || !usageAccessGranted) {
            item {
                val isDisconnectedByOs = a11yGranted && !a11yRunning
                val isBankMode = !a11yGranted && usageAccessGranted
                val accent = if (isBankMode) FocusColors.Sky else FocusColors.Amber
                Surface(
                    color = if (isBankMode) FocusColors.SkyDim else FocusColors.AmberDim,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = when {
                                !usageAccessGranted -> "Usage Access is off"
                                isDisconnectedByOs -> "Guard killed by system cleaner"
                                isBankMode -> "Bank-Safe Mode active (Accessibility off)"
                                else -> "Accessibility Guard is off"
                            },
                            color = accent,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = when {
                                !usageAccessGranted -> "Turn it on so FocusGate can discover and limit your apps."
                                isDisconnectedByOs -> "HyperOS/MIUI (OneKeyClean) disconnected FocusGate even though Accessibility shows On. Lock FocusGate in Recents and enable Autostart, or tap Reconnect below."
                                !overlayGranted -> "Banking apps work normally now. Grant 'Display over other apps' so FocusGate can still kick you out of time-limited apps without Accessibility!"
                                else -> "Banking apps work normally, and all time-limited apps (Messenger, Discord, etc.) are still enforced via UsageStats. Re-enable Accessibility anytime for per-site browser blocking."
                            },
                            color = FocusColors.TextSecondary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (isBankMode && !overlayGranted) {
                                Button(
                                    onClick = {
                                        val intent = Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                        context.startActivity(intent)
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = FocusColors.Sky)
                                ) {
                                    Text("Allow Overlay", color = Color(0xFF041C2B), fontWeight = FontWeight.Bold)
                                }
                            }
                            Button(
                                onClick = {
                                    val action = if (!usageAccessGranted) {
                                        Settings.ACTION_USAGE_ACCESS_SETTINGS
                                    } else {
                                        Settings.ACTION_ACCESSIBILITY_SETTINGS
                                    }
                                    context.startActivity(Intent(action))
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = if (isBankMode && !overlayGranted) FocusColors.SurfaceElevated else accent)
                            ) {
                                Text(
                                    text = if (isBankMode) "Full Guard" else "Fix in Settings",
                                    color = if (isBankMode && !overlayGranted) FocusColors.TextPrimary else Color(0xFF0A1B24),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        // Hero stats summary card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(0xFF132231), Color(0xFF141B29), Color(0xFF191B33))
                        )
                    )
                    .padding(18.dp)
            ) {
                Column {
                    Text("DAILY LIMITED BUDGET LEFT", style = MaterialTheme.typography.labelSmall, color = FocusColors.TextMuted, letterSpacing = 0.8.sp)
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = FormatUtils.formatMinutesHuman(remainingBudgetSec / 60),
                            style = MaterialTheme.typography.headlineLarge,
                            color = if (remainingBudgetSec > 0) FocusColors.Emerald else FocusColors.Coral
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "of ${FormatUtils.formatMinutesHuman(totalLimitedBudgetSec / 60)} across ${limitedRules.size} rules",
                            style = MaterialTheme.typography.bodyMedium,
                            color = FocusColors.TextSecondary,
                            modifier = Modifier.padding(bottom = 3.dp)
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    val usedRatio = if (totalLimitedBudgetSec > 0) {
                        (totalLimitedUsedSec.toFloat() / totalLimitedBudgetSec).coerceIn(0f, 1f)
                    } else 0f
                    LinearProgressIndicator(
                        progress = { usedRatio },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(CircleShape),
                        color = when {
                            usedRatio >= 1f -> FocusColors.Coral
                            usedRatio >= 0.75f -> FocusColors.Amber
                            else -> FocusColors.Emerald
                        },
                        trackColor = Color(0xFF222D42)
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MiniStat("Essential", "$essentialCount", FocusColors.Emerald)
                        MiniStat("Interrupts", "$totalBlockedAttempts", FocusColors.Coral)
                        MiniStat("AI Denied", "$deniedToday", FocusColors.Indigo)
                        MiniStat("AI Passes", "$grantedToday", FocusColors.Sky)
                    }
                }
            }
        }

        // Active AI Passes
        if (validPasses.isNotEmpty()) {
            item { FocusSectionHeader("Active AI Passes") }
            items(validPasses, key = { it.targetId }) { pass ->
                val rule = rules.firstOrNull { it.id == pass.targetId }
                val remSec = ((pass.expiresAtMs - nowMs) / 1000L).toInt().coerceAtLeast(0)
                Surface(
                    color = FocusColors.SkyDim,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, FocusColors.Sky.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, null, tint = FocusColors.Sky)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rule?.displayName ?: pass.targetId, color = FocusColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
                            Text(pass.reasonSummary, color = FocusColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
                        }
                        StatusPill(
                            text = "+${FormatUtils.formatSecondsCompact(remSec)}",
                            textColor = FocusColors.Sky,
                            containerColor = Color(0xFF0A1D2B)
                        )
                    }
                }
            }
        }

        // Needs Your Decision (auto-discovered heavy apps or websites)
        if (unreviewedWithUsage.isNotEmpty()) {
            item {
                FocusSectionHeader(
                    title = "Needs Your Decision (${unreviewedWithUsage.size})",
                    trailing = {
                        Text(
                            text = "See all →",
                            color = FocusColors.Indigo,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.clickable { onNavigateToReview() }
                        )
                    }
                )
            }
            items(unreviewedWithUsage.take(3), key = { it.id }) { rule ->
                Surface(
                    color = FocusColors.Surface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, FocusColors.Indigo.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TargetIcon(rule.identifier, rule.displayName, rule.type, size = 38.dp)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rule.displayName, color = FocusColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Used ${FormatUtils.formatMsHuman(rule.discoveredTotalMs)} · essential or limit?",
                                color = FocusColors.TextSecondary,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        StatusPill(
                            text = "Essential",
                            textColor = FocusColors.Emerald,
                            containerColor = FocusColors.EmeraldDim,
                            modifier = Modifier.clickable { onQuickClassify(rule, PolicyStatus.ESSENTIAL, 0) }
                        )
                        Spacer(Modifier.width(6.dp))
                        StatusPill(
                            text = "30m",
                            textColor = FocusColors.Amber,
                            containerColor = FocusColors.AmberDim,
                            modifier = Modifier.clickable { onQuickClassify(rule, PolicyStatus.LIMITED, 30) }
                        )
                    }
                }
            }
        }

        // Limited Today list
        item { FocusSectionHeader("Limited Today (${limitedRules.size})") }
        if (limitedRules.isEmpty()) {
            item {
                Surface(
                    color = FocusColors.Surface,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Rounded.CheckCircle, null, tint = FocusColors.TextMuted, modifier = Modifier.size(30.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("No limited apps or sites yet", color = FocusColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Open Rules to set daily budgets for distracting apps and browser sites.",
                            color = FocusColors.TextSecondary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        } else {
            items(limitedRules, key = { it.id }) { rule ->
                val usedSec = usageMap[rule.id]?.usedSeconds ?: 0
                val limitSec = rule.dailyLimitSeconds
                val remSec = (limitSec - usedSec).coerceAtLeast(0)
                val progress = (usedSec.toFloat() / limitSec.coerceAtLeast(1)).coerceIn(0f, 1f)
                val barColor = when {
                    remSec == 0 -> FocusColors.Coral
                    remSec <= 300 -> FocusColors.Amber
                    else -> FocusColors.Emerald
                }

                Surface(
                    color = FocusColors.Surface,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, FocusColors.SurfaceBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEditRuleLimit(rule) }
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TargetIcon(rule.identifier, rule.displayName, rule.type, size = 38.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rule.displayName, color = FocusColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = if (rule.type == com.focusgate.app.data.model.TargetType.WEBSITE) "Website · ${rule.identifier}" else "App",
                                    color = FocusColors.TextMuted,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = if (remSec == 0) "Blocked" else "${FormatUtils.formatSecondsCompact(remSec)} left",
                                    color = barColor,
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    text = "${usedSec / 60}m / ${rule.dailyLimitMinutes}m",
                                    color = FocusColors.TextMuted,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(CircleShape),
                            color = barColor,
                            trackColor = FocusColors.SurfaceElevated
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun MiniStat(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = color, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(label, color = FocusColors.TextMuted, style = MaterialTheme.typography.labelSmall)
    }
}

package com.focusgate.app.ui.rules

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.focusgate.app.data.model.FocusRule
import com.focusgate.app.data.model.PolicyStatus
import com.focusgate.app.data.model.TargetType
import com.focusgate.app.data.usage.DomainNormalizer
import com.focusgate.app.ui.components.FormatUtils
import com.focusgate.app.ui.components.TargetIcon
import com.focusgate.app.ui.theme.FocusColors

enum class RuleFilter(val label: String) {
    ALL("All"),
    REVIEW("Review"),
    LIMITED("Limited"),
    ESSENTIAL("Essential")
}

@Composable
fun RulesScreen(
    rules: List<FocusRule>,
    initialFilter: RuleFilter = RuleFilter.ALL,
    onRescanApps: () -> Unit,
    onSetPolicy: (FocusRule, PolicyStatus, Int) -> Unit,
    onOpenLimitEditor: (FocusRule) -> Unit,
    onAddWebsite: (domain: String, minutes: Int) -> Unit,
    onDeleteWebsite: (FocusRule) -> Unit
) {
    var selectedType by remember { mutableStateOf(TargetType.APP) }
    var filter by remember(initialFilter) { mutableStateOf(initialFilter) }
    var search by remember { mutableStateOf("") }
    var showAddSiteDialog by remember { mutableStateOf(false) }

    val filtered = remember(rules, selectedType, filter, search) {
        rules.filter { rule ->
            val typeOk = rule.type == selectedType
            val filterOk = when (filter) {
                RuleFilter.ALL -> true
                RuleFilter.REVIEW -> rule.status == PolicyStatus.UNREVIEWED
                RuleFilter.LIMITED -> rule.status == PolicyStatus.LIMITED
                RuleFilter.ESSENTIAL -> rule.status == PolicyStatus.ESSENTIAL
            }
            val queryOk = search.isBlank() ||
                rule.displayName.contains(search, ignoreCase = true) ||
                rule.identifier.contains(search, ignoreCase = true)
            typeOk && filterOk && queryOk
        }.sortedWith(
            compareBy<FocusRule> {
                when (it.status) {
                    PolicyStatus.LIMITED -> 0
                    PolicyStatus.UNREVIEWED -> 1
                    PolicyStatus.ESSENTIAL -> 2
                }
            }.thenByDescending { it.discoveredTotalMs }.thenBy { it.displayName.lowercase() }
        )
    }

    Scaffold(
        containerColor = FocusColors.Background,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddSiteDialog = true },
                containerColor = FocusColors.Sky,
                contentColor = Color(0xFF041C2B)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add Website")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Rules", style = MaterialTheme.typography.headlineMedium, color = FocusColors.TextPrimary)
                    Text(
                        "Mark essentials unlimited & set daily timers for distractions",
                        style = MaterialTheme.typography.bodyMedium,
                        color = FocusColors.TextSecondary
                    )
                }
                IconButton(onClick = onRescanApps) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Rescan apps", tint = FocusColors.Emerald)
                }
            }
            Spacer(Modifier.height(10.dp))

            // Apps vs Websites switcher
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val appCount = rules.count { it.type == TargetType.APP }
                val webCount = rules.count { it.type == TargetType.WEBSITE }
                SegmentTab(
                    label = "Apps ($appCount)",
                    selected = selectedType == TargetType.APP,
                    onClick = { selectedType = TargetType.APP },
                    modifier = Modifier.weight(1f)
                )
                SegmentTab(
                    label = "Websites ($webCount)",
                    selected = selectedType == TargetType.WEBSITE,
                    onClick = { selectedType = TargetType.WEBSITE },
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(8.dp))

            // Search
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text(if (selectedType == TargetType.APP) "Search apps…" else "Search domains…") },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = FocusColors.TextMuted) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))

            // Status filter chips
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RuleFilter.entries.forEach { f ->
                    val selected = filter == f
                    Surface(
                        color = if (selected) FocusColors.EmeraldDim else FocusColors.SurfaceElevated,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, if (selected) FocusColors.Emerald else FocusColors.SurfaceBorder),
                        modifier = Modifier.clickable { filter = f }
                    ) {
                        Text(
                            text = f.label,
                            color = if (selected) FocusColors.Emerald else FocusColors.TextSecondary,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            if (filtered.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No items match this filter.", color = FocusColors.TextMuted, style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 80.dp)
                ) {
                    items(filtered, key = { it.id }) { rule ->
                        RuleItemCard(
                            rule = rule,
                            onSetEssential = { onSetPolicy(rule, PolicyStatus.ESSENTIAL, 0) },
                            onClickLimit = {
                                if (rule.status == PolicyStatus.LIMITED) {
                                    onOpenLimitEditor(rule)
                                } else {
                                    onSetPolicy(rule, PolicyStatus.LIMITED, rule.dailyLimitMinutes.coerceAtLeast(30))
                                }
                            },
                            onDelete = if (rule.type == TargetType.WEBSITE) ({ onDeleteWebsite(rule) }) else null
                        )
                    }
                }
            }
        }
    }

    if (showAddSiteDialog) {
        AddWebsiteDialog(
            onDismiss = { showAddSiteDialog = false },
            onAdd = { domain, mins ->
                onAddWebsite(domain, mins)
                selectedType = TargetType.WEBSITE
                showAddSiteDialog = false
            }
        )
    }
}

@Composable
private fun RuleItemCard(
    rule: FocusRule,
    onSetEssential: () -> Unit,
    onClickLimit: () -> Unit,
    onDelete: (() -> Unit)?
) {
    val avgText = if (rule.discoveredTotalMs > 0L) {
        if (rule.type == TargetType.WEBSITE) {
            "${FormatUtils.formatMsHuman(rule.discoveredTotalMs)} tracked"
        } else {
            "Avg ${((rule.discoveredTotalMs / 7L) / 60_000L).toInt()}m/day"
        }
    } else {
        rule.identifier
    }

    Surface(
        color = FocusColors.Surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            1.dp,
            when (rule.status) {
                PolicyStatus.LIMITED -> FocusColors.Amber.copy(alpha = 0.35f)
                PolicyStatus.ESSENTIAL -> FocusColors.Emerald.copy(alpha = 0.25f)
                PolicyStatus.UNREVIEWED -> FocusColors.SurfaceBorder
            }
        ),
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
                Text(avgText, color = FocusColors.TextMuted, style = MaterialTheme.typography.labelSmall)
            }
            if (onDelete != null) {
                IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.DeleteOutline, "Remove", tint = FocusColors.TextMuted, modifier = Modifier.size(18.dp))
                }
            }
            Spacer(Modifier.width(4.dp))
            Surface(
                color = if (rule.status == PolicyStatus.ESSENTIAL) FocusColors.EmeraldDim else FocusColors.SurfaceElevated,
                shape = RoundedCornerShape(9.dp),
                border = BorderStroke(
                    1.dp,
                    if (rule.status == PolicyStatus.ESSENTIAL) FocusColors.Emerald else FocusColors.SurfaceBorder
                ),
                modifier = Modifier.clickable { onSetEssential() }
            ) {
                Text(
                    "∞",
                    color = if (rule.status == PolicyStatus.ESSENTIAL) FocusColors.Emerald else FocusColors.TextSecondary,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            Spacer(Modifier.width(6.dp))
            Surface(
                color = if (rule.status == PolicyStatus.LIMITED) FocusColors.AmberDim else FocusColors.SurfaceElevated,
                shape = RoundedCornerShape(9.dp),
                border = BorderStroke(
                    1.dp,
                    if (rule.status == PolicyStatus.LIMITED) FocusColors.Amber else FocusColors.SurfaceBorder
                ),
                modifier = Modifier.clickable { onClickLimit() }
            ) {
                Text(
                    if (rule.status == PolicyStatus.LIMITED) FormatUtils.formatMinutesHuman(rule.dailyLimitMinutes) else "Limit",
                    color = if (rule.status == PolicyStatus.LIMITED) FocusColors.Amber else FocusColors.TextSecondary,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun SegmentTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (selected) FocusColors.SurfaceElevated else FocusColors.Surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (selected) FocusColors.Emerald.copy(alpha = 0.55f) else FocusColors.SurfaceBorder),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier.padding(vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = if (selected) FocusColors.TextPrimary else FocusColors.TextSecondary,
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
private fun AddWebsiteDialog(
    onDismiss: () -> Unit,
    onAdd: (domain: String, minutes: Int) -> Unit
) {
    var domainInput by remember { mutableStateOf("") }
    var minutes by remember { mutableIntStateOf(30) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FocusColors.Surface,
        title = { Text("Limit a browser site", color = FocusColors.TextPrimary) },
        text = {
            Column {
                Text(
                    "Paste any URL or domain. FocusGate automatically strips paths and subdomains (e.g. old.reddit.com → reddit.com) and keeps your browser open.",
                    color = FocusColors.TextSecondary,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = domainInput,
                    onValueChange = {
                        domainInput = it
                        error = null
                    },
                    label = { Text("Domain or URL") },
                    placeholder = { Text("reddit.com") },
                    singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { { Text(it, color = FocusColors.Coral) } },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "Daily limit: ${FormatUtils.formatMinutesHuman(minutes)}",
                    color = FocusColors.Amber,
                    style = MaterialTheme.typography.titleMedium
                )
                Slider(
                    value = minutes.toFloat(),
                    onValueChange = { minutes = it.toInt().coerceIn(5, 180) },
                    valueRange = 5f..180f,
                    colors = SliderDefaults.colors(
                        thumbColor = FocusColors.Amber,
                        activeTrackColor = FocusColors.Amber
                    )
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val normalized = DomainNormalizer.normalize(domainInput)
                    if (normalized == null) {
                        error = "Enter a valid domain like reddit.com"
                    } else {
                        onAdd(normalized, minutes)
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = FocusColors.Sky)
            ) {
                Text("Add Site", color = Color(0xFF041C2B))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = FocusColors.TextSecondary)
            }
        }
    )
}

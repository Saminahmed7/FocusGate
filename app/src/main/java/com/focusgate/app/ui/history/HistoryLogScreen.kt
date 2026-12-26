package com.focusgate.app.ui.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.focusgate.app.data.model.GateLogEntry
import com.focusgate.app.ui.components.FormatUtils
import com.focusgate.app.ui.components.StatusPill
import com.focusgate.app.ui.theme.FocusColors

@Composable
fun HistoryLogScreen(
    logs: List<GateLogEntry>,
    onClearLogs: () -> Unit
) {
    val granted = logs.count { it.decision == "GRANTED" }
    val denied = logs.count { it.decision == "DENIED" }
    val totalExtraMin = logs.sumOf { it.grantedMinutes }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FocusColors.Background)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("AI Gate Log", style = MaterialTheme.typography.headlineMedium, color = FocusColors.TextPrimary)
                Text("Every negotiation and excuse you made", style = MaterialTheme.typography.bodyMedium, color = FocusColors.TextSecondary)
            }
            if (logs.isNotEmpty()) {
                IconButton(onClick = onClearLogs) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear older logs", tint = FocusColors.TextMuted)
                }
            }
        }
        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SummaryBox("Blocked", "$denied", FocusColors.Coral, Modifier.weight(1f))
            SummaryBox("Granted", "$granted", FocusColors.Sky, Modifier.weight(1f))
            SummaryBox("Extra Time", "${totalExtraMin}m", FocusColors.Amber, Modifier.weight(1f))
        }
        Spacer(Modifier.height(14.dp))

        if (logs.isEmpty()) {
            Surface(
                color = FocusColors.Surface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = FocusColors.Indigo)
                    Spacer(Modifier.height(8.dp))
                    Text("No negotiations yet", color = FocusColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "When you hit a daily limit and try to convince the AI Gatekeeper, your transcript will appear here.",
                        color = FocusColors.TextSecondary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(logs, key = { it.id }) { entry ->
                    val isGrant = entry.decision == "GRANTED"
                    Surface(
                        color = FocusColors.Surface,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            1.dp,
                            if (isGrant) FocusColors.Sky.copy(alpha = 0.35f) else FocusColors.Coral.copy(alpha = 0.35f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(entry.displayName, color = FocusColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
                                StatusPill(
                                    text = if (isGrant) "+${entry.grantedMinutes}m Granted" else "Denied",
                                    textColor = if (isGrant) FocusColors.Sky else FocusColors.Coral,
                                    containerColor = if (isGrant) FocusColors.SkyDim else FocusColors.CoralDim
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "${FormatUtils.formatTimestamp(entry.timestampMs)} · ${entry.aiEngine}",
                                color = FocusColors.TextMuted,
                                style = MaterialTheme.typography.labelSmall
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "You: \"${entry.userArgument}\"",
                                color = FocusColors.TextSecondary,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "AI: ${entry.aiReply}",
                                color = FocusColors.TextPrimary,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryBox(label: String, value: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier) {
    Surface(
        color = FocusColors.Surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, FocusColors.SurfaceBorder),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, color = color, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.width(4.dp))
            Text(label, color = FocusColors.TextMuted, style = MaterialTheme.typography.labelSmall)
        }
    }
}

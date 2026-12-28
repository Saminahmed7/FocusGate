package com.focusgate.app.ui.settings

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusgate.app.diag.DiagEntry
import com.focusgate.app.diag.DiagSeverity
import com.focusgate.app.diag.DiagnosticsLogger
import com.focusgate.app.ui.components.FormatUtils
import com.focusgate.app.ui.components.StatusPill
import com.focusgate.app.ui.theme.FocusColors

private enum class DiagFilter(val label: String) {
    ALL("All"),
    CRASH("Crashes/ANR"),
    ERROR("Errors"),
    EVENTS("Events")
}

@Composable
fun DiagnosticsDialog(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var entries by remember { mutableStateOf(DiagnosticsLogger.getEntries(context)) }
    var filter by remember { mutableStateOf(DiagFilter.ALL) }
    var expandedTs by remember { mutableStateOf<Long?>(null) }

    val filtered = remember(entries, filter) {
        when (filter) {
            DiagFilter.ALL -> entries
            DiagFilter.CRASH -> entries.filter { it.severity == DiagSeverity.CRASH }
            DiagFilter.ERROR -> entries.filter { it.severity == DiagSeverity.ERROR || it.severity == DiagSeverity.WARN }
            DiagFilter.EVENTS -> entries.filter { it.severity == DiagSeverity.INFO }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FocusColors.Surface,
        title = {
            Column {
                Text("Crash & Failure Reports", color = FocusColors.TextPrimary, style = MaterialTheme.typography.titleLarge)
                Text(
                    "Stored 100% locally · keys, chats & URLs are redacted",
                    color = FocusColors.TextMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DiagFilter.entries.forEach { f ->
                        val selected = filter == f
                        Surface(
                            color = if (selected) FocusColors.IndigoDim else FocusColors.SurfaceElevated,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, if (selected) FocusColors.Indigo else FocusColors.SurfaceBorder),
                            modifier = Modifier.clickable { filter = f }
                        ) {
                            Text(
                                text = f.label,
                                color = if (selected) FocusColors.Indigo else FocusColors.TextSecondary,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                if (filtered.isEmpty()) {
                    Surface(
                        color = FocusColors.SurfaceElevated,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = if (filter == DiagFilter.CRASH) "No crashes or ANRs recorded." else "No entries recorded for this filter.",
                            color = FocusColors.Emerald,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(290.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filtered, key = { "${it.timestampMs}_${it.tag}_${it.message.hashCode()}" }) { entry ->
                            DiagEntryRow(
                                entry = entry,
                                expanded = expandedTs == entry.timestampMs,
                                onToggle = {
                                    expandedTs = if (expandedTs == entry.timestampMs) null else entry.timestampMs
                                }
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = {
                            val report = DiagnosticsLogger.buildExportText(context)
                            clipboard.setText(AnnotatedString(report))
                            Toast.makeText(context, "Diagnostic report copied", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = FocusColors.Sky)
                    ) {
                        Text("Copy Report", color = Color(0xFF041C2B), fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = {
                            val report = DiagnosticsLogger.buildExportText(context)
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "FocusGate Diagnostic Report")
                                putExtra(Intent.EXTRA_TEXT, report)
                            }
                            runCatching { context.startActivity(Intent.createChooser(send, "Share report")) }
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, FocusColors.Emerald.copy(alpha = 0.45f))
                    ) {
                        Text("Share", color = FocusColors.Emerald)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = FocusColors.TextPrimary)
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    DiagnosticsLogger.clear(context)
                    entries = emptyList()
                    Toast.makeText(context, "Reports cleared", Toast.LENGTH_SHORT).show()
                }
            ) {
                Text("Clear Log", color = FocusColors.Coral)
            }
        }
    )
}

@Composable
private fun DiagEntryRow(
    entry: DiagEntry,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val (fg, bg) = when (entry.severity) {
        DiagSeverity.CRASH -> FocusColors.Coral to FocusColors.CoralDim
        DiagSeverity.ERROR -> FocusColors.Amber to FocusColors.AmberDim
        DiagSeverity.WARN -> FocusColors.Indigo to FocusColors.IndigoDim
        DiagSeverity.INFO -> FocusColors.Emerald to FocusColors.EmeraldDim
    }
    Surface(
        color = FocusColors.SurfaceElevated,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.3f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = entry.detail.isNotBlank(), onClick = onToggle)
    ) {
        Column(modifier = Modifier.padding(9.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusPill(entry.severity.label, fg, bg)
                Text(
                    FormatUtils.formatTimestamp(entry.timestampMs),
                    color = FocusColors.TextMuted,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${entry.tag}: ${entry.message}",
                color = FocusColors.TextPrimary,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium
            )
            if (entry.detail.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = if (expanded) entry.detail else "Tap to view stack trace / ANR trace",
                    color = FocusColors.TextSecondary,
                    fontFamily = if (expanded) FontFamily.Monospace else FontFamily.SansSerif,
                    fontSize = 10.sp,
                    lineHeight = 13.sp
                )
            }
        }
    }
}

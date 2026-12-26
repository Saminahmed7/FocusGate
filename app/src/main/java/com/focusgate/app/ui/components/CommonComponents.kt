package com.focusgate.app.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.focusgate.app.data.model.TargetType
import com.focusgate.app.data.usage.UsageDiscoveryManager
import com.focusgate.app.ui.theme.FocusColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FormatUtils {
    fun formatSecondsCompact(seconds: Int): String {
        val s = seconds.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) "%dh %02dm".format(h, m) else "%02d:%02d".format(m, sec)
    }

    fun formatMinutesHuman(minutes: Int): String {
        val m = minutes.coerceAtLeast(0)
        return when {
            m >= 60 && m % 60 == 0 -> "${m / 60}h"
            m >= 60 -> "${m / 60}h ${m % 60}m"
            else -> "${m}m"
        }
    }

    fun formatMsHuman(ms: Long): String {
        val totalMin = (ms / 60_000L).toInt()
        return formatMinutesHuman(totalMin)
    }

    fun formatTimestamp(ms: Long): String {
        val fmt = SimpleDateFormat("MMM d, h:mm a", Locale.getDefault())
        return fmt.format(Date(ms))
    }
}

@Composable
fun TargetIcon(
    identifier: String,
    displayName: String,
    type: TargetType,
    size: Dp = 40.dp
) {
    if (type == TargetType.WEBSITE) {
        val bg = remember(identifier) {
            val palette = listOf(
                Color(0xFF1F2A44),
                Color(0xFF2D1E3B),
                Color(0xFF16322D),
                Color(0xFF3A2322),
                Color(0xFF1A2E3B)
            )
            palette[kotlin.math.abs(identifier.hashCode()) % palette.size]
        }
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(12.dp))
                .background(bg)
                .border(1.dp, FocusColors.SurfaceBorder, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (displayName.isNotBlank()) {
                Text(
                    text = displayName.take(1).uppercase(),
                    color = FocusColors.Sky,
                    fontWeight = FontWeight.Bold,
                    fontSize = (size.value * 0.42f).sp
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Language,
                    contentDescription = null,
                    tint = FocusColors.Sky,
                    modifier = Modifier.size(size * 0.55f)
                )
            }
        }
    } else {
        val context = LocalContext.current
        var bitmap by remember(identifier) { mutableStateOf<Bitmap?>(null) }

        LaunchedEffect(identifier) {
            bitmap = withContext(Dispatchers.IO) {
                val drawable = UsageDiscoveryManager.loadAppIcon(context, identifier)
                drawable?.toSafeBitmap(96)
            }
        }

        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = displayName,
                modifier = Modifier
                    .size(size)
                    .clip(RoundedCornerShape(12.dp))
            )
        } else {
            Box(
                modifier = Modifier
                    .size(size)
                    .clip(RoundedCornerShape(12.dp))
                    .background(FocusColors.SurfaceElevated)
                    .border(1.dp, FocusColors.SurfaceBorder, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = displayName.take(1).uppercase().ifBlank { "A" },
                    color = FocusColors.TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = (size.value * 0.42f).sp
                )
            }
        }
    }
}

private fun Drawable.toSafeBitmap(sizePx: Int): Bitmap {
    if (this is BitmapDrawable && bitmap != null && !bitmap.isRecycled) {
        return Bitmap.createScaledBitmap(bitmap, sizePx, sizePx, true)
    }
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    setBounds(0, 0, sizePx, sizePx)
    draw(canvas)
    return bmp
}

@Composable
fun StatusPill(
    text: String,
    textColor: Color,
    containerColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        shape = CircleShape,
        border = BorderStroke(1.dp, textColor.copy(alpha = 0.25f))
    ) {
        Text(
            text = text,
            color = textColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LimitPickerDialog(
    title: String,
    initialMinutes: Int,
    lockedCurrentMinutes: Int? = null,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    var minutes by remember { mutableStateOf(initialMinutes.coerceIn(5, 180)) }
    val presets = listOf(10, 15, 20, 30, 45, 60, 90, 120)
    val requiresAiApproval = lockedCurrentMinutes != null && minutes > lockedCurrentMinutes

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FocusColors.Surface,
        title = { Text(title, color = FocusColors.TextPrimary) },
        text = {
            Column {
                Text(
                    text = "Daily allowance: ${FormatUtils.formatMinutesHuman(minutes)}",
                    color = if (requiresAiApproval) FocusColors.Indigo else FocusColors.Emerald,
                    style = MaterialTheme.typography.titleMedium
                )
                if (requiresAiApproval) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Raising above ${FormatUtils.formatMinutesHuman(lockedCurrentMinutes!!)} (+${minutes - lockedCurrentMinutes}m) requires convincing the AI Gatekeeper.",
                        color = FocusColors.Amber,
                        style = MaterialTheme.typography.labelSmall
                    )
                } else if (lockedCurrentMinutes != null && minutes < lockedCurrentMinutes) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Lowering the limit applies immediately.",
                        color = FocusColors.Emerald,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                Spacer(Modifier.height(10.dp))
                Slider(
                    value = minutes.toFloat(),
                    onValueChange = { minutes = it.toInt().coerceIn(5, 180) },
                    valueRange = 5f..180f,
                    colors = SliderDefaults.colors(
                        thumbColor = if (requiresAiApproval) FocusColors.Indigo else FocusColors.Emerald,
                        activeTrackColor = if (requiresAiApproval) FocusColors.Indigo else FocusColors.Emerald,
                        inactiveTrackColor = FocusColors.SurfaceElevated
                    )
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    presets.forEach { preset ->
                        val selected = minutes == preset
                        val isHigher = lockedCurrentMinutes != null && preset > lockedCurrentMinutes
                        val accent = if (isHigher) FocusColors.Indigo else FocusColors.Emerald
                        Surface(
                            color = if (selected) accent.copy(alpha = 0.18f) else FocusColors.SurfaceElevated,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(
                                1.dp,
                                if (selected) accent else FocusColors.SurfaceBorder
                            ),
                            modifier = Modifier.clickable { minutes = preset }
                        ) {
                            Text(
                                text = FormatUtils.formatMinutesHuman(preset),
                                color = if (selected) accent else FocusColors.TextSecondary,
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(minutes) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (requiresAiApproval) FocusColors.Indigo else FocusColors.Emerald
                )
            ) {
                Text(
                    text = if (requiresAiApproval) "Ask AI to Raise" else "Save Limit",
                    color = if (requiresAiApproval) Color(0xFF0A0D24) else Color(0xFF042218)
                )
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
fun PinPromptDialog(
    title: String,
    subtitle: String,
    isSettingNewPin: Boolean = false,
    onDismiss: () -> Unit,
    onVerifyOrSave: (String) -> Boolean
) {
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FocusColors.Surface,
        title = { Text(title, color = FocusColors.TextPrimary) },
        text = {
            Column {
                Text(subtitle, color = FocusColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = input,
                    onValueChange = { next ->
                        if (next.length <= 6 && next.all { it.isDigit() }) {
                            input = next
                            error = null
                        }
                    },
                    label = { Text("4–6 digit PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = error != null,
                    supportingText = error?.let { { Text(it, color = FocusColors.Coral) } },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (isSettingNewPin && input.length < 4) {
                        error = "Use at least 4 digits."
                    } else if (onVerifyOrSave(input)) {
                        onDismiss()
                    } else {
                        error = "Incorrect PIN."
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = FocusColors.Emerald)
            ) {
                Text(if (isSettingNewPin) "Save PIN" else "Unlock", color = Color(0xFF042218))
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
fun FocusSectionHeader(
    title: String,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title.uppercase(),
            color = FocusColors.TextMuted,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp
        )
        trailing?.invoke()
    }
}

@Composable
fun OutlinedActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = FocusColors.TextSecondary
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Text(text, color = accent, style = MaterialTheme.typography.labelLarge)
    }
}

package com.focusgate.app.ui.gatekeeper

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Tab
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.focusgate.app.ai.ChatMessage
import com.focusgate.app.ai.ChatRole
import com.focusgate.app.ai.GateRequestType
import com.focusgate.app.data.model.FocusRule
import com.focusgate.app.ui.components.FormatUtils
import com.focusgate.app.ui.components.StatusPill
import com.focusgate.app.ui.components.TargetIcon
import com.focusgate.app.ui.theme.FocusColors

data class GatekeeperUiState(
    val rule: FocusRule? = null,
    val isBrowserSite: Boolean = false,
    val usedMinutesToday: Int = 0,
    val priorPassesToday: Int = 0,
    val totalExtraMinutesToday: Int = 0,
    val cooldownRemainingSeconds: Int = 0,
    val messages: List<ChatMessage> = emptyList(),
    val isThinking: Boolean = false,
    val grantedMinutes: Int? = null,
    val deniedFinal: Boolean = false,
    val turnNumber: Int = 0,
    val maxTurns: Int = 4,
    val engineLabel: String = "FocusGate AI",
    val fallbackNote: String? = null,
    val requestType: GateRequestType = GateRequestType.TEMP_PASS,
    val requestedChangeLabel: String = "",
    val ruleChangeApplied: Boolean = false,
    val haggleRound: Int = 0,
    val maxHaggleRounds: Int = 2,
    val isFinalOffer: Boolean = false
)

@Composable
fun GatekeeperScreen(
    state: GatekeeperUiState,
    onSendArgument: (String) -> Unit,
    onAcceptPassAndReturn: () -> Unit,
    onSwitchBrowserTab: () -> Unit,
    onOpenSafePage: () -> Unit,
    onGoHome: () -> Unit
) {
    val rule = state.rule
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(state.messages.size, state.isThinking) {
        if (state.messages.isNotEmpty()) {
            listState.animateScrollToItem(state.messages.size - 1)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF0E111B),
                        FocusColors.GateBackground,
                        FocusColors.GateBackground
                    )
                )
            )
            .statusBarsPadding()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            // Header card: what was paused and why
            Surface(
                color = FocusColors.Surface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, FocusColors.Coral.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (rule != null) {
                        TargetIcon(
                            identifier = rule.identifier,
                            displayName = rule.displayName,
                            type = rule.type,
                            size = 46.dp
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(FocusColors.CoralDim),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Block, null, tint = FocusColors.Coral)
                        }
                    }

                    Spacer(Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (state.requestType.isRuleChange) {
                                state.requestType.displayTitle
                            } else {
                                rule?.displayName ?: "Paused"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = FocusColors.TextPrimary
                        )
                        Text(
                            text = when {
                                state.requestType.isRuleChange -> state.requestedChangeLabel.ifBlank { rule?.displayName ?: "Protected rule" }
                                state.isBrowserSite -> "Site paused · your browser stays open"
                                else -> "Daily limit reached · AI Gatekeeper"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (state.requestType.isRuleChange) FocusColors.Indigo else FocusColors.Coral
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusPill(
                                text = if (state.requestType.isRuleChange) {
                                    "Rule Change Request"
                                } else {
                                    "${state.usedMinutesToday}m / ${rule?.dailyLimitMinutes ?: 0}m used"
                                },
                                textColor = if (state.requestType.isRuleChange) FocusColors.Indigo else FocusColors.Coral,
                                containerColor = if (state.requestType.isRuleChange) FocusColors.IndigoDim else FocusColors.CoralDim
                            )
                            if (state.priorPassesToday > 0) {
                                StatusPill(
                                    text = "${state.priorPassesToday} passes (+${state.totalExtraMinutesToday}m)",
                                    textColor = FocusColors.Amber,
                                    containerColor = FocusColors.AmberDim
                                )
                            }
                        }
                    }
                }
            }

            // Engine badge + turn counter
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = FocusColors.Indigo,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = state.engineLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = FocusColors.Indigo
                    )
                }
                if (state.grantedMinutes == null && state.cooldownRemainingSeconds <= 0) {
                    Text(
                        text = "Turn ${state.turnNumber.coerceAtLeast(1)} / ${state.maxTurns}",
                        style = MaterialTheme.typography.labelSmall,
                        color = FocusColors.TextMuted
                    )
                }
            }

            // Fallback warning banner if Gemini key missing / offline
            AnimatedVisibility(visible = !state.fallbackNote.isNullOrBlank()) {
                Surface(
                    color = FocusColors.AmberDim,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    Text(
                        text = state.fallbackNote.orEmpty(),
                        color = FocusColors.Amber,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            // Conversation list
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(state.messages) { msg ->
                    ChatBubble(msg)
                }

                if (state.isThinking) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(FocusColors.SurfaceElevated)
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = FocusColors.Indigo
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Weighing your reason…",
                                color = FocusColors.TextSecondary,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Pass Granted / Rule Change Approved banner
            AnimatedVisibility(
                visible = state.grantedMinutes != null || state.ruleChangeApplied,
                enter = fadeIn() + scaleIn(initialScale = 0.94f)
            ) {
                Surface(
                    color = FocusColors.SkyDim,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, FocusColors.Sky.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = FocusColors.Sky,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when {
                                    state.ruleChangeApplied -> "Rule Change Approved"
                                    state.isFinalOffer -> "Final Offer: +${state.grantedMinutes ?: 0} min"
                                    else -> "Offer: +${state.grantedMinutes ?: 0} min"
                                },
                                color = FocusColors.Sky,
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = when {
                                state.ruleChangeApplied -> "Applied: ${state.requestedChangeLabel}"
                                state.isFinalOffer -> "Final offer — accept it to start the timer beside your clock, or step away."
                                else -> "Accept now to start the clock timer, or push back below if you genuinely need more (the AI is stubborn)."
                            },
                            color = FocusColors.TextSecondary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = onAcceptPassAndReturn,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = FocusColors.Sky)
                        ) {
                            Text(
                                text = if (state.ruleChangeApplied) {
                                    "Done"
                                } else {
                                    "Accept +${state.grantedMinutes ?: 0} min & Open"
                                },
                                color = Color(0xFF041C2B),
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // Cooldown banner when denied
            AnimatedVisibility(visible = state.cooldownRemainingSeconds > 0 && state.grantedMinutes == null) {
                Surface(
                    color = FocusColors.CoralDim,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, FocusColors.Coral.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Timer,
                            contentDescription = null,
                            tint = FocusColors.Coral,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "Access denied · cooling down",
                                color = FocusColors.Coral,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "You can try again in ${FormatUtils.formatSecondsCompact(state.cooldownRemainingSeconds)}",
                                color = FocusColors.TextSecondary,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }

            // Input bar stays open while arguing OR while pushing back on a non-final offer!
            val canPushBack = state.grantedMinutes != null && !state.isFinalOffer && !state.requestType.isRuleChange
            if ((state.grantedMinutes == null || canPushBack) && !state.ruleChangeApplied && state.cooldownRemainingSeconds <= 0 && !state.deniedFinal) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom
                ) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = {
                            Text(
                                if (canPushBack) {
                                    "Not enough? Argue why you need more (${state.maxHaggleRounds - state.haggleRound} left)…"
                                } else {
                                    "Explain exactly why you need it right now…"
                                },
                                color = FocusColors.TextMuted,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        maxLines = 4,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = FocusColors.Indigo,
                            unfocusedBorderColor = FocusColors.SurfaceBorder,
                            focusedContainerColor = FocusColors.Surface,
                            unfocusedContainerColor = FocusColors.Surface,
                            focusedTextColor = FocusColors.TextPrimary,
                            unfocusedTextColor = FocusColors.TextPrimary
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (draft.isNotBlank() && !state.isThinking) {
                                    onSendArgument(draft.trim())
                                    draft = ""
                                }
                            }
                        )
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = {
                            if (draft.isNotBlank() && !state.isThinking) {
                                onSendArgument(draft.trim())
                                draft = ""
                            }
                        },
                        enabled = draft.isNotBlank() && !state.isThinking,
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(
                                if (draft.isNotBlank() && !state.isThinking) FocusColors.Indigo else FocusColors.SurfaceElevated
                            )
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "Send",
                            tint = if (draft.isNotBlank() && !state.isThinking) Color(0xFF0A0D24) else FocusColors.TextMuted
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            // Exit actions (never kicks user out of the browser!)
            if (state.requestType.isRuleChange) {
                OutlinedButton(
                    onClick = onAcceptPassAndReturn,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, FocusColors.Emerald.copy(alpha = 0.45f))
                ) {
                    Text(
                        if (state.ruleChangeApplied) "Back to FocusGate" else "Keep Current Rule",
                        color = FocusColors.Emerald
                    )
                }
            } else if (state.isBrowserSite) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onSwitchBrowserTab,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, FocusColors.Emerald.copy(alpha = 0.45f))
                    ) {
                        Icon(Icons.Rounded.Tab, null, tint = FocusColors.Emerald, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Switch Tab", color = FocusColors.Emerald)
                    }
                    OutlinedButton(
                        onClick = onOpenSafePage,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, FocusColors.SurfaceBorder)
                    ) {
                        Icon(Icons.Rounded.OpenInBrowser, null, tint = FocusColors.TextSecondary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Safe Page", color = FocusColors.TextSecondary)
                    }
                }
            } else {
                OutlinedButton(
                    onClick = onGoHome,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, FocusColors.Emerald.copy(alpha = 0.45f))
                ) {
                    Icon(Icons.Rounded.Home, null, tint = FocusColors.Emerald, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Leave & Stay Focused", color = FocusColors.Emerald)
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(message: ChatMessage) {
    val isUser = message.role == ChatRole.USER
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            color = if (isUser) FocusColors.IndigoDim else FocusColors.SurfaceElevated,
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isUser) 16.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 16.dp
            ),
            modifier = Modifier
                .widthIn(max = 310.dp)
                .border(
                    width = 1.dp,
                    color = if (isUser) FocusColors.Indigo.copy(alpha = 0.35f) else FocusColors.SurfaceBorder,
                    shape = RoundedCornerShape(
                        topStart = 16.dp,
                        topEnd = 16.dp,
                        bottomStart = if (isUser) 16.dp else 4.dp,
                        bottomEnd = if (isUser) 4.dp else 16.dp
                    )
                )
        ) {
            Text(
                text = message.text,
                color = FocusColors.TextPrimary,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
    }
}

package com.focusgate.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.lifecycleScope
import com.focusgate.app.ai.ChatMessage
import com.focusgate.app.ai.ChatRole
import com.focusgate.app.ai.GateDecisionType
import com.focusgate.app.ai.GateRequestType
import com.focusgate.app.ai.GatekeeperContext
import com.focusgate.app.data.model.AiProvider
import com.focusgate.app.data.model.PolicyStatus
import com.focusgate.app.data.model.StrictnessLevel
import com.focusgate.app.data.model.TargetType
import com.focusgate.app.service.BrowserUrlDetector
import com.focusgate.app.service.ServiceStateHolder
import com.focusgate.app.ui.gatekeeper.GatekeeperScreen
import com.focusgate.app.ui.gatekeeper.GatekeeperUiState
import com.focusgate.app.ui.theme.FocusGateTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class GatekeeperActivity : ComponentActivity() {

    private lateinit var app: FocusGateApp
    private var uiState by mutableStateOf(GatekeeperUiState())
    private var targetId: String = ""
    private var isBrowserSite: Boolean = false
    private var browserPackage: String? = null
    private var requestType: GateRequestType = GateRequestType.TEMP_PASS
    private var requestedMinutes: Int = 0
    private var requestedString: String = ""
    private var requestedChangeLabel: String = ""
    private var lastOfferReply: String = ""
    private var lastOfferSummary: String = ""
    private var lastOfferEngine: String = ""
    private var lastOfferUserArgs: String = ""
    private var lastOfferMaxOverride: Int? = null
    private var isCommittingPass: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as FocusGateApp
        readExtras(intent)
        loadTargetState()

        setContent {
            FocusGateTheme {
                BackHandler {
                    when {
                        requestType.isRuleChange -> finish()
                        isBrowserSite -> handleOpenSafePage()
                        else -> handleGoHome()
                    }
                }

                LaunchedEffect(uiState.cooldownRemainingSeconds) {
                    if (uiState.cooldownRemainingSeconds > 0) {
                        delay(1000L)
                        val next = (uiState.cooldownRemainingSeconds - 1).coerceAtLeast(0)
                        uiState = uiState.copy(
                            cooldownRemainingSeconds = next,
                            deniedFinal = if (next == 0) false else uiState.deniedFinal
                        )
                    }
                }

                GatekeeperScreen(
                    state = uiState,
                    onSendArgument = { submitArgument(it) },
                    onAcceptPassAndReturn = { handleAcceptOrDone() },
                    onSwitchBrowserTab = { handleSwitchBrowserTab() },
                    onOpenSafePage = { handleOpenSafePage() },
                    onGoHome = { handleGoHome() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ServiceStateHolder.isOwnActivityVisible = true
    }

    override fun onPause() {
        ServiceStateHolder.isOwnActivityVisible = false
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readExtras(intent)
        loadTargetState()
    }

    private fun readExtras(intent: Intent?) {
        targetId = intent?.getStringExtra(EXTRA_TARGET_ID).orEmpty()
        isBrowserSite = intent?.getBooleanExtra(EXTRA_IS_BROWSER_SITE, false) ?: false
        browserPackage = intent?.getStringExtra(EXTRA_BROWSER_PACKAGE)
        val typeName = intent?.getStringExtra(EXTRA_REQUEST_TYPE)
        requestType = runCatching { GateRequestType.valueOf(typeName ?: "") }
            .getOrDefault(GateRequestType.TEMP_PASS)
        requestedMinutes = intent?.getIntExtra(EXTRA_REQUESTED_MINUTES, 0) ?: 0
        requestedString = intent?.getStringExtra(EXTRA_REQUESTED_STRING).orEmpty()
        requestedChangeLabel = intent?.getStringExtra(EXTRA_REQUEST_LABEL).orEmpty()
    }

    private fun loadTargetState() {
        val settings = app.preferences.current
        val initialEngine = when (settings.aiProvider) {
            AiProvider.GEMINI -> if (settings.geminiApiKey.isNotBlank()) "Gemini · ${settings.geminiModel}" else "Offline Coach"
            AiProvider.OPENAI_COMPAT -> settings.openAiModel
            AiProvider.LOCAL_ONLY -> "Offline Coach"
        }

        lifecycleScope.launch {
            val isRuleChange = requestType.isRuleChange
            val rule = if (targetId.isNotBlank()) app.repository.getRuleById(targetId) else null
            val usedSec = if (rule != null) app.repository.getUsageSecondsToday(rule.id) else 0
            val (priorPasses, extraMin) = if (rule != null) {
                app.repository.getGrantedStatsToday(rule.id)
            } else {
                0 to 0
            }
            val cooldownKey = if (isRuleChange) "rulechange:${rule?.id ?: targetId.ifBlank { "settings" }}" else targetId
            val cooldown = app.repository.getActiveCooldown(cooldownKey)
            val cdSec = cooldown?.let { ((it.expiresAtMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0) } ?: 0

            val openingLine = when {
                cdSec > 0 -> "This request was just denied (${cooldown?.lastDenialReason}). Wait out the cooldown before asking again."
                isRuleChange -> "You locked this boundary for a reason. Now you're asking to: $requestedChangeLabel. Convince me why this is a real, lasting change in your day-to-day obligations — not just an urge right now."
                rule != null -> "Your ${rule.dailyLimitMinutes}-minute limit on ${rule.displayName} is up for today. Why do you genuinely need to open it right now — and for how many minutes?"
                else -> "Daily limit reached. Why do you need access right now?"
            }

            uiState = GatekeeperUiState(
                rule = rule,
                isBrowserSite = isBrowserSite,
                usedMinutesToday = usedSec / 60,
                priorPassesToday = priorPasses,
                totalExtraMinutesToday = extraMin,
                cooldownRemainingSeconds = cdSec,
                messages = listOf(ChatMessage(ChatRole.AI, openingLine)),
                isThinking = false,
                grantedMinutes = null,
                deniedFinal = cdSec > 0,
                turnNumber = 0,
                maxTurns = 4,
                engineLabel = initialEngine,
                fallbackNote = if (settings.aiProvider == AiProvider.GEMINI && settings.geminiApiKey.isBlank()) {
                    "Add a Gemini API key in Settings for full AI reasoning (using Offline Coach for now)."
                } else {
                    null
                },
                requestType = requestType,
                requestedChangeLabel = requestedChangeLabel,
                ruleChangeApplied = false,
                haggleRound = 0,
                maxHaggleRounds = 2,
                isFinalOffer = false
            )
            lastOfferReply = ""
            lastOfferSummary = ""
            lastOfferEngine = ""
            lastOfferUserArgs = ""
            lastOfferMaxOverride = null
            isCommittingPass = false
        }
    }

    private fun submitArgument(text: String) {
        val rule = uiState.rule
        if (!requestType.isRuleChange && rule == null) return

        val currentOffer = if (!requestType.isRuleChange) uiState.grantedMinutes else null
        val isHaggling = currentOffer != null
        val nextTurn = if (isHaggling) uiState.turnNumber else uiState.turnNumber + 1
        val nextHaggleRound = if (isHaggling) uiState.haggleRound + 1 else 0
        val updatedMessages = uiState.messages + ChatMessage(ChatRole.USER, text)

        uiState = uiState.copy(
            messages = updatedMessages,
            isThinking = true,
            turnNumber = nextTurn
        )

        lifecycleScope.launch {
            val settings = app.preferences.current
            val ctx = GatekeeperContext(
                targetName = rule?.displayName ?: "FocusGate Settings",
                targetIdentifier = rule?.identifier ?: "settings",
                targetType = rule?.type ?: TargetType.APP,
                dailyLimitMinutes = rule?.dailyLimitMinutes ?: 0,
                usedMinutesToday = uiState.usedMinutesToday,
                priorPassesToday = uiState.priorPassesToday,
                totalExtraMinutesToday = uiState.totalExtraMinutesToday,
                strictness = settings.strictness,
                maxPassMinutes = settings.maxPassMinutes,
                cooldownMinutes = if (requestType.isRuleChange) maxOf(settings.cooldownMinutes, 15) else settings.cooldownMinutes,
                turnNumber = nextTurn,
                maxTurns = uiState.maxTurns,
                requestType = requestType,
                requestedChangeLabel = requestedChangeLabel,
                offeredMinutesSoFar = currentOffer,
                haggleRound = nextHaggleRound,
                maxHaggleRounds = uiState.maxHaggleRounds
            )

            val decision = app.aiEngine.evaluate(ctx, updatedMessages)
            val allUserArgs = updatedMessages
                .filter { it.role == ChatRole.USER }
                .joinToString(" | ") { it.text }

            if (requestType.isRuleChange) {
                val logTargetId = rule?.id ?: targetId.ifBlank { "settings" }
                val logDisplay = rule?.displayName ?: "FocusGate"
                val logType = rule?.type ?: TargetType.APP

                when (decision.decision) {
                    GateDecisionType.GRANT -> {
                        applyApprovedRuleChange(rule)
                        app.repository.recordRuleChangeOutcome(
                            targetId = logTargetId,
                            displayName = logDisplay,
                            targetType = logType,
                            requestTitle = requestType.displayTitle,
                            approved = true,
                            userArgument = allUserArgs,
                            aiReply = decision.reply,
                            reasonSummary = decision.reasonSummary,
                            engineLabel = decision.engineLabel
                        )
                        ServiceStateHolder.notifyRulesChanged()
                        uiState = uiState.copy(
                            messages = updatedMessages + ChatMessage(ChatRole.AI, decision.reply),
                            isThinking = false,
                            ruleChangeApplied = true,
                            engineLabel = decision.engineLabel,
                            fallbackNote = decision.fallbackNote
                        )
                    }

                    GateDecisionType.DENY -> {
                        app.repository.recordRuleChangeOutcome(
                            targetId = logTargetId,
                            displayName = logDisplay,
                            targetType = logType,
                            requestTitle = requestType.displayTitle,
                            approved = false,
                            userArgument = allUserArgs,
                            aiReply = decision.reply,
                            reasonSummary = decision.reasonSummary,
                            engineLabel = decision.engineLabel
                        )
                        val cdSec = maxOf(settings.cooldownMinutes, 15) * 60
                        uiState = uiState.copy(
                            messages = updatedMessages + ChatMessage(ChatRole.AI, decision.reply),
                            isThinking = false,
                            deniedFinal = true,
                            cooldownRemainingSeconds = cdSec,
                            engineLabel = decision.engineLabel,
                            fallbackNote = decision.fallbackNote
                        )
                    }

                    GateDecisionType.ASK_FOLLOWUP -> {
                        uiState = uiState.copy(
                            messages = updatedMessages + ChatMessage(ChatRole.AI, decision.reply),
                            isThinking = false,
                            engineLabel = decision.engineLabel,
                            fallbackNote = decision.fallbackNote
                        )
                    }
                }
                return@launch
            }

            // Standard TEMP_PASS flow (supports offer + stubborn counter-negotiation!)
            val activeRule = rule ?: return@launch
            when (decision.decision) {
                GateDecisionType.GRANT -> {
                    val maxOverride = if (decision.appTier == "passive_media" && decision.isValidContext) 180 else null
                    val effectiveMax = maxOverride ?: settings.maxPassMinutes
                    val offered = if (isHaggling && currentOffer != null) {
                        // Never shrink an already-legitimate offer during haggling; only hold or bump modestly!
                        decision.grantedMinutes.coerceIn(currentOffer, effectiveMax)
                    } else {
                        decision.grantedMinutes.coerceIn(1, effectiveMax)
                    }
                    val reachedFinal = nextHaggleRound >= uiState.maxHaggleRounds || offered >= effectiveMax
                    lastOfferReply = decision.reply
                    lastOfferSummary = decision.reasonSummary
                    lastOfferEngine = decision.engineLabel
                    lastOfferUserArgs = allUserArgs
                    lastOfferMaxOverride = maxOverride

                    uiState = uiState.copy(
                        messages = updatedMessages + ChatMessage(ChatRole.AI, decision.reply),
                        isThinking = false,
                        grantedMinutes = offered,
                        haggleRound = nextHaggleRound,
                        isFinalOffer = reachedFinal,
                        engineLabel = decision.engineLabel,
                        fallbackNote = decision.fallbackNote
                    )
                }

                GateDecisionType.DENY -> {
                    val cd = app.repository.recordDenial(
                        rule = activeRule,
                        userArgument = allUserArgs,
                        aiReply = decision.reply,
                        reasonSummary = decision.reasonSummary,
                        engineLabel = decision.engineLabel
                    )
                    val cdSec = ((cd.expiresAtMs - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(1)
                    uiState = uiState.copy(
                        messages = updatedMessages + ChatMessage(ChatRole.AI, decision.reply),
                        isThinking = false,
                        grantedMinutes = null,
                        isFinalOffer = false,
                        deniedFinal = true,
                        cooldownRemainingSeconds = cdSec,
                        engineLabel = decision.engineLabel,
                        fallbackNote = decision.fallbackNote
                    )
                }

                GateDecisionType.ASK_FOLLOWUP -> {
                    if (isHaggling && currentOffer != null) {
                        // Hold firm at the existing offer rather than dropping it
                        val reachedFinal = nextHaggleRound >= uiState.maxHaggleRounds
                        lastOfferReply = decision.reply
                        lastOfferEngine = decision.engineLabel
                        lastOfferUserArgs = allUserArgs
                        uiState = uiState.copy(
                            messages = updatedMessages + ChatMessage(ChatRole.AI, decision.reply),
                            isThinking = false,
                            grantedMinutes = currentOffer,
                            haggleRound = nextHaggleRound,
                            isFinalOffer = reachedFinal,
                            engineLabel = decision.engineLabel,
                            fallbackNote = decision.fallbackNote
                        )
                    } else {
                        uiState = uiState.copy(
                            messages = updatedMessages + ChatMessage(ChatRole.AI, decision.reply),
                            isThinking = false,
                            engineLabel = decision.engineLabel,
                            fallbackNote = decision.fallbackNote
                        )
                    }
                }
            }
        }
    }

    private suspend fun applyApprovedRuleChange(rule: com.focusgate.app.data.model.FocusRule?) {
        when (requestType) {
            GateRequestType.INCREASE_LIMIT -> {
                if (rule != null && requestedMinutes > 0) {
                    app.repository.setRulePolicy(rule.id, PolicyStatus.LIMITED, requestedMinutes)
                }
            }
            GateRequestType.MAKE_ESSENTIAL -> {
                if (rule != null) {
                    app.repository.setRulePolicy(rule.id, PolicyStatus.ESSENTIAL, 0)
                }
            }
            GateRequestType.DELETE_RULE -> {
                if (rule != null) {
                    app.repository.deleteRule(rule.id)
                }
            }
            GateRequestType.RESET_TODAY -> {
                app.repository.resetTodayUsage()
            }
            GateRequestType.LOOSEN_STRICTNESS -> {
                val targetLevel = runCatching { StrictnessLevel.valueOf(requestedString) }.getOrNull()
                if (targetLevel != null) {
                    app.preferences.update { it.copy(strictness = targetLevel) }
                }
            }
            GateRequestType.INCREASE_MAX_PASS -> {
                if (requestedMinutes in 5..30) {
                    app.preferences.update { it.copy(maxPassMinutes = requestedMinutes) }
                }
            }
            GateRequestType.DECREASE_COOLDOWN -> {
                if (requestedMinutes in 1..30) {
                    app.preferences.update { it.copy(cooldownMinutes = requestedMinutes) }
                }
            }
            GateRequestType.TEMP_PASS -> Unit
        }
    }

    private fun handleAcceptOrDone() {
        val activeRule = uiState.rule
        val acceptedMin = uiState.grantedMinutes
        if (!requestType.isRuleChange && activeRule != null && acceptedMin != null) {
            if (isCommittingPass) return
            isCommittingPass = true
            lifecycleScope.launch {
                app.repository.grantTemporaryPass(
                    rule = activeRule,
                    minutes = acceptedMin,
                    userArgument = lastOfferUserArgs,
                    aiReply = lastOfferReply,
                    reasonSummary = lastOfferSummary,
                    engineLabel = lastOfferEngine,
                    maxOverrideMinutes = lastOfferMaxOverride
                )
                ServiceStateHolder.notifyRulesChanged()
                finish()
            }
        } else {
            finish()
        }
    }

    private fun handleSwitchBrowserTab() {
        // Send user cleanly away from the blocked site with only a brief animation guard
        // (if they tap back into the blocked tab, the solid shield slams right back down).
        ServiceStateHolder.suppressTargetTemporarily(targetId, 1_500L)
        ServiceStateHolder.requestOpenBrowserTabSwitcher(browserPackage)
        finish()
    }

    private fun handleOpenSafePage() {
        ServiceStateHolder.suppressTargetTemporarily(targetId, 1_800L)
        BrowserUrlDetector.openSafePageInBrowser(this, browserPackage)
        finish()
    }

    private fun handleGoHome() {
        val home = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(home)
        finish()
    }

    companion object {
        const val EXTRA_TARGET_ID = "extra_target_id"
        const val EXTRA_IS_BROWSER_SITE = "extra_is_browser_site"
        const val EXTRA_BROWSER_PACKAGE = "extra_browser_package"
        const val EXTRA_REQUEST_TYPE = "extra_request_type"
        const val EXTRA_REQUESTED_MINUTES = "extra_requested_minutes"
        const val EXTRA_REQUESTED_STRING = "extra_requested_string"
        const val EXTRA_REQUEST_LABEL = "extra_request_label"

        fun launchRuleChange(
            context: Context,
            requestType: GateRequestType,
            targetId: String = "settings",
            changeLabel: String,
            requestedMinutes: Int = 0,
            requestedString: String = ""
        ) {
            val intent = Intent(context, GatekeeperActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(EXTRA_TARGET_ID, targetId)
                putExtra(EXTRA_IS_BROWSER_SITE, false)
                putExtra(EXTRA_REQUEST_TYPE, requestType.name)
                putExtra(EXTRA_REQUESTED_MINUTES, requestedMinutes)
                putExtra(EXTRA_REQUESTED_STRING, requestedString)
                putExtra(EXTRA_REQUEST_LABEL, changeLabel)
            }
            context.startActivity(intent)
        }
    }
}

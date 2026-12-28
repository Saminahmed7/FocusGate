package com.focusgate.app.ai

import com.focusgate.app.data.model.StrictnessLevel
import com.focusgate.app.data.model.TargetType

enum class ChatRole {
    AI,
    USER
}

data class ChatMessage(
    val role: ChatRole,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis()
)

enum class GateDecisionType {
    ASK_FOLLOWUP,
    GRANT,
    DENY
}

enum class GateRequestType(val displayTitle: String) {
    TEMP_PASS("Temporary Pass"),
    INCREASE_LIMIT("Increase Daily Limit"),
    MAKE_ESSENTIAL("Mark as Essential (Unlimited)"),
    DELETE_RULE("Delete Limit Rule"),
    RESET_TODAY("Reset Today's Usage"),
    LOOSEN_STRICTNESS("Loosen AI Strictness"),
    INCREASE_MAX_PASS("Increase Max Pass Length"),
    DECREASE_COOLDOWN("Decrease Denial Cooldown");

    val isRuleChange: Boolean get() = this != TEMP_PASS
}

data class GatekeeperContext(
    val targetName: String,
    val targetIdentifier: String,
    val targetType: TargetType,
    val dailyLimitMinutes: Int,
    val usedMinutesToday: Int,
    val priorPassesToday: Int,
    val totalExtraMinutesToday: Int,
    val strictness: StrictnessLevel,
    val maxPassMinutes: Int,
    val cooldownMinutes: Int,
    val turnNumber: Int,
    val maxTurns: Int = 4,
    val requestType: GateRequestType = GateRequestType.TEMP_PASS,
    val requestedChangeLabel: String = "",
    val offeredMinutesSoFar: Int? = null,
    val haggleRound: Int = 0,
    val maxHaggleRounds: Int = 2
)

data class GatekeeperDecision(
    val decision: GateDecisionType,
    val reply: String,
    val grantedMinutes: Int = 0,
    val reasonSummary: String = "",
    val engineLabel: String = "Local",
    val fallbackNote: String? = null,
    val appTier: String = "high_dopamine",
    val isValidContext: Boolean = false
)

data class ConnectionTestResult(
    val success: Boolean,
    val message: String,
    val latencyMs: Long = 0L
)

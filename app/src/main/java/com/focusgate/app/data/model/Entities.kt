package com.focusgate.app.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class TargetType {
    APP,
    WEBSITE
}

enum class PolicyStatus {
    ESSENTIAL,
    LIMITED,
    UNREVIEWED
}

enum class AiProvider(val displayName: String) {
    GEMINI("Gemini API"),
    OPENAI_COMPAT("OpenAI-Compatible"),
    LOCAL_ONLY("Offline Smart Coach")
}

enum class StrictnessLevel(val displayName: String, val shortHint: String) {
    GENTLE("Gentle", "Nudges you to reflect; easier to convince for reasonable breaks."),
    FIRM("Firm & Fair", "Challenges vague excuses; grants short passes only for real needs."),
    STRICT("Strict Coach", "Very hard to convince; rejects browsing and grants brief focused passes.")
}

@Entity(tableName = "focus_rules")
data class FocusRule(
    @PrimaryKey val id: String, // "app:<pkg>" or "web:<domain>"
    val type: TargetType,
    val identifier: String, // packageName or normalized root domain
    val displayName: String,
    val status: PolicyStatus,
    val dailyLimitMinutes: Int,
    val discoveredTotalMs: Long = 0L,
    val lastSeenAt: Long = 0L,
    val isUserCreated: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val dailyLimitSeconds: Int
        get() = (dailyLimitMinutes.coerceAtLeast(1)) * 60

    companion object {
        fun appId(packageName: String) = "app:$packageName"
        fun webId(domain: String) = "web:$domain"
    }
}

@Entity(
    tableName = "daily_usage",
    primaryKeys = ["targetId", "dateKey"]
)
data class DailyUsageRecord(
    val targetId: String,
    val dateKey: String,
    val usedSeconds: Int = 0,
    val extraGrantedSeconds: Int = 0,
    val blockedAttempts: Int = 0,
    val lastUpdatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "active_passes")
data class ActivePass(
    @PrimaryKey val targetId: String,
    val grantedAtMs: Long,
    val expiresAtMs: Long,
    val grantedMinutes: Int,
    val reasonSummary: String,
    val dateKey: String
)

@Entity(tableName = "cooldowns")
data class CooldownEntry(
    @PrimaryKey val targetId: String,
    val expiresAtMs: Long,
    val lastDenialReason: String
)

@Entity(tableName = "gate_logs")
data class GateLogEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val targetId: String,
    val displayName: String,
    val targetType: TargetType,
    val timestampMs: Long,
    val dateKey: String,
    val decision: String, // "GRANTED" or "DENIED"
    val grantedMinutes: Int,
    val userArgument: String,
    val aiReply: String,
    val aiEngine: String
)

data class FocusSettings(
    val onboardingComplete: Boolean = false,
    val aiProvider: AiProvider = AiProvider.LOCAL_ONLY,
    val geminiApiKey: String = "",
    val geminiModel: String = "gemini-3.5-flash-lite",
    val openAiBaseUrl: String = "https://api.openai.com/v1",
    val openAiApiKey: String = "",
    val openAiModel: String = "gpt-4o-mini",
    val strictness: StrictnessLevel = StrictnessLevel.FIRM,
    val maxPassMinutes: Int = 15,
    val cooldownMinutes: Int = 5,
    val pinHash: String? = null,
    // Status bar clock-adjacent timer overlay
    val timerOverlayEnabled: Boolean = true,
    val timerOffsetXdp: Float = 58f,
    val timerOffsetYdp: Float = 7f,
    val timerFontSizeSp: Float = 11f,
    val timerOpacity: Float = 0.96f,
    val timerShowBgPill: Boolean = true,
    val ongoingNotificationEnabled: Boolean = false,
    val keepAliveServiceEnabled: Boolean = true,
    val extraBrowserPackages: Set<String> = emptySet(),
    val bankingPackages: Set<String> = emptySet(),
    val autoPauseForBanking: Boolean = true,
    val pausedForBankingPkg: String? = null,
    val lastResetDateKey: String = "",
    val updateRepo: String = "Saminahmed7/FocusGate",
    val updateGithubToken: String = ""
) {
    val isPinEnabled: Boolean get() = !pinHash.isNullOrBlank()
}

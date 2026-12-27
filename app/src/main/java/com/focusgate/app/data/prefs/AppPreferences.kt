package com.focusgate.app.data.prefs

import android.content.Context
import android.content.SharedPreferences
import com.focusgate.app.data.model.AiProvider
import com.focusgate.app.data.model.FocusSettings
import com.focusgate.app.data.model.StrictnessLevel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest

class AppPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<FocusSettings> = _settings.asStateFlow()

    val current: FocusSettings
        get() = _settings.value

    private fun load(): FocusSettings {
        val providerName = prefs.getString(KEY_AI_PROVIDER, AiProvider.LOCAL_ONLY.name)
        val provider = runCatching { AiProvider.valueOf(providerName ?: "") }.getOrDefault(AiProvider.LOCAL_ONLY)
        val strictnessName = prefs.getString(KEY_STRICTNESS, StrictnessLevel.FIRM.name)
        val strictness = runCatching { StrictnessLevel.valueOf(strictnessName ?: "") }.getOrDefault(StrictnessLevel.FIRM)
        val extraBrowsers = prefs.getStringSet(KEY_EXTRA_BROWSERS, emptySet())?.toSet() ?: emptySet()
        val bankingPkgs = prefs.getStringSet(KEY_BANKING_PACKAGES, emptySet())?.toSet() ?: emptySet()

        return FocusSettings(
            onboardingComplete = prefs.getBoolean(KEY_ONBOARDING_COMPLETE, false),
            aiProvider = provider,
            geminiApiKey = KeystoreCipher.decrypt(prefs.getString(KEY_GEMINI_API_KEY, "")),
            geminiModel = prefs.getString(KEY_GEMINI_MODEL, "gemini-3.5-flash-lite") ?: "gemini-3.5-flash-lite",
            openAiBaseUrl = prefs.getString(KEY_OPENAI_BASE_URL, "https://api.openai.com/v1") ?: "https://api.openai.com/v1",
            openAiApiKey = KeystoreCipher.decrypt(prefs.getString(KEY_OPENAI_API_KEY, "")),
            openAiModel = prefs.getString(KEY_OPENAI_MODEL, "gpt-4o-mini") ?: "gpt-4o-mini",
            strictness = strictness,
            maxPassMinutes = prefs.getInt(KEY_MAX_PASS_MINUTES, 15).coerceIn(5, 30),
            cooldownMinutes = prefs.getInt(KEY_COOLDOWN_MINUTES, 5).coerceIn(1, 30),
            pinHash = prefs.getString(KEY_PIN_HASH, null),
            timerOverlayEnabled = prefs.getBoolean(KEY_TIMER_ENABLED, true),
            timerOffsetXdp = prefs.getFloat(KEY_TIMER_X, 58f),
            timerOffsetYdp = prefs.getFloat(KEY_TIMER_Y, 7f),
            timerFontSizeSp = prefs.getFloat(KEY_TIMER_SIZE, 11f),
            timerOpacity = prefs.getFloat(KEY_TIMER_OPACITY, 0.96f),
            timerShowBgPill = prefs.getBoolean(KEY_TIMER_BG_PILL, true),
            ongoingNotificationEnabled = prefs.getBoolean(KEY_ONGOING_NOTIF, false),
            keepAliveServiceEnabled = prefs.getBoolean(KEY_KEEPALIVE_ENABLED, true),
            extraBrowserPackages = extraBrowsers,
            bankingPackages = bankingPkgs,
            autoPauseForBanking = prefs.getBoolean(KEY_AUTO_PAUSE_BANKING, true),
            pausedForBankingPkg = prefs.getString(KEY_PAUSED_BANKING_PKG, null),
            lastResetDateKey = prefs.getString(KEY_LAST_RESET_DATE, "") ?: "",
            updateRepo = prefs.getString(KEY_UPDATE_REPO, "Saminahmed7/FocusGate") ?: "Saminahmed7/FocusGate",
            updateGithubToken = KeystoreCipher.decrypt(prefs.getString(KEY_UPDATE_TOKEN, ""))
        )
    }

    fun update(transform: (FocusSettings) -> FocusSettings) {
        val next = transform(_settings.value)
        prefs.edit().apply {
            putBoolean(KEY_ONBOARDING_COMPLETE, next.onboardingComplete)
            putString(KEY_AI_PROVIDER, next.aiProvider.name)
            if (next.geminiApiKey != _settings.value.geminiApiKey) {
                putString(KEY_GEMINI_API_KEY, KeystoreCipher.encrypt(next.geminiApiKey.replace(Regex("\\s+"), "")))
            }
            putString(KEY_GEMINI_MODEL, next.geminiModel.trim().ifBlank { "gemini-3.5-flash-lite" })
            putString(KEY_OPENAI_BASE_URL, next.openAiBaseUrl.trim().trimEnd('/'))
            if (next.openAiApiKey != _settings.value.openAiApiKey) {
                putString(KEY_OPENAI_API_KEY, KeystoreCipher.encrypt(next.openAiApiKey.trim()))
            }
            putString(KEY_OPENAI_MODEL, next.openAiModel.trim().ifBlank { "gpt-4o-mini" })
            putString(KEY_STRICTNESS, next.strictness.name)
            putInt(KEY_MAX_PASS_MINUTES, next.maxPassMinutes.coerceIn(5, 30))
            putInt(KEY_COOLDOWN_MINUTES, next.cooldownMinutes.coerceIn(1, 30))
            if (next.pinHash.isNullOrBlank()) remove(KEY_PIN_HASH) else putString(KEY_PIN_HASH, next.pinHash)
            putBoolean(KEY_TIMER_ENABLED, next.timerOverlayEnabled)
            putFloat(KEY_TIMER_X, next.timerOffsetXdp.coerceIn(0f, 340f))
            putFloat(KEY_TIMER_Y, next.timerOffsetYdp.coerceIn(0f, 120f))
            putFloat(KEY_TIMER_SIZE, next.timerFontSizeSp.coerceIn(8f, 18f))
            putFloat(KEY_TIMER_OPACITY, next.timerOpacity.coerceIn(0.35f, 1f))
            putBoolean(KEY_TIMER_BG_PILL, next.timerShowBgPill)
            putBoolean(KEY_ONGOING_NOTIF, next.ongoingNotificationEnabled)
            putBoolean(KEY_KEEPALIVE_ENABLED, next.keepAliveServiceEnabled)
            putStringSet(KEY_EXTRA_BROWSERS, next.extraBrowserPackages)
            putStringSet(KEY_BANKING_PACKAGES, next.bankingPackages)
            putBoolean(KEY_AUTO_PAUSE_BANKING, next.autoPauseForBanking)
            if (next.pausedForBankingPkg.isNullOrBlank()) {
                remove(KEY_PAUSED_BANKING_PKG)
            } else {
                putString(KEY_PAUSED_BANKING_PKG, next.pausedForBankingPkg)
            }
            putString(KEY_LAST_RESET_DATE, next.lastResetDateKey)
            putString(KEY_UPDATE_REPO, next.updateRepo.trim().ifBlank { "Saminahmed7/FocusGate" })
            if (next.updateGithubToken != _settings.value.updateGithubToken) {
                putString(KEY_UPDATE_TOKEN, KeystoreCipher.encrypt(next.updateGithubToken.replace(Regex("\\s+"), "")))
            }
        }.apply()
        _settings.value = next
    }

    fun setPin(pin: String?) {
        val hash = if (pin.isNullOrBlank()) null else hashPin(pin)
        update { it.copy(pinHash = hash) }
    }

    fun verifyPin(pin: String): Boolean {
        val stored = _settings.value.pinHash ?: return true
        return hashPin(pin) == stored
    }

    private fun hashPin(pin: String): String {
        val salted = "focusgate_salt_v1:$pin"
        val digest = MessageDigest.getInstance("SHA-256").digest(salted.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val PREFS_NAME = "focusgate_prefs"
        private const val KEY_ONBOARDING_COMPLETE = "onboarding_complete"
        private const val KEY_AI_PROVIDER = "ai_provider"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_OPENAI_BASE_URL = "openai_base_url"
        private const val KEY_OPENAI_API_KEY = "openai_api_key"
        private const val KEY_OPENAI_MODEL = "openai_model"
        private const val KEY_STRICTNESS = "strictness"
        private const val KEY_MAX_PASS_MINUTES = "max_pass_minutes"
        private const val KEY_COOLDOWN_MINUTES = "cooldown_minutes"
        private const val KEY_PIN_HASH = "pin_hash"
        private const val KEY_TIMER_ENABLED = "timer_enabled"
        private const val KEY_TIMER_X = "timer_x_dp"
        private const val KEY_TIMER_Y = "timer_y_dp"
        private const val KEY_TIMER_SIZE = "timer_size_sp"
        private const val KEY_TIMER_OPACITY = "timer_opacity"
        private const val KEY_TIMER_BG_PILL = "timer_bg_pill"
        private const val KEY_ONGOING_NOTIF = "ongoing_notif_v2"
        private const val KEY_KEEPALIVE_ENABLED = "keepalive_enabled"
        private const val KEY_EXTRA_BROWSERS = "extra_browsers"
        private const val KEY_BANKING_PACKAGES = "banking_packages"
        private const val KEY_AUTO_PAUSE_BANKING = "auto_pause_banking"
        private const val KEY_PAUSED_BANKING_PKG = "paused_banking_pkg"
        private const val KEY_LAST_RESET_DATE = "last_reset_date"
        private const val KEY_UPDATE_REPO = "update_repo"
        private const val KEY_UPDATE_TOKEN = "update_github_token"
    }
}

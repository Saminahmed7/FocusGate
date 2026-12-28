package com.focusgate.app.data

import android.content.Context
import com.focusgate.app.data.db.FocusDao
import com.focusgate.app.data.model.ActivePass
import com.focusgate.app.data.model.CooldownEntry
import com.focusgate.app.data.model.DailyUsageRecord
import com.focusgate.app.data.model.FocusRule
import com.focusgate.app.data.model.GateLogEntry
import com.focusgate.app.data.model.PolicyStatus
import com.focusgate.app.data.model.TargetType
import com.focusgate.app.data.prefs.AppPreferences
import com.focusgate.app.data.usage.DomainNormalizer
import com.focusgate.app.data.usage.UsageDiscoveryManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.time.LocalDate

class FocusRepository(
    private val context: Context,
    private val dao: FocusDao,
    private val preferences: AppPreferences
) {
    fun todayKey(): String = LocalDate.now().toString()

    fun observeAllRules(): Flow<List<FocusRule>> = dao.observeAllRules()
    fun observeTodayUsage(): Flow<List<DailyUsageRecord>> = dao.observeUsageForDate(todayKey())
    fun observeActivePasses(): Flow<List<ActivePass>> = dao.observeActivePasses()
    fun observeLogs(): Flow<List<GateLogEntry>> = dao.observeLogs()
    fun observeRuleById(id: String): Flow<FocusRule?> = dao.observeRuleById(id)

    suspend fun getAllRules(): List<FocusRule> = dao.getAllRules()
    suspend fun getRuleById(id: String): FocusRule? = dao.getRuleById(id)

    suspend fun ensureDayRollover() = withContext(Dispatchers.IO) {
        val today = todayKey()
        val now = System.currentTimeMillis()
        dao.pruneExpiredPasses(now)
        dao.pruneExpiredCooldowns(now)
        if (preferences.current.lastResetDateKey != today) {
            preferences.update { it.copy(lastResetDateKey = today) }
        }
    }

    suspend fun seedStarterSiteSuggestionsIfEmpty() = withContext(Dispatchers.IO) {
        if (dao.countRules() > 0) return@withContext
        val starters = UsageDiscoveryManager.starterSites.map { preset ->
            FocusRule(
                id = FocusRule.webId(preset.domain),
                type = TargetType.WEBSITE,
                identifier = preset.domain,
                displayName = preset.displayName,
                status = if (preset.defaultSelected) PolicyStatus.LIMITED else PolicyStatus.UNREVIEWED,
                dailyLimitMinutes = preset.suggestedMinutes,
                discoveredTotalMs = 0L,
                lastSeenAt = 0L,
                isUserCreated = false
            )
        }
        dao.upsertRules(starters)
    }

    /**
     * Scans UsageStatsManager for the past 7 days and adds newly discovered apps
     * (keeping any rules the user already configured). Also seeds today's usage baseline
     * for apps that haven't been counted yet today so limits feel immediately accurate.
     */
    suspend fun syncDiscoveredApps(): List<FocusRule> = withContext(Dispatchers.IO) {
        val discovered = UsageDiscoveryManager.queryMostUsedApps(context, days = 7, includeZeroUsageInstalled = true)
        val existingMap = dao.getAllRules().associateBy { it.id }
        val toUpsert = mutableListOf<FocusRule>()

        for (app in discovered) {
            val id = FocusRule.appId(app.packageName)
            val existing = existingMap[id]
            if (existing == null) {
                toUpsert.add(UsageDiscoveryManager.defaultRuleForDiscoveredApp(app))
            } else {
                toUpsert.add(
                    existing.copy(
                        displayName = app.label,
                        discoveredTotalMs = app.total7DayMs,
                        lastSeenAt = maxOf(existing.lastSeenAt, app.lastTimeUsedMs)
                    )
                )
            }
        }
        if (toUpsert.isNotEmpty()) {
            dao.upsertRules(toUpsert)
        }

        // Seed today's usage seconds from UsageStatsManager if higher than tracked seconds
        if (UsageDiscoveryManager.isUsageAccessGranted(context)) {
            val today = todayKey()
            val todayUsage = UsageDiscoveryManager.queryTodayAppUsageSeconds(context)
            for ((pkg, seconds) in todayUsage) {
                val id = FocusRule.appId(pkg)
                val existing = dao.getUsage(id, today)
                if (existing == null || seconds > existing.usedSeconds) {
                    dao.upsertUsage(
                        DailyUsageRecord(
                            targetId = id,
                            dateKey = today,
                            usedSeconds = seconds,
                            extraGrantedSeconds = existing?.extraGrantedSeconds ?: 0,
                            blockedAttempts = existing?.blockedAttempts ?: 0
                        )
                    )
                }
            }
        }

        dao.getAllRules()
    }

    suspend fun setRulePolicy(
        ruleId: String,
        status: PolicyStatus,
        dailyLimitMinutes: Int
    ) = withContext(Dispatchers.IO) {
        dao.updateRulePolicy(
            id = ruleId,
            status = status,
            limitMinutes = dailyLimitMinutes.coerceIn(1, 720),
            updatedAt = System.currentTimeMillis()
        )
    }

    suspend fun addOrUpdateWebsiteRule(
        rawDomain: String,
        displayName: String? = null,
        status: PolicyStatus = PolicyStatus.LIMITED,
        dailyLimitMinutes: Int = 30
    ): FocusRule? = withContext(Dispatchers.IO) {
        val normalized = DomainNormalizer.normalize(rawDomain) ?: return@withContext null
        val id = FocusRule.webId(normalized)
        val existing = dao.getRuleById(id)
        val rule = FocusRule(
            id = id,
            type = TargetType.WEBSITE,
            identifier = normalized,
            displayName = displayName?.takeIf { it.isNotBlank() } ?: DomainNormalizer.prettyName(normalized),
            status = status,
            dailyLimitMinutes = dailyLimitMinutes.coerceIn(1, 720),
            discoveredTotalMs = existing?.discoveredTotalMs ?: 0L,
            lastSeenAt = existing?.lastSeenAt ?: System.currentTimeMillis(),
            isUserCreated = true,
            updatedAt = System.currentTimeMillis()
        )
        dao.upsertRule(rule)
        rule
    }

    suspend fun deleteRule(ruleId: String) = withContext(Dispatchers.IO) {
        dao.deleteRule(ruleId)
        dao.deleteActivePass(ruleId)
        dao.deleteCooldown(ruleId)
    }

    /**
     * Records active usage seconds for an app or browser domain.
     * If it's a previously unseen browser domain and has crossed the discovery threshold,
     * automatically registers it as UNREVIEWED so FocusGate can ask the user about it.
     */
    suspend fun recordUsageSeconds(
        targetId: String,
        deltaSeconds: Int,
        normalizedDomain: String? = null
    ) = withContext(Dispatchers.IO) {
        if (deltaSeconds <= 0) return@withContext
        val today = todayKey()
        val now = System.currentTimeMillis()
        val existing = dao.getUsage(targetId, today)
        val nextUsed = (existing?.usedSeconds ?: 0) + deltaSeconds
        dao.upsertUsage(
            DailyUsageRecord(
                targetId = targetId,
                dateKey = today,
                usedSeconds = nextUsed,
                extraGrantedSeconds = existing?.extraGrantedSeconds ?: 0,
                blockedAttempts = existing?.blockedAttempts ?: 0,
                lastUpdatedAt = now
            )
        )

        val rule = dao.getRuleById(targetId)
        if (rule != null) {
            dao.updateRuleDiscoveryStats(
                id = targetId,
                totalMs = rule.discoveredTotalMs + (deltaSeconds * 1000L),
                lastSeenAt = now
            )
        } else if (normalizedDomain != null && nextUsed >= 90) {
            // Auto-discover browser site once user spends 90+ seconds on it today
            dao.upsertRule(
                FocusRule(
                    id = FocusRule.webId(normalizedDomain),
                    type = TargetType.WEBSITE,
                    identifier = normalizedDomain,
                    displayName = DomainNormalizer.prettyName(normalizedDomain),
                    status = PolicyStatus.UNREVIEWED,
                    dailyLimitMinutes = 30,
                    discoveredTotalMs = nextUsed * 1000L,
                    lastSeenAt = now,
                    isUserCreated = false
                )
            )
        }
    }

    suspend fun getUsageSecondsToday(targetId: String): Int = withContext(Dispatchers.IO) {
        dao.getUsage(targetId, todayKey())?.usedSeconds ?: 0
    }

    suspend fun incrementBlockedAttempt(targetId: String) = withContext(Dispatchers.IO) {
        val today = todayKey()
        val existing = dao.getUsage(targetId, today)
        dao.upsertUsage(
            DailyUsageRecord(
                targetId = targetId,
                dateKey = today,
                usedSeconds = existing?.usedSeconds ?: 0,
                extraGrantedSeconds = existing?.extraGrantedSeconds ?: 0,
                blockedAttempts = (existing?.blockedAttempts ?: 0) + 1,
                lastUpdatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun getValidActivePass(targetId: String): ActivePass? = withContext(Dispatchers.IO) {
        val pass = dao.getActivePass(targetId) ?: return@withContext null
        if (pass.expiresAtMs <= System.currentTimeMillis()) {
            dao.deleteActivePass(targetId)
            null
        } else {
            pass
        }
    }

    suspend fun grantTemporaryPass(
        rule: FocusRule,
        minutes: Int,
        userArgument: String,
        aiReply: String,
        reasonSummary: String,
        engineLabel: String,
        maxOverrideMinutes: Int? = null
    ): ActivePass = withContext(Dispatchers.IO) {
        val cap = if (maxOverrideMinutes != null) {
            maxOverrideMinutes.coerceIn(1, 180)
        } else {
            preferences.current.maxPassMinutes
        }
        val clampedMinutes = minutes.coerceIn(1, cap)
        val now = System.currentTimeMillis()
        val expires = now + clampedMinutes * 60_000L
        val today = todayKey()
        val pass = ActivePass(
            targetId = rule.id,
            grantedAtMs = now,
            expiresAtMs = expires,
            grantedMinutes = clampedMinutes,
            reasonSummary = reasonSummary,
            dateKey = today
        )
        dao.upsertActivePass(pass)
        dao.deleteCooldown(rule.id)

        val existingUsage = dao.getUsage(rule.id, today)
        dao.upsertUsage(
            DailyUsageRecord(
                targetId = rule.id,
                dateKey = today,
                usedSeconds = existingUsage?.usedSeconds ?: 0,
                extraGrantedSeconds = (existingUsage?.extraGrantedSeconds ?: 0) + (clampedMinutes * 60),
                blockedAttempts = existingUsage?.blockedAttempts ?: 0,
                lastUpdatedAt = now
            )
        )

        dao.insertLog(
            GateLogEntry(
                targetId = rule.id,
                displayName = rule.displayName,
                targetType = rule.type,
                timestampMs = now,
                dateKey = today,
                decision = "GRANTED",
                grantedMinutes = clampedMinutes,
                userArgument = userArgument,
                aiReply = aiReply,
                aiEngine = engineLabel
            )
        )
        pass
    }

    suspend fun recordDenial(
        rule: FocusRule,
        userArgument: String,
        aiReply: String,
        reasonSummary: String,
        engineLabel: String
    ): CooldownEntry = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val cooldownMs = preferences.current.cooldownMinutes * 60_000L
        val entry = CooldownEntry(
            targetId = rule.id,
            expiresAtMs = now + cooldownMs,
            lastDenialReason = reasonSummary
        )
        dao.upsertCooldown(entry)
        dao.insertLog(
            GateLogEntry(
                targetId = rule.id,
                displayName = rule.displayName,
                targetType = rule.type,
                timestampMs = now,
                dateKey = todayKey(),
                decision = "DENIED",
                grantedMinutes = 0,
                userArgument = userArgument,
                aiReply = aiReply,
                aiEngine = engineLabel
            )
        )
        entry
    }

    suspend fun getActiveCooldown(targetId: String): CooldownEntry? = withContext(Dispatchers.IO) {
        val cd = dao.getCooldown(targetId) ?: return@withContext null
        if (cd.expiresAtMs <= System.currentTimeMillis()) {
            dao.deleteCooldown(targetId)
            null
        } else {
            cd
        }
    }

    suspend fun getGrantedStatsToday(targetId: String): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val today = todayKey()
        dao.countGrantedPassesToday(targetId, today) to dao.sumGrantedMinutesToday(targetId, today)
    }

    suspend fun findMatchingWebsiteRule(normalizedDomain: String): FocusRule? = withContext(Dispatchers.IO) {
        val allWeb = dao.getAllRules().filter { it.type == TargetType.WEBSITE }
        // Exact match first, then suffix match (longest identifier wins)
        allWeb.firstOrNull { it.identifier == normalizedDomain }
            ?: allWeb
                .filter { DomainNormalizer.matches(normalizedDomain, it.identifier) }
                .maxByOrNull { it.identifier.length }
    }

    suspend fun resetTodayUsage() = withContext(Dispatchers.IO) {
        dao.clearUsageForDate(todayKey())
        dao.pruneExpiredPasses(Long.MAX_VALUE)
        dao.pruneExpiredCooldowns(Long.MAX_VALUE)
    }

    suspend fun recordRuleChangeOutcome(
        targetId: String,
        displayName: String,
        targetType: TargetType,
        requestTitle: String,
        approved: Boolean,
        userArgument: String,
        aiReply: String,
        reasonSummary: String,
        engineLabel: String
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        dao.insertLog(
            GateLogEntry(
                targetId = targetId,
                displayName = "$displayName · $requestTitle",
                targetType = targetType,
                timestampMs = now,
                dateKey = todayKey(),
                decision = if (approved) "GRANTED" else "DENIED",
                grantedMinutes = 0,
                userArgument = userArgument,
                aiReply = aiReply,
                aiEngine = engineLabel
            )
        )
        if (!approved) {
            val cooldownMs = maxOf(preferences.current.cooldownMinutes, 15) * 60_000L
            dao.upsertCooldown(
                CooldownEntry(
                    targetId = "rulechange:$targetId",
                    expiresAtMs = now + cooldownMs,
                    lastDenialReason = reasonSummary
                )
            )
        } else {
            dao.deleteCooldown("rulechange:$targetId")
        }
    }

    suspend fun clearOlderLogs() = withContext(Dispatchers.IO) {
        dao.clearOlderLogs(todayKey())
    }

    suspend fun clearAllLogs() = withContext(Dispatchers.IO) {
        dao.clearAllLogs()
    }
}

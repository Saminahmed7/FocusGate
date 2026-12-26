package com.focusgate.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.focusgate.app.data.model.ActivePass
import com.focusgate.app.data.model.CooldownEntry
import com.focusgate.app.data.model.DailyUsageRecord
import com.focusgate.app.data.model.FocusRule
import com.focusgate.app.data.model.GateLogEntry
import com.focusgate.app.data.model.PolicyStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface FocusDao {
    // Rules
    @Query("SELECT * FROM focus_rules ORDER BY CASE status WHEN 'UNREVIEWED' THEN 0 WHEN 'LIMITED' THEN 1 ELSE 2 END, discoveredTotalMs DESC, displayName ASC")
    fun observeAllRules(): Flow<List<FocusRule>>

    @Query("SELECT * FROM focus_rules")
    suspend fun getAllRules(): List<FocusRule>

    @Query("SELECT * FROM focus_rules WHERE id = :id LIMIT 1")
    suspend fun getRuleById(id: String): FocusRule?

    @Query("SELECT * FROM focus_rules WHERE id = :id LIMIT 1")
    fun observeRuleById(id: String): Flow<FocusRule?>

    @Query("SELECT COUNT(*) FROM focus_rules")
    suspend fun countRules(): Int

    @Upsert
    suspend fun upsertRule(rule: FocusRule)

    @Upsert
    suspend fun upsertRules(rules: List<FocusRule>)

    @Query("DELETE FROM focus_rules WHERE id = :id")
    suspend fun deleteRule(id: String)

    @Query("UPDATE focus_rules SET status = :status, dailyLimitMinutes = :limitMinutes, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateRulePolicy(id: String, status: PolicyStatus, limitMinutes: Int, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE focus_rules SET discoveredTotalMs = :totalMs, lastSeenAt = :lastSeenAt WHERE id = :id")
    suspend fun updateRuleDiscoveryStats(id: String, totalMs: Long, lastSeenAt: Long)

    // Daily Usage
    @Query("SELECT * FROM daily_usage WHERE dateKey = :dateKey")
    fun observeUsageForDate(dateKey: String): Flow<List<DailyUsageRecord>>

    @Query("SELECT * FROM daily_usage WHERE dateKey = :dateKey")
    suspend fun getUsageForDate(dateKey: String): List<DailyUsageRecord>

    @Query("SELECT * FROM daily_usage WHERE targetId = :targetId AND dateKey = :dateKey LIMIT 1")
    suspend fun getUsage(targetId: String, dateKey: String): DailyUsageRecord?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUsage(record: DailyUsageRecord)

    @Query("DELETE FROM daily_usage WHERE dateKey = :dateKey")
    suspend fun clearUsageForDate(dateKey: String)

    // Active Passes
    @Query("SELECT * FROM active_passes")
    fun observeActivePasses(): Flow<List<ActivePass>>

    @Query("SELECT * FROM active_passes WHERE targetId = :targetId LIMIT 1")
    suspend fun getActivePass(targetId: String): ActivePass?

    @Upsert
    suspend fun upsertActivePass(pass: ActivePass)

    @Query("DELETE FROM active_passes WHERE targetId = :targetId")
    suspend fun deleteActivePass(targetId: String)

    @Query("DELETE FROM active_passes WHERE expiresAtMs <= :nowMs")
    suspend fun pruneExpiredPasses(nowMs: Long)

    // Cooldowns
    @Query("SELECT * FROM cooldowns WHERE targetId = :targetId LIMIT 1")
    suspend fun getCooldown(targetId: String): CooldownEntry?

    @Upsert
    suspend fun upsertCooldown(entry: CooldownEntry)

    @Query("DELETE FROM cooldowns WHERE targetId = :targetId")
    suspend fun deleteCooldown(targetId: String)

    @Query("DELETE FROM cooldowns WHERE expiresAtMs <= :nowMs")
    suspend fun pruneExpiredCooldowns(nowMs: Long)

    // Logs
    @Query("SELECT * FROM gate_logs ORDER BY timestampMs DESC LIMIT 200")
    fun observeLogs(): Flow<List<GateLogEntry>>

    @Query("SELECT * FROM gate_logs WHERE dateKey = :dateKey ORDER BY timestampMs DESC")
    fun observeLogsForDate(dateKey: String): Flow<List<GateLogEntry>>

    @Query("SELECT COUNT(*) FROM gate_logs WHERE targetId = :targetId AND dateKey = :dateKey AND decision = 'GRANTED'")
    suspend fun countGrantedPassesToday(targetId: String, dateKey: String): Int

    @Query("SELECT COALESCE(SUM(grantedMinutes), 0) FROM gate_logs WHERE targetId = :targetId AND dateKey = :dateKey AND decision = 'GRANTED'")
    suspend fun sumGrantedMinutesToday(targetId: String, dateKey: String): Int

    @Insert
    suspend fun insertLog(entry: GateLogEntry)

    @Query("DELETE FROM gate_logs WHERE dateKey < :todayKey")
    suspend fun clearOlderLogs(todayKey: String)

    @Query("DELETE FROM gate_logs")
    suspend fun clearAllLogs()
}

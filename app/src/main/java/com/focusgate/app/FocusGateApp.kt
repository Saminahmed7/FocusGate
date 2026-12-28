package com.focusgate.app

import android.app.Application
import com.focusgate.app.ai.AiGatekeeperEngine
import com.focusgate.app.data.FocusRepository
import com.focusgate.app.data.db.FocusDatabase
import com.focusgate.app.data.prefs.AppPreferences
import com.focusgate.app.diag.DiagnosticsLogger
import com.focusgate.app.service.GatekeeperNotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class FocusGateApp : Application() {
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var preferences: AppPreferences
        private set
    lateinit var database: FocusDatabase
        private set
    lateinit var repository: FocusRepository
        private set
    lateinit var aiEngine: AiGatekeeperEngine
        private set

    override fun onCreate() {
        super.onCreate()
        DiagnosticsLogger.init(this)
        preferences = AppPreferences(this)
        database = FocusDatabase.getInstance(this)
        repository = FocusRepository(this, database.focusDao(), preferences)
        aiEngine = AiGatekeeperEngine(preferences)
        GatekeeperNotificationHelper.ensureChannels(this)

        applicationScope.launch {
            repository.ensureDayRollover()
            repository.seedStarterSiteSuggestionsIfEmpty()
        }
    }
}

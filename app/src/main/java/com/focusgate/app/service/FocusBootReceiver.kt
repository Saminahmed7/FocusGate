package com.focusgate.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.focusgate.app.FocusGateApp
import kotlinx.coroutines.launch

class FocusBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? FocusGateApp ?: return
        FocusGuardKeepAliveService.startIfEnabled(context)
        app.applicationScope.launch {
            app.repository.ensureDayRollover()
        }
    }
}

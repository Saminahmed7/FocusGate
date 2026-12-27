package com.focusgate.app.service

import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.focusgate.app.data.usage.UsageDiscoveryManager

/**
 * Quick Settings tile letting the user switch cleanly between:
 * - Full Guard (Accessibility ON: apps + browser websites)
 * - Bank-Safe Mode (Accessibility OFF via official disableSelf(): banking apps open normally,
 *   while UsageStatsManager keeps enforcing limited apps in the background!)
 */
class FocusTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        val a11yOn = UsageDiscoveryManager.isAccessibilityEnabled(this)
        if (a11yOn) {
            // Turn Accessibility OFF cleanly via official disableSelf() API
            val paused = ServiceStateHolder.pauseAccessibilityForBanking()
            FocusGuardKeepAliveService.startIfEnabled(this)
            if (paused) {
                Toast.makeText(
                    this,
                    "Bank-Safe Mode ON · banking apps unlocked, app limits still active",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                openAccessibilitySettings()
            }
            refreshTile(forceInactive = paused)
        } else {
            openAccessibilitySettings()
        }
    }

    private fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startActivityAndCollapse(
                    android.app.PendingIntent.getActivity(
                        this,
                        4211,
                        intent,
                        android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                    )
                )
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
        }
    }

    private fun refreshTile(forceInactive: Boolean = false) {
        val tile = qsTile ?: return
        val a11yOn = !forceInactive && UsageDiscoveryManager.isAccessibilityEnabled(this)
        if (a11yOn) {
            tile.state = Tile.STATE_ACTIVE
            tile.label = "FocusGate"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = "Full Guard"
            }
        } else {
            tile.state = Tile.STATE_INACTIVE
            tile.label = "FocusGate"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = "Bank Mode"
            }
        }
        tile.updateTile()
    }
}

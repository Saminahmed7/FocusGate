package com.focusgate.app.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ActiveSessionStatus(
    val targetId: String? = null,
    val displayName: String? = null,
    val isBrowserSite: Boolean = false,
    val isLimited: Boolean = false,
    val isOnTempPass: Boolean = false,
    val remainingSeconds: Int = 0,
    val dailyLimitSeconds: Int = 0,
    val currentBrowserDomain: String? = null
)

object ServiceStateHolder {
    private val _isAccessibilityRunning = MutableStateFlow(false)
    val isAccessibilityRunning: StateFlow<Boolean> = _isAccessibilityRunning.asStateFlow()

    private val _activeSession = MutableStateFlow(ActiveSessionStatus())
    val activeSession: StateFlow<ActiveSessionStatus> = _activeSession.asStateFlow()

    private val _previewOverlayActive = MutableStateFlow(false)
    val previewOverlayActive: StateFlow<Boolean> = _previewOverlayActive.asStateFlow()

    @Volatile
    var isOwnActivityVisible: Boolean = false

    @Volatile
    private var activeServiceRef: FocusAccessibilityService? = null

    fun attachService(service: FocusAccessibilityService) {
        activeServiceRef = service
        _isAccessibilityRunning.value = true
    }

    fun detachService() {
        activeServiceRef = null
        _isAccessibilityRunning.value = false
        _activeSession.value = ActiveSessionStatus()
    }

    fun updateActiveSession(status: ActiveSessionStatus) {
        _activeSession.value = status
    }

    fun setPreviewOverlay(enabled: Boolean) {
        _previewOverlayActive.value = enabled
        activeServiceRef?.refreshTimerOverlayNow()
    }

    fun refreshOverlayConfig() {
        activeServiceRef?.refreshTimerOverlayNow()
    }

    fun suppressTargetTemporarily(targetId: String, durationMs: Long = 6_000L) {
        activeServiceRef?.suppressTarget(targetId, durationMs)
    }

    fun requestOpenBrowserTabSwitcher(browserPackage: String?) {
        activeServiceRef?.openBrowserTabSwitcher(browserPackage)
    }

    fun notifyRulesChanged(refreshBrowsers: Boolean = false) {
        activeServiceRef?.refreshRulesCache(refreshBrowsers)
        onRulesChangedCallback?.invoke()
    }

    @Volatile
    var onRulesChangedCallback: (() -> Unit)? = null

    fun pauseAccessibilityForBanking(): Boolean {
        val svc = activeServiceRef ?: return false
        svc.pauseForBanking()
        return true
    }
}

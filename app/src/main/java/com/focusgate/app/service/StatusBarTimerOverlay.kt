package com.focusgate.app.service

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.focusgate.app.data.model.FocusSettings
import com.focusgate.app.diag.DiagnosticsLogger

/**
 * Draws a sleek, non-touchable remaining-time pill right inside the top-left status bar area
 * beside the system clock using TYPE_ACCESSIBILITY_OVERLAY.
 *
 * Strictly guarantees:
 * - Never renders an empty pill (text state is always reset when a view is recreated).
 * - Never leaks orphan windows (tracks and removes all attached instances with View.GONE first).
 * - Never pops back up on the home screen after hide() due to queued main-thread posts.
 */
class StatusBarTimerOverlay(
    private val context: Context,
    private val windowType: Int = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pillView: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private val trackedViews = mutableListOf<View>()

    @Volatile
    private var shouldBeVisible = false

    private var lastText = ""
    private var lastBgColor = 0
    private var lastTextColor = 0
    private var lastStrokeColor = 0
    private var lastConfigKey = ""
    private var pulseToggle = false

    fun showOrUpdate(
        remainingSeconds: Int,
        isTempPass: Boolean,
        settings: FocusSettings,
        isPreview: Boolean = false
    ) {
        if (!settings.timerOverlayEnabled && !isPreview) {
            hide()
            return
        }
        val displayText = if (isPreview) {
            "29:45"
        } else {
            val formatted = formatCompactTime(remainingSeconds.coerceAtLeast(0))
            if (isTempPass) "+$formatted" else formatted
        }
        if (displayText.isBlank()) {
            hide()
            return
        }

        shouldBeVisible = true
        mainHandler.post {
            if (!shouldBeVisible) {
                hideAllInternal()
                return@post
            }
            if (!settings.timerOverlayEnabled && !isPreview) {
                hideAllInternal()
                return@post
            }

            ensureAttached(settings)
            val view = pillView ?: return@post
            val lp = layoutParams ?: return@post

            val configKey = "${settings.timerOffsetXdp}|${settings.timerOffsetYdp}|${settings.timerFontSizeSp}|${settings.timerOpacity}|${settings.timerShowBgPill}"
            if (configKey != lastConfigKey) {
                lastConfigKey = configKey
                lastBgColor = 0
                lastTextColor = 0
                lastStrokeColor = 0
                lp.x = dpToPx(settings.timerOffsetXdp)
                lp.y = dpToPx(settings.timerOffsetYdp)
                view.setTextSize(TypedValue.COMPLEX_UNIT_SP, settings.timerFontSizeSp)
                view.alpha = settings.timerOpacity
                runCatching { windowManager.updateViewLayout(view, lp) }
            }

            if (displayText != lastText || view.text.isNullOrBlank()) {
                lastText = displayText
                view.text = displayText
            }
            if (view.visibility != View.VISIBLE) {
                view.visibility = View.VISIBLE
            }

            pulseToggle = !pulseToggle
            val (textColor, bgColor, strokeColor) = when {
                isPreview -> Triple(
                    Color.parseColor("#E2F8EE"),
                    Color.argb(195, 16, 40, 32),
                    Color.argb(170, 52, 211, 153)
                )
                isTempPass -> Triple(
                    Color.parseColor("#7DD3FC"),
                    Color.argb(195, 12, 30, 48),
                    Color.argb(170, 56, 189, 248)
                )
                remainingSeconds <= 60 -> Triple(
                    Color.parseColor("#FCA5A5"),
                    if (pulseToggle) Color.argb(230, 110, 22, 22) else Color.argb(185, 68, 16, 16),
                    Color.argb(220, 248, 113, 113)
                )
                remainingSeconds <= 300 -> Triple(
                    Color.parseColor("#FCD34D"),
                    Color.argb(200, 55, 36, 10),
                    Color.argb(170, 251, 191, 36)
                )
                else -> Triple(
                    Color.parseColor("#E2E8F0"),
                    Color.argb(175, 14, 19, 29),
                    Color.argb(115, 52, 211, 153)
                )
            }

            if (bgColor != lastBgColor || textColor != lastTextColor || strokeColor != lastStrokeColor) {
                lastBgColor = bgColor
                lastTextColor = textColor
                lastStrokeColor = strokeColor
                view.setTextColor(textColor)
                if (settings.timerShowBgPill) {
                    val hPad = dpToPx(6f)
                    val vPad = dpToPx(1.5f)
                    view.setPadding(hPad, vPad, hPad, vPad)
                    view.background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = dpToPx(10f).toFloat()
                        setColor(bgColor)
                        setStroke(dpToPx(0.8f).coerceAtLeast(1), strokeColor)
                    }
                } else {
                    view.setPadding(dpToPx(2f), 0, dpToPx(2f), 0)
                    view.background = null
                    view.setShadowLayer(3f, 0f, 1f, Color.argb(180, 0, 0, 0))
                }
            }
        }
    }

    fun hide() {
        shouldBeVisible = false
        mainHandler.post { hideAllInternal() }
    }

    private fun hideAllInternal() {
        if (trackedViews.isNotEmpty()) {
            for (v in trackedViews.toList()) {
                v.visibility = View.GONE
                runCatching { windowManager.removeView(v) }
            }
            trackedViews.clear()
        }
        pillView = null
        layoutParams = null
        resetStyleCache()
    }

    private fun resetStyleCache() {
        lastText = ""
        lastConfigKey = ""
        lastBgColor = 0
        lastTextColor = 0
        lastStrokeColor = 0
    }

    private fun ensureAttached(settings: FocusSettings) {
        val existing = pillView
        if (existing != null && existing.isAttachedToWindow) return

        // Always remove any stale or half-attached view before creating a fresh one
        hideAllInternal()

        val tv = TextView(context).apply {
            textSize = settings.timerFontSizeSp
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            fontFeatureSettings = "tnum"
            letterSpacing = 0.02f
            includeFontPadding = false
            alpha = settings.timerOpacity
            visibility = View.GONE
        }

        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            windowType,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dpToPx(settings.timerOffsetXdp)
            y = dpToPx(settings.timerOffsetYdp)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val added = runCatching {
            windowManager.addView(tv, lp)
            true
        }.onFailure { err ->
            DiagnosticsLogger.logError(
                tag = "TIMER_OVERLAY_FAIL",
                message = "addView failed (type=$windowType): ${err.javaClass.simpleName}: ${err.message}",
                context = context
            )
        }.getOrDefault(false)

        if (added) {
            trackedViews.add(tv)
            pillView = tv
            layoutParams = lp
            resetStyleCache()
        }
    }

    private fun dpToPx(dp: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp,
            context.resources.displayMetrics
        ).toInt()
    }

    companion object {
        fun formatCompactTime(totalSeconds: Int): String {
            val s = totalSeconds.coerceAtLeast(0)
            val hours = s / 3600
            val mins = (s % 3600) / 60
            val secs = s % 60
            return if (hours > 0) {
                "%d:%02d:%02d".format(hours, mins, secs)
            } else {
                "%02d:%02d".format(mins, secs)
            }
        }
    }
}

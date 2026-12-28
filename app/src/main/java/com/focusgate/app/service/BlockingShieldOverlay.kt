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
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.focusgate.app.diag.DiagnosticsLogger

/**
 * Full-screen, touch-blocking overlay shown the instant a daily limit hits 00:00.
 *
 * Why this matters: On Xiaomi MIUI/HyperOS (and some OPPO/Vivo/Realme ROMs),
 * background startActivity(GatekeeperActivity) calls are silently dropped unless
 * an extra "Display pop-up windows while running in the background" toggle is enabled.
 * This overlay sits directly on top of the blocked app/site using TYPE_ACCESSIBILITY_OVERLAY
 * (or TYPE_APPLICATION_OVERLAY in Bank-Safe Mode) so users can NEVER keep scrolling after
 * the timer runs out—and tapping "Convince AI to Unlock" launches GatekeeperActivity
 * cleanly from a direct user tap (exempt from background-launch restrictions!).
 */
class BlockingShieldOverlay(
    private val context: Context,
    private val windowType: Int = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val trackedViews = mutableListOf<View>()
    private var currentKey = ""

    @Volatile
    private var shouldBeVisible = false

    fun show(
        targetId: String,
        displayName: String,
        dailyLimitMinutes: Int,
        isBrowserSite: Boolean,
        onConvinceAi: () -> Unit,
        onSwitchTab: () -> Unit,
        onSafePage: () -> Unit,
        onLeaveApp: () -> Unit
    ) {
        val key = "$targetId|$isBrowserSite|$dailyLimitMinutes"
        shouldBeVisible = true
        mainHandler.post {
            if (!shouldBeVisible) {
                hideAllInternal()
                return@post
            }
            if (currentKey == key && trackedViews.any { it.isAttachedToWindow }) {
                return@post
            }
            hideAllInternal()

            val root = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                // 100% opaque solid wall so the blocked app/site cannot be seen or peeked behind it
                setBackgroundColor(Color.rgb(7, 10, 16))
                val hPad = dp(26f)
                val vPad = dp(48f)
                setPadding(hPad, vPad, hPad, vPad)
                isClickable = true
                isFocusable = false
            }

            // Badge
            val badge = TextView(context).apply {
                text = if (isBrowserSite) "SITE PAUSED · BROWSER STAYS OPEN" else "DAILY LIMIT REACHED"
                setTextColor(Color.parseColor("#F87171"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                letterSpacing = 0.08f
                setPadding(dp(12f), dp(5f), dp(12f), dp(5f))
                background = roundedRect(Color.parseColor("#381619"), Color.parseColor("#66F87171"), 20f)
            }
            root.addView(badge, wrapCentered(bottomMarginDp = 18f))

            // Title
            val title = TextView(context).apply {
                text = displayName
                setTextColor(Color.parseColor("#F1F5F9"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
                typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
                gravity = Gravity.CENTER
            }
            root.addView(title, wrapCentered(bottomMarginDp = 8f))

            // Subtitle
            val subtitle = TextView(context).apply {
                text = if (isBrowserSite) {
                    "Your ${dailyLimitMinutes}-minute daily budget is up for today.\nConvince the AI for a short pass, or switch to another tab."
                } else {
                    "Your ${dailyLimitMinutes}-minute daily budget is up for today.\nConvince the AI if you truly need access right now."
                }
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                gravity = Gravity.CENTER
                setLineSpacing(dp(3f).toFloat(), 1f)
            }
            root.addView(subtitle, matchWidthCentered(bottomMarginDp = 28f))

            // Primary button: Convince AI to Unlock
            val aiButton = makeButton(
                label = "Convince AI to Unlock",
                bgColor = Color.parseColor("#818CF8"),
                textColor = Color.parseColor("#0A0D24"),
                strokeColor = null
            ) {
                hide()
                onConvinceAi()
            }
            root.addView(aiButton, buttonParams(bottomMarginDp = 12f))

            if (isBrowserSite) {
                val tabRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                }
                val switchTabBtn = makeButton(
                    label = "Switch Tab",
                    bgColor = Color.parseColor("#0F2D24"),
                    textColor = Color.parseColor("#34D399"),
                    strokeColor = Color.parseColor("#6634D399")
                ) {
                    hide()
                    onSwitchTab()
                }
                val safePageBtn = makeButton(
                    label = "Safe Page",
                    bgColor = Color.parseColor("#131823"),
                    textColor = Color.parseColor("#E2E8F0"),
                    strokeColor = Color.parseColor("#263044")
                ) {
                    hide()
                    onSafePage()
                }
                tabRow.addView(
                    switchTabBtn,
                    LinearLayout.LayoutParams(0, dp(48f), 1f).apply { marginEnd = dp(6f) }
                )
                tabRow.addView(
                    safePageBtn,
                    LinearLayout.LayoutParams(0, dp(48f), 1f).apply { marginStart = dp(6f) }
                )
                root.addView(tabRow, matchWidthCentered(bottomMarginDp = 0f))
            } else {
                val leaveBtn = makeButton(
                    label = "Leave & Stay Focused",
                    bgColor = Color.parseColor("#0F2D24"),
                    textColor = Color.parseColor("#34D399"),
                    strokeColor = Color.parseColor("#6634D399")
                ) {
                    hide()
                    onLeaveApp()
                }
                root.addView(leaveBtn, buttonParams(bottomMarginDp = 0f))
            }

            val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                windowType,
                flags,
                PixelFormat.OPAQUE
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }

            val added = runCatching {
                windowManager.addView(root, lp)
                true
            }.onFailure { err ->
                DiagnosticsLogger.logError(
                    tag = "SHIELD_OVERLAY_FAIL",
                    message = "addView failed (type=$windowType) for $displayName: ${err.javaClass.simpleName}: ${err.message}",
                    context = context
                )
            }.getOrDefault(false)

            if (added) {
                trackedViews.add(root)
                currentKey = key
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
                // Use non-blocking removeView() so WindowManager teardown never stalls/deadlocks the main thread
                runCatching { windowManager.removeView(v) }
            }
            trackedViews.clear()
        }
        currentKey = ""
    }

    private fun makeButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        strokeColor: Int?,
        onClick: () -> Unit
    ): Button {
        return Button(context).apply {
            text = label
            isAllCaps = false
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            background = roundedRect(bgColor, strokeColor, 14f)
            stateListAnimator = null
            setOnClickListener { onClick() }
        }
    }

    private fun roundedRect(fill: Int, stroke: Int?, radiusDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fill)
            if (stroke != null) {
                setStroke(dp(1f).coerceAtLeast(1), stroke)
            }
        }
    }

    private fun wrapCentered(bottomMarginDp: Float): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(bottomMarginDp)
        }
    }

    private fun matchWidthCentered(bottomMarginDp: Float): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dp(bottomMarginDp)
        }
    }

    private fun buttonParams(bottomMarginDp: Float): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(50f)
        ).apply {
            bottomMargin = dp(bottomMarginDp)
        }
    }

    private fun dp(value: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            context.resources.displayMetrics
        ).toInt()
    }
}

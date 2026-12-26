package com.focusgate.app.service

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import android.provider.Browser
import android.view.accessibility.AccessibilityNodeInfo
import com.focusgate.app.data.usage.DomainNormalizer

sealed class UrlBarState {
    data class Domain(val domain: String) : UrlBarState()
    data object SafeOrNewTab : UrlBarState()
    data object ToolbarHidden : UrlBarState()
    data object Editing : UrlBarState()
}

object BrowserUrlDetector {
    private val knownUrlBarIds = listOf(
        "com.android.chrome:id/url_bar",
        "com.chrome.beta:id/url_bar",
        "com.chrome.dev:id/url_bar",
        "com.chrome.canary:id/url_bar",
        "com.brave.browser:id/url_bar",
        "com.brave.browser_beta:id/url_bar",
        "com.brave.browser_nightly:id/url_bar",
        "com.microsoft.emmx:id/url_bar",
        "com.microsoft.emmx:id/url_bar_text",
        "com.sec.android.app.sbrowser:id/location_bar_edit_text",
        "com.sec.android.app.sbrowser.beta:id/location_bar_edit_text",
        "org.mozilla.firefox:id/mozac_browser_toolbar_url_view",
        "org.mozilla.firefox_beta:id/mozac_browser_toolbar_url_view",
        "org.mozilla.fenix:id/mozac_browser_toolbar_url_view",
        "org.mozilla.focus:id/display_url",
        "com.opera.browser:id/url_field",
        "com.opera.gx:id/url_field",
        "com.opera.mini.native:id/url_field",
        "com.vivaldi.browser:id/url_bar",
        "com.duckduckgo.mobile.android:id/omnibarTextInput",
        "com.kiwibrowser.browser:id/url_bar",
        "org.cromite.cromite:id/url_bar",
        "app.vanadium.browser:id/url_bar",
        "org.torproject.torbrowser:id/mozac_browser_toolbar_url_view",
        "mark.via.gp:id/an"
    )

    // View IDs that only exist visibly when the user is on the Tab Switcher or New Tab Page
    private val safeScreenViewIdSuffixes = listOf(
        ":id/tab_list_recycler_view",
        ":id/tab_switcher_view_holder",
        ":id/tab_switcher_toolbar",
        ":id/hub_toolbar",
        ":id/ntp_content",
        ":id/ntp_recycler_view",
        ":id/search_box_text",
        ":id/feed_stream_recycler_view",
        ":id/tabs_tray",
        ":id/tabsList"
    )

    private val knownTabSwitcherIds = listOf(
        "com.android.chrome:id/tab_switcher_button",
        "com.chrome.beta:id/tab_switcher_button",
        "com.chrome.dev:id/tab_switcher_button",
        "com.brave.browser:id/tab_switcher_button",
        "com.microsoft.emmx:id/tab_switcher_button",
        "com.microsoft.emmx:id/toolbar_tabs",
        "com.sec.android.app.sbrowser:id/tab_manager_button",
        "org.mozilla.firefox:id/counter_root",
        "org.mozilla.fenix:id/counter_root",
        "com.opera.browser:id/tabs_button",
        "com.opera.gx:id/tabs_button",
        "com.vivaldi.browser:id/tab_switcher_button",
        "com.duckduckgo.mobile.android:id/tabsMenu",
        "com.kiwibrowser.browser:id/tab_switcher_button",
        "org.cromite.cromite:id/tab_switcher_button"
    )

    private val newTabPlaceholderHints = listOf(
        "search or type",
        "search web",
        "ask brave",
        "type a url",
        "enter address",
        "search or enter",
        "about:blank",
        "newtab",
        "new tab",
        "brave://",
        "chrome://",
        "edge://",
        "firefox://"
    )

    /**
     * Distinguishes between:
     * - [UrlBarState.Domain]: URL bar clearly shows a website domain
     * - [UrlBarState.SafeOrNewTab]: User is clearly on a New Tab Page, Tab Switcher, or internal page
     * - [UrlBarState.ToolbarHidden]: Browser (e.g. Brave/Chrome) collapsed the toolbar on scroll;
     *   caller MUST keep tracking the previous domain instead of resetting the timer!
     * - [UrlBarState.Editing]: User is actively typing in the omnibox
     */
    fun inspectBrowser(
        root: AccessibilityNodeInfo?,
        browserPackage: String,
        screenHeightPx: Int
    ): UrlBarState {
        if (root == null) return UrlBarState.ToolbarHidden

        // 1. Check if Tab Switcher or New Tab Page is visibly open right now
        if (isTabSwitcherOrNewTabVisible(root, browserPackage)) {
            return UrlBarState.SafeOrNewTab
        }

        // 2. Exact resource-id lookup for the URL bar
        val packageSpecificIds = (knownUrlBarIds.filter { it.startsWith("$browserPackage:") } +
            listOf(
                "$browserPackage:id/url_bar",
                "$browserPackage:id/location_bar_edit_text",
                "$browserPackage:id/mozac_browser_toolbar_url_view",
                "$browserPackage:id/url_field",
                "$browserPackage:id/omnibarTextInput"
            )).distinct()

        for (id in packageSpecificIds) {
            val nodes = runCatching { root.findAccessibilityNodeInfosByViewId(id) }.getOrNull()
            if (!nodes.isNullOrEmpty()) {
                val node = nodes.firstOrNull { !it.text.isNullOrBlank() } ?: nodes[0]
                if (node.isFocused) return UrlBarState.Editing

                val rawText = node.text?.toString()?.trim().orEmpty()
                val rawDesc = node.contentDescription?.toString()?.trim().orEmpty()
                val combined = if (rawText.isNotBlank()) rawText else rawDesc
                val lower = combined.lowercase()

                if (combined.isBlank()) {
                    // In Brave/Chrome, an empty or hidden url_bar while scrolled is NOT a new tab
                    // (New Tab / Tab Switcher was already caught by step 1 above).
                    return UrlBarState.ToolbarHidden
                }

                if (newTabPlaceholderHints.any { lower.contains(it) }) {
                    return UrlBarState.SafeOrNewTab
                }

                val domain = DomainNormalizer.normalize(combined)
                if (domain != null) return UrlBarState.Domain(domain)

                // If URL bar shows a non-domain search query or internal label, treat as safe page
                return if (!node.isVisibleToUser) UrlBarState.ToolbarHidden else UrlBarState.SafeOrNewTab
            }
        }

        // 3. Fallback heuristic for niche browsers: scan visible nodes in top/bottom toolbar
        val candidateText = findHeuristicUrlText(root, screenHeightPx, depth = 0)
        val heuristicDomain = DomainNormalizer.normalize(candidateText)
        if (heuristicDomain != null) return UrlBarState.Domain(heuristicDomain)

        // 4. URL bar collapsed off-screen (Brave/Chrome auto-hide toolbar on scroll!)
        return UrlBarState.ToolbarHidden
    }

    private fun isTabSwitcherOrNewTabVisible(
        root: AccessibilityNodeInfo,
        browserPackage: String
    ): Boolean {
        for (suffix in safeScreenViewIdSuffixes) {
            val fullId = "$browserPackage$suffix"
            val nodes = runCatching { root.findAccessibilityNodeInfosByViewId(fullId) }.getOrNull()
            if (!nodes.isNullOrEmpty() && nodes.any { it.isVisibleToUser }) {
                return true
            }
        }
        return false
    }

    private fun findHeuristicUrlText(
        node: AccessibilityNodeInfo?,
        screenHeightPx: Int,
        depth: Int
    ): String? {
        if (node == null || depth > 8) return null
        if (!node.isFocused && node.isVisibleToUser) {
            val className = node.className?.toString().orEmpty()
            val viewId = node.viewIdResourceName?.lowercase().orEmpty()
            val isAddressCandidate = viewId.contains("url") ||
                viewId.contains("omnibox") ||
                viewId.contains("address") ||
                viewId.contains("location")
            if (isAddressCandidate || className.contains("EditText")) {
                val rect = Rect()
                node.getBoundsInScreen(rect)
                val inTopOrBottomBar = rect.top < (screenHeightPx * 0.22f) ||
                    rect.bottom > (screenHeightPx * 0.80f)
                if (inTopOrBottomBar) {
                    val txt = node.text?.toString()
                    if (!txt.isNullOrBlank() && DomainNormalizer.normalize(txt) != null) {
                        return txt
                    }
                }
            }
        }

        val count = node.childCount.coerceAtMost(24)
        for (i in 0 until count) {
            val child = node.getChild(i) ?: continue
            val found = findHeuristicUrlText(child, screenHeightPx, depth + 1)
            if (found != null) return found
        }
        return null
    }

    fun clickTabSwitcher(root: AccessibilityNodeInfo?, browserPackage: String): Boolean {
        if (root == null) return false
        val ids = (knownTabSwitcherIds.filter { it.startsWith("$browserPackage:") } +
            listOf(
                "$browserPackage:id/tab_switcher_button",
                "$browserPackage:id/counter_root",
                "$browserPackage:id/tabs_button",
                "$browserPackage:id/tab_manager_button"
            )).distinct()

        for (id in ids) {
            val nodes = runCatching { root.findAccessibilityNodeInfosByViewId(id) }.getOrNull()
            if (!nodes.isNullOrEmpty()) {
                val target = findClickableSelfOrParent(nodes[0])
                if (target != null && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
            }
        }

        return findAndClickByTabDescription(root, depth = 0)
    }

    private fun findClickableSelfOrParent(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var cur = node
        var hops = 0
        while (cur != null && hops < 4) {
            if (cur.isClickable) return cur
            cur = cur.parent
            hops++
        }
        return node
    }

    private fun findAndClickByTabDescription(node: AccessibilityNodeInfo?, depth: Int): Boolean {
        if (node == null || depth > 8) return false
        val desc = node.contentDescription?.toString()?.lowercase().orEmpty()
        if (desc.contains("switch or close tabs") ||
            desc.contains("open tabs") ||
            desc.contains("tab switcher") ||
            Regex("^\\d+\\s+open tabs?").containsMatchIn(desc) ||
            desc == "tabs"
        ) {
            val clickable = findClickableSelfOrParent(node)
            if (clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                return true
            }
        }
        val count = node.childCount.coerceAtMost(24)
        for (i in 0 until count) {
            if (findAndClickByTabDescription(node.getChild(i), depth + 1)) return true
        }
        return false
    }

    fun openSafePageInBrowser(context: Context, browserPackage: String?) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            if (!browserPackage.isNullOrBlank()) {
                setPackage(browserPackage)
                putExtra(Browser.EXTRA_APPLICATION_ID, browserPackage)
            }
        }
        runCatching { context.startActivity(intent) }
    }
}

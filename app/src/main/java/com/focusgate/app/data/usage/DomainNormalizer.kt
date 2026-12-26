package com.focusgate.app.data.usage

import java.util.Locale

object DomainNormalizer {
    private val ignoredPrefixes = listOf(
        "chrome://",
        "chrome-native://",
        "chrome-extension://",
        "edge://",
        "brave://",
        "about:",
        "moz-extension://",
        "firefox://",
        "opera://",
        "vivaldi://",
        "kiwi://",
        "samsung://",
        "content://",
        "file://",
        "javascript:",
        "data:"
    )

    private val ignoredExactHosts = setOf(
        "localhost",
        "newtab",
        "home",
        "blank",
        "startpage",
        "extensions",
        "settings",
        "history",
        "bookmarks",
        "downloads"
    )

    private val multiPartTlds = setOf(
        "co.uk", "org.uk", "ac.uk", "gov.uk",
        "com.au", "net.au", "org.au",
        "co.in", "org.in", "ac.in",
        "co.jp", "ne.jp", "or.jp",
        "com.br", "com.mx", "com.bd", "co.nz", "co.za"
    )

    private val domainRegex = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$")
    private val ipRegex = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")
    private val schemeRegex = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")

    /**
     * Turns a raw URL bar string (like "https://old.reddit.com/r/android?sort=top" or "m.youtube.com/shorts/xyz")
     * into a normalized root domain ("reddit.com", "youtube.com"), or null if it is an internal page,
     * a search query, or not a valid domain.
     */
    fun normalize(rawInput: String?): String? {
        if (rawInput.isNullOrBlank()) return null
        var value = rawInput.trim().lowercase(Locale.US)

        // Ignore whitespace-containing search phrases unless it clearly starts with http(s)://
        if (value.contains(' ') || value.contains('\n') || value.contains('\t')) {
            return null
        }

        // Ignore internal browser schemes
        if (ignoredPrefixes.any { value.startsWith(it) }) {
            return null
        }

        // Strip scheme
        value = value.replaceFirst(schemeRegex, "")

        // Strip userinfo if present (user@host)
        val slashIdx = value.indexOf('/')
        val queryIdx = value.indexOf('?')
        val hashIdx = value.indexOf('#')
        val endIdx = listOf(slashIdx, queryIdx, hashIdx).filter { it >= 0 }.minOrNull() ?: value.length
        var host = value.substring(0, endIdx)

        val atIdx = host.lastIndexOf('@')
        if (atIdx >= 0) host = host.substring(atIdx + 1)

        // Strip port
        val colonIdx = host.indexOf(':')
        if (colonIdx >= 0) host = host.substring(0, colonIdx)

        // Strip trailing dot and common mobile prefixes
        host = host.trimEnd('.')
        if (host.isBlank() || host in ignoredExactHosts) return null
        if (ipRegex.matches(host)) return null

        // Remove common subdomains cleanly
        host = host.removePrefix("www.")
            .removePrefix("m.")
            .removePrefix("mobile.")
            .removePrefix("old.")
            .removePrefix("new.")
            .removePrefix("sh.")
            .removePrefix("np.")
            .removePrefix("amp.")
            .removePrefix("touch.")

        if (!domainRegex.matches(host)) return null

        val parts = host.split('.')
        if (parts.size <= 2) return host

        val lastTwo = "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
        return if (lastTwo in multiPartTlds && parts.size >= 3) {
            "${parts[parts.size - 3]}.$lastTwo"
        } else {
            lastTwo
        }
    }

    /**
     * Checks if a rule domain matches the currently visited domain (exact or subdomain).
     */
    fun matches(visitedNormalized: String, ruleDomainNormalized: String): Boolean {
        return visitedNormalized == ruleDomainNormalized ||
            visitedNormalized.endsWith(".$ruleDomainNormalized")
    }

    fun prettyName(domain: String): String {
        val known = mapOf(
            "reddit.com" to "Reddit",
            "youtube.com" to "YouTube",
            "youtu.be" to "YouTube",
            "instagram.com" to "Instagram",
            "x.com" to "X (Twitter)",
            "twitter.com" to "Twitter / X",
            "tiktok.com" to "TikTok",
            "facebook.com" to "Facebook",
            "fb.com" to "Facebook",
            "twitch.tv" to "Twitch",
            "threads.net" to "Threads",
            "discord.com" to "Discord",
            "netflix.com" to "Netflix",
            "9gag.com" to "9GAG",
            "pinterest.com" to "Pinterest",
            "news.ycombinator.com" to "Hacker News",
            "ycombinator.com" to "Hacker News"
        )
        return known[domain] ?: domain
            .substringBefore('.')
            .replace('-', ' ')
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
    }
}

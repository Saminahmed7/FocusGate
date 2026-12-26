# FocusGate

Native Kotlin + Jetpack Compose Android app that minimizes unnecessary phone and browser usage without locking you out of your browser.

## Features
- **Usage discovery onboarding:** Finds your most-used apps via `UsageStatsManager` and lets you mark each as **Essential (unlimited)** or **Limited (daily budget)**. Automatically surfaces heavily visited browser sites for review.
- **Per-site browser blocking:** Detects active domains across Chrome, Brave, Firefox, Edge, Samsung Internet, Opera, Vivaldi, DuckDuckGo, Kiwi, Cromite, and more—even when toolbars auto-hide on scroll. When a site's daily time runs out, you can **Switch Tab** or open a **Safe Page** without closing the browser.
- **Live top-left timer beside the clock:** Non-touchable `TYPE_ACCESSIBILITY_OVERLAY` pill with live X/Y/size/opacity calibration and color shifts (`emerald` → `amber` → `coral` → `sky` `+MM:SS` on AI passes).
- **AI Gatekeeper with stubborn counter-negotiation:** Supports **Offline Smart Coach** (default, zero network), **Gemini API** (`v1beta/interactions`, key encrypted via Android Keystore AES-256-GCM), and **OpenAI-compatible HTTPS endpoints**. Estimates lean task-appropriate pass durations and allows up to 2 stubborn pushback rounds.
- **Anti-loophole rule protection:** Lowering limits applies instantly; raising limits, marking limited items Essential, deleting rules, resetting today's usage, or loosening strictness requires convincing the extra-strict Rule-Change AI Gatekeeper.
- **Battery-conscious service:** Sleeps completely when the screen is off/locked or inside essential apps, skips scroll event storms, caches browser/IME/rule lookups, and batches SQLite writes.
- **In-app GitHub updates:** Check, download (with SHA-256 verification), and install new releases right from **Settings → App Updates (GitHub)**.

## Setup on Android
1. Download the latest APK from [Releases](https://github.com/Saminahmed7/FocusGate/releases/latest) and install it.
2. On Android 13+, tap **FocusGate** in *Accessibility* once (shows "Restricted setting"), then open *Settings → Apps → FocusGate → ⋮ → Allow restricted settings*, and enable **Accessibility Guard**.
3. Follow the 5-step setup wizard (Usage Access, Accessibility Guard, Essential vs Limited apps/sites, top-left timer placement, optional Gemini API key).
4. In **Settings**, disable battery optimization so the OS doesn't kill the guard.

## Updating Later
Tap **Settings → App Updates (GitHub) → Check for Updates → Download & Install**.

## Build & Publish
- Local APK build: `build-apk.bat`
- Build & publish GitHub Release: `publish-release.bat vX.Y.Z "Release notes"`

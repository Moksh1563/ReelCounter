# Reel Counter

Counts how many Instagram Reels and YouTube Shorts you scroll through each day, and shows reports. Everything stays on the phone.

## Install on your phone

**Easiest (avoids Play Protect's block): over USB.** Turn on USB debugging (Settings → About phone → tap *Build number* 7 times, then Settings → System → Developer options → USB debugging), plug the phone in, tap **Allow**, and run `.\install.ps1` from this folder on the PC. It builds the release APK, installs it, and grants the two permissions that the "Only on in Instagram & YouTube" mode and the automatic pause for payment apps need (only possible over USB), then opens the app once. Already installed? `.\install.ps1 -GrantOnly` just grants them.

**Upgrading from v1.0–1.2:** v1.3 is signed with a new release key, so Android won't install it over the old version. Once: open the old app → Settings → **Export CSV** and save the file, uninstall Reel Counter, install v1.3, then Settings → **Import from CSV**. Later versions update normally.

Or without a PC:

1. Copy `ReelCounter.apk` (from the GitHub release) to your phone and open it (allow "Install unknown apps" for your file manager when asked). If Play Protect blocks it, tap *More details → Install anyway*; if there is no such option, use the USB method.
2. Open **Reel Counter** and tap **Open accessibility settings** on the "Turn on reel tracking" card. Find **Reel Counter** there and turn it on.
3. **Android 13+:** if the switch is greyed out ("Restricted setting"), go to *Settings → Apps → Reel Counter → ⋮ (top right) → Allow restricted settings*, then try step 2 again.
4. Optional: allow notifications in the app's Settings tab for limit alerts and the daily summary.
5. Optional: long-press the home screen → Widgets → **Reels today**.

## Google Pay says "Payments blocked for safety"

Google Pay (and some bank apps) refuse to pay while an accessibility app that is not on their verified list is switched on, and ask you to turn it off and restart the phone. Reel Counter does not try to hide from that check. Instead, the **Only on in Instagram & YouTube** mode (Settings → Payment apps, on by default since v1.7) keeps Reel Counter's accessibility service genuinely switched **off** at all times except while Instagram or YouTube is the app in front, so Google Pay never sees it on:

- A small foreground service checks which app is in front (only app names, from Usage access) while the screen is on and unlocked, turns the accessibility service on when Instagram or YouTube comes to the front and off for any other app, an unknown app, the lock screen or screen off. It shows a small permanent notification ("Reel Counter is ready"). Since v1.8 it checks every 0.3 s for 4 s after the app in front changes or the screen is turned on or unlocked, every 0.75 s while Instagram or YouTube is in front (as in v1.7, so leaving them switches the service off just as quickly), and every 1.5 s otherwise, so it wakes the phone less often than v1.7's constant 0.75 s. How much battery this saves has not been measured.
- One-time setup over USB: run `.\install.ps1` (or `.\install.ps1 -GrantOnly`). It grants WRITE_SECURE_SETTINGS and Usage access and opens the app once so the mode starts. It also starts again after a reboot.
- **If Google Pay already showed its block screen, restart the phone once** after the setup (Google Pay's own requirement); after that it no longer sees Reel Counter switched on.
- Switching the service on takes a moment (up to about 1.5 s if you sat on the home screen or another app for a while, plus the time Android needs to start the service). Since v1.8, when the service comes on it reads the screen once: if the Reels / Shorts feed is already showing, the reel on screen is counted at once, so the video you opened is no longer missed. A reel you swipe past before the service is on can still be missed, and time spent before it comes on is not included in watch time.
- Turning the mode off stops the watcher and switches the accessibility service back on everywhere (the v1.6 behaviour with the automatic payment-app pause).

Some phones (Xiaomi, Oppo, Vivo, Realme, Samsung) kill background services. If counting stops, set Reel Counter's battery usage to **Unrestricted** and lock it in recent apps.

## What it does

- **Today:** live count, progress toward your daily limit, time watched, sessions, average seconds per reel, first reel time, per-app breakdown, hour-by-hour chart, and comparisons with yesterday and the 7-day average.
- **Reports:** week, month or 3 months, with per-app stacked bars, app share donut, peak hours, and insights (best/worst day, streak under limit, trend vs previous period, most-watched app).
- **History:** every day with a count, grouped by month. Tap any day for its full breakdown.
- **Settings:** daily limit, per-app limits, which apps to track, limit alert, daily summary notification at a chosen hour, milestone alerts, weekly report, CSV export and import, clear all data.
- **Time's up screen:** when you reach your daily limit (or an app's own limit), Reels/Shorts get covered with a "Time's up" screen: **Close** sends you home, **N more minutes** gives a short extension (1/5/10/15 min, set in Settings). Can be switched off.
- **Break reminders:** optional nudge after 10/25/50 reels in a row.
- **Goals and streaks** on the Today screen: current and best streak of days under your limit, the last 7 days, and badges.
- **Weekly report** notification on Sunday evening: this week vs last, daily average, top app, best day, streak.
- **Diagnostics** (Settings → Diagnostics): shows live what the tracker sees and records a log of screen *structure* and counting decisions — never the text on screen — that you can share to help fix detection. App names are recorded only for Instagram, YouTube and payment apps; any other app appears as "other".
- **Home screen widget** with today's count and progress.
- **Floating counter:** a draggable bubble showing today's total. It turns red past your limit. Settings → Floating counter: Off / While watching reels (default) / Anywhere in Instagram & YouTube. The bubble, the time's-up screen and break reminders only ever appear while Instagram or YouTube is the app in front — never over other apps (UPI and bank apps refuse taps while another app draws over them) and never on the lock screen. No extra permission is needed; it uses the accessibility service.
- **Only on in Instagram & YouTube** (default): the accessibility service is switched off everywhere else; see "Google Pay says Payments blocked for safety" above.
- **Automatic pause in payment apps** (used when the mode above is off): some UPI and bank apps won't open while any accessibility service is on. Reel Counter notices when a payment (UPI) app opens — only the app's name, never what is on its screen — switches itself off automatically while you pay, and switches back on once you leave (at once with Usage access, otherwise after 5 minutes; never later than 30 minutes). Payment apps are the ones that can open `upi://pay` links (Google Pay, PhonePe, Paytm, BHIM, bank apps…). Needs a one-time permission that only a PC can grant: run `.\install.ps1` (or `.\install.ps1 -GrantOnly`). Settings → **Payment apps** shows the status and can switch it off. Without the permission, the **Reel Counter** Quick Settings tile still pauses tracking in one tap.

## How counting works

An Accessibility Service (`service/ReelTrackerService.kt`) receives events only from Instagram and YouTube (plus, for payment apps, only the fact that one came to the front — `PaymentPauser` then switches the service off and `ResumeWorker` back on). With "Only on in Instagram & YouTube" on, `AppWatchService` (a foreground service) owns the on/off state instead: `WatcherPolicy` decides from the front app, screen and lock state, and `AccessibilityToggle` edits only Reel Counter's own entry in the enabled accessibility services list. `FeedDetector` decides whether the short-video feed is on screen by looking for known view ids (`clips_viewer_view_pager`, `reel_recycler`, …) with a fallback for full-screen vertical pagers. `ReelCounterEngine` reports every reel that comes to rest on screen (entering the feed, or any swipe up or down). `FeedFingerprinter` then reads the visible creator name, caption and audio label of that reel and `ReelFingerprint` turns them into a one-way hash (numbers such as like counts and button states are ignored). A video counts only the first time its hash is seen that day, so scrolling back to it, finding it again after a refresh, or coming back to the app later never counts it twice. Only the hash is stored, in the `seen_reels` table, and earlier days are deleted. When a reel's text can't be read, the engine's position rule is used instead: only reels past the furthest one reached count. Watch time is measured from feed sessions, which end when you leave the feed, turn the screen off, or go idle for 90 seconds.

These apps change their internal view ids from time to time. If one app stops counting after an update, the ids in `FeedDetector.kt` need updating.

## Build

Requires JDK 17 and the Android SDK (platform 36). With `local.properties` pointing at the SDK:

```
./gradlew assembleSideloadDebug
```

The APK is written to `app/build/outputs/apk/sideload/debug/app-sideload-debug.apk`. `.github/workflows/build.yml` runs the unit tests and lint and builds both flavors on GitHub Actions too.

There are two build flavors with the same application id:

- **sideload** (default; what `install.ps1` builds and installs): everything, including the adb-only extras (automatic pause in payment apps, "Only on in Instagram & YouTube", start after reboot). Sources and manifest entries for those live in `app/src/sideload/`.
- **play** (Google Play): the same app without the adb-only permissions (`WRITE_SECURE_SETTINGS`, `PACKAGE_USAGE_STATS`), the watcher foreground service, the boot receiver and the payment-app (UPI) query. Pause it for payment apps with the Quick Settings tile. `app/src/play/` holds the no-op versions.

Checks: `./gradlew testSideloadDebugUnitTest testPlayDebugUnitTest lintSideloadDebug lintPlayDebug detekt ktlintCheck` (existing detekt/ktlint findings are recorded in `app/detekt-baseline.xml` and `app/ktlint-baseline.xml`, so only new issues fail).

**Release builds** (`./gradlew assembleSideloadRelease` writes `app/build/outputs/apk/sideload/release/app-sideload-release.apk`; `./gradlew bundlePlayRelease` writes the Play bundle `app/build/outputs/bundle/playRelease/app-play-release.aab`) are signed with the key in `keystore/release.jks`, configured by `keystore.properties`. Both are git-ignored. **Back them up somewhere safe**: without that key, future versions can't be installed as updates over the current one, and for Google Play it is the upload key. On a machine without them, release builds fall back to the debug key.

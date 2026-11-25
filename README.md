# Reel Counter

Counts how many Instagram Reels, YouTube Shorts, TikToks, Facebook Reels and Snapchat Spotlight videos you scroll through each day, and shows reports. Everything stays on the phone.

## Install on your phone

1. Copy `ReelCounter.apk` to your phone and open it (allow "Install unknown apps" for your file manager when asked).
2. Open **Reel Counter** and tap **Open accessibility settings** on the "Turn on reel tracking" card. Find **Reel Counter** there and turn it on.
3. **Android 13+:** if the switch is greyed out ("Restricted setting"), go to *Settings → Apps → Reel Counter → ⋮ (top right) → Allow restricted settings*, then try step 2 again.
4. Optional: allow notifications in the app's Settings tab for limit alerts and the daily summary.
5. Optional: long-press the home screen → Widgets → **Reels today**.

Some phones (Xiaomi, Oppo, Vivo, Realme, Samsung) kill background services. If counting stops, set Reel Counter's battery usage to **Unrestricted** and lock it in recent apps.

## What it does

- **Today:** live count, progress toward your daily limit, time watched, sessions, average seconds per reel, first reel time, per-app breakdown, hour-by-hour chart, and comparisons with yesterday and the 7-day average.
- **Reports:** week, month or 3 months, with per-app stacked bars, app share donut, peak hours, and insights (best/worst day, streak under limit, trend vs previous period, most-watched app).
- **History:** every day with a count, grouped by month. Tap any day for its full breakdown.
- **Settings:** daily limit, which apps to track, limit alert, daily summary notification at a chosen hour, milestone alerts, CSV export, clear all data.
- **Home screen widget** with today's count and progress.
- **Floating counter:** a draggable bubble over other apps showing today's total across all apps. It turns red past your limit. Settings → Floating counter: Off / While watching reels (default) / Always. It is hidden on the lock screen. No extra permission is needed; it uses the accessibility service.

## How counting works

An Accessibility Service (`service/ReelTrackerService.kt`) receives events only from the five tracked apps. `FeedDetector` decides whether the short-video feed is on screen by looking for known view ids (`clips_viewer_view_pager`, `reel_recycler`, …) with a fallback for full-screen vertical pagers. `ReelCounterEngine` reports every reel that comes to rest on screen (entering the feed, or any swipe up or down). `FeedFingerprinter` then reads the visible creator name, caption and audio label of that reel and `ReelFingerprint` turns them into a one-way hash (numbers such as like counts and button states are ignored). A video counts only the first time its hash is seen that day, so scrolling back to it, finding it again after a refresh, or coming back to the app later never counts it twice. Only the hash is stored, in the `seen_reels` table, and earlier days are deleted. When a reel's text can't be read, the engine's position rule is used instead: only reels past the furthest one reached count. Watch time is measured from feed sessions, which end when you leave the feed, turn the screen off, or go idle for 90 seconds.

These apps change their internal view ids from time to time. If one app stops counting after an update, the ids in `FeedDetector.kt` need updating.

## Build

Requires JDK 17 and the Android SDK (platform 35). With `local.properties` pointing at the SDK:

```
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. `.github/workflows/build.yml` builds it on GitHub Actions too.

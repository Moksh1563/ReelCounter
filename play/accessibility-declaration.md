# AccessibilityService API declaration (Play Console > Policy > App content > Accessibility API)

Reel Counter is **not** an accessibility tool. Its manifest config keeps
`android:isAccessibilityTool="false"`, and nothing in the listing or in these answers claims
it helps people with disabilities. Play allows non-accessibility-tool apps to use the API when
it is needed for the app's core feature, with a prominent disclosure, user consent, this
declaration, and a demo video.

## Must be true in the Play build before you submit

1. **Prominent disclosure + consent in the app**, shown before the user is sent to
   Accessibility settings. Google requires it to be inside the app (not only in the listing
   or Android's settings page), to describe what data is accessed and how it is used, and to
   need an affirmative action ("I agree" / "Turn on"), with a way to decline. Dismissing by
   back/tap-outside must not count as consent.
   - Done: the Today setup card button, the Settings "Accessibility" row and the Quick Settings
     tile all open the full-screen consent dialog (`AccessibilityConsentRequest`, text below)
     before Accessibility settings. Only "Agree" saves consent; "No thanks", Back and tapping
     outside do not.
   - Done: the service does nothing until in-app consent. In the Play build `ReelTrackerService`
     reads no screen, saves nothing and draws no overlay while consent is missing, even if the
     user switches it on straight from Settings > Accessibility (or it comes back on after a
     reinstall or restore); it opens the same disclosure instead and starts only after "Agree".
2. **Service description matches the Play build.** Done: the Play build uses the main
   `accessibility_service_description` (no payment-app or Usage access text); the sideload
   build overrides it in `app/src/sideload/res/values/strings_service.xml`.
3. **The service's `packageNames` stay Instagram + YouTube only.** In the sideload build
   `PaymentApps` widens the filter to UPI apps at runtime; that must not happen in the Play build.

### Prominent disclosure text (in-app dialog, as shipped)

Exact text from `app/src/main/res/values/strings_disclosure.xml`. If you change one, change both.

> **Before you turn on Reel Counter**
>
> Reel Counter uses Android's Accessibility service to count the short videos you watch.
> Please read what it does with it.
>
> **What it accesses**
> • Which screen is open in Instagram and YouTube, and the IDs of the on-screen elements
>   there, to tell when you are in Reels or Shorts and when you scroll to the next video.
> • The visible text shown with each video (such as the creator name, caption and audio
>   label). It is turned at once into a one-way scrambled code (a hash) so the same video is
>   counted only once a day. The text itself is never saved, and the codes are deleted the
>   next day.
> • The name of the app in front, to know when Instagram or YouTube is open.
> • It draws a small floating counter (and, if you set a limit, a "time's up" screen) over
>   Instagram and YouTube.
> • It does not read the screen of any other app, your messages, passwords or anything you
>   type.
>
> **Why**
> Only to count your Reels and Shorts, avoid counting the same video twice, and show your
> daily count and limits.
>
> **Your data stays on this phone**
> Reel Counter has no internet access. Nothing it reads is sent anywhere or shared with
> anyone; your counts are stored only on this device until you clear them or uninstall the
> app.
>
> **Reel Counter is not an accessibility tool for people with disabilities. It uses this
> permission only for the counting described above.**
>
> If you agree, Accessibility settings open next: tap Reel Counter and turn it on. You can
> turn it off there at any time.
>
> [No thanks]   [Agree]

### Play-build `accessibility_service_description`

> Reel Counter uses this permission only inside Instagram and YouTube, to count the Reels and
> Shorts you scroll through and to show your daily count and the Time's up screen. To count a
> video only once a day it reads the text shown with each video (such as the creator name and
> caption) and keeps only a scrambled code (a hash), never the text itself; these codes are
> deleted the next day. It does not read your messages, typing or any other apps. Everything
> stays on this device.

## Declaration form answers

**Is your app an accessibility tool? (isAccessibilityTool)**
No.

**Which core functionality of your app requires the AccessibilityService API?**
Counting short-form videos. Reel Counter's core feature is counting how many Instagram Reels
and YouTube Shorts the user scrolls through each day, measuring time spent in those feeds,
and enforcing daily limits the user sets (a floating counter and a full-screen "Time's up"
reminder shown inside those apps).

**Why is the AccessibilityService API required? Why can't another API be used?**
The app must know, in real time, when a short-video feed is on screen and each time the user
swipes to the next video in another app. No other public Android API provides this:
- UsageStatsManager / UsageEvents report only which app is in the foreground and for how long,
  not which screen inside it (feed vs. messages vs. search) and not individual video swipes.
- MediaSession / notification listeners are not used by these feeds and do not report swipes.
- Screen capture (MediaProjection) would capture far more data (full screen images), shows a
  persistent recording indicator, and would be more invasive, not less.
- The apps offer no public API or intents for this.
Accessibility events (view scrolled, window content changed) limited to the two packages
are the narrowest available signal.

**What data does the app access through the API, and how is it used?**
- Accessibility events and the window's view hierarchy **for com.instagram.android and
  com.google.android.youtube only** (`android:packageNames` restricts delivery to these two).
- Screen layout (view ids, class names, bounds) to detect when a Reels/Shorts feed is open and
  when the user moves to a new video.
- The visible text next to the current video (creator, caption, audio label) is reduced
  in memory to a one-way hash used to avoid counting the same video twice in a day; the text
  is never stored or transmitted, and hashes are deleted the next day.
- The package names of on-screen windows, so the overlay is never drawn over another app.
- Output stored on the device: per-video count records (app, date, hour, time) and watch
  sessions (app, start/end, count). Nothing is transmitted; the app has no INTERNET permission.

**Does the app use the API to perform actions?**
Only to draw its own overlay (`TYPE_ACCESSIBILITY_OVERLAY`: floating counter, Time's up screen)
inside Instagram/YouTube and, when the user taps "Close" on the Time's up screen, to go to the
home screen (`GLOBAL_ACTION_HOME`). It never clicks, types, or changes settings in other apps.

**Where is the prominent disclosure shown?**
In the app, on first launch: the Today screen shows the "Turn on reel tracking" card; tapping
its button opens the full-screen disclosure dialog quoted above. The Settings "Accessibility"
row and the Quick Settings tile open the same dialog. The user must tap "Agree" before
Android's Accessibility settings open. If the service is switched on directly in Android's
settings without that consent, it reads and stores nothing and opens the same disclosure;
it starts only after the user taps "Agree". The same explanation is in the privacy policy
(section 3) and the store listing.

**Is the use of the API disclosed in the privacy policy?**
Yes: `<privacy policy URL>`, section 3 "Accessibility service".

**Demo video link**
`<YouTube link, unlisted>` (script below). Upload as **Unlisted**, not Private.

## Demo video script (shot list)

Record with the phone's built-in screen recorder, portrait, 1-3 minutes, no music needed.
Use a fresh install of the **Play build** (internal testing track) so it matches what reviewers
install. Show the real flow without cuts in the consent part.

| # | Shot | What to show | On-screen caption (add in editor or say aloud) |
|---|---|---|---|
| 1 | Launch | Open Reel Counter from the launcher for the first time. Today screen with the "Turn on reel tracking" card | "Reel Counter counts Reels and Shorts. It needs the Accessibility API for this." |
| 2 | Disclosure | Tap the card's button. The prominent disclosure dialog appears. Hold 5+ seconds so the full text is readable; scroll if needed | "Prominent disclosure shown before any permission is requested" |
| 3 | Decline path | Tap "No thanks". Show the app stays usable and the service is not turned on | "User can decline" |
| 4 | Tile path | Still without agreeing: pull down Quick Settings, add the Reel Counter tile and tap it. The same disclosure dialog opens; tap "No thanks" again | "Every route into settings shows the disclosure first" |
| 5 | Consent | Tap the button again, then "Agree" | "Affirmative consent" |
| 6 | System settings | Android Accessibility settings open on Reel Counter. Show the service description, turn the switch on, accept Android's own confirmation | "User enables the service in Android settings" |
| 7 | Back in app | Return to Reel Counter; setup card gone, settings shows "Accessibility service is on" | |
| 8 | Core feature | Open YouTube, go to Shorts, swipe through 3-4 videos. The floating counter goes up by one per video. Then the same in Instagram Reels | "The service counts each short video the user scrolls onto" |
| 9 | Scope | Switch to another app (e.g. Settings or Messages): no counter appears, nothing is counted | "Only active inside Instagram and YouTube" |
| 10 | Limit | Set a low daily limit (e.g. 3) in Reel Counter, go back to Shorts, swipe until the Time's up screen covers the feed; tap "Close" -> home screen | "Time's up screen drawn by the accessibility service" |
| 11 | Results | Open Reel Counter: today's count, reports chart | "Counts are stored only on the device" |
| 12 | Turning off | Pull down Quick Settings, tap the Reel Counter pause tile -> tracking paused | "User can turn it off at any time" |

Tips: blur or crop other creators' videos/names if you also reuse frames as screenshots; do not
show personal notifications; keep captions factual ("counts videos"), never "for users with
disabilities".

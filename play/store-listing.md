# Store listing (Play Console > Grow > Store presence > Main store listing)

Everything here describes the **Play build** (`playRelease`). It does not mention the
PC-granted extras of the sideload build (automatic pause in payment apps, "only on in
Instagram & YouTube" watcher, start after reboot), because the Play build does not have them.

## App name (max 30 characters)

```
Reel Counter
```

(12 characters. Do not add "for Instagram" / "for YouTube" to the name: Play's metadata
policy treats third-party brand names in the title as impersonation risk.)

## Short description (max 80 characters)

```
Count the short videos you scroll each day and set a limit. Stays on your phone.
```

(80 characters.)

## Full description (max 4000 characters)

```
Reel Counter tells you how many short videos you really scroll each day, and helps you stop when you want to.

It counts Instagram Reels and YouTube Shorts as you swipe through them, shows the running total, and can step in when you reach the limit you set yourself.

WHAT IT DOES
• Daily count: every reel or short you scroll onto is counted once, even if you scroll back to it.
• Watch time: how long you spent in short-video feeds today.
• Daily limit and per-app limits: pick a number for the day, or a separate one for each app.
• Time's up screen: when you reach a limit, a full-screen reminder covers the feed. You can close the app or take a few extra minutes.
• Floating counter: an optional small bubble with today's total. It only appears inside Instagram and YouTube, never over other apps.
• Reports and history: week, month and 3-month charts, busiest hours, per-app split, and a day-by-day history.
• Streaks and goals: see how many days in a row you stayed under your limit.
• Notifications: a limit alert, an optional end-of-day summary and a weekly report.
• Home screen widget with today's count.
• CSV export and import: save your history to a file you choose, or restore it later.
• Pause tile: a Quick Settings tile to turn counting off with one tap (for example before opening a banking or payment app). Turn it back on from Accessibility settings.

HOW IT COUNTS: ACCESSIBILITY SERVICE
Android gives apps no other way to know when you swipe to the next short video, so Reel Counter uses an accessibility service. Before you turn it on, the app explains exactly what it reads and asks for your consent.
• It reacts only inside Instagram and YouTube. It ignores every other app.
• It looks at the screen layout to tell when a short-video feed is open and when you move to the next video.
• To count each video only once a day, it turns the visible text next to the video (creator name, caption, audio label) into a one-way scrambled code (a hash) and keeps only that code, never the text. These codes are deleted the next day.
• It never reads your messages, what you type, passwords, or anything in other apps.

PRIVACY
• No account, no sign-in.
• No ads, no analytics, no tracking.
• The app has no internet permission: your data cannot leave your phone through the app.
• Data is stored only on your phone and is not included in cloud backups.
• You can delete all history at any time in Settings.
• Exports and the optional diagnostics log are only shared if you choose to share them yourself.

Reel Counter is an independent app. It is not made by, affiliated with, or endorsed by Instagram, Meta, YouTube or Google. Instagram and YouTube are trademarks of their owners and are named only to say which apps Reel Counter works with.
```

(About 2,760 characters; under the 4,000 limit.)

## Category

- App category: **Productivity** (alternative: **Lifestyle**). Avoid "Health & Fitness"
  (invites health-claim review) and "Tools".

## Tags (Play Console > Store settings > Tags, pick up to 5)

Suggested, pick from what the Console offers:
1. Digital wellbeing / Screen time
2. Habit tracker
3. Productivity
4. Self-improvement
5. Focus

## Contact details (Store settings > Store listing contact details)

- Email (required, shown publicly): `<your email>` (use a dedicated address, not your personal one)
- Website (optional): the URL where you host `privacy-policy.html`, or leave blank
- Phone (optional): leave blank

## Privacy policy URL (App content > Privacy policy)

`<public URL of privacy-policy.html>` (see checklist.md, step "Host the privacy policy").

## Graphics

| Asset | File | Spec |
|---|---|---|
| App icon | `play/graphics/icon-512.png` | 512x512, 32-bit PNG |
| Feature graphic | `play/graphics/feature-1024x500.png` | 1024x500, PNG/JPEG, no alpha |
| Phone screenshots | take on the phone (list in checklist.md) | 2-8, 16:9 or 9:16, 320-3840 px sides |

Regenerate graphics with `python play/graphics/make_graphics.py` (needs Pillow).
Screenshots must not show other apps' logos prominently; crop or blur third-party feed
content (other people's videos and names) out of any screenshot that shows the floating
counter or the Time's up screen.

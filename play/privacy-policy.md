# Reel Counter Privacy Policy

**Effective date:** 4 December 2026

This policy explains what the Android app **Reel Counter** ("the app") does with information.
In short: everything the app records stays on your phone. The app has no account, no ads,
no analytics, and no internet permission, and the developer receives nothing from it.

## 1. Who we are

Reel Counter is made by an independent developer. Contact: `<your email>`.

## 2. What the app does

Reel Counter counts the short videos (Instagram Reels and YouTube Shorts) you scroll through,
measures how long you spend in those feeds, and helps you keep to daily limits you set.

## 3. Accessibility service

To count videos, the app uses Android's Accessibility Service API. You must turn it on
yourself in Android Settings after the app explains what it does and you agree.

When it is on, the accessibility service:

- **Only reacts inside Instagram and YouTube.** It is configured to receive events only from
  those two apps and ignores all others.
- **Reads the screen layout** (view identifiers, sizes and positions) to tell when a
  short-video feed is open and when you move to the next video.
- **Reads the visible text shown with each video** (for example the creator name, caption
  and audio label) only to compute a one-way hash ("fingerprint"), so the same video is not
  counted twice on the same day. The text itself is never stored; only the hash is kept, and
  hashes are deleted on the next day.
- **Checks which app each on-screen window belongs to** (package name only), so the floating
  counter and the Time's up screen are never drawn over any other app.
- **Draws a small floating counter and the "Time's up" screen** inside those two apps, if you
  turned those features on.

It does **not** read your messages, what you type, passwords, payment details, or the
content of any other app, and it does not perform actions on your behalf other than showing
the counter and the Time's up screen (and, when you tap "Close", returning to the home screen).

You can turn the service off at any time in Android Settings > Accessibility, or with the
app's Quick Settings pause tile.

## 4. Information stored on your phone

The app stores, in its private storage on your phone only:

| Data | Example | Kept for |
|---|---|---|
| Counted videos | app (Instagram/YouTube), date, hour, time | until you clear it |
| Watch sessions | app, start and end time, number of videos | until you clear it |
| Video fingerprints (hashes) | a one-way code per video seen today | deleted the next day |
| Settings | limits, notification choices, floating counter on/off | until you uninstall |
| Diagnostics log (only if you turn on "Record diagnostics") | screen layout and counting decisions, no on-screen text | until you clear it or it rotates (about 1 MB maximum) |

The app does **not** store what videos you watched, who posted them, or any text from the screen.

App data is excluded from Android cloud backup, so it is not uploaded to your Google account
by the app.

## 5. Sharing

The app does not share any information with the developer or any third party. It contains no
advertising, analytics, crash-reporting, or tracking libraries, and it does not request the
internet permission.

Information leaves your phone only if **you** choose to send it:

- **CSV export:** creates a file with your counted videos and watch sessions and opens
  Android's share sheet. You choose where it goes (for example your own files or email).
- **CSV import:** reads a Reel Counter export file that you pick, and adds its rows on your phone.
- **Diagnostics log:** if you tap "Share log", the log (screen layout and counting decisions,
  plus the installed versions of Instagram and YouTube) is opened in Android's share sheet
  and goes only where you send it, for example to the developer by email to report a
  counting problem.

Whoever receives a file you share handles it under their own privacy practices.

## 6. Retention and deletion

- Video fingerprints are deleted automatically the next day.
- Counts and sessions are kept until you delete them with **Settings > Clear all data**.
- The diagnostics log can be cleared on the Diagnostics screen at any time.
- Uninstalling the app deletes all of its data from your phone.

Because the developer never receives your data, there is nothing for the developer to delete
on a server.

## 7. Children

Reel Counter is not directed at children. On Google Play its target audience is adults
(18 and over). The app does not collect personal information from anyone, including children.

## 8. Security

All data stays in the app's private storage, which other apps cannot read. Files you export
are shared through Android's secure file-sharing mechanism only when you choose to.

## 9. Changes to this policy

If this policy changes, the new version will be published at the same address with a new
effective date. Material changes will also be mentioned in the app's release notes.

## 10. Contact

Questions about this policy: `<your email>`.

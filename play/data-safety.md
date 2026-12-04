# Data safety form (Play Console > Policy > App content > Data safety)

Answers for the **Play build** of Reel Counter. Re-check them whenever the app changes:
the form must stay accurate, and Play compares it with what the app actually does.

## How Google defines the terms (why most answers are "No")

- **Collected** = data transmitted **off the device** by the app (to the developer or anyone
  else). Data that is processed and stored only on the device is **not** collected.
  ("On-device access or processing" that never leaves the device does not have to be declared.)
- **Shared** = data transferred to a third party. Transfers the **user initiates** and expects
  (for example the user picking an app in Android's share sheet to send a file) are exempt
  from "sharing", as are transfers to a service provider acting for you (none here).
- Reel Counter stores counts, sessions, hashes, settings and (opt-in) a diagnostics log only in
  its private storage, has **no INTERNET permission**, no SDKs that send data, and
  `allowBackup="false"`, so nothing leaves the device except files the user chooses to share.

## Section 1: Data collection and security

| Question | Answer |
|---|---|
| Does your app collect or share any of the required user data types? | **No** |

Choosing "No" skips the data-type questions. Play then shows "No data collected" and
"No data shared with third parties" on the listing.

If the Console still asks the security questions:

| Question | Answer | Why |
|---|---|---|
| Is all of the user data collected by your app encrypted in transit? | Not applicable / No data is transmitted | No network access at all |
| Do you provide a way for users to request that their data is deleted? | **Yes** (in-app) | Settings > Clear all data deletes all counts and sessions; Diagnostics > Clear deletes the log; uninstall deletes everything. Fingerprint hashes are deleted automatically the next day |

Optional badges/declarations:

- **Independent security review**: No (do not tick).
- **Committed to Play Families Policy**: No (app is not for children; see target-audience.md).

## Section 2: Data types (for reference, all "not collected")

Even though you answer "No" above, this is what the app touches on the device, so you can
justify the answer if Play asks:

| Play data type | Accessed on device? | Leaves device? | Notes |
|---|---|---|---|
| App activity > App interactions | Yes (counts of videos scrolled in Instagram/YouTube, watch sessions) | Only in a CSV the user exports and shares | User-initiated transfer, not "collected/shared" |
| App activity > Other user-generated content | No | No | On-screen text is hashed in memory; only the hash is kept, deleted next day |
| App info and performance > Diagnostics | Yes, only if the user turns on "Record diagnostics" | Only if the user taps "Share log" and picks a destination | User-initiated; contains layout ids and counting decisions, no on-screen text |
| App info and performance > Other app performance data | No | No | |
| Device or other IDs | No | No | No advertising ID, no Android ID |
| Personal info (name, email, ...) | No | No | No account |
| Location | No | No | |
| Messages, contacts, photos, files | No | No | CSV import reads only the file the user picks |
| Web browsing | No | No | |
| Financial info | No | No | |

## Notes for a future version

If you ever add crash reporting, analytics, ads, cloud sync, or the INTERNET permission,
the answer to Section 1 becomes "Yes" and this form, the privacy policy, and the store
listing must be updated **before** that version is released.

The diagnostics log is sent to the developer only when the user shares it by email. Google's
guidance treats this as user-initiated; if you ever add an in-app "send report" button that
uploads directly, you must declare "Diagnostics: collected".

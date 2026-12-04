# Publishing Reel Counter on Google Play: step-by-step

Goal: a Play-installed copy of Reel Counter. Google Pay's help says it may block payments when
an app **not downloaded from the Play Store** has an accessibility service turned on; an app
installed from Play should not trigger that check. This is the reason for the separate Play
build (`play` flavor) without the PC-granted features.

Files in this folder:

| File | Used for |
|---|---|
| store-listing.md | Main store listing text, category, tags, contact |
| privacy-policy.md / .html | Privacy policy (host the .html publicly) |
| data-safety.md | Data safety form |
| accessibility-declaration.md | Accessibility API declaration + demo video script + in-app disclosure text |
| permissions.md | What the Play build may and may not declare |
| content-rating.md | IARC questionnaire |
| target-audience.md | Target audience + other App content forms |
| graphics/icon-512.png, graphics/feature-1024x500.png | Store graphics (`python play/graphics/make_graphics.py` regenerates them) |

## 0. Before you start (in the code)

- [x] Play build has the in-app **prominent disclosure + consent** dialog (accessibility-declaration.md, "Must be true").
- [x] Play build's accessibility service description has no payment-app / Usage access text.
- [x] Merged Play manifest has no `WRITE_SECURE_SETTINGS`, `PACKAGE_USAGE_STATS`, `FOREGROUND_SERVICE_SPECIAL_USE`, `AppWatchService`, app `BootReceiver`, `upi` query (permissions.md).
- [x] Setup screen text in the Play build does not mention "Allow restricted settings" or install.ps1 (Play installs are not restricted).
- [ ] `versionCode` higher than any version you will ever sideload with the same applicationId, or use a different applicationId for one of the two builds (otherwise the phone cannot switch between them without uninstalling).

## 1. Create a developer account

1. Go to play.google.com/console and sign in with the Google account that will own the app
   (consider a dedicated one).
2. Choose account type:
   - **Personal**: for an individual. New personal accounts must run a closed test before
     production (step 8). Your legal name and address are verified, and your name/country are
     shown on the listing.
   - **Organisation**: needs a registered business and a D-U-N-S number; no mandatory closed
     test, but more paperwork. Choose this only if you have a company.
3. Pay the one-time **US$25** registration fee.
4. Complete **identity verification** (government ID, and for personal accounts possibly
   verification of a physical Android device with the Play Console app). Approval can take a
   few days.
5. Provide a contact email and phone (verified, not public) and a developer email (public).

## 2. Create the app

Play Console > **Create app**:
- App name: `Reel Counter`
- Default language: English (United States) or English (India)
- App or game: **App**; Free or paid: **Free** (cannot change from free to paid later)
- Tick the declarations (Developer Program Policies, US export laws).

## 3. Build and upload the AAB

```
cd C:/Moksh/ReelCounter
export JAVA_HOME="$USERPROFILE/android-build/jdk"
./gradlew.bat bundlePlayRelease
```

Output: `app/build/outputs/bundle/playRelease/app-play-release.aab`, signed with the key from
`keystore.properties`.

## 4. Play App Signing

On the first upload Play offers **Play App Signing** (required for new apps):
- Play generates and keeps the **app signing key**; the key in `keystore.properties` becomes
  your **upload key**. Accept the default ("Let Google manage and protect your app signing key").
- **Back up the keystore file and keystore.properties** (passwords) to at least two safe places
  (e.g. an encrypted USB stick and a password manager). If the upload key is lost you can ask
  Play support to reset it, but it takes time; never commit it to git.
- Note: Play-installed copies are signed with Google's key, sideloaded copies with yours. Android
  cannot update one with the other, so uninstall the sideloaded app before installing from Play
  (export your history as CSV first, then import it in the Play version).

## 5. Store listing

Grow > Store presence > **Main store listing**: paste from store-listing.md, upload
`graphics/icon-512.png`, `graphics/feature-1024x500.png` and the screenshots (step 7).
Store settings: category **Productivity**, tags, contact email.

## 6. App content (Policy > App content) - fill every item

| Item | Source |
|---|---|
| Privacy policy | the public URL from step 6a |
| App access | target-audience.md ("Related forms") |
| Ads | No |
| Content rating | content-rating.md |
| Target audience | target-audience.md (18+) |
| Data safety | data-safety.md |
| Government apps / Financial features / Health / News | No / none |
| Accessibility API | accessibility-declaration.md + demo video link (step 6b) |

### 6a. Host the privacy policy at a public URL

Play needs a public, non-PDF web page that is reachable without login. Options:
- **GitHub Pages**: free only for **public** repositories (private repos need a paid plan).
  Do not make the app's source repo public just for this; create a **separate small public
  repo** (e.g. `reelcounter-privacy`) containing only `index.html` (copy of
  `privacy-policy.html`), then Settings > Pages > deploy from `main` / root. URL:
  `https://<username>.github.io/reelcounter-privacy/`.
- Any static host (Netlify Drop, Cloudflare Pages, Google Sites, your own domain): upload
  `privacy-policy.html` as-is; it has no external assets.
- Replace every `<your email>` in the policy first.

### 6b. Accessibility demo video

Record it from the internal-testing install following the shot list in
accessibility-declaration.md, upload to YouTube as **Unlisted**, paste the link.

## 7. Screenshots to take on the phone

Phone screenshots: at least 2 (up to 8), portrait. Take them from the Play build:
1. Today screen with a realistic count, progress ring and per-app split.
2. Reports screen (week chart, busiest hours).
3. History / streaks screen.
4. Limits settings (daily limit and per-app limits).
5. Time's up screen (crop/blur the feed and creator names behind it).
6. Floating counter over a short-video feed (blur the video and creator names).
7. Settings: "All data stays on your phone" privacy section + export/import.
8. Home screen widget or the Quick Settings pause tile.

Avoid notifications, personal names, and prominent Instagram/YouTube logos in screenshots.

## 8. Testing tracks

1. **Internal testing** (instant, up to 100 testers): upload the AAB, add yourself, install from
   the opt-in link, verify everything works (and record the demo video).
2. **Closed testing**: required for new **personal** developer accounts before production.
   The rule at the time of writing is **at least 12 testers opted in for 14 consecutive days**;
   **check the Play Console (Dashboard > "Apply for production") for the current number**.
   Testers need a Google account and must opt in via the link and keep the app installed.
   Friends and family are fine; ask them to actually use it and send feedback.
3. After the period, Dashboard > **Apply for production** and answer the questions about your
   test (what testers did, what you changed).

## 9. Production

1. Production > Create new release > add the AAB (same or newer versionCode) > release notes.
2. Choose countries (e.g. India only to start, or all).
3. Send for review. Accessibility-service apps often take longer (days to a week or two). If
   rejected, read the email carefully: most rejections are about the disclosure/consent or the
   video; fix and resubmit.

## 10. Test Google Pay with the Play-installed version

1. Export your history (Settings > Export CSV) from the sideloaded app and save the file.
2. **Uninstall** the sideloaded Reel Counter (different signing key, so Play cannot update it).
3. Install Reel Counter from the Play Store (testing opt-in link or the public listing).
   Check Play Store > Manage apps shows it as installed from Play.
4. Import the CSV (Settings > Import from CSV), accept the disclosure, turn the accessibility
   service on.
5. Open Google Pay and try a small real action (check balance, or a Rs 1 payment to yourself or
   a trusted contact). Note whether any "accessibility" warning or block appears.
6. If Google Pay still blocks it, the Quick Settings pause tile turns Reel Counter's service off
   before paying; turn it back on in Accessibility settings afterwards. Record the result
   (Android version, Google Pay version, whether installed from Play) for future reference.

Note: Google Pay's checks are Google's and may change; a Play install is expected to help but
is not guaranteed.

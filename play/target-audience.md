# Target audience and content (Play Console > Policy > App content > Target audience and content)

## Recommendation: **18 and over** only

Tick only the **18+** age group.

Reasoning:
- **Not for children.** The app works with Instagram and YouTube's main app, whose own terms
  require users to be at least 13. Selecting any group under 13 would put the app into Google
  Play's **Families policy** (stricter requirements on SDKs, data handling, permissions and
  content), which is not appropriate here.
- **13-17 is possible but adds review.** Including 13-15 / 16-17 is allowed for a wellbeing
  app, but Play applies extra checks to apps targeting minors (for example on data handling
  and on how the accessibility permission is requested from a teenager). A first submission
  with an accessibility-service app is easier to get approved with an adult audience.
- **You can widen it later.** Once the app is approved and stable, you can add 13-17 in a later
  update if teens are a real audience. Keep the privacy policy's "Children" section in sync.

## Form answers

| Question | Answer |
|---|---|
| Target age groups | **18 and over** (only) |
| Could the app unintentionally appeal to children? (store presence, graphics, characters) | **No**. Plain icon, no cartoon characters, no game elements, no child-oriented wording |
| Does the app contain ads? (App content > Ads) | **No** |
| Is the app designed for children / Families program? | No |

## Related forms in App content (quick answers)

| Form | Answer |
|---|---|
| Ads | No, the app does not contain ads |
| App access | All functionality is available without special access (no login). Note for reviewers: "To see counting, enable Reel Counter in Settings > Accessibility after accepting the in-app disclosure, then open YouTube Shorts or Instagram Reels." |
| Government app | No |
| Financial features | No financial features |
| Health | No health features (do not tick anything; it is a screen-time counter, not a health app) |
| News app | No |
| COVID-19 contact tracing/status | No |
| Data safety | see data-safety.md |
| Accessibility API | see accessibility-declaration.md |
| Foreground service permissions | Should not appear for the Play build (no own foreground service). If Play asks, the sideload-only `FOREGROUND_SERVICE_SPECIAL_USE` is still in the bundle; fix the build, do not declare it |

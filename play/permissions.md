# Permissions in the Play build (`playRelease`)

Sources: `app/src/main/AndroidManifest.xml` plus what libraries merge in (WorkManager, AndroidX
core), checked against `app/build/intermediates/merged_manifests/.../AndroidManifest.xml`.
After building, confirm the final list with:

```
"$USERPROFILE/android-build/sdk/build-tools/<version>/aapt2" dump permissions app/build/outputs/apk/play/release/app-play-release.apk
```

or Play Console > App bundle explorer > (version) > Permissions.

## Expected in the Play build

| Permission / binding | Declared by | Why | User-visible? |
|---|---|---|---|
| `android.permission.POST_NOTIFICATIONS` | app | Limit alerts, optional daily summary, milestones, weekly report. Asked at runtime on Android 13+; the app works without it | Runtime prompt |
| `android.permission.BIND_ACCESSIBILITY_SERVICE` (on `ReelTrackerService`) | app (service `android:permission`) | Lets only the system bind the counting service. The user turns it on in Settings > Accessibility after the in-app disclosure. Limited to Instagram + YouTube via `packageNames`; `isAccessibilityTool="false"` | Accessibility settings switch |
| `android.permission.BIND_QUICK_SETTINGS_TILE` (on `PauseTileService`) | app (service `android:permission`) | Lets only System UI bind the "pause tracking" tile. Tapping it turns the accessibility service off (`disableSelf`) | User adds tile |
| App widget (`ReelWidgetProvider` receiver, not exported) | app | Home screen widget with today's count. Needs no permission | User adds widget |
| `FileProvider` (`${applicationId}.fileprovider`, not exported) | app | Shares the CSV export / diagnostics log file through the share sheet with a temporary read grant | Share sheet |
| `android.permission.RECEIVE_BOOT_COMPLETED` | WorkManager (merged) | WorkManager reschedules the daily summary / weekly report jobs after a reboot | No |
| `android.permission.WAKE_LOCK` | WorkManager (merged) | Keeps the CPU awake while a scheduled job (summary/report) runs | No |
| `android.permission.ACCESS_NETWORK_STATE` | WorkManager (merged) | WorkManager's network-constraint tracking. Reel Counter sets no network constraints and has **no INTERNET permission**, so it cannot transmit anything | No |
| `android.permission.FOREGROUND_SERVICE` | WorkManager (merged), **removed in the Play flavor** | `tools:node="remove"` in `app/src/play/AndroidManifest.xml`; the Play build runs no foreground service, and aapt2 shows the permission absent from the Play APK/AAB | No (not declared) |
| `com.reelcounter.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | AndroidX core (merged, signature) | Protects the app's own non-exported runtime receivers on older Android versions | No |
| `<queries>`: `com.instagram.android`, `com.google.android.youtube` | app | Package visibility to show whether these two apps are installed and their versions (setup + diagnostics) | No |

There is **no `INTERNET` permission**. Do not add one without updating the Data safety form,
privacy policy and listing.

## Must NOT be in the Play build (sideload-only)

These are declared only in `app/src/sideload/AndroidManifest.xml` and are absent from the Play
build (verified with aapt2 on the Play APK and AAB manifest). Re-check after any manifest change:

| Item | Why it must go |
|---|---|
| `WRITE_SECURE_SETTINGS` | Signature/privileged permission granted only by adb. Play flags apps requesting protected permissions, and it only exists to let the app re-enable its own accessibility service |
| `PACKAGE_USAGE_STATS` | Restricted by Play's "Usage access" policy and needs a declaration; the Play build does not use the watcher or automatic pause |
| `FOREGROUND_SERVICE_SPECIAL_USE` + `AppWatchService` (`specialUse`) | Needs a Play foreground-service declaration and video; the feature is sideload-only |
| `BootReceiver` (app's own `BOOT_COMPLETED` receiver) | Starts `AppWatchService`; sideload-only. (WorkManager keeps its own boot receiver, which is fine) |
| `<queries>` `upi://` intent | Used only to detect payment apps for the automatic pause. Broad intent queries of payment apps would need justification |

Keep in both builds: `ReelTrackerService`, `PauseTileService`, widget, `FileProvider`, `MainActivity`.

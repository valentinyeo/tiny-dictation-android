# Settings and keys

## Sub-features

- Settings home: `app/src/main/java/com/tinydictation/android/SettingsActivity.kt`, layout
  `app/src/main/res/layout/activity_settings_main.xml`
- API keys: `app/src/main/java/com/tinydictation/android/settings/ApiKeysSettingsActivity.kt`
  stores the Deepgram, Cohere and Anthropic keys in cached `EncryptedSharedPreferences`
  (`tiny_dictation_secure_prefs`) with automatic corruption recovery, while non-sensitive
  settings live in plain `SharedPreferences` (`tiny_dictation_prefs`, migrated once
  automatically) through `app/src/main/java/com/tinydictation/android/util/PreferenceManager.kt`
  with `android:allowBackup="false"` in `AndroidManifest.xml`
- Transcription: `app/src/main/java/com/tinydictation/android/settings/TranscriptionSettingsActivity.kt`
  picks the provider (Deepgram or Cohere Transcribe 2), the model and the language
- Audio: `app/src/main/java/com/tinydictation/android/settings/AudioSettingsActivity.kt`
  covers mic choice, pause media and the silence auto-stop window
- Appearance: `app/src/main/java/com/tinydictation/android/settings/AppearanceSettingsActivity.kt`
  covers theme, number row, panel visibility and dictation bar buttons (refreshed through
  `DictationKeyboardService.refreshTheme()` and `app/src/main/java/com/tinydictation/android/service/keyboard/DictationBarController.kt`)
- Permissions: `app/src/main/java/com/tinydictation/android/settings/PermissionsActivity.kt`
- About: `app/src/main/java/com/tinydictation/android/settings/AboutActivity.kt` shows the
  version, the changelog and the exportable debug log
- History: `app/src/main/java/com/tinydictation/android/HistoryActivity.kt`, layout
  `app/src/main/res/layout/activity_history.xml`

## How to get to it (user POV)

1. Open the Tiny Dictation app from the launcher. The settings home is the launcher screen.
2. Tap a row to open that screen. Every row is a category, not a toggle.
3. Enter the Deepgram, Cohere and Anthropic keys on the API Keys screen, then leave and
   return to confirm each field is filled.
4. On About, tap the version row to see the changelog and copy the debug log.
5. On Permissions, enable the accessibility service, then allow restricted settings on
   Android 13 and later.

## Driving it with adb

```
adb shell am start -n com.tinydictation.android/.SettingsActivity
adb shell am start -n com.tinydictation.android/.settings.ApiKeysSettingsActivity
adb shell pm grant com.tinydictation.android android.permission.RECORD_AUDIO
adb shell dumpsys package com.tinydictation.android | head -40
adb shell uiautomator dump /sdcard/window.xml && adb pull /sdcard/window.xml
```

Every settings sub-screen is an activity with `exported="false"`, so `am start` works from
adb shell only because shell holds the same uid privilege on a debug build. On a release
build drive the rows by tapping instead.

## Gotchas

- Keys live in encrypted shared preferences. A restore onto a new phone without the app
  data loses them, which shows up as a clean "no key" error, not a crash.
- Version and changelog come from `app/build.gradle.kts` (which also enforces the detekt CI
  fence on `service/keyboard/**`) and the About screen, which reads
  `app/src/main/assets/changelog.txt` at runtime. Bump both, and prepend a changelog entry,
  in the same commit as a user-visible change.
- Release signing needs `RELEASE_KEYSTORE_FILE`, `RELEASE_KEYSTORE_PASSWORD`,
  `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD`; a release build fails without them rather
  than shipping unsigned. CI decodes the `KEYSTORE_BASE64` secret into all four. `SIGNING.md`
  has the keystore script.
- There is no offline engine. Without network the app shows a clean error, so test the
  no-network path by turning Wi-Fi and mobile data off, not by expecting a fallback.
- The Deepgram and Cohere keys are stored apart. Switching provider never clears the other
  key, so check both fields before blaming the selected engine for a 401.
- Exported debug logs contain no keys, but read one before pasting it into a ticket.

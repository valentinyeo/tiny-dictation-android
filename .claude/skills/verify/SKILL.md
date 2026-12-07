---
name: verify
description: Drive the shipped Tiny Dictation APK on a real Android phone and prove dictation, the 7 keyboard panels, voice commands and settings work end to end. Use before closing any ticket that changes the mic, VAD, transcription, keyboard UI or settings.
---

# Verify: Tiny Dictation Android on a real phone

Unit tests and CI prove the code compiles and the pure-Kotlin pieces behave. They cannot
prove that a phone installs the keyboard, opens the mic, streams audio and types words
into another app. That is this skill.

Builds never run on the VPS. All Gradle work runs on GitHub-hosted CI. You install a
prebuilt APK from the release, then drive it.

## Launch

1. Get the newest arm64 APK from the GitHub release page, or from the `release-apk-arm64`
   artifact of a green `.github/workflows/ci.yml` run. Build outputs land under
   `app/build/outputs/apk/release/*.apk` on the runner, never on this host.
2. Install it, replacing the previous build:

```
adb devices
adb install -r TinyDictation-<version>-arm64-v8a.apk
```

3. Enable the IME and make it the current keyboard:

```
adb shell ime enable com.tinydictation.android/.service.DictationKeyboardService
adb shell ime set com.tinydictation.android/.service.DictationKeyboardService
adb shell settings get secure default_input_method
```

4. Grant the microphone permission and open the app once so the onboarding state settles:

```
adb shell pm grant com.tinydictation.android android.permission.RECORD_AUDIO
adb shell am start -n com.tinydictation.android/.SettingsActivity
```

## Doctor

Run these before you blame the app.

- `adb shell ime list -s` must list the dictation service. If it does not, the APK did not
  install the IME or the phone has a work profile blocking it.
- `adb shell dumpsys input_method | head -40` must name the dictation service as current.
- `adb shell pm check-permission com.tinydictation.android android.permission.RECORD_AUDIO`
  must say granted.
- Accessibility injection needs the user to enable the service by hand in
  Settings > Accessibility, and on Android 13+ to allow restricted settings first. Check
  it with `adb shell settings get secure enabled_accessibility_services`.
- Cloud dictation needs a Deepgram key in Settings > API Keys. Without it the app should
  fall back to an offline engine or show the clean error from TRIA-15, not a fake
  connection failure.
- `app/src/main/AndroidManifest.xml` lists every permission the build asks for. Read it
  before you assume a permission is optional.

## Drive

Use any text field in any app, for example a new note. The keyboard is the product, so
test it inside another app, never inside the settings screen alone.

1. Focus the text field. The dictation bar from `app/src/main/res/layout/view_keyboard.xml`
   must appear and settle with `btnKeyboardMic` centered.
2. Tap `btnKeyboardMic` and say one short sentence. Text must appear, and the mic must go
   from grey to red while streaming and back to grey after the StreamGate closes.
3. Stay silent for the configured silence auto-stop window. The mic must return to idle
   and stop streaming. This is the `StandbyCanAutoStop` behaviour the TLA+ model proves.
4. Tap `btnKeyboard` to open the tabbed panel from
   `app/src/main/res/layout/keyboard_tabbed_panel.xml` and touch every tab:
   `tabABC`, `tabNumpad`, `tabClaude`, `tabShell`, `tabSnippets`, `tabClipboard`,
   `tabHistory`. Every tab must load its panel and type.
5. Double-tap the mic to enter PTT mode, hold to speak, release. The mic must run blue,
   then orange while buffering, then red while streaming.
6. Mute with a single tap, then speak. Nothing may be inserted and nothing may be sent.
7. Say a voice command and check `app/src/main/java/com/tinydictation/android/commands/VoiceCommandProcessor.kt`
   for the exact phrases this build supports.
8. Open Settings, walk each screen from `app/src/main/java/com/tinydictation/android/SettingsActivity.kt`,
   change one value, leave the screen and return to confirm it stuck.

## Evidence

Collect all four. The ticket needs the first two at minimum.

1. Screen recording of the dictation run, taken with
   `adb shell screenrecord /sdcard/dictation.mp4` and pulled with `adb pull`.
2. The in-app debug log from Settings > About, which exports `DebugLog` from
   `app/src/main/java/com/tinydictation/android/util/DebugLog.kt`, plus the logcat stream:

```
adb logcat -c
adb logcat -s TinyDictation
```

3. The UI hierarchy at the moment of interest, so a reviewer can see button ids and state:

```
adb shell uiautomator dump /sdcard/window.xml
adb pull /sdcard/window.xml
```

4. The green CI run on the PR head. That is the pre-merge gate: `detekt`,
   `testDebugUnitTest`, `lintDebug` and `assembleDebug` on an `ubuntu-latest` runner. The
   pure-Kotlin and protocol tests live in `app/src/test/java/com/tinydictation/android/transcription/`
   and cover `StreamGate`, Deepgram protocol, socket events, errors and usage.
   Run `~/.local/share/vstack/tools/gh-wrapper/wait-checks valentinyeo/tiny-dictation-android <pr>` and `tools/verify-apk.sh <github-actions-run-id>` to verify CI checks, release APK signing, and APK contents without building locally.

Put the log and the run link in a PR comment, not in the PR body.

## Cleanup

```
adb shell ime disable com.tinydictation.android/.service.DictationKeyboardService
adb uninstall com.tinydictation.android
adb shell rm -f /sdcard/window.xml /sdcard/dictation.mp4
```

Leave the phone with its previous keyboard restored. Uninstalling an IME while it is
current leaves the user with no keyboard, so always `ime set` the stock keyboard first.

## Helpers

- Feature maps: `.claude/skills/verify/features/README.md`, then one file per area:
  `dictation.md`, `qwerty-and-panels.md`, `voice-commands-and-ai.md` and
  `settings-and-keys.md`.
- Layout and behaviour invariants: `KEYBOARD_CONFIG.md` for exact sizes,
  `app/src/main/res/layout/keyboard_qwerty_panel.xml` for the key rows.
- Design-level proof of the mic and stream states, with no phone needed:
  `.claude/skills/formal-verify/SKILL.md` and `formal/check.sh`.
- Release signing and the keystore setup: `SIGNING.md`.
- Executable APK verification helper (downloads release-apk-arm64 artifact, verifies release signer, inspects native libs, runs ADB doctor if phone attached): `tools/verify-apk.sh <github-actions-run-id>`.

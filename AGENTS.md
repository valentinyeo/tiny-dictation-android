# AGENTS.md - Tiny Dictation Android

Voice dictation keyboard for Android. Kotlin plus XML layouts and view binding. No Compose.

- Lane: `fast-pr` (`.ship-lane`). One small PR per ticket, green CI on the exact head,
  squash merge, then live proof on the ticket before Done.
- App id `com.tinydictation.android`. minSdk 26, compile and target SDK 34, JVM 17, Gradle
  8.2, AGP 8.2.0, Kotlin 1.9.21. Release APKs split per ABI: arm64-v8a, armeabi-v7a.
- Version and changelog: `versionCode`/`versionName` in `app/build.gradle.kts`; changelog in `app/src/main/assets/changelog.txt`.
- No code comments anywhere. `tools/strip-comments.mjs --check` fails CI on one.

## Never build on this host
This VPS is shared. Do not run `./gradlew`, Gradle, or any Android build or test here.
Everything compiles and tests on GitHub-hosted `ubuntu-latest` runners.

The gate is CI, run by `.github/workflows/ci.yml` on pull_request and push to master:

```
./gradlew detekt testDebugUnitTest lintDebug assembleDebug assembleRelease --no-daemon
```

CI also runs `tools/strip-comments.mjs --check`, `tools/check_release_workflow.py`,
`tools/check_release_signing.py`, the release workflow and update channel tests, and
`tools/check_release_apk_signer.py` on the built APK. All jobs must stay under 20 minutes.

Detekt is fenced by `config/detekt/detekt.yml` (long methods, large classes, cyclomatic
complexity, line length, banned `!!`, generic catch). The trees excluded in
`app/build.gradle.kts` are legacy and get fenced as Tickets 2-6 refactor them.

Releases ship from `.github/workflows/release.yml` on push to master, a `v*` tag, or manual
dispatch. Signing comes from the `KEYSTORE_BASE64` secret and `tools/publish-update.sh`
publishes the in-app update channel after the GitHub release.

## Packages and tests
Under `app/src/main/java/com/tinydictation/android/`:

| Package | Holds |
|---------|-------|
| `service` | `DictationKeyboardService` (the IME), accessibility service, autocorrect, `EditorPrivacy` |
| `service/keyboard` | detekt-fenced keyboard controllers (dictation bar, QWERTY keys/display, popups, panels, list tabs, AI assist, timestamp formatter) |
| `transcription` | engine interface, manager, StreamGate, Deepgram client, wav encoder |
| `transcription/engines` | Deepgram engine |
| `audio`, `vad` | `AudioRecorder` (16kHz PCM16 mono, VOICE_RECOGNITION), RMS voice detector |
| `ai`, `commands` | Improve (Anthropic), next word prediction, spoken voice commands |
| `history`, `snippet` | transcription and clipboard history; snippets |
| `settings` | every settings screen |
| `update` | in-app update check, download, verification and install |
| `util` | preferences, debug log, audio focus, transcript filter |

Unit tests are pure Kotlin under `app/src/test/java/com/tinydictation/android/`: StreamGate,
Deepgram protocol and socket events, update manifest and verifier, debug log export. There is
no instrumented test source set.

## Keyboard UI
1. Dictation bar, always visible, in `app/src/main/res/layout/view_keyboard.xml`. Button
   order: Chevron, SelectAll, Emoji, Space, Language, Backspace, MIC, Enter, Keyboard,
   History, Improve.
2. Tabbed panel, hidden until the Keyboard button opens it, in
   `app/src/main/res/layout/keyboard_tabbed_panel.xml`. Seven tabs: ABC, 123, Agent,
   Shell, Snip, Clip, Hist.

Two invariants no change may break: never shrink the QWERTY key rows (they split height with
`layout_weight="1"`, so overlay an existing strip and keep `KEYBOARD_CONFIG.md` current), and
keep the MIC (`btnKeyboardMic`) centered in the dictation bar.

## Verification
- Phone run, end to end: `.claude/skills/verify/SKILL.md`, with per-area maps under
  `.claude/skills/verify/features/`. That is the proof a ticket needs.
- Design proof of the mic and stream states: `.claude/skills/formal-verify/SKILL.md`. Run
  `formal/check.sh` (plain Java, allowed here); TLC must report
  `Model checking completed. No error has been found.` Update
  `formal/MicDictationMachine.tla` in the same PR as any change to mic states, socket
  generations, finalization or the silence timeout.
- Longer notes live in `docs/`; signing details in `SIGNING.md`.

## Shipping
1. Change the code, bump `versionCode` and `versionName`, update the changelog.
2. Push, open one pull request against `master`. Never merge it yourself.
3. Watch CI on the head and fix red. Do not bypass it.
4. Prove it on the phone and put the evidence on the ticket, not only in the PR.

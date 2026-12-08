# Voice commands and AI

## Sub-features

- Voice commands: exact spoken phrases that edit text instead of inserting it, matched in
  `core/src/main/kotlin/com/tinydictation/core/VoiceCommandMatcher.kt`, executed by
  `app/src/main/java/com/tinydictation/android/commands/VoiceCommandProcessor.kt`, and
  configured in `app/src/main/java/com/tinydictation/android/settings/VoiceCommandsActivity.kt`
- Text improvement: the Improve button sends up to 100,000 chars of field text to Anthropic
  and replaces it only if the focused app and field have not changed mid-request, through
  `app/src/main/java/com/tinydictation/android/ai/TextImprover.kt`
- Next word prediction: three suggestions in the prediction strip, from
  `app/src/main/java/com/tinydictation/android/ai/NextWordPredictor.kt`
- Transcript cleanup: bracketed/parenthesized sound tags and 3+ repeated-word stutters
  stripped in `core/src/main/kotlin/com/tinydictation/core/CloudTranscriptFilter.kt` via
  `app/src/main/java/com/tinydictation/android/util/TranscriptionFilter.kt` (URLs and normal
  spoken words are preserved)
- Deepgram features that change the words themselves: keywords, find and replace,
  numerals, dictation punctuation, all set in
  `app/src/main/java/com/tinydictation/android/settings/DeepgramFeaturesSettingsActivity.kt`
  and sent by `app/src/main/java/com/tinydictation/android/transcription/DeepgramClient.kt`

## How to get to it (user POV)

1. For voice commands, dictate the phrase itself, for example "select all" or
   "delete last word". The text is edited in place instead of being typed out.
2. To change which phrases exist, open Settings > Voice Commands and add or remove rows.
3. For Improve, type something rough, then tap the Improve button in the dictation bar.
   The field text is replaced with the improved version.
4. For predictions, type a word and tap one of the three suggestions above the keys.
5. For Deepgram tuning, open Settings > Deepgram Features and edit keywords or
   replacements for the current language.

## Driving it with adb

```
adb shell am start -n com.tinydictation.android/.SettingsActivity
adb shell uiautomator dump /sdcard/window.xml && adb pull /sdcard/window.xml
adb logcat -s TinyDictation
```

Read the log while dictating to see which command matched and which text was replaced.
Improve logs its request outcome, so a missing Anthropic key shows up there as a failure
rather than a silent no-op.

## Gotchas

- Both cloud features need a key in Settings > API Keys: Deepgram for transcription and
  Anthropic for Improve. One missing key must not break the other path.
- Voice commands are matched against the current language. A phrase that works in English
  will not match in German unless that language has its own table.
- Deepgram features are stored per language. Changing language mid-recording must re-read
  them, otherwise the previous language's keywords leak into the new stream.
- Improve rewrites the whole field, so test it on a long field and check the cursor lands
  at the end.
- The prediction strip must never grow. It is a fixed 36dp strip inside
  `app/src/main/res/layout/keyboard_qwerty_panel.xml`.

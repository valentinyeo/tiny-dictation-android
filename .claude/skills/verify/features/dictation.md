# Dictation

## Sub-features

- Standby listening: the recorder runs, VAD runs locally, nothing reaches the cloud until
  speech is detected. State rules live in
  `core/src/main/kotlin/com/tinydictation/core/MicStateMachine.kt` and runtime wiring in
  `app/src/main/java/com/tinydictation/android/transcription/TranscriptionManager.kt`
- Speech gate: onset, hangover, keepalive and close decisions live in
  `app/src/main/java/com/tinydictation/android/transcription/StreamGate.kt`
- Level detection: RMS thresholds in
  `app/src/main/java/com/tinydictation/android/vad/VoiceActivityDetector.kt`
- Capture: 16kHz PCM 16-bit mono from VOICE_RECOGNITION (or DEFAULT when headset mic is
  selected) in `app/src/main/java/com/tinydictation/android/audio/AudioRecorder.kt`, with
  synchronized stop/release and `CoroutineExceptionHandler` error reporting
- Push to talk: hold to record, release to finalize. Colors are blue idle, orange
  buffering, red streaming, grey muted.
- Mute: a single tap on the MIC stops capture and must stop sending.
- Silence auto-stop: resets only on speech (`OPEN` / `SEND`) and keeps running in `STANDBY`
  so dictation stops itself after the configured silence window.
- Finalization: tail final transcripts arriving within the finalizing window after stop are
  preserved for both Deepgram and Cohere.
- Start failure recovery: engine or recorder init failure resets `isListening` to false,
  abandons audio focus and reports `ERROR` cleanly so the mic never wedges.
- Engines: two cloud engines, picked in Settings > Transcription. Deepgram streams over a
  WebSocket. Cohere Transcribe 2 buffers the utterance and uploads one WAV when the mic
  stops, so its final line arrives after the stream closes.
  `app/src/main/java/com/tinydictation/android/cohere/CohereEngine.kt`

## How to get to it (user POV)

1. Install the arm64 APK and set Tiny Dictation as the keyboard.
2. Tap any text field in any app.
3. Tap the MIC in the dictation bar. It turns grey to listen, red while speech streams.
4. Speak. Interim words appear, then the final line replaces them.
5. Stop speaking and wait. The stream closes and the mic returns to grey.
6. Double-tap the MIC for PTT mode, hold to talk, double-tap again to leave PTT.
7. Single tap while grey mutes.

## Driving it with adb

```
adb shell ime enable com.tinydictation.android/.service.DictationKeyboardService
adb shell ime set com.tinydictation.android/.service.DictationKeyboardService
adb shell pm grant com.tinydictation.android android.permission.RECORD_AUDIO
adb logcat -c && adb logcat -s TinyDictation
adb shell uiautomator dump /sdcard/window.xml && adb pull /sdcard/window.xml
```

Expect these lines in logcat: `TranscriptionManager: Starting in STANDBY mode`, then a
streaming transition, then the return to standby. A run that never leaves standby is a VAD
or engine problem, not a keyboard problem.

## Gotchas

- A missing Deepgram key must produce the clear error from TRIA-15, not a fake connection
  failure. Check Settings > API Keys first.
- A missing Cohere key must say the Cohere key is missing, not fail the upload silently. The
  Cohere final line lands after the mic is already grey, so wait a moment before calling a
  short utterance lost.
- Streaming and standby look alike on screen when the phone is loud. Trust the logcat
  state line, not the mic color alone.
- The phone mic wins over a headset unless the headphone-mic setting is on.
- Muting during a live stream must close the socket. If audio keeps arriving after mute,
  that is the `NoAudioSentWhenMutedOrIdle` failure the model in `formal/check.sh` forbids.
- Silence auto-stop needs a non-zero timeout in Settings > Audio. Zero disables it.

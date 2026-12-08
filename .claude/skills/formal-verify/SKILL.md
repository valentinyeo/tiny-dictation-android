---
name: formal-verify
description: Model-check the Mic + Dictation stream lifecycle with TLA+ before changing audio, socket, VAD or finalization code. Use when a change touches the transcription state machine, the StreamGate speech gate, socket generations, mute/idle sends, standby auto-stop or finalization.
---

# Formal verification: Mic + Dictation machine

The lifecycle in this app is a state machine with a socket, a recorder, a VAD gate and
a deadline. Tests cover single transitions. This model covers all of them at once and
searches for a way to break the invariants that have already burned this app.

## What is covered

- `formal/MicDictationMachine.tla` is the model. Read it before you trust it.
- `formal/MicDictationMachine.cfg` sets the constants and names the six invariants.
- Sync commits: `9be2aaa` (v1.39.0) for the first model, re-synced at `fcff0a8`
  (v1.44.0) and `d6ae68a` (v1.47.0). The model describes the code at that commit.
- Modelled source, one variable family each:
  - `core/src/main/kotlin/com/tinydictation/core/MicStateMachine.kt`:
    pure-JVM reducer mirroring the TLA+ mic phases, socket generations, finalization and
    standby timeout.
  - `app/src/main/java/com/tinydictation/android/transcription/TranscriptionManager.kt`:
    mic states, standby, finalization, mute, silence auto-stop.
  - `app/src/main/java/com/tinydictation/android/transcription/StreamGate.kt`:
    when the gate opens, sends, keepalives and closes.
  - `app/src/main/java/com/tinydictation/android/service/DictationKeyboardService.kt`:
    PTT buffering and streaming, user stop, and `MicVisualState` mapping (gestures via
    `service/keyboard/MicGestureController.kt`, painting via
    `service/keyboard/DictationBarController.kt`).

## Invariants

| Invariant | Means | Fails when |
|-----------|-------|------------|
| `NoAudioSentWhenMutedOrIdle` | No chunk reaches the cloud unless the mic is live streaming | mute keeps the socket open and the send loop still flushes |
| `NoStaleSocketSend` | Audio only goes out on the current socket generation | a reconnect leaves the sender on the old generation |
| `NoWedgedListening` | A start either fully works or lands in `ERROR` | state says listening while the recorder is gone |
| `FinalizationPreservesTranscript` | Entering `FINALIZING` keeps transcripts accepted until it completes or times out | the tail final result is dropped |
| `StandbyCanAutoStop` | At the silence budget, standby stops instead of draining | the timeout edge is removed or re-armed forever |

## Run it

```
formal/check.sh
```

That is `java -cp "$TLA2TOOLS_JAR" tlc2.TLC`, so it needs no Gradle, no Android SDK and
no network. It writes states to a temp metadir and deletes it, so the repo stays clean.
Override the jar with `TLA2TOOLS_JAR=/path/to/tla2tools.jar formal/check.sh`.

Green looks like:

```
Model checking completed. No error has been found.
N states generated, M distinct states found, 0 states left on queue.
```

## Prove the model still bites

A model that passes tells you nothing until you have seen it fail. Copy the two files to
a scratch directory, break one guard, and run TLC on the copy. Send on `MUTED` and let
mute leave the socket open: `NoAudioSentWhenMutedOrIdle` must be reported violated with a
counterexample that ends in `SendAudio` from `"MUTED"`. Delete the scratch copy after.

## When to update the model

Update it in the same pull request as the code when you change:

- the set of mic states, or which state may send audio;
- how socket generations advance or are adopted;
- what happens between `Finalizing` and the last final transcript;
- the silence auto-stop budget or who owns the timer;
- PTT buffering and the hand-off to streaming.

Then rerun `formal/check.sh` and record the state count in the PR body under
`## Verification`. If the count does not move, your model edit did not reach a new state.

## Related

- `/statechart` renders the same machine as a Mermaid statechart, which is the fast way to
  show a reviewer the shortest path to a broken state.
- `create-formal-verification-skill` and `maintain-formal-verification-skill` own the
  wider workflow: pick what to verify, and re-sync the model after the code moves.
- `.claude/skills/verify/SKILL.md` drives the built APK on a phone. This skill proves the
  design; that skill proves the artifact.

------------------------------ MODULE MicDictationMachine ------------------------------
(*
 * Formal model of the Mic + Dictation stream lifecycle in Tiny Dictation Android,
 * sync commit 9be2aaa (v1.39.0, TRIA-16).
 *
 * Source of truth for this model:
 *   app/src/main/java/com/tinydictation/android/transcription/TranscriptionManager.kt
 *   app/src/main/java/com/tinydictation/android/transcription/StreamGate.kt
 *   app/src/main/java/com/tinydictation/android/service/DictationKeyboardService.kt
 *
 * The model is deliberately small: one mic, one dictation stream, one socket
 * generation counter. It abstracts the coroutine and WebSocket plumbing down to
 * the five failure modes that have burned this app, and states each one as a
 * state invariant over a history flag so TLC can search for a counterexample.
 *
 * History flags are how a safety property about an *action* becomes a state
 * predicate: badSend, for example, is latched the moment a SendAudio step runs
 * while the mic is muted or idle. The invariant is then ~badSend.
 *)
EXTENDS Naturals, TLC

CONSTANTS MaxGen, MaxSilence, MaxFinalize

ASSUME
    /\ MaxGen \in Nat /\ MaxGen > 0
    /\ MaxSilence \in Nat /\ MaxSilence > 0
    /\ MaxFinalize \in Nat /\ MaxFinalize > 0

MicStates ==
    {"IDLE", "STANDBY", "STREAMING", "FINALIZING",
     "PTT_BUFFERING", "PTT_STREAMING", "MUTED", "ERROR"}

\* States in which the microphone is nominally open. Reaching one of these with
\* no active recorder is the wedged-listening failure.
ListeningStates ==
    {"STANDBY", "STREAMING", "PTT_BUFFERING", "PTT_STREAMING"}

\* States in which audio may legitimately reach the cloud.
CloudStates == {"STREAMING", "PTT_STREAMING"}

\* States a manual stop may leave from. FINALIZING is excluded on purpose: the
\* tail transcript is still arriving, and only completion or timeout closes it.
StopFrom == (ListeningStates \ {"FINALIZING"}) \cup {"MUTED"}

NotCloudStates == MicStates \ CloudStates

VARIABLES
    micState,        \* one of MicStates
    recorder,        \* "NONE" | "ACTIVE"
    socketGen,       \* generation of the newest opened WebSocket, 0 = none
    activeGen,       \* generation the audio path believes is live, 0 = none
    transcriptOpen,  \* interim/final transcripts still accepted
    finalizeTicks,   \* bounded finalization budget consumed
    silenceTicks,    \* bounded standby silence budget consumed
    badSend,         \* history: audio sent while muted or idle
    badGenSend,      \* history: audio sent on a superseded socket
    wedged,          \* history: listening with no recorder
    finalizeDropped, \* history: finalization entered with transcripts closed
    standbyStall     \* history: standby dawdled at max silence without stopping

vars ==
    <<micState, recorder, socketGen, activeGen, transcriptOpen,
      finalizeTicks, silenceTicks,
      badSend, badGenSend, wedged, finalizeDropped, standbyStall>>

TypeOK ==
    /\ micState \in MicStates
    /\ recorder \in {"NONE", "ACTIVE"}
    /\ socketGen \in 0..MaxGen
    /\ activeGen \in 0..MaxGen
    /\ transcriptOpen \in BOOLEAN
    /\ finalizeTicks \in 0..MaxFinalize
    /\ silenceTicks \in 0..MaxSilence
    /\ badSend \in BOOLEAN
    /\ badGenSend \in BOOLEAN
    /\ wedged \in BOOLEAN
    /\ finalizeDropped \in BOOLEAN
    /\ standbyStall \in BOOLEAN

-----------------------------------------------------------------------------
(* A standby that sits at the silence budget without leaving is the drain the
   auto-stop timeout exists to prevent. Evaluated on the transition, so any
   action that keeps micState = "STANDBY" at silenceTicks = MaxSilence latches
   standbyStall.
 *)
StandbyDawdle ==
    /\ micState = "STANDBY"
    /\ silenceTicks = MaxSilence
    /\ micState' = "STANDBY"
    /\ silenceTicks' = silenceTicks

(*
 * Latch the history flags. Parameters:
 *   b  sends audio from a state that is not a cloud state
 *   g  sends audio whose generation no longer matches the live socket
 *   f  enters FINALIZING with transcript acceptance already closed
 *)
History(b, g, f) ==
    /\ badSend' = (badSend \/ b)
    /\ badGenSend' = (badGenSend \/ g)
    /\ wedged' = (wedged \/ (micState' \in ListeningStates /\ recorder' = "NONE"))
    /\ finalizeDropped' = (finalizeDropped \/ f)
    /\ standbyStall' = (standbyStall \/ StandbyDawdle)

-----------------------------------------------------------------------------
(* Idle: mic closed, nothing to send. Two ways out, and both are total:
   a start that works, and a start that fails cleanly into ERROR. A failed
   start never leaves the machine claiming it is listening.
 *)
Init ==
    /\ micState = "IDLE"
    /\ recorder = "NONE"
    /\ socketGen = 0
    /\ activeGen = 0
    /\ transcriptOpen = FALSE
    /\ finalizeTicks = 0
    /\ silenceTicks = 0
    /\ badSend = FALSE
    /\ badGenSend = FALSE
    /\ wedged = FALSE
    /\ finalizeDropped = FALSE
    /\ standbyStall = FALSE

StartListening ==
    /\ micState = "IDLE"
    /\ recorder = "NONE"
    /\ micState' = "STANDBY"
    /\ recorder' = "ACTIVE"
    /\ socketGen' = 0
    /\ activeGen' = 0
    /\ transcriptOpen' = FALSE
    /\ finalizeTicks' = 0
    /\ silenceTicks' = 0
    /\ History(FALSE, FALSE, FALSE)

StartFails ==
    /\ micState = "IDLE"
    /\ recorder = "NONE"
    /\ micState' = "ERROR"
    /\ recorder' = "NONE"
    /\ socketGen' = 0
    /\ activeGen' = 0
    /\ transcriptOpen' = FALSE
    /\ finalizeTicks' = 0
    /\ silenceTicks' = 0
    /\ History(FALSE, FALSE, FALSE)

ErrorReset ==
    /\ micState = "ERROR"
    /\ micState' = "IDLE"
    /\ recorder' = "NONE"
    /\ socketGen' = 0
    /\ activeGen' = 0
    /\ transcriptOpen' = FALSE
    /\ finalizeTicks' = 0
    /\ silenceTicks' = 0
    /\ History(FALSE, FALSE, FALSE)

-----------------------------------------------------------------------------
(* Standby: the recorder runs, VAD runs locally, nothing reaches the cloud.
 *)
TickSilence ==
    /\ micState = "STANDBY"
    /\ recorder = "ACTIVE"
    /\ silenceTicks < MaxSilence
    /\ micState' = micState
    /\ recorder' = recorder
    /\ socketGen' = socketGen
    /\ activeGen' = activeGen
    /\ transcriptOpen' = transcriptOpen
    /\ finalizeTicks' = finalizeTicks
    /\ silenceTicks' = silenceTicks + 1
    /\ History(FALSE, FALSE, FALSE)

(* The auto-stop timeout. From a standby that has spent its silence budget the
   machine returns to IDLE instead of draining the mic forever. *)
StandbyTimeout ==
    /\ micState = "STANDBY"
    /\ silenceTicks = MaxSilence
    /\ micState' = "IDLE"
    /\ recorder' = "NONE"
    /\ socketGen' = 0
    /\ activeGen' = 0
    /\ transcriptOpen' = FALSE
    /\ finalizeTicks' = 0
    /\ silenceTicks' = 0
    /\ History(FALSE, FALSE, FALSE)

SpeechDetected ==
    /\ micState = "STANDBY"
    /\ recorder = "ACTIVE"
    /\ micState' = "STREAMING"
    /\ recorder' = "ACTIVE"
    /\ socketGen' = socketGen
    /\ activeGen' = activeGen
    /\ transcriptOpen' = TRUE
    /\ finalizeTicks' = 0
    /\ silenceTicks' = 0
    /\ History(FALSE, FALSE, FALSE)

PttPress ==
    /\ micState = "STANDBY"
    /\ recorder = "ACTIVE"
    /\ micState' = "PTT_BUFFERING"
    /\ recorder' = "ACTIVE"
    /\ socketGen' = socketGen
    /\ activeGen' = activeGen
    /\ transcriptOpen' = FALSE
    /\ finalizeTicks' = 0
    /\ silenceTicks' = 0
    /\ History(FALSE, FALSE, FALSE)

PttCancel ==
    /\ micState = "PTT_BUFFERING"
    /\ micState' = "IDLE"
    /\ recorder' = "NONE"
    /\ socketGen' = 0
    /\ activeGen' = 0
    /\ transcriptOpen' = FALSE
    /\ finalizeTicks' = 0
    /\ silenceTicks' = 0
    /\ History(FALSE, FALSE, FALSE)

PttStreamStart ==
    /\ micState = "PTT_BUFFERING"
    /\ socketGen < MaxGen
    /\ micState' = "PTT_STREAMING"
    /\ recorder' = "ACTIVE"
    /\ socketGen' = socketGen + 1
    /\ activeGen' = socketGen + 1
    /\ transcriptOpen' = TRUE
    /\ finalizeTicks' = 0
    /\ silenceTicks' = 0
    /\ History(FALSE, FALSE, FALSE)

-----------------------------------------------------------------------------
(* Socket generations. A reconnect opens a new generation while the audio path
   may still hold the old one. Only AdoptGeneration makes it sendable again.
 *)
OpenSocket ==
    /\ micState \in CloudStates
    /\ socketGen < MaxGen
    /\ micState' = micState
    /\ recorder' = recorder
    /\ socketGen' = socketGen + 1
    /\ activeGen' = socketGen + 1
    /\ transcriptOpen' = TRUE
    /\ finalizeTicks' = finalizeTicks
    /\ silenceTicks' = silenceTicks
    /\ History(FALSE, FALSE, FALSE)

SocketSuperseded ==
    /\ micState \in CloudStates
    /\ socketGen < MaxGen
    /\ activeGen # 0
    /\ micState' = micState
    /\ recorder' = recorder
    /\ socketGen' = socketGen + 1
    /\ activeGen' = activeGen
    /\ transcriptOpen' = TRUE
    /\ finalizeTicks' = finalizeTicks
    /\ silenceTicks' = silenceTicks
    /\ History(FALSE, FALSE, FALSE)

AdoptGeneration ==
    /\ micState \in CloudStates
    /\ activeGen # socketGen
    /\ micState' = micState
    /\ recorder' = recorder
    /\ socketGen' = socketGen
    /\ activeGen' = socketGen
    /\ transcriptOpen' = TRUE
    /\ finalizeTicks' = finalizeTicks
    /\ silenceTicks' = silenceTicks
    /\ History(FALSE, FALSE, FALSE)

(* The send path. Two guards carry the first two invariants:
     micState \in CloudStates  - never send from IDLE, MUTED, STANDBY or ERROR
     activeGen = socketGen     - never send on a superseded socket generation
 *)
SendAudio ==
    /\ micState \in CloudStates
    /\ socketGen > 0
    /\ activeGen = socketGen
    /\ micState' = micState
    /\ recorder' = recorder
    /\ socketGen' = socketGen
    /\ activeGen' = activeGen
    /\ transcriptOpen' = transcriptOpen
    /\ finalizeTicks' = finalizeTicks
    /\ silenceTicks' = silenceTicks
    /\ History(micState \in NotCloudStates, activeGen # socketGen, FALSE)

SendKeepAlive ==
    /\ micState \in CloudStates
    /\ socketGen > 0
    /\ activeGen = socketGen
    /\ micState' = micState
    /\ recorder' = recorder
    /\ socketGen' = socketGen
    /\ activeGen' = activeGen
    /\ transcriptOpen' = TRUE
    /\ finalizeTicks' = finalizeTicks
    /\ silenceTicks' = silenceTicks
    /\ History(FALSE, FALSE, FALSE)

StreamCloses ==
    /\ micState \in CloudStates
    /\ micState' = "STANDBY"
    /\ recorder' = "ACTIVE"
    /\ socketGen' = 0
    /\ activeGen' = 0
    /\ transcriptOpen' = transcriptOpen
    /\ finalizeTicks' = 0
    /\ silenceTicks' = 0
    /\ History(FALSE, FALSE, FALSE)

StreamFails ==
    /\ micState \in CloudStates
    /\ micState' = "ERROR"
    /\ recorder' = "NONE"
    /\ socketGen' = 0
    /\ activeGen' = 0
    /\ transcriptOpen' = FALSE
    /\ finalizeTicks' = 0
    /\ silenceTicks' = 0
    /\ History(FALSE, FALSE, FALSE)

-----------------------------------------------------------------------------
(* Finalization. Entering FINALIZING must never close transcript acceptance:
   the last final result arrives after the stream stops, and dropping it loses
   the tail of what the user said.
 *)
FinalizeStart ==
    /\ micState \in CloudStates
    /\ socketGen > 0
    /\ micState' = "FINALIZING"
    /\ recorder' = "ACTIVE"
    /\ socketGen' = socketGen
    /\ activeGen' = socketGen
    /\ transcriptOpen' = TRUE
    /\ finalizeTicks' = 0
    /\ silenceTicks' = 0
    /\ History(FALSE, FALSE, ~transcriptOpen)

PttRelease ==
    /\ micState = "PTT_STREAMING"
    /\ socketGen > 0
    /\ micState' = "FINALIZING"
    /\ recorder' = "ACTIVE"
    /\ socketGen' = socketGen
    /\ activeGen' = socketGen
    /\ transcriptOpen' = TRUE
    /\ finalizeTicks' = 0
    /\ silenceTicks' = 0
    /\ History(FALSE, FALSE, ~transcriptOpen)

FinalizeTick ==
    /\ micState = "FINALIZING"
    /\ finalizeTicks < MaxFinalize
    /\ micState' = micState
    /\ recorder' = recorder
    /\ socketGen' = socketGen
    /\ activeGen' = activeGen
    /\ transcriptOpen' = TRUE
    /\ finalizeTicks' = finalizeTicks + 1
    /\ silenceTicks' = silenceTicks
    /\ History(FALSE, FALSE, FALSE)

FinalizeComplete ==
    /\ micState = "FINALIZING"
    /\ finalizeTicks = MaxFinalize
    /\ micState' = "STANDBY"
    /\ recorder' = "ACTIVE"
    /\ socketGen' = 0
    /\ activeGen' = 0
    /\ transcriptOpen' = TRUE
    /\ finalizeTicks' = 0
    /\ silenceTicks' = 0
    /\ History(FALSE, FALSE, FALSE)

FinalizeTimeout ==
    /\ micState = "FINALIZING"
    /\ finalizeTicks = MaxFinalize
    /\ micState' = "STANDBY"
    /\ recorder' = "ACTIVE"
    /\ socketGen' = 0
    /\ activeGen' = 0
    /\ transcriptOpen' = TRUE
    /\ finalizeTicks' = 0
    /\ silenceTicks' = 0
    /\ History(FALSE, FALSE, FALSE)

-----------------------------------------------------------------------------
(* Mute and manual stop. Mute closes the recorder and the socket; the user
   expects exactly zero audio while the mic is grey.
 *)
Mute ==
    /\ micState \in ListeningStates
    /\ micState' = "MUTED"
    /\ recorder' = "NONE"
    /\ socketGen' = 0
    /\ activeGen' = 0
    /\ transcriptOpen' = FALSE
    /\ finalizeTicks' = 0
    /\ silenceTicks' = 0
    /\ History(FALSE, FALSE, FALSE)

Unmute ==
    /\ micState = "MUTED"
    /\ micState' = "STANDBY"
    /\ recorder' = "ACTIVE"
    /\ socketGen' = 0
    /\ activeGen' = 0
    /\ transcriptOpen' = FALSE
    /\ finalizeTicks' = 0
    /\ silenceTicks' = 0
    /\ History(FALSE, FALSE, FALSE)

StopListening ==
    /\ micState \in StopFrom
    /\ micState' = "IDLE"
    /\ recorder' = "NONE"
    /\ socketGen' = 0
    /\ activeGen' = 0
    /\ transcriptOpen' = FALSE
    /\ finalizeTicks' = 0
    /\ silenceTicks' = 0
    /\ History(FALSE, FALSE, FALSE)

-----------------------------------------------------------------------------
Next ==
    \/ StartListening
    \/ StartFails
    \/ ErrorReset
    \/ TickSilence
    \/ StandbyTimeout
    \/ SpeechDetected
    \/ PttPress
    \/ PttCancel
    \/ PttStreamStart
    \/ OpenSocket
    \/ SocketSuperseded
    \/ AdoptGeneration
    \/ SendAudio
    \/ SendKeepAlive
    \/ StreamCloses
    \/ StreamFails
    \/ FinalizeStart
    \/ PttRelease
    \/ FinalizeTick
    \/ FinalizeComplete
    \/ FinalizeTimeout
    \/ Mute
    \/ Unmute
    \/ StopListening

Spec == Init /\ [][Next]_vars

-----------------------------------------------------------------------------
(* Invariants under test. *)
NoAudioSentWhenMutedOrIdle == ~badSend

NoStaleSocketSend == ~badGenSend

NoWedgedListening == ~wedged

FinalizationPreservesTranscript ==
    /\ ((micState = "FINALIZING") => transcriptOpen)
    /\ ~finalizeDropped

StandbyCanAutoStop == ~standbyStall

=============================================================================

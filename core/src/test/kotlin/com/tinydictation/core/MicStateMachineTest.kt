package com.tinydictation.core

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class MicStateMachineTest {

    @Test
    fun normalDictationFlowCompletesWithFinalization() {
        val initial = MicMachineState()
        assertInvariants(initial)

        val (afterReq, reqEffects) = MicStateMachine.reduce(initial, MicEvent.StartRequested)
        assertThat(afterReq.phase).isEqualTo(MicPhase.IDLE)
        assertThat(afterReq.recorderActive).isFalse()
        assertThat(reqEffects).containsExactly(MicEffect.StartRecorder)
        assertInvariants(afterReq)

        val (standby, startEffects) = MicStateMachine.reduce(afterReq, MicEvent.StartSucceeded)
        assertThat(standby.phase).isEqualTo(MicPhase.STANDBY)
        assertThat(standby.recorderActive).isTrue()
        assertThat(startEffects).isEmpty()
        assertThat(MicStateMachine.canSendAudio(standby, 1)).isFalse()
        assertInvariants(standby)

        val (streaming, speechEffects) = MicStateMachine.reduce(standby, MicEvent.SpeechDetected)
        assertThat(streaming.phase).isEqualTo(MicPhase.STREAMING)
        assertThat(streaming.socketGen).isEqualTo(1)
        assertThat(streaming.activeGen).isEqualTo(1)
        assertThat(streaming.transcriptOpen).isTrue()
        assertThat(speechEffects).containsExactly(MicEffect.OpenStream(1))
        assertThat(MicStateMachine.canSendAudio(streaming, 1)).isTrue()
        assertInvariants(streaming)

        val (finalizing, silenceEffects) = MicStateMachine.reduce(streaming, MicEvent.SilenceElapsed)
        assertThat(finalizing.phase).isEqualTo(MicPhase.FINALIZING)
        assertThat(finalizing.transcriptOpen).isTrue()
        assertThat(silenceEffects).containsExactly(MicEffect.CloseStreamGracefully(1))
        assertThat(MicStateMachine.canSendAudio(finalizing, 1)).isFalse()
        assertInvariants(finalizing)

        val (backToStandby, doneEffects) = MicStateMachine.reduce(finalizing, MicEvent.FinalizationComplete)
        assertThat(backToStandby.phase).isEqualTo(MicPhase.STANDBY)
        assertThat(backToStandby.recorderActive).isTrue()
        assertThat(backToStandby.activeGen).isEqualTo(0)
        assertThat(doneEffects).isEmpty()
        assertInvariants(backToStandby)

        val (stopped, stopEffects) = MicStateMachine.reduce(backToStandby, MicEvent.UserStop)
        assertThat(stopped.phase).isEqualTo(MicPhase.IDLE)
        assertThat(stopped.recorderActive).isFalse()
        assertThat(stopEffects).containsExactly(MicEffect.StopRecorder)
        assertInvariants(stopped)
    }

    @Test
    fun startFailureNeverWedgesListeningAndRecoversOnRetry() {
        val initial = MicMachineState()
        val (requested, _) = MicStateMachine.reduce(initial, MicEvent.StartRequested)
        val (failed, effects) = MicStateMachine.reduce(requested, MicEvent.StartFailed("Mic busy"))

        assertThat(failed.phase).isEqualTo(MicPhase.ERROR)
        assertThat(failed.recorderActive).isFalse()
        assertThat(failed.activeGen).isEqualTo(0)
        assertThat(effects).containsExactly(MicEffect.NotifyError("Mic busy"))
        assertInvariants(failed)

        val (retried, retryEffects) = MicStateMachine.reduce(failed, MicEvent.StartRequested)
        assertThat(retryEffects).containsExactly(MicEffect.StartRecorder)
        val (recovered, _) = MicStateMachine.reduce(retried, MicEvent.StartSucceeded)
        assertThat(recovered.phase).isEqualTo(MicPhase.STANDBY)
        assertThat(recovered.recorderActive).isTrue()
        assertInvariants(recovered)
    }

    @Test
    fun standbyTimeoutStopsRecorderAndReturnsToIdle() {
        val standby = startIntoStandby()
        val (idle, effects) = MicStateMachine.reduce(standby, MicEvent.StandbyTimeout)

        assertThat(idle.phase).isEqualTo(MicPhase.IDLE)
        assertThat(idle.recorderActive).isFalse()
        assertThat(effects).containsExactly(MicEffect.StopRecorder)
        assertThat(MicStateMachine.canSendAudio(idle, 1)).isFalse()
        assertInvariants(idle)
    }

    @Test
    fun muteBlocksAudioAndCancelsActiveStreamAndUnmuteResumesStandby() {
        val (streaming, _) = MicStateMachine.reduce(startIntoStandby(), MicEvent.SpeechDetected)
        assertThat(MicStateMachine.canSendAudio(streaming, 1)).isTrue()

        val (muted, muteEffects) = MicStateMachine.reduce(streaming, MicEvent.MuteToggled)
        assertThat(muted.phase).isEqualTo(MicPhase.MUTED)
        assertThat(muted.recorderActive).isFalse()
        assertThat(muted.activeGen).isEqualTo(0)
        assertThat(muteEffects).containsExactly(MicEffect.CancelStream(1), MicEffect.StopRecorder).inOrder()
        assertThat(MicStateMachine.canSendAudio(muted, 1)).isFalse()
        assertInvariants(muted)

        val (unmuted, unmuteEffects) = MicStateMachine.reduce(muted, MicEvent.MuteToggled)
        assertThat(unmuted.phase).isEqualTo(MicPhase.STANDBY)
        assertThat(unmuted.recorderActive).isTrue()
        assertThat(unmuteEffects).containsExactly(MicEffect.StartRecorder)
        assertInvariants(unmuted)
    }

    @Test
    fun staleSocketGenerationCannotSendAudio() {
        val standby = startIntoStandby()
        val (firstStream, _) = MicStateMachine.reduce(standby, MicEvent.SpeechDetected)
        val (finalizing, _) = MicStateMachine.reduce(firstStream, MicEvent.SilenceElapsed)
        val (secondStandby, _) = MicStateMachine.reduce(finalizing, MicEvent.FinalizationComplete)
        val (secondStream, openEffects) = MicStateMachine.reduce(secondStandby, MicEvent.SpeechDetected)

        assertThat(secondStream.socketGen).isEqualTo(2)
        assertThat(secondStream.activeGen).isEqualTo(2)
        assertThat(openEffects).containsExactly(MicEffect.OpenStream(2))
        assertThat(MicStateMachine.canSendAudio(secondStream, 0)).isFalse()
        assertThat(MicStateMachine.canSendAudio(secondStream, 1)).isFalse()
        assertThat(MicStateMachine.canSendAudio(secondStream, 2)).isTrue()
        assertInvariants(secondStream)
    }

    @Test
    fun finalizationPreservesTranscriptEvenOnUserStop() {
        val (streaming, _) = MicStateMachine.reduce(startIntoStandby(), MicEvent.SpeechDetected)
        val (finalizing, _) = MicStateMachine.reduce(streaming, MicEvent.SilenceElapsed)

        val (stillFinalizing, stopEffects) = MicStateMachine.reduce(finalizing, MicEvent.UserStop)
        assertThat(stillFinalizing.phase).isEqualTo(MicPhase.FINALIZING)
        assertThat(stillFinalizing.transcriptOpen).isTrue()
        assertThat(stopEffects).isEmpty()
        assertInvariants(stillFinalizing)
    }

    @Test
    fun pttHoldStreamAndReleaseFinalizesGracefully() {
        val (enteredPtt, _) = MicStateMachine.reduce(startIntoStandby(), MicEvent.EnterPtt)
        assertThat(enteredPtt.phase).isEqualTo(MicPhase.IDLE)
        assertThat(enteredPtt.recorderActive).isFalse()

        val (buffering, holdEffects) = MicStateMachine.reduce(enteredPtt, MicEvent.PttHoldStart)
        assertThat(buffering.phase).isEqualTo(MicPhase.PTT_BUFFERING)
        assertThat(buffering.recorderActive).isTrue()
        assertThat(holdEffects).containsExactly(MicEffect.StartRecorder)
        assertThat(MicStateMachine.canSendAudio(buffering, 1)).isFalse()
        assertInvariants(buffering)

        val (pttStreaming, streamEffects) = MicStateMachine.reduce(buffering, MicEvent.PttHoldStream)
        assertThat(pttStreaming.phase).isEqualTo(MicPhase.PTT_STREAMING)
        assertThat(pttStreaming.activeGen).isEqualTo(1)
        assertThat(streamEffects).containsExactly(MicEffect.OpenStream(1))
        assertThat(MicStateMachine.canSendAudio(pttStreaming, 1)).isTrue()
        assertInvariants(pttStreaming)

        val (finalizing, releaseEffects) = MicStateMachine.reduce(
            pttStreaming,
            MicEvent.PttHoldRelease(discard = false)
        )
        assertThat(finalizing.phase).isEqualTo(MicPhase.FINALIZING)
        assertThat(finalizing.transcriptOpen).isTrue()
        assertThat(finalizing.recorderActive).isFalse()
        assertThat(releaseEffects).containsExactly(
            MicEffect.StopRecorder,
            MicEffect.CloseStreamGracefully(1)
        ).inOrder()
        assertInvariants(finalizing)

        val (idleAfterFinalize, _) = MicStateMachine.reduce(finalizing, MicEvent.FinalizationComplete)
        assertThat(idleAfterFinalize.phase).isEqualTo(MicPhase.IDLE)
        assertThat(idleAfterFinalize.recorderActive).isFalse()
        assertInvariants(idleAfterFinalize)
    }

    @Test
    fun pttDiscardAndQuickTapCancelWithoutFinalizing() {
        val (buffering, _) = MicStateMachine.reduce(MicMachineState(), MicEvent.PttHoldStart)
        val (cancelled, cancelEffects) = MicStateMachine.reduce(
            buffering,
            MicEvent.PttHoldRelease(discard = false)
        )
        assertThat(cancelled.phase).isEqualTo(MicPhase.IDLE)
        assertThat(cancelled.recorderActive).isFalse()
        assertThat(cancelEffects).containsExactly(MicEffect.StopRecorder)
        assertInvariants(cancelled)

        val (bufferingAgain, _) = MicStateMachine.reduce(cancelled, MicEvent.PttHoldStart)
        val (streaming, _) = MicStateMachine.reduce(bufferingAgain, MicEvent.PttHoldStream)
        val (discarded, discardEffects) = MicStateMachine.reduce(
            streaming,
            MicEvent.PttHoldRelease(discard = true)
        )
        assertThat(discarded.phase).isEqualTo(MicPhase.IDLE)
        assertThat(discarded.transcriptOpen).isFalse()
        assertThat(discardEffects).containsExactly(MicEffect.CancelStream(1), MicEffect.StopRecorder).inOrder()
        assertInvariants(discarded)

        val (exited, exitEffects) = MicStateMachine.reduce(discarded, MicEvent.ExitPtt)
        assertThat(exited.phase).isEqualTo(MicPhase.IDLE)
        assertThat(exitEffects).isEmpty()
        assertInvariants(exited)
    }

    @Test
    fun canSendAudioRequiresCloudPhaseActiveRecorderAndMatchingGen() {
        val unwiredStreaming = MicMachineState(
            phase = MicPhase.STREAMING,
            recorderActive = false,
            socketGen = 1,
            activeGen = 1,
            transcriptOpen = true
        )
        assertThat(MicStateMachine.canSendAudio(unwiredStreaming, 1)).isFalse()

        val superseded = MicMachineState(
            phase = MicPhase.STREAMING,
            recorderActive = true,
            socketGen = 2,
            activeGen = 1,
            transcriptOpen = true
        )
        assertThat(MicStateMachine.canSendAudio(superseded, 1)).isFalse()
        assertThat(MicStateMachine.canSendAudio(superseded, 2)).isFalse()
    }

    private fun startIntoStandby(): MicMachineState {
        val (req, _) = MicStateMachine.reduce(MicMachineState(), MicEvent.StartRequested)
        val (standby, _) = MicStateMachine.reduce(req, MicEvent.StartSucceeded)
        return standby
    }

    private fun assertInvariants(state: MicMachineState) {
        val listeningPhases = setOf(
            MicPhase.STANDBY,
            MicPhase.STREAMING,
            MicPhase.PTT_BUFFERING,
            MicPhase.PTT_STREAMING
        )
        val closedPhases = setOf(MicPhase.IDLE, MicPhase.MUTED, MicPhase.ERROR)
        val cloudPhases = setOf(MicPhase.STREAMING, MicPhase.PTT_STREAMING)

        if (state.phase in listeningPhases) {
            assertThat(state.recorderActive).isTrue()
        }
        if (state.phase in closedPhases) {
            assertThat(state.recorderActive).isFalse()
        }
        if (state.phase !in cloudPhases) {
            for (gen in 0..3) {
                assertThat(MicStateMachine.canSendAudio(state, gen)).isFalse()
            }
        }
        if (state.phase == MicPhase.FINALIZING) {
            assertThat(state.transcriptOpen).isTrue()
        }
        if (state.phase == MicPhase.STANDBY) {
            val (afterTimeout, effects) = MicStateMachine.reduce(state, MicEvent.StandbyTimeout)
            assertThat(afterTimeout.phase).isEqualTo(MicPhase.IDLE)
            assertThat(afterTimeout.recorderActive).isFalse()
            assertThat(effects).containsExactly(MicEffect.StopRecorder)
        }
    }
}

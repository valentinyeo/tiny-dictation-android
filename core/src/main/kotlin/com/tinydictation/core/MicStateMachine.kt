package com.tinydictation.core

enum class MicPhase {
    IDLE,
    STANDBY,
    STREAMING,
    FINALIZING,
    PTT_BUFFERING,
    PTT_STREAMING,
    MUTED,
    ERROR
}

data class MicMachineState(
    val phase: MicPhase = MicPhase.IDLE,
    val recorderActive: Boolean = false,
    val socketGen: Int = 0,
    val activeGen: Int = 0,
    val transcriptOpen: Boolean = false
)

sealed interface MicEvent {
    data object StartRequested : MicEvent
    data object StartSucceeded : MicEvent
    data class StartFailed(val reason: String) : MicEvent
    data object SpeechDetected : MicEvent
    data object SilenceElapsed : MicEvent
    data object StandbyTimeout : MicEvent
    data object UserStop : MicEvent
    data object FinalizationComplete : MicEvent
    data object MuteToggled : MicEvent
    data object EnterPtt : MicEvent
    data object ExitPtt : MicEvent
    data object PttHoldStart : MicEvent
    data object PttHoldStream : MicEvent
    data class PttHoldRelease(val discard: Boolean) : MicEvent
}

sealed interface MicEffect {
    data object StartRecorder : MicEffect
    data object StopRecorder : MicEffect
    data class OpenStream(val gen: Int) : MicEffect
    data class CloseStreamGracefully(val gen: Int) : MicEffect
    data class CancelStream(val gen: Int) : MicEffect
    data class NotifyError(val reason: String) : MicEffect
}

object MicStateMachine {

    fun canSendAudio(state: MicMachineState, gen: Int): Boolean {
        val isCloudPhase = state.phase == MicPhase.STREAMING || state.phase == MicPhase.PTT_STREAMING
        val isCurrentGen = gen > 0 && gen == state.socketGen && gen == state.activeGen
        return isCloudPhase && state.recorderActive && isCurrentGen
    }

    fun reduce(state: MicMachineState, event: MicEvent): Pair<MicMachineState, List<MicEffect>> {
        return when (event) {
            MicEvent.StartRequested,
            MicEvent.StartSucceeded,
            is MicEvent.StartFailed,
            MicEvent.UserStop,
            MicEvent.MuteToggled -> reduceLifecycle(state, event)
            MicEvent.SpeechDetected,
            MicEvent.SilenceElapsed,
            MicEvent.StandbyTimeout,
            MicEvent.FinalizationComplete -> reduceStream(state, event)
            MicEvent.EnterPtt,
            MicEvent.ExitPtt,
            MicEvent.PttHoldStart,
            MicEvent.PttHoldStream,
            is MicEvent.PttHoldRelease -> reducePtt(state, event)
        }
    }

    private fun reduceLifecycle(state: MicMachineState, event: MicEvent): Pair<MicMachineState, List<MicEffect>> {
        return when (event) {
            MicEvent.StartRequested -> handleStartRequested(state)
            MicEvent.StartSucceeded -> handleStartSucceeded(state)
            is MicEvent.StartFailed -> {
                val effects = cancelAndStopEffects(state) + MicEffect.NotifyError(event.reason)
                idleState(state, MicPhase.ERROR) to effects
            }
            MicEvent.UserStop -> handleUserStop(state)
            MicEvent.MuteToggled -> handleMuteToggled(state)
            else -> state to emptyList()
        }
    }

    private fun reduceStream(state: MicMachineState, event: MicEvent): Pair<MicMachineState, List<MicEffect>> {
        return when (event) {
            MicEvent.SpeechDetected -> {
                if (state.phase == MicPhase.STANDBY && state.recorderActive) {
                    val nextGen = state.socketGen + 1
                    state.copy(
                        phase = MicPhase.STREAMING,
                        socketGen = nextGen,
                        activeGen = nextGen,
                        transcriptOpen = true
                    ) to listOf(MicEffect.OpenStream(nextGen))
                } else {
                    state to emptyList()
                }
            }
            MicEvent.SilenceElapsed -> handleSilenceElapsed(state)
            MicEvent.StandbyTimeout -> {
                if (state.phase == MicPhase.STANDBY) {
                    val effects = if (state.recorderActive) listOf(MicEffect.StopRecorder) else emptyList()
                    idleState(state, MicPhase.IDLE) to effects
                } else {
                    state to emptyList()
                }
            }
            MicEvent.FinalizationComplete -> {
                if (state.phase == MicPhase.FINALIZING) {
                    val nextPhase = if (state.recorderActive) MicPhase.STANDBY else MicPhase.IDLE
                    state.copy(phase = nextPhase, activeGen = 0, transcriptOpen = false) to emptyList()
                } else {
                    state to emptyList()
                }
            }
            else -> state to emptyList()
        }
    }

    private fun reducePtt(state: MicMachineState, event: MicEvent): Pair<MicMachineState, List<MicEffect>> {
        return when (event) {
            MicEvent.EnterPtt, MicEvent.ExitPtt -> {
                if (state.phase == MicPhase.FINALIZING) {
                    state to emptyList()
                } else {
                    idleState(state, MicPhase.IDLE) to cancelAndStopEffects(state)
                }
            }
            MicEvent.PttHoldStart -> {
                val canStart = state.phase == MicPhase.IDLE ||
                    state.phase == MicPhase.STANDBY ||
                    state.phase == MicPhase.ERROR
                if (canStart) {
                    val effects = if (state.recorderActive) emptyList() else listOf(MicEffect.StartRecorder)
                    state.copy(
                        phase = MicPhase.PTT_BUFFERING,
                        recorderActive = true,
                        activeGen = 0,
                        transcriptOpen = false
                    ) to effects
                } else {
                    state to emptyList()
                }
            }
            MicEvent.PttHoldStream -> {
                if (state.phase == MicPhase.PTT_BUFFERING && state.recorderActive) {
                    val nextGen = state.socketGen + 1
                    state.copy(
                        phase = MicPhase.PTT_STREAMING,
                        socketGen = nextGen,
                        activeGen = nextGen,
                        transcriptOpen = true
                    ) to listOf(MicEffect.OpenStream(nextGen))
                } else {
                    state to emptyList()
                }
            }
            is MicEvent.PttHoldRelease -> handlePttRelease(state, event.discard)
            else -> state to emptyList()
        }
    }

    private fun handleStartRequested(state: MicMachineState): Pair<MicMachineState, List<MicEffect>> {
        return if (state.phase == MicPhase.IDLE || state.phase == MicPhase.ERROR) {
            idleState(state, MicPhase.IDLE) to listOf(MicEffect.StartRecorder)
        } else {
            state to emptyList()
        }
    }

    private fun handleStartSucceeded(state: MicMachineState): Pair<MicMachineState, List<MicEffect>> {
        return if (state.phase == MicPhase.IDLE || state.phase == MicPhase.ERROR) {
            state.copy(
                phase = MicPhase.STANDBY,
                recorderActive = true,
                activeGen = 0,
                transcriptOpen = false
            ) to emptyList()
        } else {
            state to emptyList()
        }
    }

    private fun handleSilenceElapsed(state: MicMachineState): Pair<MicMachineState, List<MicEffect>> {
        return if (state.phase != MicPhase.STREAMING) {
            state to emptyList()
        } else if (state.activeGen > 0) {
            state.copy(
                phase = MicPhase.FINALIZING,
                transcriptOpen = true
            ) to listOf(MicEffect.CloseStreamGracefully(state.activeGen))
        } else {
            state.copy(
                phase = MicPhase.STANDBY,
                activeGen = 0,
                transcriptOpen = false
            ) to emptyList()
        }
    }

    private fun handleUserStop(state: MicMachineState): Pair<MicMachineState, List<MicEffect>> {
        if (state.phase == MicPhase.IDLE || state.phase == MicPhase.FINALIZING) {
            return state to emptyList()
        }
        val effects = buildList {
            if (state.activeGen > 0) {
                add(MicEffect.CloseStreamGracefully(state.activeGen))
            }
            if (state.recorderActive) {
                add(MicEffect.StopRecorder)
            }
        }
        return idleState(state, MicPhase.IDLE) to effects
    }

    private fun handleMuteToggled(state: MicMachineState): Pair<MicMachineState, List<MicEffect>> {
        return when (state.phase) {
            MicPhase.MUTED -> state.copy(
                phase = MicPhase.STANDBY,
                recorderActive = true,
                activeGen = 0,
                transcriptOpen = false
            ) to listOf(MicEffect.StartRecorder)
            MicPhase.STANDBY,
            MicPhase.STREAMING,
            MicPhase.PTT_BUFFERING,
            MicPhase.PTT_STREAMING -> idleState(state, MicPhase.MUTED) to cancelAndStopEffects(state)
            MicPhase.IDLE,
            MicPhase.FINALIZING,
            MicPhase.ERROR -> state to emptyList()
        }
    }

    private fun handlePttRelease(state: MicMachineState, discard: Boolean): Pair<MicMachineState, List<MicEffect>> {
        return when (state.phase) {
            MicPhase.PTT_BUFFERING -> idleState(state, MicPhase.IDLE) to cancelAndStopEffects(state)
            MicPhase.PTT_STREAMING -> {
                if (discard || state.activeGen <= 0) {
                    idleState(state, MicPhase.IDLE) to cancelAndStopEffects(state)
                } else {
                    val effects = buildList {
                        if (state.recorderActive) {
                            add(MicEffect.StopRecorder)
                        }
                        add(MicEffect.CloseStreamGracefully(state.activeGen))
                    }
                    state.copy(
                        phase = MicPhase.FINALIZING,
                        recorderActive = false,
                        transcriptOpen = true
                    ) to effects
                }
            }
            else -> state to emptyList()
        }
    }

    private fun cancelAndStopEffects(state: MicMachineState): List<MicEffect> {
        return buildList {
            if (state.activeGen > 0) {
                add(MicEffect.CancelStream(state.activeGen))
            }
            if (state.recorderActive) {
                add(MicEffect.StopRecorder)
            }
        }
    }

    private fun idleState(state: MicMachineState, phase: MicPhase): MicMachineState {
        return state.copy(
            phase = phase,
            recorderActive = false,
            activeGen = 0,
            transcriptOpen = false
        )
    }
}

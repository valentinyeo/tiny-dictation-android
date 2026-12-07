package com.tinydictation.android.transcription

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresPermission
import androidx.core.content.ContextCompat
import com.tinydictation.android.audio.AudioRecorder
import com.tinydictation.android.cohere.CohereEngine
import com.tinydictation.android.transcription.engines.DeepgramEngine
import com.tinydictation.android.util.AudioFocusManager
import com.tinydictation.android.util.DebugLog
import com.tinydictation.android.util.PreferenceManager
import com.tinydictation.android.util.TranscriptionFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

class TranscriptionManager(
    private val apiKey: String,
    private val onTranscript: (text: String, isFinal: Boolean) -> Unit,
    private val onError: ((String) -> Unit)? = null,
    private val onStateChange: ((TranscriptionState) -> Unit)? = null,
    private val context: Context? = null,
    private val onSilenceAutoStop: (() -> Unit)? = null
) {

    companion object {
        private const val TAG = "TinyDictation"
        private const val FINALIZING_WINDOW_MS = 2_000L
    }

    enum class TranscriptionState {
        IDLE,
        STANDBY,
        LISTENING,
        TRANSCRIBING,
        ERROR
    }

    private val audioRecorder = AudioRecorder()
    private val preferenceManager = context?.let { PreferenceManager(it) }
    private val audioFocusManager = context?.let { AudioFocusManager(it) }
    private val deepgramEngine = DeepgramEngine(apiKey)
    private val cohereEngine = CohereEngine()
    private var currentEngine: TranscriptionEngine? = null
    private var scope: CoroutineScope? = null
    private var isListening = false
    private var currentState = TranscriptionState.IDLE
    private var currentLanguage = "en"
    private var audioChunkCount = 0

    private var silenceTimeoutJob: Job? = null

    private var isEngineConnected = false
    private val audioBuffer = mutableListOf<ShortArray>()
    private val AUDIO_BUFFER_MAX_CHUNKS = 25
    private val streamGate = StreamGate()
    private var directStreamingStartedAt: Long? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var finalizingUntilMs: Long = 0L
    @Volatile
    private var discardPendingFinal: Boolean = false

    init {
        currentLanguage = preferenceManager?.getLanguage() ?: "en"
    }

    private fun resetSilenceTimeout() {
        val timeoutMs = preferenceManager?.getSilenceAutoStopMs() ?: 0
        if (timeoutMs <= 0) return

        val currentScope = scope ?: return

        silenceTimeoutJob?.cancel()

        silenceTimeoutJob = currentScope.launch(Dispatchers.Main) {
            delay(timeoutMs.toLong())

            if (isListening) {
                Log.i(TAG, "Silence auto-stop triggered after ${timeoutMs}ms of silence")
                DebugLog.i("TranscriptionManager: Auto-stopping after ${timeoutMs}ms of silence")
                onSilenceAutoStop?.invoke()
            }
        }
    }

    private fun ensureSilenceTimeoutRunning() {
        if (silenceTimeoutJob?.isActive != true) {
            resetSilenceTimeout()
        }
    }

    private fun cancelSilenceTimeout() {
        silenceTimeoutJob?.cancel()
        silenceTimeoutJob = null
    }

    @Synchronized
    private fun failStart(message: String) {
        isListening = false
        isEngineConnected = false
        directStreamingStartedAt = null
        cancelSilenceTimeout()
        streamGate.stop()
        audioRecorder.stopRecording()
        synchronized(audioBuffer) { audioBuffer.clear() }
        audioFocusManager?.abandonAudioFocus()
        scope?.cancel()
        scope = null
        updateState(TranscriptionState.ERROR)
        onError?.invoke(message)
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun startListening() {
        if (isListening) {
            Log.d(TAG, "TranscriptionManager already listening")
            return
        }

        val ctx = context
        if (ctx == null) {
            failStart("Missing application context")
            return
        }

        if (ContextCompat.checkSelfPermission(
                ctx,
                Manifest.permission.RECORD_AUDIO
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.e(TAG, "RECORD_AUDIO permission not granted")
            updateState(TranscriptionState.ERROR)
            onError?.invoke("Microphone permission not granted")
            return
        }

        currentLanguage = preferenceManager?.getLanguage() ?: "en"

        Log.i(TAG, "TranscriptionManager starting in STANDBY mode (language: $currentLanguage)")
        DebugLog.i("TranscriptionManager: Starting in STANDBY mode (language: $currentLanguage)")
        isListening = true
        isEngineConnected = false
        discardPendingFinal = false
        finalizingUntilMs = 0L
        audioChunkCount = 0
        streamGate.start()
        directStreamingStartedAt = null
        audioBuffer.clear()

        if (preferenceManager?.getPauseMediaDuringDictation() == true) {
            val musicWasActive = audioFocusManager?.isMusicActive() == true
            if (musicWasActive) {
                DebugLog.i("TranscriptionManager: Media was playing, requesting audio focus to pause it")
            }
            val focusGranted = audioFocusManager?.requestAudioFocus(duck = false) == true
            if (focusGranted) {
                Log.i(TAG, "Audio focus granted - other media should pause")
            } else {
                Log.w(TAG, "Audio focus not granted - other media may continue playing")
            }
        }

        scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

        val currentScope = scope
        if (currentScope == null) {
            Log.e(TAG, "Failed to create coroutine scope")
            failStart("Failed to initialize transcription manager")
            return
        }

        currentScope.launch(Dispatchers.IO) {
            val engine = selectEngine()
            if (engine == null) {
                currentScope.launch(Dispatchers.Main) {
                    failStart("No transcription engine available")
                }
                return@launch
            }

            currentEngine = engine
            Log.i(TAG, "Selected engine: ${engine.displayName} (will connect when speech detected)")
            DebugLog.i("TranscriptionManager: Using ${engine.displayName} (standby)")

            val initResult = engine.initialize(ctx, currentLanguage)
            if (initResult.isFailure) {
                currentScope.launch(Dispatchers.Main) {
                    failStart("Failed to initialize engine: ${initResult.exceptionOrNull()?.message}")
                }
                return@launch
            }

            currentScope.launch(Dispatchers.Main) {
                if (!isListening) return@launch
                updateState(TranscriptionState.STANDBY)
                resetSilenceTimeout()
                try {
                    val useHeadphoneMic = preferenceManager?.getUseHeadphoneMic() ?: false
                    audioRecorder.startRecording(
                        scope = currentScope,
                        context = ctx,
                        useHeadphoneMic = useHeadphoneMic,
                        onError = { errorMsg ->
                            mainHandler.post {
                                if (isListening) {
                                    failStart(errorMsg)
                                }
                            }
                        }
                    ) { samples ->
                        processAudioChunk(samples)
                    }
                    DebugLog.i("TranscriptionManager: Audio recording started in STANDBY mode")
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to start audio recording", e)
                    DebugLog.e("TranscriptionManager: Failed to start recording - ${e.message}")
                    failStart("Failed to start audio recording: ${e.message}")
                }
            }
        }
    }

    @Synchronized
    fun stopListening() {
        if (!isListening) {
            Log.d(TAG, "TranscriptionManager not listening")
            return
        }

        Log.i(TAG, "TranscriptionManager stopping listening")
        DebugLog.i("TranscriptionManager: Stopping listening")
        val wasConnected = isEngineConnected
        isListening = false

        cancelSilenceTimeout()

        streamGate.stop()
        isEngineConnected = false
        directStreamingStartedAt = null
        if (wasConnected) {
            discardPendingFinal = false
            finalizingUntilMs = SystemClock.elapsedRealtime() + FINALIZING_WINDOW_MS
        }
        audioRecorder.stopRecording()
        currentEngine?.endSession()

        audioFocusManager?.abandonAudioFocus()

        scope?.cancel()
        scope = null

        updateState(TranscriptionState.IDLE)
    }

    @Synchronized
    private fun processAudioChunk(samples: ShortArray) {
        if (!isListening) return

        audioChunkCount++
        val rms = calculateRMS(samples)

        synchronized(audioBuffer) {
            audioBuffer.add(samples.copyOf())
            while (audioBuffer.size > AUDIO_BUFFER_MAX_CHUNKS) {
                audioBuffer.removeAt(0)
            }
        }

        when (streamGate.process(rms, SystemClock.elapsedRealtime())) {
            StreamGate.Action.OPEN -> {
                connectAndStartStreaming()
                resetSilenceTimeout()
            }
            StreamGate.Action.SEND -> {
                if (streamGate.resumeChunks > 0) {
                    synchronized(audioBuffer) {
                        audioBuffer.takeLast(streamGate.resumeChunks).forEach {
                            currentEngine?.processAudio(it)
                        }
                    }
                } else {
                    currentEngine?.processAudio(samples)
                }
                if (streamGate.isSpeech) {
                    resetSilenceTimeout()
                }
            }
            StreamGate.Action.KEEPALIVE -> currentEngine?.sendKeepAlive()
            StreamGate.Action.CLOSE -> disconnectAndStandby()
            StreamGate.Action.NONE -> Unit
        }

        if (audioChunkCount % 100 == 0) {
            val state = if (isEngineConnected) "STREAMING" else "STANDBY"
            DebugLog.d("TranscriptionManager: chunks=$audioChunkCount, RMS=$rms, state=$state")
        }
    }

    private fun calculateRMS(samples: ShortArray): Int {
        if (samples.isEmpty()) return 0
        var sum = 0L
        for (sample in samples) {
            sum += sample.toLong() * sample.toLong()
        }
        return kotlin.math.sqrt(sum.toDouble() / samples.size).toInt()
    }

    private fun connectAndStartStreaming() {
        val engine = currentEngine ?: return
        val currentScope = scope ?: return

        isEngineConnected = true
        updateState(TranscriptionState.TRANSCRIBING)

        engine.clearAudioBuffer()

        engine.startSession(
            onTranscript = { text, isFinal -> dispatchTranscript(engine, text, isFinal, currentScope) },
            onError = { error ->
                currentScope.launch(Dispatchers.Main) {
                    if (isListening) {
                        DebugLog.e("TranscriptionManager: Engine error - ${error.message}")
                        if (error.fatal) {
                            isEngineConnected = false
                            synchronized(audioBuffer) { audioBuffer.clear() }
                            stopListening()
                            onError?.invoke(error.message)
                            return@launch
                        }

                        isEngineConnected = false
                        streamGate.start()
                        currentEngine?.endSession()

                        synchronized(audioBuffer) {
                            audioBuffer.clear()
                        }

                        updateState(TranscriptionState.STANDBY)
                        ensureSilenceTimeoutRunning()
                        DebugLog.i("TranscriptionManager: Returned to STANDBY after error (will auto-reconnect)")

                        onError?.invoke(error.message)
                    }
                }
            }
        )

        synchronized(audioBuffer) {
            DebugLog.d("TranscriptionManager: Sending ${audioBuffer.size} buffered chunks")
            for (chunk in audioBuffer) {
                engine.processAudio(chunk)
            }
            audioBuffer.clear()
        }
    }

    private fun disconnectAndStandby() {
        isEngineConnected = false

        currentEngine?.endSession()
        updateState(TranscriptionState.STANDBY)
        ensureSilenceTimeoutRunning()

        DebugLog.i("TranscriptionManager: Returned to STANDBY mode")
    }


    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun startBufferingOnly() {
        if (isListening) {
            Log.d(TAG, "TranscriptionManager already listening (PTT buffer)")
            return
        }

        val ctx = context
        if (ctx == null) {
            failStart("Missing application context")
            return
        }

        if (ContextCompat.checkSelfPermission(
                ctx,
                Manifest.permission.RECORD_AUDIO
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.e(TAG, "RECORD_AUDIO permission not granted")
            updateState(TranscriptionState.ERROR)
            onError?.invoke("Microphone permission not granted")
            return
        }

        currentLanguage = preferenceManager?.getLanguage() ?: "en"

        Log.i(TAG, "TranscriptionManager starting PTT buffering (language: $currentLanguage)")
        DebugLog.i("TranscriptionManager: Starting PTT buffering")
        isListening = true
        isEngineConnected = false
        discardPendingFinal = false
        finalizingUntilMs = 0L
        streamGate.stop()
        directStreamingStartedAt = null
        audioChunkCount = 0
        audioBuffer.clear()

        if (preferenceManager?.getPauseMediaDuringDictation() == true) {
            audioFocusManager?.requestAudioFocus(duck = false)
        }

        scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

        val currentScope = scope ?: run {
            failStart("Failed to initialize transcription manager")
            return
        }

        currentScope.launch(Dispatchers.IO) {
            val engine = selectEngine()
            if (engine == null) {
                currentScope.launch(Dispatchers.Main) {
                    failStart("No transcription engine available")
                }
                return@launch
            }

            currentEngine = engine
            Log.i(TAG, "PTT: Pre-selected engine: ${engine.displayName}")

            val initResult = engine.initialize(ctx, currentLanguage)
            if (initResult.isFailure) {
                currentScope.launch(Dispatchers.Main) {
                    failStart("Failed to initialize engine: ${initResult.exceptionOrNull()?.message}")
                }
                return@launch
            }

            currentScope.launch(Dispatchers.Main) {
                if (!isListening) return@launch
                updateState(TranscriptionState.STANDBY)
                try {
                    val useHeadphoneMic = preferenceManager?.getUseHeadphoneMic() ?: false
                    audioRecorder.startRecording(
                        scope = currentScope,
                        context = ctx,
                        useHeadphoneMic = useHeadphoneMic,
                        onError = { errorMsg ->
                            mainHandler.post {
                                if (isListening) {
                                    failStart(errorMsg)
                                }
                            }
                        }
                    ) { samples ->
                        processAudioChunkPTT(samples)
                    }
                    DebugLog.i("TranscriptionManager: PTT audio recording started (buffering)")
                } catch (e: Exception) {
                    Log.e(TAG, "PTT: Failed to start audio recording", e)
                    failStart("Failed to start audio recording: ${e.message}")
                }
            }
        }
    }

    @Synchronized
    private fun processAudioChunkPTT(samples: ShortArray) {
        if (!isListening) return

        audioChunkCount++
        val startedAt = directStreamingStartedAt
        if (startedAt != null && SystemClock.elapsedRealtime() - startedAt >= StreamGate.MAX_OPEN_MS) {
            stopBuffering()
            return
        }

        if (!isEngineConnected) {
            synchronized(audioBuffer) {
                audioBuffer.add(samples.copyOf())
                while (audioBuffer.size > 500) {
                    audioBuffer.removeAt(0)
                }
            }
        } else {
            currentEngine?.processAudio(samples)
        }

        if (audioChunkCount % 100 == 0) {
            val state = if (isEngineConnected) "PTT_STREAMING" else "PTT_BUFFERING"
            DebugLog.d("TranscriptionManager: PTT chunks=$audioChunkCount, state=$state")
        }
    }

    @Synchronized
    fun startDirectStreaming() {
        val engine = currentEngine ?: run {
            Log.e(TAG, "PTT: No engine available for streaming")
            return
        }
        val currentScope = scope ?: return

        if (!isListening || isEngineConnected) return
        directStreamingStartedAt = SystemClock.elapsedRealtime()
        Log.i(TAG, "PTT: Starting direct streaming")
        DebugLog.i("TranscriptionManager: PTT streaming started")

        isEngineConnected = true
        updateState(TranscriptionState.TRANSCRIBING)

        engine.clearAudioBuffer()

        engine.startSession(
            onTranscript = { text, isFinal -> dispatchTranscript(engine, text, isFinal, currentScope) },
            onError = { error ->
                currentScope.launch(Dispatchers.Main) {
                    if (isListening) {
                        DebugLog.e("TranscriptionManager: PTT engine error - ${error.message}")
                        if (error.fatal) {
                            isEngineConnected = false
                            synchronized(audioBuffer) { audioBuffer.clear() }
                            stopListening()
                            onError?.invoke(error.message)
                            return@launch
                        }
                        isEngineConnected = false
                        currentEngine?.endSession()
                        synchronized(audioBuffer) { audioBuffer.clear() }
                        updateState(TranscriptionState.STANDBY)
                        onError?.invoke(error.message)
                    }
                }
            }
        )

        synchronized(audioBuffer) {
            DebugLog.d("TranscriptionManager: PTT flushing ${audioBuffer.size} buffered chunks")
            for (chunk in audioBuffer) {
                engine.processAudio(chunk)
            }
            audioBuffer.clear()
        }
    }

    @Synchronized
    fun stopBuffering(discard: Boolean = false) {
        if (!isListening) return

        Log.i(TAG, "TranscriptionManager stopping PTT (discard=$discard, wasStreaming=$isEngineConnected)")
        DebugLog.i("TranscriptionManager: Stopping PTT (discard=$discard)")

        val wasStreaming = isEngineConnected
        streamGate.stop()
        directStreamingStartedAt = null
        cancelSilenceTimeout()
        isListening = false
        isEngineConnected = false

        audioRecorder.stopRecording()

        if (wasStreaming && !discard) {
            discardPendingFinal = false
            finalizingUntilMs = SystemClock.elapsedRealtime() + FINALIZING_WINDOW_MS
            currentEngine?.endSession()
        } else {
            discardPendingFinal = discard
            finalizingUntilMs = 0L
            if (discard) currentEngine?.clearAudioBuffer()
            currentEngine?.endSession()
            synchronized(audioBuffer) { audioBuffer.clear() }
        }

        audioFocusManager?.abandonAudioFocus()

        scope?.cancel()
        scope = null

        updateState(TranscriptionState.IDLE)
    }

    private fun dispatchTranscript(
        engine: TranscriptionEngine,
        text: String,
        isFinal: Boolean,
        currentScope: CoroutineScope
    ) {
        if (isFinal && discardPendingFinal) return

        val withinFinalizingWindow = isFinal &&
            (SystemClock.elapsedRealtime() <= finalizingUntilMs ||
                engine.engineId == CohereEngine.ENGINE_ID)
        if (withinFinalizingWindow && !isListening) {
            mainHandler.post {
                if (!discardPendingFinal) deliverTranscript(text, isFinal)
            }
            return
        }

        currentScope.launch(Dispatchers.Main) {
            if (isListening || (withinFinalizingWindow && !discardPendingFinal)) {
                deliverTranscript(text, isFinal)
            }
        }
    }

    private fun deliverTranscript(text: String, isFinal: Boolean) {
        val filteredText = TranscriptionFilter.filter(text)
        if (filteredText != null) {
            onTranscript(filteredText, isFinal)
        } else {
            DebugLog.d("TranscriptionManager: Filtered out noise:", "${text.take(50)}...")
        }
    }

    private fun selectEngine(): TranscriptionEngine? {
        val ctx = context ?: return deepgramEngine

        val prefs = PreferenceManager(ctx)
        if (prefs.getUnifiedProvider() == PreferenceManager.UNIFIED_COHERE) {
            return selectCohereEngine(prefs)
        }

        val autoDetect = prefs.getAutoDetectLanguage()

        if (apiKey.isBlank()) {
            Log.e(TAG, "Deepgram selected but no API key")
            return null
        }
        deepgramEngine.setModel(prefs.getDeepgramModel())
        if (autoDetect) deepgramEngine.setAutoDetectLanguage(true)
        deepgramEngine.smartFormat = prefs.getSmartFormat()
        deepgramEngine.punctuate = prefs.getAutoPunctuation()
        deepgramEngine.keywords = prefs.getDeepgramKeywords(currentLanguage)
        deepgramEngine.replacements = prefs.getDeepgramReplacements(currentLanguage)
        deepgramEngine.numerals = prefs.getDeepgramNumerals()
        deepgramEngine.dictation = prefs.getDeepgramDictation()
        Log.i(TAG, "Using Deepgram engine with model ${prefs.getDeepgramModel()}")
        return deepgramEngine
    }

    private fun selectCohereEngine(prefs: PreferenceManager): TranscriptionEngine? {
        val cohereKey = prefs.getCohereApiKey()
        if (cohereKey.isNullOrBlank()) {
            Log.e(TAG, "Cohere selected but no API key")
            DebugLog.e("TranscriptionManager: Cohere selected without an API key")
            return null
        }

        cohereEngine.configure(
            key = cohereKey,
            model = prefs.getCohereModel(),
            language = currentLanguage,
            detectLanguage = prefs.getAutoDetectLanguage()
        )
        Log.i(TAG, "Using Cohere engine with model ${prefs.getCohereModel()}")
        return cohereEngine
    }

    private fun updateState(newState: TranscriptionState) {
        if (currentState != newState) {
            Log.d(TAG, "Transcription state changed: $currentState -> $newState")
            currentState = newState
            onStateChange?.invoke(newState)
        }
    }

    fun getState(): TranscriptionState = currentState
    fun isListening(): Boolean = isListening
    fun isTranscribing(): Boolean = currentState == TranscriptionState.TRANSCRIBING

    fun setLanguage(language: String) {
        if (currentLanguage == language) return

        Log.i(TAG, "Changing language from $currentLanguage to $language")
        DebugLog.i("TranscriptionManager: Language changed to $language")
        currentLanguage = language

        currentEngine?.setLanguage(language)
    }

    fun getActiveEngineId(): String? = currentEngine?.engineId

    fun setTerminalMode(enabled: Boolean) {
        val engine = currentEngine ?: deepgramEngine
        if (engine is DeepgramEngine) {
            engine.terminalMode = enabled
            DebugLog.i("TranscriptionManager: Terminal mode ${if (enabled) "enabled" else "disabled"}")
        }
    }

    fun hasPendingAudio(): Boolean {
        return currentEngine?.hasPendingAudio() == true
    }

    suspend fun flushPendingTranscription(timeoutMs: Long = 10000): Boolean {
        val engine = currentEngine ?: return true
        Log.i(TAG, "TranscriptionManager: Flushing pending transcription")
        DebugLog.i("TranscriptionManager: Flushing pending transcription")
        return engine.flushPendingAudio(timeoutMs)
    }

    fun clearEngineAudioBuffer() {
        Log.d(TAG, "TranscriptionManager: Clearing engine audio buffer")
        DebugLog.d("TranscriptionManager: Clearing engine audio buffer")
        currentEngine?.clearAudioBuffer()
    }

    fun release() {
        discardPendingFinal = true
        finalizingUntilMs = 0L
        mainHandler.removeCallbacksAndMessages(null)
        stopListening()
        deepgramEngine.release()
        cohereEngine.release()
        currentEngine = null
        audioFocusManager?.release()
    }
}

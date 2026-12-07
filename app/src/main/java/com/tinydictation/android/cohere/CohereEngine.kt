package com.tinydictation.android.cohere

import android.content.Context
import com.tinydictation.android.transcription.TranscriptionEngine
import com.tinydictation.android.transcription.TranscriptionError
import com.tinydictation.android.transcription.WavEncoder
import com.tinydictation.android.util.PreferenceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream

class CohereEngine : TranscriptionEngine {

    companion object {
        const val ENGINE_ID = "cohere"

        private const val SAMPLE_RATE = 16000
        private const val BYTES_PER_SAMPLE = 2
        private const val MAX_BUFFER_SECONDS = 120
        private const val MAX_BUFFER_BYTES = SAMPLE_RATE * BYTES_PER_SAMPLE * MAX_BUFFER_SECONDS
        private const val MIN_UTTERANCE_BYTES = 3200 * BYTES_PER_SAMPLE
        private const val LOW_BYTE_MASK = 0xFF
        private const val BYTE_SHIFT = 8
        private const val DEFAULT_LANGUAGE = "en"
    }

    override val engineId = ENGINE_ID
    override val displayName = "Cohere Transcribe 2"
    override val requiresInternet = true

    private val client = CohereClient()
    private val bufferLock = Any()
    private val pcmBuffer = ByteArrayOutputStream()
    private val uploadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var uploadJob: Job? = null

    @Volatile
    private var sessionActive = false

    private var apiKey = ""
    private var currentModel = PreferenceManager.COHERE_TRANSCRIBE_2
    private var currentLanguage = DEFAULT_LANGUAGE
    private var autoDetect = false
    private var onTranscriptCallback: ((String, Boolean) -> Unit)? = null
    private var onErrorCallback: ((TranscriptionError) -> Unit)? = null

    fun configure(key: String, model: String, language: String, detectLanguage: Boolean) {
        apiKey = key
        currentModel = model
        currentLanguage = language
        autoDetect = detectLanguage
    }

    override suspend fun isReady(context: Context, language: String): Boolean {
        return apiKey.isNotBlank()
    }

    override suspend fun initialize(context: Context, language: String): Result<Unit> {
        currentLanguage = language
        return if (apiKey.isBlank()) {
            Result.failure(IllegalStateException("API key is required for Cohere Transcribe 2"))
        } else {
            Result.success(Unit)
        }
    }

    @Synchronized
    override fun startSession(
        onTranscript: (text: String, isFinal: Boolean) -> Unit,
        onError: (TranscriptionError) -> Unit
    ) {
        onTranscriptCallback = onTranscript
        onErrorCallback = onError
        sessionActive = true
        synchronized(bufferLock) { pcmBuffer.reset() }
    }

    override fun processAudio(samples: ShortArray) {
        if (!sessionActive) return

        synchronized(bufferLock) {
            val room = MAX_BUFFER_BYTES - pcmBuffer.size()
            var index = 0
            while (index * BYTES_PER_SAMPLE + BYTES_PER_SAMPLE <= room && index < samples.size) {
                val value = samples[index].toInt()
                pcmBuffer.write(value and LOW_BYTE_MASK)
                pcmBuffer.write((value shr BYTE_SHIFT) and LOW_BYTE_MASK)
                index++
            }
        }
    }

    override fun endSession() {
        sessionActive = false

        val pcmBytes = takeBufferedAudio() ?: return
        val transcript = onTranscriptCallback
        val onError = onErrorCallback
        if (transcript == null || onError == null) return

        val requestKey = apiKey
        val requestModel = currentModel
        val requestLanguage = CohereProtocol.normalizeLanguage(currentLanguage, autoDetect)

        uploadJob = uploadScope.launch {
            val result = client.transcribe(
                apiKey = requestKey,
                wavBytes = WavEncoder.encodeFromBytes(pcmBytes),
                model = requestModel,
                language = requestLanguage
            )
            result.fold(
                onSuccess = { text -> if (text.isNotBlank()) transcript(text, true) },
                onFailure = { failure -> onError(toTranscriptionError(failure)) }
            )
        }
    }

    override fun hasPendingAudio(): Boolean {
        val buffered = synchronized(bufferLock) { pcmBuffer.size() > 0 }
        return buffered || uploadJob?.isActive == true
    }

    override fun clearAudioBuffer() {
        synchronized(bufferLock) { pcmBuffer.reset() }
    }

    @Synchronized
    override fun setLanguage(language: String) {
        currentLanguage = language
    }

    override fun getSupportedLanguages(): List<String> {
        return listOf("en", "de", "es", "fr", "it", "pt", "nl", "ja", "ko", "zh", "multi")
    }

    override fun release() {
        sessionActive = false
        uploadJob?.cancel()
        uploadJob = null
        onTranscriptCallback = null
        onErrorCallback = null
        synchronized(bufferLock) { pcmBuffer.reset() }
        uploadScope.cancel()
    }

    private fun takeBufferedAudio(): ByteArray? {
        synchronized(bufferLock) {
            if (pcmBuffer.size() < MIN_UTTERANCE_BYTES) {
                pcmBuffer.reset()
                return null
            }
            val snapshot = pcmBuffer.toByteArray()
            pcmBuffer.reset()
            return snapshot
        }
    }

    private fun toTranscriptionError(failure: Throwable): TranscriptionError {
        val known = (failure as? CohereRequestException)?.error
        return known ?: TranscriptionError(failure.message ?: "Cohere transcription failed")
    }
}

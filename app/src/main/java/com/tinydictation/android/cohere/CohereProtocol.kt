package com.tinydictation.android.cohere

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonSyntaxException
import com.tinydictation.android.transcription.TranscriptionError
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

object CohereProtocol {

    const val ENDPOINT = "https://api.cohere.com/v2/audio/transcriptions"
    const val MODEL_TRANSCRIBE_2 = "cohere-transcribe-2.0"
    const val MODEL_TRANSCRIBE_2_NANO = "cohere-transcribe-2.0-nano"
    const val TRANSCRIPT_MODE_CLEAN = "clean"
    const val AUTO_LANGUAGE = "auto"

    private const val FIELD_MODEL = "model"
    private const val FIELD_LANGUAGE = "language"
    private const val FIELD_TRANSCRIPT_MODE = "transcript_mode"
    private const val FIELD_FILE = "file"
    private const val FIELD_TEXT = "text"
    private const val FIELD_MESSAGE = "message"
    private const val FIELD_DETAIL = "detail"
    private const val FILE_NAME = "audio.wav"
    private const val AUDIO_MEDIA_TYPE = "audio/wav"
    private const val MULTI_LANGUAGE = "multi"

    private const val HTTP_UNAUTHORIZED = 401
    private const val HTTP_FORBIDDEN = 403
    private const val HTTP_PAYLOAD_TOO_LARGE = 413
    private const val HTTP_TOO_MANY_REQUESTS = 429
    private const val HTTP_SERVER_ERROR = 500

    private val WAV_MEDIA_TYPE = AUDIO_MEDIA_TYPE.toMediaType()

    fun normalizeLanguage(language: String, autoDetect: Boolean): String {
        if (autoDetect) return AUTO_LANGUAGE

        val normalized = language.trim().lowercase()
        val undetermined = normalized.isBlank() || normalized == MULTI_LANGUAGE || normalized == AUTO_LANGUAGE
        return if (undetermined) AUTO_LANGUAGE else normalized
    }

    fun buildMultipartBody(
        wavBytes: ByteArray,
        model: String,
        language: String,
        transcriptMode: String = TRANSCRIPT_MODE_CLEAN
    ): MultipartBody {
        val requestLanguage = language.trim().ifBlank { AUTO_LANGUAGE }
        val builder = MultipartBody.Builder().setType(MultipartBody.FORM)
        builder.addFormDataPart(FIELD_MODEL, model)
        builder.addFormDataPart(FIELD_LANGUAGE, requestLanguage)
        builder.addFormDataPart(FIELD_TRANSCRIPT_MODE, transcriptMode)
        builder.addFormDataPart(FIELD_FILE, FILE_NAME, wavBytes.toRequestBody(WAV_MEDIA_TYPE))
        return builder.build()
    }

    fun parseTranscriptText(responseBody: String): String {
        val root = parseJsonObject(responseBody) ?: return ""
        return primitiveText(root, FIELD_TEXT).orEmpty()
    }

    fun parseErrorMessage(responseBody: String?): String? {
        val root = if (responseBody.isNullOrBlank()) null else parseJsonObject(responseBody)
        return root?.let { primitiveText(it, FIELD_MESSAGE) ?: primitiveText(it, FIELD_DETAIL) }
    }

    fun mapHttpError(code: Int, body: String?): TranscriptionError {
        val detail = parseErrorMessage(body)
        return when {
            code == HTTP_UNAUTHORIZED || code == HTTP_FORBIDDEN -> TranscriptionError(
                "Cohere rejected the API key. Open Settings > API Keys and paste a new Cohere key.",
                fatal = true
            )
            code == HTTP_TOO_MANY_REQUESTS -> TranscriptionError(
                "Cohere is rate limiting requests. Wait a few seconds and speak again."
            )
            code == HTTP_PAYLOAD_TOO_LARGE -> TranscriptionError(
                "That clip is too long for Cohere Transcribe 2. Keep one utterance under 120 seconds."
            )
            code >= HTTP_SERVER_ERROR -> TranscriptionError(
                "Cohere had a server error ($code). Try again in a moment."
            )
            else -> TranscriptionError("Cohere error $code: ${detail ?: "Unknown error"}")
        }
    }

    private fun parseJsonObject(body: String): JsonObject? {
        if (body.isBlank()) return null
        return try {
            val root = JsonParser.parseString(body)
            if (root.isJsonObject) root.asJsonObject else null
        } catch (expected: JsonSyntaxException) {
            null
        } catch (expected: IllegalStateException) {
            null
        }
    }

    private fun primitiveText(root: JsonObject, field: String): String? {
        val value = root.get(field)
        return value?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotBlank() }
    }
}

package com.tinydictation.android.cohere

import com.google.common.truth.Truth.assertThat
import com.tinydictation.android.transcription.WavEncoder
import okhttp3.MultipartBody
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream

class CohereProtocolTest {

    companion object {
        private const val SAMPLE_COUNT = 3200
        private const val WAV_HEADER_BYTES = 44
        private const val BYTE_MASK = 0xFF
        private const val SHIFT_8 = 8
        private const val SHIFT_16 = 16
        private const val SHIFT_24 = 24
        private const val RIFF_OFFSET = 0
        private const val SIZE_OFFSET = 4
        private const val FORMAT_OFFSET = 8
        private const val DATA_LABEL_OFFSET = 36
        private const val DATA_SIZE_OFFSET = 40
        private const val HEADER_AND_DATA = 36
        private const val CHUNK_BYTES = 4
        private const val PART_COUNT = 4
        private const val ERROR_MESSAGE = "invalid api key"
    }

    private fun pcmBytes(sampleCount: Int): ByteArray {
        val out = ByteArrayOutputStream()
        for (index in 0 until sampleCount) {
            out.write(index and BYTE_MASK)
            out.write((index shr SHIFT_8) and BYTE_MASK)
        }
        return out.toByteArray()
    }

    private fun partNames(body: MultipartBody): List<String> {
        return body.parts.map { part -> partName(part.headers?.get("Content-Disposition").orEmpty()) }
    }

    private fun partName(disposition: String): String {
        return disposition.substringAfter("name=\"").substringBefore('"')
    }

    private fun partValues(body: MultipartBody): Map<String, String> {
        val values = linkedMapOf<String, String>()
        for (part in body.parts) {
            val disposition = part.headers?.get("Content-Disposition").orEmpty()
            val name = partName(disposition)
            if (name == "file") continue
            val buffer = okio.Buffer()
            part.body.writeTo(buffer)
            values[name] = buffer.readUtf8()
        }
        return values
    }

    private fun littleEndianInt(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and BYTE_MASK) or
            ((bytes[offset + 1].toInt() and BYTE_MASK) shl SHIFT_8) or
            ((bytes[offset + 2].toInt() and BYTE_MASK) shl SHIFT_16) or
            ((bytes[offset + 3].toInt() and BYTE_MASK) shl SHIFT_24)
    }

    @Test
    fun multipartFieldsArriveInCohereOrder() {
        val body = CohereProtocol.buildMultipartBody(
            wavBytes = pcmBytes(SAMPLE_COUNT),
            model = CohereProtocol.MODEL_TRANSCRIBE_2,
            language = "en"
        )

        assertThat(partNames(body))
            .containsExactly("model", "language", "transcript_mode", "file")
            .inOrder()
    }

    @Test
    fun multipartAlwaysCarriesLanguagePartBeforeFile() {
        val english = CohereProtocol.buildMultipartBody(
            wavBytes = pcmBytes(SAMPLE_COUNT),
            model = CohereProtocol.MODEL_TRANSCRIBE_2,
            language = "en"
        )
        val german = CohereProtocol.buildMultipartBody(
            wavBytes = pcmBytes(SAMPLE_COUNT),
            model = CohereProtocol.MODEL_TRANSCRIBE_2_NANO,
            language = "de"
        )
        val automatic = CohereProtocol.buildMultipartBody(
            wavBytes = pcmBytes(SAMPLE_COUNT),
            model = CohereProtocol.MODEL_TRANSCRIBE_2,
            language = CohereProtocol.AUTO_LANGUAGE
        )

        assertThat(partNames(english)).containsExactly("model", "language", "transcript_mode", "file").inOrder()
        assertThat(partNames(german)).containsExactly("model", "language", "transcript_mode", "file").inOrder()
        assertThat(partNames(automatic)).containsExactly("model", "language", "transcript_mode", "file").inOrder()
        assertThat(partValues(english)["language"]).isEqualTo("en")
        assertThat(partValues(german)["language"]).isEqualTo("de")
        assertThat(partValues(automatic)["language"]).isEqualTo("auto")
    }

    @Test
    fun multipartDefaultsBlankLanguageToAuto() {
        val blank = CohereProtocol.buildMultipartBody(
            wavBytes = pcmBytes(SAMPLE_COUNT),
            model = CohereProtocol.MODEL_TRANSCRIBE_2,
            language = "   "
        )

        assertThat(partNames(blank)).containsExactly("model", "language", "transcript_mode", "file").inOrder()
        assertThat(partValues(blank)["language"]).isEqualTo("auto")
    }

    @Test
    fun multipartKeepsFilePartLastAndNamedAudioWav() {
        val body = CohereProtocol.buildMultipartBody(
            wavBytes = pcmBytes(SAMPLE_COUNT),
            model = CohereProtocol.MODEL_TRANSCRIBE_2,
            language = "de"
        )

        val filePart = body.parts.last()
        val disposition = filePart.headers?.get("Content-Disposition").orEmpty()
        assertThat(body.parts).hasSize(PART_COUNT)
        assertThat(disposition).contains("name=\"file\"")
        assertThat(disposition).contains("filename=\"audio.wav\"")
        assertThat(filePart.body.contentType().toString()).isEqualTo("audio/wav")
    }

    @Test
    fun multipartCarriesModelAndTranscriptModeValues() {
        val body = CohereProtocol.buildMultipartBody(
            wavBytes = pcmBytes(SAMPLE_COUNT),
            model = CohereProtocol.MODEL_TRANSCRIBE_2,
            language = "en",
            transcriptMode = "verbatim"
        )

        assertThat(partNames(body)).contains("transcript_mode")
        assertThat(body.parts.first().headers?.get("Content-Disposition")).contains("name=\"model\"")
    }

    @Test
    fun normalizeLanguageReturnsAutoWhenAutoDetectIsOn() {
        assertThat(CohereProtocol.normalizeLanguage("en", autoDetect = true)).isEqualTo("auto")
        assertThat(CohereProtocol.normalizeLanguage("de", autoDetect = true)).isEqualTo("auto")
    }

    @Test
    fun normalizeLanguageReturnsAutoForMultiAutoAndBlank() {
        assertThat(CohereProtocol.normalizeLanguage("multi", autoDetect = false)).isEqualTo("auto")
        assertThat(CohereProtocol.normalizeLanguage("MULTI", autoDetect = false)).isEqualTo("auto")
        assertThat(CohereProtocol.normalizeLanguage("auto", autoDetect = false)).isEqualTo("auto")
        assertThat(CohereProtocol.normalizeLanguage("", autoDetect = false)).isEqualTo("auto")
        assertThat(CohereProtocol.normalizeLanguage("   ", autoDetect = false)).isEqualTo("auto")
    }

    @Test
    fun normalizeLanguageReturnsLowercaseIsoCode() {
        assertThat(CohereProtocol.normalizeLanguage("en", autoDetect = false)).isEqualTo("en")
        assertThat(CohereProtocol.normalizeLanguage("DE", autoDetect = false)).isEqualTo("de")
        assertThat(CohereProtocol.normalizeLanguage(" Fr ", autoDetect = false)).isEqualTo("fr")
    }

    @Test
    fun parseTranscriptTextReadsTextField() {
        val body = """{"text":"hello world","language_code":"en"}"""

        assertThat(CohereProtocol.parseTranscriptText(body)).isEqualTo("hello world")
    }

    @Test
    fun parseTranscriptTextTrimsWhitespace() {
        val body = """{"text":"   two spaces   "}"""

        assertThat(CohereProtocol.parseTranscriptText(body)).isEqualTo("two spaces")
    }

    @Test
    fun parseTranscriptTextReturnsEmptyForMissingField() {
        assertThat(CohereProtocol.parseTranscriptText("""{"language_code":"en"}""")).isEmpty()
        assertThat(CohereProtocol.parseTranscriptText("""{"text":""}""")).isEmpty()
        assertThat(CohereProtocol.parseTranscriptText("""{"text":null}""")).isEmpty()
    }

    @Test
    fun parseTranscriptTextReturnsEmptyForInvalidJson() {
        assertThat(CohereProtocol.parseTranscriptText("not json at all")).isEmpty()
        assertThat(CohereProtocol.parseTranscriptText("")).isEmpty()
        assertThat(CohereProtocol.parseTranscriptText("""["text"]""")).isEmpty()
    }

    @Test
    fun parseErrorMessageReadsMessageField() {
        val body = """{"message":"$ERROR_MESSAGE"}"""

        assertThat(CohereProtocol.parseErrorMessage(body)).isEqualTo(ERROR_MESSAGE)
    }

    @Test
    fun parseErrorMessageFallsBackToDetailField() {
        val body = """{"detail":"model not available"}"""

        assertThat(CohereProtocol.parseErrorMessage(body)).isEqualTo("model not available")
    }

    @Test
    fun parseErrorMessageIsNullForMissingOrGarbageBody() {
        assertThat(CohereProtocol.parseErrorMessage(null)).isNull()
        assertThat(CohereProtocol.parseErrorMessage("")).isNull()
        assertThat(CohereProtocol.parseErrorMessage("plain text")).isNull()
        assertThat(CohereProtocol.parseErrorMessage("""{"detail":{"nested":true}}""")).isNull()
    }

    @Test
    fun mapHttpErrorTreatsRejectedKeyAsFatal() {
        val unauthorized = CohereProtocol.mapHttpError(401, """{"message":"$ERROR_MESSAGE"}""")
        val forbidden = CohereProtocol.mapHttpError(403, null)

        assertThat(unauthorized.fatal).isTrue()
        assertThat(unauthorized.message).contains("API Keys")
        assertThat(forbidden.fatal).isTrue()
    }

    @Test
    fun mapHttpErrorExplainsRateLimit() {
        val error = CohereProtocol.mapHttpError(429, null)

        assertThat(error.fatal).isFalse()
        assertThat(error.message).contains("rate limiting")
    }

    @Test
    fun mapHttpErrorExplainsOversizedClip() {
        val error = CohereProtocol.mapHttpError(413, null)

        assertThat(error.fatal).isFalse()
        assertThat(error.message).contains("120 seconds")
    }

    @Test
    fun mapHttpErrorExplainsServerFailures() {
        val internal = CohereProtocol.mapHttpError(500, null)
        val unavailable = CohereProtocol.mapHttpError(503, """{"message":"upstream overloaded"}""")

        assertThat(internal.fatal).isFalse()
        assertThat(internal.message).contains("500")
        assertThat(unavailable.message).contains("503")
    }

    @Test
    fun mapHttpErrorCarriesServerDetailForUnknownCodes() {
        val error = CohereProtocol.mapHttpError(422, """{"detail":"audio too quiet"}""")

        assertThat(error.message).contains("422")
        assertThat(error.message).contains("audio too quiet")
    }

    @Test
    fun wavEncoderWrapsPcm16BytesInRiffHeader() {
        val pcm = pcmBytes(SAMPLE_COUNT)

        val wav = WavEncoder.encodeFromBytes(pcm)

        assertThat(wav.copyOfRange(RIFF_OFFSET, RIFF_OFFSET + CHUNK_BYTES).toString(Charsets.US_ASCII))
            .isEqualTo("RIFF")
        assertThat(wav.copyOfRange(FORMAT_OFFSET, FORMAT_OFFSET + CHUNK_BYTES).toString(Charsets.US_ASCII))
            .isEqualTo("WAVE")
        assertThat(wav.copyOfRange(DATA_LABEL_OFFSET, DATA_LABEL_OFFSET + CHUNK_BYTES).toString(Charsets.US_ASCII))
            .isEqualTo("data")
        assertThat(littleEndianInt(wav, SIZE_OFFSET)).isEqualTo(HEADER_AND_DATA + pcm.size)
        assertThat(littleEndianInt(wav, DATA_SIZE_OFFSET)).isEqualTo(pcm.size)
        assertThat(wav.size).isEqualTo(WAV_HEADER_BYTES + pcm.size)
    }
}

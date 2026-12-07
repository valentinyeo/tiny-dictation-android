package com.tinydictation.android.cohere

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

class CohereClient {

    companion object {
        private const val CONNECT_TIMEOUT_SECONDS = 10L
        private const val READ_TIMEOUT_SECONDS = 30L
        private const val WRITE_TIMEOUT_SECONDS = 30L
        private const val AUTHORIZATION_HEADER = "Authorization"
        private const val BEARER_PREFIX = "Bearer "

        private val SHARED_CLIENT: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    suspend fun transcribe(
        apiKey: String,
        wavBytes: ByteArray,
        model: String,
        language: String?
    ): Result<String> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(CohereProtocol.ENDPOINT)
            .header(AUTHORIZATION_HEADER, BEARER_PREFIX + apiKey)
            .post(CohereProtocol.buildMultipartBody(wavBytes, model, language))
            .build()

        try {
            SHARED_CLIENT.newCall(request).execute().use { response ->
                val responseBody = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    Result.success(CohereProtocol.parseTranscriptText(responseBody))
                } else {
                    Result.failure(
                        CohereRequestException(CohereProtocol.mapHttpError(response.code, responseBody))
                    )
                }
            }
        } catch (e: IOException) {
            Result.failure(IOException("Cannot reach Cohere. Check your internet connection.", e))
        }
    }
}

package com.tinydictation.android.ai

import android.content.Context
import com.tinydictation.android.util.DebugLog
import com.tinydictation.android.util.PreferenceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

class NextWordPredictor(private val context: Context) {

    companion object {
        private const val TAG = "NextWordPredictor"
        private const val MODEL = "claude-haiku-4-5-20251001"
        private const val CONTEXT_CHARS = 100
        private const val MAX_TOKENS = 30
        private const val COMPLETION_MAX_TOKENS = 15
        private const val MAX_PREDICTIONS = 3
        private const val MIN_WORD_LENGTH = 2
        private const val MAX_WORD_LENGTH = 20
        private const val MAX_COMPLETION_LENGTH = 30

        private const val PREDICT_PROMPT_PREFIX =
            "Predict the 3 most likely next words the user will type. " +
                "Return ONLY the 3 words separated by commas, nothing else. " +
                "No explanations, no numbering.\n\nText so far: \""
        private const val COMPLETE_PROMPT_PREFIX = "Complete this partial word. Context: \""
        private const val COMPLETE_PROMPT_MIDDLE = "\" Partial word: \""
        private const val COMPLETE_PROMPT_SUFFIX = "\". Return ONLY the single completed word, nothing else."
    }

    private val prefs = PreferenceManager(context)

    suspend fun predict(contextText: String): List<String> = withContext(Dispatchers.IO) {
        val apiKey = prefs.getAnthropicApiKey()
        if (contextText.isBlank() || apiKey.isNullOrBlank()) {
            emptyList()
        } else {
            requestPredictions(apiKey, contextText)
        }
    }

    suspend fun completeWord(contextText: String, partialWord: String): String? = withContext(Dispatchers.IO) {
        val apiKey = prefs.getAnthropicApiKey()
        if (partialWord.isEmpty() || apiKey.isNullOrBlank()) {
            null
        } else {
            requestCompletion(apiKey, contextText, partialWord)
        }
    }

    private fun trimmedContext(contextText: String): String =
        if (contextText.length > CONTEXT_CHARS) contextText.takeLast(CONTEXT_CHARS) else contextText

    private suspend fun requestPredictions(apiKey: String, contextText: String): List<String> {
        val startTime = System.currentTimeMillis()
        return try {
            val body = JSONObject().apply {
                put("model", MODEL)
                put("max_tokens", MAX_TOKENS)
                put("messages", userMessages(PREDICT_PROMPT_PREFIX + trimmedContext(contextText) + "\""))
            }
            val responseBody = AnthropicHttpClient.post(apiKey, body.toString())
            val words = parsePredictions(responseBody)
            DebugLog.d("$TAG: Predicted", "$words in ${System.currentTimeMillis() - startTime}ms")
            words
        } catch (e: IOException) {
            logFailure("predict", startTime, e)
            emptyList()
        } catch (e: JSONException) {
            logFailure("predict", startTime, e)
            emptyList()
        } catch (e: IllegalArgumentException) {
            logFailure("predict", startTime, e)
            emptyList()
        }
    }

    private suspend fun requestCompletion(apiKey: String, contextText: String, partialWord: String): String? {
        val startTime = System.currentTimeMillis()
        return try {
            val prompt = COMPLETE_PROMPT_PREFIX + trimmedContext(contextText) + COMPLETE_PROMPT_MIDDLE +
                partialWord + COMPLETE_PROMPT_SUFFIX
            val body = JSONObject().apply {
                put("model", MODEL)
                put("max_tokens", COMPLETION_MAX_TOKENS)
                put("messages", userMessages(prompt))
            }
            val responseBody = AnthropicHttpClient.post(apiKey, body.toString())
            val word = parseCompletion(responseBody, partialWord)
            DebugLog.d("$TAG: Completed", "'$partialWord' → '$word' in ${System.currentTimeMillis() - startTime}ms")
            word
        } catch (e: IOException) {
            logFailure("completeWord", startTime, e)
            null
        } catch (e: JSONException) {
            logFailure("completeWord", startTime, e)
            null
        } catch (e: IllegalArgumentException) {
            logFailure("completeWord", startTime, e)
            null
        }
    }

    private fun userMessages(prompt: String): JSONArray = JSONArray().apply {
        put(JSONObject().apply {
            put("role", "user")
            put("content", prompt)
        })
    }

    private fun parsePredictions(responseBody: String): List<String> {
        val text = responseText(responseBody)
        return text.split(",")
            .map { it.trim().lowercase().replace(".", "").replace("\"", "") }
            .filter { it.length >= MIN_WORD_LENGTH && it.length < MAX_WORD_LENGTH && !it.contains(" ") }
            .take(MAX_PREDICTIONS)
    }

    private fun parseCompletion(responseBody: String, partialWord: String): String? {
        val word = responseText(responseBody)
            .lowercase()
            .replace(".", "")
            .replace("\"", "")
            .split(" ")
            .first()
        val acceptable = word.length <= MAX_COMPLETION_LENGTH &&
            word.startsWith(partialWord.lowercase()) &&
            word != partialWord.lowercase()
        return word.takeIf { acceptable }
    }

    private fun responseText(responseBody: String): String = JSONObject(responseBody)
        .getJSONArray("content")
        .getJSONObject(0)
        .getString("text")
        .trim()

    private fun logFailure(operation: String, startTime: Long, error: Exception) {
        DebugLog.e("$TAG: $operation failed after ${System.currentTimeMillis() - startTime}ms -", "${error.message}")
    }

    fun isAvailable(): Boolean = prefs.hasAnthropicApiKey()
}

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

class TextImprover(private val context: Context) {

    companion object {
        private const val TAG = "TextImprover"
        private const val MODEL = "claude-haiku-4-5-20251001"
        private const val MAX_TOKENS = 2048
        private const val PROMPT_PREFIX = "Fix only grammar, spelling, and punctuation in this text:\n\n"
        private const val MISSING_KEY_MESSAGE =
            "Anthropic API key required. Set it in Settings → API Keys."

        private val SYSTEM_PROMPT_LINES = listOf(
            "You are a grammar and spelling correction assistant.",
            "Fix ONLY grammar, spelling, and punctuation errors.",
            "",
            "Rules:",
            "1. Fix typos, misspellings, and grammatical errors",
            "2. Fix punctuation (missing periods, commas, capitalization)",
            "3. Do NOT rephrase, restructure, or change word choices",
            "4. Do NOT shorten or lengthen the text",
            "5. Do NOT add bullet points, formatting, or structure changes",
            "6. Do NOT change the tone, style, or voice",
            "7. NEVER modify technical terms, shell commands, CLI flags, programming jargon,",
            "   brand names, or proper nouns",
            "8. NEVER modify URLs, links, or web addresses",
            "9. Keep the same language as the input (if German, respond in German, etc.)",
            "10. Your output must be nearly identical to the input, only fix clear errors",
            "11. If the text has no errors, return it unchanged",
            "12. Return ONLY the corrected text, no explanations or comments"
        )

        private val SYSTEM_PROMPT = SYSTEM_PROMPT_LINES.joinToString("\n")
    }

    private val prefs = PreferenceManager(context)

    suspend fun improve(text: String): Result<String> = withContext(Dispatchers.IO) {
        val apiKey = prefs.getAnthropicApiKey()
        when {
            text.isBlank() -> Result.failure(IllegalArgumentException("No text to improve"))
            apiKey.isNullOrBlank() -> Result.failure(IllegalStateException(MISSING_KEY_MESSAGE))
            else -> runImprovement(apiKey, text)
        }
    }

    private suspend fun runImprovement(apiKey: String, text: String): Result<String> {
        val startTime = System.currentTimeMillis()
        DebugLog.i("$TAG: Improving text (${text.length} chars)")
        return try {
            val improvedText = callAnthropicApi(apiKey, text)
            val elapsedMs = System.currentTimeMillis() - startTime
            DebugLog.i("$TAG: Text improved in ${elapsedMs}ms (${text.length} -> ${improvedText.length} chars)")
            Result.success(improvedText)
        } catch (e: IOException) {
            failure("improve", startTime, e)
        } catch (e: JSONException) {
            failure("improve", startTime, e)
        } catch (e: IllegalArgumentException) {
            failure("improve", startTime, e)
        }
    }

    private suspend fun callAnthropicApi(apiKey: String, text: String): String {
        val jsonBody = JSONObject().apply {
            put("model", MODEL)
            put("max_tokens", MAX_TOKENS)
            put("system", SYSTEM_PROMPT)
            put("messages", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", PROMPT_PREFIX + text)
                })
            })
        }

        val responseBody = AnthropicHttpClient.post(apiKey, jsonBody.toString())
        return JSONObject(responseBody)
            .getJSONArray("content")
            .getJSONObject(0)
            .getString("text")
            .trim()
    }

    private fun failure(operation: String, startTime: Long, error: Exception): Result<String> {
        val elapsedMs = System.currentTimeMillis() - startTime
        DebugLog.e("$TAG: $operation failed after ${elapsedMs}ms -", "${error.message}")
        return Result.failure(error)
    }
}

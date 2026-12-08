package com.tinydictation.android.service

import android.content.Context
import com.tinydictation.android.util.DebugLog
import com.tinydictation.core.SpellcheckIndex
import com.tinydictation.core.weightedLevenshtein
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.util.concurrent.ConcurrentHashMap

class AutocorrectManager(
    private val context: Context,
    initialLanguage: String = "en"
) {

    companion object {
        private const val GERMAN = "de"
        private const val ENGLISH_DICTIONARY = "dictionary.txt"
        private const val GERMAN_DICTIONARY = "dictionary_de.txt"
        private const val MIN_TYPED_LENGTH = 2
        private const val MAX_SUGGESTIONS = 3
        private const val MAX_COMPLETIONS = 5
        private const val MAX_CORRECTION_DISTANCE = 2.0f

        private val indexCache = ConcurrentHashMap<String, SpellcheckIndex>()
    }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val currentWord = StringBuilder()

    @Volatile
    private var loadingJob: Job? = null

    @Volatile
    private var spellcheckIndex: SpellcheckIndex? = null

    @Volatile
    private var currentLanguage: String = initialLanguage

    @Volatile
    private var cachedSuggestions: List<String> = emptyList()

    var lastAutocorrect: AutocorrectRecord? = null
        private set

    var onSuggestionsUpdated: ((typed: String, suggestions: List<String>) -> Unit)? = null

    data class AutocorrectRecord(
        val original: String,
        val replacement: String
    )

    init {
        loadLanguage(initialLanguage)
    }

    fun setLanguage(language: String) {
        if (language == currentLanguage) return
        DebugLog.d("AutocorrectManager: Switching language from $currentLanguage to $language")
        loadLanguage(language)
        onWordBoundary()
    }

    fun getLanguage(): String = currentLanguage

    private fun loadLanguage(language: String) {
        currentLanguage = language
        val cached = indexCache[language]
        if (cached != null) {
            loadingJob?.cancel()
            loadingJob = null
            spellcheckIndex = cached
            DebugLog.d("AutocorrectManager: Loaded $language dictionary from cache (${cached.size} words)")
            return
        }

        spellcheckIndex = null
        loadingJob?.cancel()
        loadingJob = scope.launch { loadFromAssets(language) }
    }

    private suspend fun loadFromAssets(language: String) {
        val loaded = try {
            readIndex(language).also { indexCache[language] = it }
        } catch (e: IOException) {
            DebugLog.e("AutocorrectManager: Failed to load dictionary for '$language': ${e.message}")
            null
        }
        if (loaded == null || currentLanguage != language) return
        spellcheckIndex = loaded
        DebugLog.d("AutocorrectManager: Loaded ${loaded.size} words for '$language'")
        withContext(Dispatchers.Main) {
            if (currentWord.isNotEmpty()) updateSuggestions()
        }
    }

    private fun readIndex(language: String): SpellcheckIndex {
        val filename = if (language == GERMAN) GERMAN_DICTIONARY else ENGLISH_DICTIONARY
        context.assets.open(filename).use { stream ->
            BufferedReader(InputStreamReader(stream)).use { reader ->
                return SpellcheckIndex.parse(reader.lineSequence())
            }
        }
    }

    fun isKnownWord(word: String): Boolean = spellcheckIndex?.isKnownWord(word) ?: false

    fun onLetterTyped(char: Char) {
        currentWord.append(char)
        clearUndoState()
        updateSuggestions()
    }

    fun onBackspace(): Boolean {
        val undo = lastAutocorrect
        if (undo != null) {
            lastAutocorrect = null
            return true
        }

        if (currentWord.isNotEmpty()) {
            currentWord.deleteCharAt(currentWord.length - 1)
            if (currentWord.isNotEmpty()) {
                updateSuggestions()
            } else {
                publishSuggestions("", emptyList())
            }
        }
        return false
    }

    fun onSpace(): String? {
        val typed = currentWord.toString()
        currentWord.clear()
        publishSuggestions("", emptyList())

        val correction = correct(typed)
        if (correction != null) {
            lastAutocorrect = AutocorrectRecord(original = typed, replacement = correction)
        }
        return correction
    }

    fun tryCorrectWord(typed: String): String? = correct(typed)

    private fun correct(typed: String): String? {
        if (typed.length < MIN_TYPED_LENGTH) return null
        val index = spellcheckIndex ?: return null
        if (index.isKnownWord(typed)) return null

        val split = index.tryWordSplit(typed)
        if (split != null) {
            DebugLog.d("AutocorrectManager: Split", "'$typed' → '$split'")
            return split
        }

        val best = index.spellCorrections(typed, 1).firstOrNull() ?: return null
        val distance = weightedLevenshtein(typed.lowercase(), best)
        if (distance > MAX_CORRECTION_DISTANCE || distance >= typed.length) return null

        DebugLog.d("AutocorrectManager: Corrected", "'$typed' → '$best'")
        return best
    }

    fun recordAutocorrect(original: String, replacement: String) {
        lastAutocorrect = AutocorrectRecord(original = original, replacement = replacement)
    }

    fun onWordBoundary() {
        currentWord.clear()
        publishSuggestions("", emptyList())
    }

    fun onPredictionTapped(suggestion: String): String {
        val typed = currentWord.toString()
        currentWord.clear()
        publishSuggestions("", emptyList())
        if (typed.isNotEmpty() && !suggestion.equals(typed, ignoreCase = true)) {
            lastAutocorrect = AutocorrectRecord(original = typed, replacement = suggestion)
        }
        return suggestion
    }

    fun clearUndoState() {
        lastAutocorrect = null
    }

    fun getCurrentWord(): String = currentWord.toString()

    fun getCachedSuggestions(): List<String> = cachedSuggestions

    private fun publishSuggestions(typed: String, suggestions: List<String>) {
        cachedSuggestions = suggestions
        onSuggestionsUpdated?.invoke(typed, suggestions)
    }

    private fun updateSuggestions() {
        val typed = currentWord.toString()
        if (typed.length < MIN_TYPED_LENGTH) {
            publishSuggestions(typed, emptyList())
            return
        }

        val index = spellcheckIndex
        if (index == null) {
            publishSuggestions(typed, emptyList())
            return
        }

        val candidates = mutableListOf<String>()
        if (index.isKnownWord(typed)) {
            candidates.add(typed.lowercase())
        }

        val completions = index.prefixCompletions(typed, MAX_COMPLETIONS)
            .filter { it != typed.lowercase() }
        candidates.addAll(completions)

        if (!index.isKnownWord(typed) && completions.isEmpty()) {
            index.tryWordSplit(typed)?.let { candidates.add(0, it) }
        }

        if (candidates.size < MAX_SUGGESTIONS) {
            val missing = MAX_SUGGESTIONS - candidates.size
            candidates.addAll(index.spellCorrections(typed, missing).filter { it !in candidates })
        }

        val split = candidates.firstOrNull()?.takeIf { it.contains(' ') }
        val ranked = if (split != null) {
            listOf(split) + candidates.drop(1).sortedBy(index::frequency).take(MAX_SUGGESTIONS - 1)
        } else {
            candidates.sortedBy(index::frequency).take(MAX_SUGGESTIONS)
        }
        publishSuggestions(typed, ranked)
    }
}

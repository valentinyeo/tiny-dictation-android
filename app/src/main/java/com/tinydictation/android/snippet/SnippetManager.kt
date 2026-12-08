package com.tinydictation.android.snippet

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import com.google.gson.reflect.TypeToken
import com.tinydictation.android.util.DebugLog

class SnippetManager private constructor(context: Context) {

    companion object {
        private const val PREFS_NAME = "snippets_prefs"
        private const val KEY_SNIPPETS = "snippets"
        private const val MAX_SNIPPETS = 100

        @Volatile
        private var instance: SnippetManager? = null

        fun getInstance(context: Context): SnippetManager {
            return instance ?: synchronized(this) {
                instance ?: SnippetManager(context.applicationContext).also { instance = it }
            }
        }
    }

    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val snippetListType = object : TypeToken<List<String>>() {}.type
    private val lock = Any()

    @Volatile
    private var cache: List<String> = emptyList()

    @Volatile
    private var loaded = false

    fun getAll(): List<String> = snippetCache()

    fun add(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return false

        val snippets = snippetCache()
        val duplicate = snippets.any { it.equals(trimmed, ignoreCase = true) }
        val full = snippets.size >= MAX_SNIPPETS

        return when {
            duplicate -> {
                DebugLog.d("SnippetManager: Snippet already exists")
                false
            }
            full -> {
                DebugLog.w("SnippetManager: Max snippets reached ($MAX_SNIPPETS)")
                false
            }
            else -> {
                persist(snippets + trimmed)
                DebugLog.i("SnippetManager: Added snippet (${snippets.size + 1} total)")
                true
            }
        }
    }

    fun delete(text: String): Boolean {
        val snippets = snippetCache()
        val updated = snippets.filterNot { it == text }
        val removed = updated.size != snippets.size
        if (removed) persist(updated)
        return removed
    }

    fun exists(text: String): Boolean = snippetCache().any { it.equals(text.trim(), ignoreCase = true) }

    fun clearAll() {
        synchronized(lock) {
            cache = emptyList()
            loaded = true
            prefs.edit().remove(KEY_SNIPPETS).apply()
        }
        DebugLog.i("SnippetManager: All snippets cleared")
    }

    private fun snippetCache(): List<String> {
        synchronized(lock) {
            if (!loaded) {
                cache = readFromPrefs()
                loaded = true
            }
        }
        return cache
    }

    private fun persist(snippets: List<String>) {
        val sorted = snippets.sortedBy { it.lowercase() }
        synchronized(lock) {
            cache = sorted
            loaded = true
            prefs.edit().putString(KEY_SNIPPETS, gson.toJson(sorted)).apply()
        }
    }

    private fun readFromPrefs(): List<String> {
        val json = prefs.getString(KEY_SNIPPETS, null) ?: return emptyList()
        return try {
            (gson.fromJson<List<String>>(json, snippetListType) ?: emptyList())
                .sortedBy { it.lowercase() }
        } catch (e: JsonSyntaxException) {
            DebugLog.e("SnippetManager: Failed to load snippets: ${e.message}")
            emptyList()
        } catch (e: IllegalStateException) {
            DebugLog.e("SnippetManager: Failed to read snippets: ${e.message}")
            emptyList()
        }
    }
}

package com.tinydictation.android.history

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import com.google.gson.reflect.TypeToken
import com.tinydictation.android.util.DebugLog
import com.tinydictation.core.HistoryItem
import com.tinydictation.core.HistoryListStore

class TranscriptionHistoryManager private constructor(context: Context) {

    companion object {
        private const val PREFS_NAME = "transcription_history"
        private const val KEY_HISTORY = "history_entries"
        private const val MAX_ENTRIES = 100
        private const val MAX_AGE_MS = 2 * 24 * 60 * 60 * 1000L

        @Volatile
        private var instance: TranscriptionHistoryManager? = null

        fun getInstance(context: Context): TranscriptionHistoryManager {
            return instance ?: synchronized(this) {
                instance ?: TranscriptionHistoryManager(context.applicationContext).also {
                    instance = it
                }
            }
        }
    }

    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val entryType = object : TypeToken<List<TranscriptionEntry>>() {}.type
    private val lock = Any()

    @Volatile
    private var cache: List<TranscriptionEntry> = emptyList()

    @Volatile
    private var loaded = false

    fun save(text: String, language: String) {
        if (text.isBlank()) {
            DebugLog.d("TranscriptionHistoryManager: Skipping empty text")
            return
        }

        val now = System.currentTimeMillis()
        val updated = HistoryListStore.trimAndUpsert(
            existing = toItems(snapshot()),
            item = HistoryItem(id = now, text = text, timestamp = now, language = language),
            maxEntries = MAX_ENTRIES,
            expireBefore = now - MAX_AGE_MS
        )
        persist(toEntries(updated))
        DebugLog.i("TranscriptionHistoryManager: Saved entry, total: ${updated.size}")
    }

    fun getAll(): List<TranscriptionEntry> = toEntries(HistoryListStore.ordered(toItems(snapshot())))

    fun getById(id: Long): TranscriptionEntry? = snapshot().firstOrNull { it.id == id }

    fun delete(id: Long): Boolean {
        val current = snapshot()
        val remaining = HistoryListStore.removeById(toItems(current), id)
        if (remaining.size == current.size) return false
        persist(toEntries(remaining))
        DebugLog.i("TranscriptionHistoryManager: Deleted entry $id")
        return true
    }

    fun clear() {
        synchronized(lock) {
            cache = emptyList()
            loaded = true
            prefs.edit().remove(KEY_HISTORY).apply()
        }
        DebugLog.i("TranscriptionHistoryManager: Cleared all history")
    }

    fun getCount(): Int = snapshot().size

    fun search(query: String): List<TranscriptionEntry> =
        toEntries(HistoryListStore.search(toItems(snapshot()), query))

    private fun snapshot(): List<TranscriptionEntry> {
        synchronized(lock) {
            if (!loaded) {
                cache = readFromPrefs()
                loaded = true
            }
        }
        return cache
    }

    private fun persist(entries: List<TranscriptionEntry>) {
        synchronized(lock) {
            cache = entries
            loaded = true
            prefs.edit().putString(KEY_HISTORY, gson.toJson(entries)).apply()
        }
    }

    private fun readFromPrefs(): List<TranscriptionEntry> {
        val json = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return try {
            gson.fromJson<List<TranscriptionEntry>>(json, entryType) ?: emptyList()
        } catch (e: JsonSyntaxException) {
            DebugLog.e("TranscriptionHistoryManager: Error parsing history: ${e.message}")
            emptyList()
        } catch (e: IllegalStateException) {
            DebugLog.e("TranscriptionHistoryManager: Error reading history: ${e.message}")
            emptyList()
        }
    }

    private fun toItems(entries: List<TranscriptionEntry>): List<HistoryItem> = entries.map {
        HistoryItem(id = it.id, text = it.text, timestamp = it.timestamp, language = it.language)
    }

    private fun toEntries(items: List<HistoryItem>): List<TranscriptionEntry> = items.map {
        TranscriptionEntry(id = it.id, text = it.text, timestamp = it.timestamp, language = it.language)
    }
}

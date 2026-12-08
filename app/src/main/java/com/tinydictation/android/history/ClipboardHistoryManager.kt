package com.tinydictation.android.history

import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import com.google.gson.reflect.TypeToken
import com.tinydictation.android.util.DebugLog
import com.tinydictation.core.HistoryItem
import com.tinydictation.core.HistoryListStore
import java.util.concurrent.CopyOnWriteArrayList

class ClipboardHistoryManager private constructor(context: Context) {

    interface OnClipboardHistoryChangedListener {
        fun onClipboardHistoryChanged()
    }

    companion object {
        private const val PREFS_NAME = "clipboard_history"
        private const val KEY_HISTORY = "clipboard_entries"
        private const val MAX_ENTRIES = 50
        private const val MAX_AGE_MS = 7 * 24 * 60 * 60 * 1000L

        @Volatile
        private var instance: ClipboardHistoryManager? = null

        fun getInstance(context: Context): ClipboardHistoryManager {
            return instance ?: synchronized(this) {
                instance ?: ClipboardHistoryManager(context.applicationContext).also {
                    instance = it
                }
            }
        }
    }

    private val appContext = context
    private val prefs: SharedPreferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val entryType = object : TypeToken<List<ClipboardEntry>>() {}.type
    private val lock = Any()
    private val historyChangeListeners = CopyOnWriteArrayList<OnClipboardHistoryChangedListener>()
    private var clipboardListener: ClipboardManager.OnPrimaryClipChangedListener? = null

    @Volatile
    private var cache: List<ClipboardEntry> = emptyList()

    @Volatile
    private var loaded = false

    fun startListening() {
        val clipboardManager = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (clipboardManager == null) {
            DebugLog.e("ClipboardHistoryManager: Failed to get ClipboardManager")
            return
        }

        clipboardListener?.let { clipboardManager.removePrimaryClipChangedListener(it) }

        clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
            captureClipboard()
        }
        clipboardManager.addPrimaryClipChangedListener(clipboardListener)
        DebugLog.i("ClipboardHistoryManager: Started listening to clipboard changes")

        captureClipboard()
    }

    fun stopListening() {
        val clipboardManager = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboardListener?.let {
            clipboardManager?.removePrimaryClipChangedListener(it)
            clipboardListener = null
        }
        DebugLog.i("ClipboardHistoryManager: Stopped listening to clipboard changes")
    }

    fun addOnHistoryChangedListener(listener: OnClipboardHistoryChangedListener) {
        historyChangeListeners.addIfAbsent(listener)
    }

    fun removeOnHistoryChangedListener(listener: OnClipboardHistoryChangedListener) {
        historyChangeListeners.remove(listener)
    }

    private fun notifyHistoryChanged() {
        historyChangeListeners.forEach { listener ->
            try {
                listener.onClipboardHistoryChanged()
            } catch (e: IllegalStateException) {
                DebugLog.e("ClipboardHistoryManager: Error notifying listener: ${e.message}")
            }
        }
    }

    private fun captureClipboard() {
        try {
            val clipboardManager = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clip = clipboardManager?.primaryClip
            if (clip != null && clip.itemCount > 0) {
                val text = clip.getItemAt(0).coerceToText(appContext)?.toString()
                if (!text.isNullOrBlank()) {
                    save(text)
                }
            }
        } catch (e: SecurityException) {
            DebugLog.e("ClipboardHistoryManager: Clipboard access denied: ${e.message}")
        } catch (e: IllegalStateException) {
            DebugLog.e("ClipboardHistoryManager: Error capturing clipboard: ${e.message}")
        }
    }

    fun save(text: String) {
        if (text.isBlank()) {
            return
        }

        val trimmed = text.trim()
        val current = snapshot()
        if (current.firstOrNull()?.text == trimmed) {
            DebugLog.d("ClipboardHistoryManager: Duplicate clipboard content, skipping")
            return
        }

        val now = System.currentTimeMillis()
        val updated = HistoryListStore.trimAndUpsert(
            existing = toItems(current),
            item = HistoryItem(id = now, text = trimmed, timestamp = now),
            maxEntries = MAX_ENTRIES,
            expireBefore = now - MAX_AGE_MS
        )
        persist(toEntries(updated))
        DebugLog.i("ClipboardHistoryManager: Saved clipboard entry, total: ${updated.size}")
        notifyHistoryChanged()
    }

    fun getAll(): List<ClipboardEntry> = toEntries(HistoryListStore.ordered(toItems(snapshot())))

    fun togglePin(id: Long): ClipboardEntry? {
        val target = snapshot().firstOrNull { it.id == id } ?: return null
        val toggled = target.copy(isPinned = !target.isPinned)
        persist(toEntries(HistoryListStore.togglePin(toItems(snapshot()), id)))
        DebugLog.i("ClipboardHistoryManager: Toggled pin for entry $id to ${toggled.isPinned}")
        notifyHistoryChanged()
        return toggled
    }

    fun delete(id: Long): Boolean {
        val current = snapshot()
        val remaining = HistoryListStore.removeById(toItems(current), id)
        if (remaining.size == current.size) return false
        persist(toEntries(remaining))
        DebugLog.i("ClipboardHistoryManager: Deleted entry $id")
        notifyHistoryChanged()
        return true
    }

    fun clear() {
        synchronized(lock) {
            cache = emptyList()
            loaded = true
            prefs.edit().remove(KEY_HISTORY).apply()
        }
        DebugLog.i("ClipboardHistoryManager: Cleared all history")
        notifyHistoryChanged()
    }

    fun clearNonPinned() {
        val pinnedEntries = toEntries(HistoryListStore.clearUnpinned(toItems(snapshot())))
        persist(pinnedEntries)
        DebugLog.i("ClipboardHistoryManager: Cleared non-pinned items, kept ${pinnedEntries.size} pinned")
        notifyHistoryChanged()
    }

    fun getCount(): Int = snapshot().size

    private fun snapshot(): List<ClipboardEntry> {
        synchronized(lock) {
            if (!loaded) {
                cache = readFromPrefs()
                loaded = true
            }
        }
        return cache
    }

    private fun persist(entries: List<ClipboardEntry>) {
        synchronized(lock) {
            cache = entries
            loaded = true
            prefs.edit().putString(KEY_HISTORY, gson.toJson(entries)).apply()
        }
    }

    private fun readFromPrefs(): List<ClipboardEntry> {
        val json = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return try {
            gson.fromJson<List<ClipboardEntry>>(json, entryType) ?: emptyList()
        } catch (e: JsonSyntaxException) {
            DebugLog.e("ClipboardHistoryManager: Error parsing history: ${e.message}")
            emptyList()
        } catch (e: IllegalStateException) {
            DebugLog.e("ClipboardHistoryManager: Error reading history: ${e.message}")
            emptyList()
        }
    }

    private fun toItems(entries: List<ClipboardEntry>): List<HistoryItem> = entries.map {
        HistoryItem(id = it.id, text = it.text, timestamp = it.timestamp, pinned = it.isPinned)
    }

    private fun toEntries(items: List<HistoryItem>): List<ClipboardEntry> = items.map {
        ClipboardEntry(id = it.id, text = it.text, timestamp = it.timestamp, isPinned = it.pinned)
    }
}

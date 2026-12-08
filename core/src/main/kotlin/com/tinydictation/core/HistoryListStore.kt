package com.tinydictation.core

data class HistoryItem(
    val id: Long,
    val text: String,
    val timestamp: Long,
    val pinned: Boolean = false,
    val language: String = ""
)

object HistoryListStore {

    private val NEWEST_FIRST: Comparator<HistoryItem> =
        compareByDescending<HistoryItem> { it.timestamp }.thenByDescending { it.id }

    fun trimAndUpsert(
        existing: List<HistoryItem>,
        item: HistoryItem,
        maxEntries: Int,
        expireBefore: Long = Long.MIN_VALUE
    ): List<HistoryItem> {
        val normalized = item.copy(text = item.text.trim())
        if (normalized.text.isEmpty()) return existing

        val duplicate = existing.firstOrNull { it.text.trim() == normalized.text }
        val merged = normalized.copy(pinned = normalized.pinned || duplicate?.pinned == true)
        val kept = existing.filterNot { entry ->
            entry.text.trim() == merged.text || (entry.timestamp < expireBefore && !entry.pinned)
        }
        return enforceLimit(listOf(merged) + kept, maxEntries)
    }

    fun ordered(items: List<HistoryItem>): List<HistoryItem> {
        val pinned = items.filter { it.pinned }.sortedWith(NEWEST_FIRST)
        val unpinned = items.filterNot { it.pinned }.sortedWith(NEWEST_FIRST)
        return pinned + unpinned
    }

    fun togglePin(items: List<HistoryItem>, id: Long): List<HistoryItem> {
        val index = items.indexOfFirst { it.id == id }
        if (index < 0) return items
        val updated = items.toMutableList()
        val entry = items[index]
        updated[index] = entry.copy(pinned = !entry.pinned)
        return ordered(updated)
    }

    fun removeById(items: List<HistoryItem>, id: Long): List<HistoryItem> =
        items.filterNot { it.id == id }

    fun clearUnpinned(items: List<HistoryItem>): List<HistoryItem> = items.filter { it.pinned }

    fun search(items: List<HistoryItem>, query: String): List<HistoryItem> {
        if (query.isBlank()) return ordered(items)
        val needle = query.lowercase()
        return ordered(items.filter { it.text.lowercase().contains(needle) })
    }

    private fun enforceLimit(items: List<HistoryItem>, maxEntries: Int): List<HistoryItem> {
        val sorted = ordered(items)
        val kept = ArrayList<HistoryItem>(sorted.size)
        var unpinnedKept = 0
        for (entry in sorted) {
            if (entry.pinned) {
                kept.add(entry)
                continue
            }
            if (unpinnedKept < maxEntries) {
                kept.add(entry)
                unpinnedKept++
            }
        }
        return kept
    }
}

package com.tinydictation.core

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class HistoryListStoreTest {

    private fun item(id: Long, text: String, timestamp: Long = id, pinned: Boolean = false) =
        HistoryItem(id = id, text = text, timestamp = timestamp, pinned = pinned)

    @Test
    fun upsertTrimsBeforeDeduplicating() {
        val existing = listOf(item(1, "hello", 100))

        val result = HistoryListStore.trimAndUpsert(existing, item(2, "  hello  ", 200), maxEntries = 10)

        assertThat(result.map { it.text }).containsExactly("hello")
        assertThat(result.first().timestamp).isEqualTo(200)
        assertThat(result.first().pinned).isFalse()
    }

    @Test
    fun upsertKeepsPinnedStateOfReplacedEntry() {
        val existing = listOf(item(1, "hello", 100, pinned = true))

        val result = HistoryListStore.trimAndUpsert(existing, item(2, "hello ", 200), maxEntries = 10)

        assertThat(result).hasSize(1)
        assertThat(result.first().pinned).isTrue()
    }

    @Test
    fun upsertIgnoresBlankText() {
        val existing = listOf(item(1, "hello", 100))

        assertThat(HistoryListStore.trimAndUpsert(existing, item(2, "   ", 200), maxEntries = 10))
            .isEqualTo(existing)
    }

    @Test
    fun upsertExpiresOldEntriesButKeepsPinnedOnes() {
        val existing = listOf(
            item(1, "pinned", 10, pinned = true),
            item(2, "stale", 20),
            item(3, "fresh", 900)
        )

        val result = HistoryListStore.trimAndUpsert(
            existing,
            item(4, "newest", 1000),
            maxEntries = 10,
            expireBefore = 500
        )

        assertThat(result.map { it.text }).containsExactly("pinned", "newest", "fresh").inOrder()
    }

    @Test
    fun upsertEvictsOldestUnpinnedButKeepsEveryPinnedEntry() {
        val existing = (1L..5L).map { item(it, "entry$it", it) }
            .map { if (it.id == 1L || it.id == 2L) it.copy(pinned = true) else it }

        val result = HistoryListStore.trimAndUpsert(existing, item(6, "entry6", 6), maxEntries = 2)

        assertThat(result.count { it.pinned }).isEqualTo(2)
        assertThat(result.map { it.text }).containsExactly("entry2", "entry1", "entry6", "entry5").inOrder()
    }

    @Test
    fun orderedPutsPinnedFirstThenNewest() {
        val items = listOf(
            item(1, "old", 10),
            item(2, "pinned-old", 20, pinned = true),
            item(3, "new", 30),
            item(4, "pinned-new", 40, pinned = true)
        )

        assertThat(HistoryListStore.ordered(items).map { it.id }).containsExactly(4L, 2L, 3L, 1L).inOrder()
    }

    @Test
    fun togglePinFlipsOneEntryAndReorders() {
        val items = listOf(item(1, "first", 10), item(2, "second", 20))

        val pinned = HistoryListStore.togglePin(items, 1)
        assertThat(pinned.first().id).isEqualTo(1L)
        assertThat(pinned.first().pinned).isTrue()

        val unpinned = HistoryListStore.togglePin(pinned, 1)
        assertThat(unpinned.first().id).isEqualTo(2L)
        assertThat(unpinned.none { it.pinned }).isTrue()
    }

    @Test
    fun togglePinUnknownIdLeavesListUntouched() {
        val items = listOf(item(1, "first", 10))

        assertThat(HistoryListStore.togglePin(items, 99)).isEqualTo(items)
    }

    @Test
    fun removeByIdDropsOnlyTheMatchingEntry() {
        val items = listOf(item(1, "first", 10), item(2, "second", 20))

        assertThat(HistoryListStore.removeById(items, 1).map { it.id }).containsExactly(2L)
        assertThat(HistoryListStore.removeById(items, 99)).isEqualTo(items)
    }

    @Test
    fun clearUnpinnedKeepsPinnedEntries() {
        val items = listOf(
            item(1, "first", 10),
            item(2, "second", 20, pinned = true),
            item(3, "third", 30)
        )

        assertThat(HistoryListStore.clearUnpinned(items).map { it.id }).containsExactly(2L)
    }

    @Test
    fun searchMatchesCaseInsensitivelyAndBlankReturnsEverything() {
        val items = listOf(
            item(1, "Buy Milk", 10),
            item(2, "buy bread", 20),
            item(3, "call mum", 30)
        )

        assertThat(HistoryListStore.search(items, "BUY").map { it.id }).containsExactly(2L, 1L).inOrder()
        assertThat(HistoryListStore.search(items, "  ")).hasSize(3)
        assertThat(HistoryListStore.search(items, "zzz")).isEmpty()
    }
}

package com.tinydictation.core

private const val INDEX_ABC = 0
private const val INDEX_NUMPAD = 1
private const val INDEX_AGENT = 2
private const val INDEX_SHELL = 3
private const val INDEX_SNIPPETS = 4
private const val INDEX_CLIPBOARD = 5
private const val INDEX_HISTORY = 6

enum class PanelTab(val index: Int) {
    ABC(INDEX_ABC),
    NUMPAD(INDEX_NUMPAD),
    AGENT(INDEX_AGENT),
    SHELL(INDEX_SHELL),
    SNIPPETS(INDEX_SNIPPETS),
    CLIPBOARD(INDEX_CLIPBOARD),
    HISTORY(INDEX_HISTORY);

    companion object {
        fun fromIndex(index: Int): PanelTab {
            return entries.firstOrNull { it.index == index } ?: ABC
        }
    }
}

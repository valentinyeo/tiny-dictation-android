package com.tinydictation.core

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class PanelTabTest {

    @Test
    fun tabIndicesMatchLayoutOrder() {
        assertThat(PanelTab.ABC.index).isEqualTo(0)
        assertThat(PanelTab.NUMPAD.index).isEqualTo(1)
        assertThat(PanelTab.AGENT.index).isEqualTo(2)
        assertThat(PanelTab.SHELL.index).isEqualTo(3)
        assertThat(PanelTab.SNIPPETS.index).isEqualTo(4)
        assertThat(PanelTab.CLIPBOARD.index).isEqualTo(5)
        assertThat(PanelTab.HISTORY.index).isEqualTo(6)
        assertThat(PanelTab.entries).hasSize(7)
    }

    @Test
    fun fromIndexResolvesEveryKnownTab() {
        for (tab in PanelTab.entries) {
            assertThat(PanelTab.fromIndex(tab.index)).isEqualTo(tab)
        }
    }

    @Test
    fun fromIndexFallsBackToAbcForOutOfRangeValues() {
        assertThat(PanelTab.fromIndex(-1)).isEqualTo(PanelTab.ABC)
        assertThat(PanelTab.fromIndex(7)).isEqualTo(PanelTab.ABC)
        assertThat(PanelTab.fromIndex(99)).isEqualTo(PanelTab.ABC)
    }
}

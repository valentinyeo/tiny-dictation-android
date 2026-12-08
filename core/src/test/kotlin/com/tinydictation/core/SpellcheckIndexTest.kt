package com.tinydictation.core

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class SpellcheckIndexTest {

    private fun index(): SpellcheckIndex = SpellcheckIndex.parse(
        sequenceOf(
            "hello\t5",
            "helo\t10",
            "help\t20",
            "helper\t30",
            "world\t1",
            "word\t2",
            "note\t4",
            "book\t3",
            "the\t1"
        )
    )

    @Test
    fun prefixCompletionsRankByFrequencyWithinPrefix() {
        val index = index()

        assertThat(index.prefixCompletions("hel", 2)).containsExactly("hello", "helo").inOrder()
        assertThat(index.prefixCompletions("hel", 10))
            .containsExactly("hello", "helo", "help", "helper")
            .inOrder()
        assertThat(index.prefixCompletions("wor", 1)).containsExactly("world")
    }

    @Test
    fun prefixCompletionsIgnoreCaseAndEmptyInputs() {
        val index = index()

        assertThat(index.prefixCompletions("HEL", 1)).containsExactly("hello")
        assertThat(index.prefixCompletions("", 5)).isEmpty()
        assertThat(index.prefixCompletions("zzz", 5)).isEmpty()
        assertThat(index.prefixCompletions("hel", 0)).isEmpty()
    }

    @Test
    fun qwertyNeighbourTypoIsCorrectedCheaply() {
        val index = index()

        assertThat(weightedLevenshtein("wprld", "world")).isEqualTo(0.5f)
        assertThat(weightedLevenshtein("world", "world")).isEqualTo(0f)
        assertThat(weightedLevenshtein("", "abc")).isEqualTo(3f)
        assertThat(weightedLevenshtein("abc", "")).isEqualTo(3f)
        assertThat(index.spellCorrections("wprld", 1)).containsExactly("world")
    }

    @Test
    fun spellCorrectionsRankByDistanceThenFrequency() {
        val index = SpellcheckIndex.parse(
            sequenceOf("the\t1", "hen\t900", "thee\t400", "unrelated\t1")
        )

        assertThat(index.spellCorrections("thx", 3)).containsExactly("the", "thee").inOrder()
        assertThat(index.spellCorrections("thx", 1)).containsExactly("the")
    }

    @Test
    fun spellCorrectionsRejectUnknownAndTooShortWords() {
        val index = index()

        assertThat(index.spellCorrections("qqqqqq", 3)).isEmpty()
        assertThat(index.spellCorrections("q", 3)).isEmpty()
        assertThat(index.spellCorrections("", 3)).isEmpty()
        assertThat(index.spellCorrections("wprld", 0)).isEmpty()
    }

    @Test
    fun missingSpaceSplitFindsBestKnownPair() {
        val index = index()

        assertThat(index.tryWordSplit("notebook")).isEqualTo("note book")
        assertThat(index.tryWordSplit("NoteBook")).isEqualTo("note book")
        assertThat(index.tryWordSplit("zzz")).isNull()
        assertThat(index.tryWordSplit("ab")).isNull()
    }

    @Test
    fun parseReadsTabAndSpaceSeparatedRanks() {
        val index = SpellcheckIndex.parse(
            sequenceOf("Hello\t3", "World 7", "   ", "UNRANKEDWORD", "\t\n")
        )

        assertThat(index.size).isEqualTo(3)
        assertThat(index.isKnownWord("hello")).isTrue()
        assertThat(index.isKnownWord("HELLO")).isTrue()
        assertThat(index.isKnownWord("missing")).isFalse()
        assertThat(index.frequency("world")).isEqualTo(7)
        assertThat(index.frequency("unrankedword")).isEqualTo(99999)
        assertThat(index.frequency("missing")).isEqualTo(99999)
    }
}

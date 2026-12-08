package com.tinydictation.core

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class CloudTranscriptFilterTest {

    @Test
    fun preservesUrlsAndDomainsUnchanged() {
        assertThat(CloudTranscriptFilter.filter("https://example.com")).isEqualTo("https://example.com")
        assertThat(CloudTranscriptFilter.filter("Visit www.cohere.com today"))
            .isEqualTo("Visit www.cohere.com today")
        assertThat(CloudTranscriptFilter.filter("Check http://docs.example.org/guide"))
            .isEqualTo("Check http://docs.example.org/guide")
    }

    @Test
    fun preservesNormalSpokenWordsPreviouslyStrippedAsHallucinations() {
        assertThat(CloudTranscriptFilter.filter("Enjoy the silence.")).isEqualTo("Enjoy the silence.")
        assertThat(CloudTranscriptFilter.filter("Please leave a comment below"))
            .isEqualTo("Please leave a comment below")
        assertThat(CloudTranscriptFilter.filter("Check out my latest commit"))
            .isEqualTo("Check out my latest commit")
        assertThat(CloudTranscriptFilter.filter("We were speaking in German"))
            .isEqualTo("We were speaking in German")
    }

    @Test
    fun stripsBracketedAndParenthesizedSoundDescriptions() {
        assertThat(CloudTranscriptFilter.filter("[music]")).isNull()
        assertThat(CloudTranscriptFilter.filter("[applause]")).isNull()
        assertThat(CloudTranscriptFilter.filter("[laughter]")).isNull()
        assertThat(CloudTranscriptFilter.filter("[silence]")).isNull()
        assertThat(CloudTranscriptFilter.filter("(applause)")).isNull()
        assertThat(CloudTranscriptFilter.filter("Hello [music] world")).isEqualTo("Hello world")
        assertThat(CloudTranscriptFilter.filter("(laughter) That was great [applause]"))
            .isEqualTo("That was great")
    }

    @Test
    fun collapsesThreeOrMoreRepeatedWordStuttersWithoutBreakingTwoWordRepeats() {
        assertThat(CloudTranscriptFilter.filter("the the the cat")).isEqualTo("the cat")
        assertThat(CloudTranscriptFilter.filter("No no no no way")).isEqualTo("No way")
        assertThat(CloudTranscriptFilter.filter("I had had enough")).isEqualTo("I had had enough")
    }

    @Test
    fun returnsNullForBlankOrPunctuationOnlyText() {
        assertThat(CloudTranscriptFilter.filter("")).isNull()
        assertThat(CloudTranscriptFilter.filter("   ")).isNull()
        assertThat(CloudTranscriptFilter.filter("...")).isNull()
        assertThat(CloudTranscriptFilter.filter("[music] ... [silence]")).isNull()
    }
}

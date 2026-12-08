package com.tinydictation.core

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class VoiceCommandMatcherTest {

    @Test
    fun exactCommandsMatchCaseInsensitivelyWithOptionalPunctuation() {
        assertThat(VoiceCommandMatcher.match("scratch that")).isEqualTo(VoiceCommandAction.ClearAll)
        assertThat(VoiceCommandMatcher.match("Delete That.")).isEqualTo(VoiceCommandAction.ClearAll)
        assertThat(VoiceCommandMatcher.match("  CLEAR THAT!  ")).isEqualTo(VoiceCommandAction.ClearAll)
        assertThat(VoiceCommandMatcher.match("undo that")).isEqualTo(VoiceCommandAction.DeleteLastWord)
        assertThat(VoiceCommandMatcher.match("delete last word?")).isEqualTo(VoiceCommandAction.DeleteLastWord)
        assertThat(VoiceCommandMatcher.match("backspace")).isEqualTo(VoiceCommandAction.Backspace)
        assertThat(VoiceCommandMatcher.match("delete.")).isEqualTo(VoiceCommandAction.Backspace)
        assertThat(VoiceCommandMatcher.match("select all")).isEqualTo(VoiceCommandAction.SelectAll)
        assertThat(VoiceCommandMatcher.match("Select Everything:")).isEqualTo(VoiceCommandAction.SelectAll)
    }

    @Test
    fun insertTextCommandsReturnExpectedSymbols() {
        assertThat(VoiceCommandMatcher.match("semicolon")).isEqualTo(VoiceCommandAction.InsertText(";"))
        assertThat(VoiceCommandMatcher.match("semi colon.")).isEqualTo(VoiceCommandAction.InsertText(";"))
        assertThat(VoiceCommandMatcher.match("space")).isEqualTo(VoiceCommandAction.InsertText(" "))
        assertThat(VoiceCommandMatcher.match("tab")).isEqualTo(VoiceCommandAction.InsertText("\t"))
        assertThat(VoiceCommandMatcher.match("open paren")).isEqualTo(VoiceCommandAction.InsertText("("))
        assertThat(VoiceCommandMatcher.match("close brace")).isEqualTo(VoiceCommandAction.InsertText("}"))
        assertThat(VoiceCommandMatcher.match("at sign")).isEqualTo(VoiceCommandAction.InsertText("@"))
        assertThat(VoiceCommandMatcher.match("hashtag")).isEqualTo(VoiceCommandAction.InsertText("#"))
    }

    @Test
    fun normalSentencesEndingInCommandWordsAreNotMatched() {
        assertThat(VoiceCommandMatcher.match("I need more space")).isNull()
        assertThat(VoiceCommandMatcher.match("I need more space.")).isNull()
        assertThat(VoiceCommandMatcher.match("don't delete that")).isNull()
        assertThat(VoiceCommandMatcher.match("please do not delete")).isNull()
        assertThat(VoiceCommandMatcher.match("okay semicolon")).isNull()
        assertThat(VoiceCommandMatcher.match("look at that star")).isNull()
        assertThat(VoiceCommandMatcher.match("open the next tab")).isNull()
    }

    @Test
    fun blankAndUnknownUtterancesReturnNull() {
        assertThat(VoiceCommandMatcher.match("")).isNull()
        assertThat(VoiceCommandMatcher.match("   ")).isNull()
        assertThat(VoiceCommandMatcher.match("...")).isNull()
        assertThat(VoiceCommandMatcher.match("hello world")).isNull()
        assertThat(VoiceCommandMatcher.match("scratch")).isNull()
    }
}

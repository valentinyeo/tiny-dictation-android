package com.tinydictation.core

sealed interface VoiceCommandAction {
    data object ClearAll : VoiceCommandAction
    data object DeleteLastWord : VoiceCommandAction
    data object Backspace : VoiceCommandAction
    data class InsertText(val text: String) : VoiceCommandAction
    data object SelectAll : VoiceCommandAction
}

object VoiceCommandMatcher {

    private const val TRAILING_PUNCTUATION = ".,!?;:"

    private val PHRASE_MAP: Map<String, VoiceCommandAction> = mapOf(
        "scratch that" to VoiceCommandAction.ClearAll,
        "delete that" to VoiceCommandAction.ClearAll,
        "clear that" to VoiceCommandAction.ClearAll,
        "undo that" to VoiceCommandAction.DeleteLastWord,
        "delete last word" to VoiceCommandAction.DeleteLastWord,
        "scratch word" to VoiceCommandAction.DeleteLastWord,
        "delete" to VoiceCommandAction.Backspace,
        "backspace" to VoiceCommandAction.Backspace,
        "tab" to VoiceCommandAction.InsertText("\t"),
        "insert tab" to VoiceCommandAction.InsertText("\t"),
        "space" to VoiceCommandAction.InsertText(" "),
        "insert space" to VoiceCommandAction.InsertText(" "),
        "semicolon" to VoiceCommandAction.InsertText(";"),
        "semi colon" to VoiceCommandAction.InsertText(";"),
        "hyphen" to VoiceCommandAction.InsertText("-"),
        "dash" to VoiceCommandAction.InsertText("-"),
        "underscore" to VoiceCommandAction.InsertText("_"),
        "at sign" to VoiceCommandAction.InsertText("@"),
        "at symbol" to VoiceCommandAction.InsertText("@"),
        "hashtag" to VoiceCommandAction.InsertText("#"),
        "hash" to VoiceCommandAction.InsertText("#"),
        "pound sign" to VoiceCommandAction.InsertText("#"),
        "ampersand" to VoiceCommandAction.InsertText("&"),
        "and sign" to VoiceCommandAction.InsertText("&"),
        "asterisk" to VoiceCommandAction.InsertText("*"),
        "star" to VoiceCommandAction.InsertText("*"),
        "open quote" to VoiceCommandAction.InsertText("\""),
        "open quotes" to VoiceCommandAction.InsertText("\""),
        "begin quote" to VoiceCommandAction.InsertText("\""),
        "close quote" to VoiceCommandAction.InsertText("\""),
        "close quotes" to VoiceCommandAction.InsertText("\""),
        "end quote" to VoiceCommandAction.InsertText("\""),
        "single quote" to VoiceCommandAction.InsertText("'"),
        "apostrophe" to VoiceCommandAction.InsertText("'"),
        "open paren" to VoiceCommandAction.InsertText("("),
        "open parenthesis" to VoiceCommandAction.InsertText("("),
        "left paren" to VoiceCommandAction.InsertText("("),
        "close paren" to VoiceCommandAction.InsertText(")"),
        "close parenthesis" to VoiceCommandAction.InsertText(")"),
        "right paren" to VoiceCommandAction.InsertText(")"),
        "open bracket" to VoiceCommandAction.InsertText("["),
        "left bracket" to VoiceCommandAction.InsertText("["),
        "close bracket" to VoiceCommandAction.InsertText("]"),
        "right bracket" to VoiceCommandAction.InsertText("]"),
        "open brace" to VoiceCommandAction.InsertText("{"),
        "left brace" to VoiceCommandAction.InsertText("{"),
        "open curly" to VoiceCommandAction.InsertText("{"),
        "close brace" to VoiceCommandAction.InsertText("}"),
        "right brace" to VoiceCommandAction.InsertText("}"),
        "close curly" to VoiceCommandAction.InsertText("}"),
        "select all" to VoiceCommandAction.SelectAll,
        "select everything" to VoiceCommandAction.SelectAll
    )

    fun match(text: String): VoiceCommandAction? {
        val normalized = text
            .trim()
            .lowercase()
            .trimEnd { it in TRAILING_PUNCTUATION }
            .trim()
        return PHRASE_MAP[normalized]
    }
}

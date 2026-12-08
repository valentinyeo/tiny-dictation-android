package com.tinydictation.android.commands

import android.view.inputmethod.InputConnection
import com.tinydictation.android.util.DebugLog
import com.tinydictation.core.VoiceCommandAction
import com.tinydictation.core.VoiceCommandMatcher

object VoiceCommandProcessor {

    private const val MAX_EDITOR_READ_CHARS = 100_000

    sealed class CommandResult {
        data class NotACommand(val text: String) : CommandResult()

        object Executed : CommandResult()

        data class Failed(val reason: String) : CommandResult()
    }

    fun process(
        text: String,
        inputConnection: InputConnection?,
        sendKeyEvents: (Int) -> Unit
    ): CommandResult {
        if (inputConnection == null) {
            return CommandResult.Failed("No input connection")
        }

        val action = VoiceCommandMatcher.match(text) ?: return CommandResult.NotACommand(text)
        DebugLog.i("VoiceCommandProcessor: Executing command for", "'${text.trim()}'")

        val success = executeAction(action, inputConnection)
        return if (success) {
            CommandResult.Executed
        } else {
            CommandResult.Failed("Command execution failed")
        }
    }

    private fun executeAction(action: VoiceCommandAction, ic: InputConnection): Boolean {
        return when (action) {
            VoiceCommandAction.ClearAll -> selectAllAndDelete(ic)
            VoiceCommandAction.DeleteLastWord -> deleteLastWord(ic)
            VoiceCommandAction.Backspace -> {
                ic.deleteSurroundingText(1, 0)
                true
            }
            is VoiceCommandAction.InsertText -> {
                ic.commitText(action.text, 1)
                true
            }
            VoiceCommandAction.SelectAll -> selectAll(ic)
        }
    }

    private fun selectAllAndDelete(ic: InputConnection): Boolean {
        ic.performContextMenuAction(android.R.id.selectAll)
        ic.commitText("", 1)
        DebugLog.i("VoiceCommandProcessor: Select all + delete via context menu action")
        return true
    }

    private fun deleteLastWord(ic: InputConnection): Boolean {
        val textBefore = ic.getTextBeforeCursor(100, 0)
        if (textBefore.isNullOrEmpty()) {
            return true
        }

        var endIndex = textBefore.length
        while (endIndex > 0 && textBefore[endIndex - 1] == ' ') {
            endIndex--
        }
        var startIndex = endIndex
        while (startIndex > 0 && textBefore[startIndex - 1] != ' ') {
            startIndex--
        }

        val charsToDelete = textBefore.length - startIndex
        if (charsToDelete > 0) {
            ic.deleteSurroundingText(charsToDelete, 0)
            DebugLog.i("VoiceCommandProcessor: Deleted last word ($charsToDelete chars)")
        }
        return true
    }

    private fun selectAll(ic: InputConnection): Boolean {
        val before = ic.getTextBeforeCursor(MAX_EDITOR_READ_CHARS, 0) ?: ""
        val after = ic.getTextAfterCursor(MAX_EDITOR_READ_CHARS, 0) ?: ""
        val totalLength = before.length + after.length
        ic.setSelection(0, totalLength)
        DebugLog.i("VoiceCommandProcessor: Selected all ($totalLength chars)")
        return true
    }
}

package com.tinydictation.android.service.keyboard

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.tinydictation.android.ai.TextImprover
import com.tinydictation.android.util.DebugLog
import com.tinydictation.android.util.PreferenceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class AutoFixRunner(
    private val context: Context,
    private val serviceScope: CoroutineScope,
    private val textImprover: TextImprover,
    private val host: KeyboardHost
) {

    companion object {
        private const val CONTEXT_CHARS = 500
        private const val MIN_SENTENCE_LENGTH = 5
        private const val UNDO_TIMEOUT_MS = 10_000L
    }

    private val handler = Handler(Looper.getMainLooper())
    private var job: Job? = null
    private var originalText: String? = null
    private var replacementText: String? = null

    var isRunning: Boolean = false
        private set

    fun trigger(
        onShowProgress: () -> Unit,
        onShowUndo: () -> Unit,
        onClear: () -> Unit
    ) {
        if (!PreferenceManager(context).hasAnthropicApiKey()) return
        val sentence = extractLastSentence() ?: return

        isRunning = true
        originalText = sentence
        onShowProgress()

        job?.cancel()
        job = serviceScope.launch {
            try {
                val improved = if (host.allowsCloudText()) textImprover.improve(sentence).getOrNull() else null
                val changed = improved != null && improved != sentence && improved.isNotBlank()
                if (host.allowsCloudText() && changed && improved != null) {
                    applyResult(sentence, improved, onShowUndo, onClear)
                } else {
                    clearInternal()
                    onClear()
                    DebugLog.d("DictationKeyboardService: Auto-fix: no changes needed")
                }
            } catch (e: CancellationException) {
                clearInternal()
                onClear()
                throw e
            } catch (e: IllegalStateException) {
                DebugLog.e("DictationKeyboardService: Auto-fix failed:", "${e.message}")
                clearInternal()
                onClear()
            } catch (e: SecurityException) {
                DebugLog.e("DictationKeyboardService: Auto-fix failed:", "${e.message}")
                clearInternal()
                onClear()
            }
            isRunning = false
        }
    }

    fun undo(onClear: () -> Unit) {
        val original = originalText
        val replacement = replacementText
        val ic = host.inputConnection()
        if (original == null || replacement == null || ic == null) return

        ic.beginBatchEdit()
        ic.deleteSurroundingText(replacement.length, 0)
        ic.commitText(original, 1)
        ic.endBatchEdit()
        DebugLog.i("DictationKeyboardService: Auto-fix undone")
        clearInternal()
        onClear()
    }

    fun clear() {
        job?.cancel()
        job = null
        clearInternal()
    }

    private fun clearInternal() {
        isRunning = false
        originalText = null
        replacementText = null
        handler.removeCallbacksAndMessages(null)
    }

    private fun extractLastSentence(): String? {
        val textBefore = host.inputConnection()?.let { ic ->
            host.readEditorText { ic.getTextBeforeCursor(CONTEXT_CHARS, 0)?.toString() }
        }
        val trimmed = textBefore
            ?.takeIf { it.isNotBlank() && it.length >= MIN_SENTENCE_LENGTH }
            ?.trimEnd()
        var sentenceStart = 0
        if (trimmed != null) {
            for (i in trimmed.length - 2 downTo 0) {
                if (trimmed[i] == '.' || trimmed[i] == '!' || trimmed[i] == '?') {
                    sentenceStart = i + 1
                    break
                }
            }
        }
        return trimmed?.substring(sentenceStart)?.trim()?.takeIf { it.length >= MIN_SENTENCE_LENGTH }
    }

    private fun applyResult(
        sentence: String,
        improved: String,
        onShowUndo: () -> Unit,
        onClear: () -> Unit
    ) {
        val currentIc = host.inputConnection()
        val currentText = currentIc?.let {
            host.readEditorText { it.getTextBeforeCursor(CONTEXT_CHARS, 0)?.toString() ?: "" }
        }
        val sentencePos = currentText?.lastIndexOf(sentence) ?: -1

        if (currentIc == null || currentText == null || sentencePos < 0) {
            if (currentIc != null && currentText != null) {
                DebugLog.w("DictationKeyboardService: Auto-fix: original sentence not found, skipping")
            }
            clearInternal()
            onClear()
            return
        }

        val capitalized = improved.replaceFirstChar { it.uppercase() }
        val charsToDelete = currentText.length - sentencePos
        val textAfterSentence = currentText.substring(sentencePos + sentence.length)
        val improvedWithSpace = "$capitalized "

        currentIc.beginBatchEdit()
        currentIc.deleteSurroundingText(charsToDelete, 0)
        currentIc.commitText(improvedWithSpace + textAfterSentence, 1)
        currentIc.endBatchEdit()

        replacementText = improvedWithSpace
        onShowUndo()
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            clearInternal()
            onClear()
        }, UNDO_TIMEOUT_MS)
        DebugLog.i("DictationKeyboardService: Auto-fix applied:", "'$sentence' → '$capitalized'")
    }
}

package com.tinydictation.android.service.keyboard

import android.content.Context
import android.util.Log
import android.view.KeyEvent
import android.view.inputmethod.InputConnection
import android.widget.ImageView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.tinydictation.android.R
import com.tinydictation.android.ai.TextImprover
import com.tinydictation.android.util.DebugLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class FieldImproveRunner(
    private val context: Context,
    private val serviceScope: CoroutineScope,
    private val textImprover: TextImprover,
    private val host: KeyboardHost
) {

    companion object {
        private const val TAG = "TinyDictation"
        private const val MAX_EDITOR_READ_CHARS = 100_000
        private const val LOG_PREVIEW_CHARS = 50
        private const val PERCENT_SCALE = 100
    }

    private data class ImproveRequest(
        val capturedIc: InputConnection,
        val capturedPackage: String?,
        val capturedFieldId: Int?,
        val textToImprove: String,
        val originalLength: Int,
        val useBuffer: Boolean
    )

    private var improveIcon: ImageView? = null
    private var improveJob: Job? = null
    private var isImproving = false

    fun bindIcon(icon: ImageView?) {
        improveIcon = icon
    }

    fun improveText() {
        if (!host.allowsCloudText()) return
        DebugLog.i("DictationKeyboardService: Improve button pressed")
        val request = buildRequest() ?: return

        Log.i(TAG, "DictationKeyboardService: Improving text (${request.textToImprove.length} chars)")
        DebugLog.i(
            "DictationKeyboardService: Starting text improvement for " +
                "${request.textToImprove.length} chars (useBuffer=${request.useBuffer})"
        )

        isImproving = true
        improveIcon?.setColorFilter(ContextCompat.getColor(context, R.color.bubble_recording))
        Toast.makeText(context, "Improving text...", Toast.LENGTH_SHORT).show()

        improveJob?.cancel()
        improveJob = serviceScope.launch { executeImprove(request) }
    }

    fun cancel() {
        improveJob?.cancel()
        improveJob = null
    }

    private fun buildRequest(): ImproveRequest? {
        var result: ImproveRequest? = null
        if (isImproving) {
            DebugLog.w("DictationKeyboardService: Text improvement already in progress")
            Toast.makeText(context, "Already improving...", Toast.LENGTH_SHORT).show()
        } else {
            val ic = host.inputConnection()
            if (ic == null) {
                DebugLog.e("DictationKeyboardService: No input connection for text improvement")
                Toast.makeText(context, "No text field selected", Toast.LENGTH_SHORT).show()
            } else {
                result = buildRequestFromConnection(ic)
            }
        }
        return result
    }

    private fun buildRequestFromConnection(ic: InputConnection): ImproveRequest? {
        val before = host.readEditorText { ic.getTextBeforeCursor(MAX_EDITOR_READ_CHARS, 0)?.toString() ?: "" }
        val after = host.readEditorText { ic.getTextAfterCursor(MAX_EDITOR_READ_CHARS, 0)?.toString() ?: "" }
        if (before == null || after == null) return null

        DebugLog.d(
            "DictationKeyboardService: Improve -",
            "before='${before.take(LOG_PREVIEW_CHARS)}' (${before.length}), " +
                "after='${after.take(LOG_PREVIEW_CHARS)}' (${after.length})"
        )

        var fullText = "$before$after"
        var useBuffer = false
        val bufferText = host.internalBufferText()
        if (fullText.isBlank() && bufferText.isNotEmpty()) {
            fullText = bufferText
            useBuffer = true
            DebugLog.i("DictationKeyboardService: Using internal buffer for improve (${fullText.length} chars)")
        }

        return if (fullText.isBlank()) {
            DebugLog.w("DictationKeyboardService: No text to improve (buffer also empty)")
            Toast.makeText(context, "No text to improve", Toast.LENGTH_SHORT).show()
            null
        } else {
            val editor = host.editorInfo()
            ImproveRequest(
                capturedIc = ic,
                capturedPackage = editor?.packageName,
                capturedFieldId = editor?.fieldId,
                textToImprove = fullText,
                originalLength = if (useBuffer) fullText.length else before.length + after.length,
                useBuffer = useBuffer
            )
        }
    }

    private suspend fun executeImprove(request: ImproveRequest) {
        try {
            if (!host.allowsCloudText()) return
            val result = textImprover.improve(request.textToImprove)
            val liveEditor = host.editorInfo()
            val editorChanged = host.inputConnection() !== request.capturedIc ||
                liveEditor?.packageName != request.capturedPackage ||
                liveEditor?.fieldId != request.capturedFieldId

            if (!host.allowsCloudText() || editorChanged) {
                if (editorChanged) {
                    DebugLog.w("DictationKeyboardService: Editor changed during improve, aborting write")
                }
            } else if (result.isSuccess) {
                applyImprovedText(request, result.getOrNull() ?: request.textToImprove)
            } else {
                val error = result.exceptionOrNull()?.message ?: "Unknown error"
                DebugLog.e("DictationKeyboardService: Text improvement failed -", error)
                Toast.makeText(context, "Failed: $error", Toast.LENGTH_LONG).show()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalStateException) {
            DebugLog.e("DictationKeyboardService: Text improvement exception -", "${e.message}")
            Toast.makeText(context, "Error: ${e.message}", Toast.LENGTH_LONG).show()
        } catch (e: SecurityException) {
            DebugLog.e("DictationKeyboardService: Text improvement exception -", "${e.message}")
            Toast.makeText(context, "Error: ${e.message}", Toast.LENGTH_LONG).show()
        } finally {
            isImproving = false
            improveIcon?.setColorFilter(ContextCompat.getColor(context, R.color.keyboard_key_text))
        }
    }

    private fun applyImprovedText(request: ImproveRequest, improvedText: String) {
        if (request.useBuffer) {
            DebugLog.d("DictationKeyboardService: Using backspace method for replacement")
            repeat(request.originalLength) { host.sendKeyEvent(KeyEvent.KEYCODE_DEL) }
            request.capturedIc.commitText(improvedText, 1)
            host.replaceInternalBuffer(improvedText)
        } else {
            request.capturedIc.beginBatchEdit()
            try {
                request.capturedIc.setSelection(0, request.originalLength)
                request.capturedIc.commitText(improvedText, 1)
            } finally {
                request.capturedIc.endBatchEdit()
            }
        }

        val savedChars = request.textToImprove.length - improvedText.length
        val savedPercent = if (request.textToImprove.isNotEmpty()) {
            savedChars * PERCENT_SCALE / request.textToImprove.length
        } else {
            0
        }
        DebugLog.i(
            "DictationKeyboardService: Text improved! ${request.textToImprove.length} -> " +
                "${improvedText.length} chars (saved $savedPercent%)"
        )
        val message = if (savedChars > 0) {
            "Improved! Saved $savedChars chars ($savedPercent%)"
        } else {
            "Text improved!"
        }
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
}

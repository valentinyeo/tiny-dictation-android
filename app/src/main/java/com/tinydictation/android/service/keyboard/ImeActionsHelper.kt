package com.tinydictation.android.service.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import android.view.View
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.tinydictation.android.util.DebugLog

class ImeActionsHelper(private val context: Context) {

    companion object {
        private const val TAG = "TinyDictation"
        private const val WORD_DELETE_LOOKBACK_CHARS = 50
        private const val ERROR_PADDING_PX = 16
        private const val ERROR_TEXT_SIZE_SP = 12f
    }

    private var wakeLock: PowerManager.WakeLock? = null
    var isScreenAwake: Boolean = false
        private set

    fun toggleScreenAwake(): Boolean {
        isScreenAwake = !isScreenAwake
        if (isScreenAwake) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = pm?.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                "TinyDictation::ScreenAwake"
            )
            wakeLock?.acquire()
            DebugLog.i("DictationKeyboardService: Screen awake ON")
        } else {
            releaseWakeLock()
            DebugLog.i("DictationKeyboardService: Screen awake OFF")
        }
        return isScreenAwake
    }

    fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        isScreenAwake = false
    }

    fun deleteWordBeforeCursor(ic: InputConnection?) {
        val textBefore = ic?.getTextBeforeCursor(WORD_DELETE_LOOKBACK_CHARS, 0)
        if (ic == null || textBefore.isNullOrEmpty()) return

        var endIndex = textBefore.length
        while (endIndex > 0 && textBefore[endIndex - 1] == ' ') endIndex--
        var startIndex = endIndex
        while (startIndex > 0 && textBefore[startIndex - 1] != ' ') startIndex--

        val charsToDelete = textBefore.length - startIndex
        if (charsToDelete > 0) {
            ic.deleteSurroundingText(charsToDelete, 0)
            DebugLog.d("DictationKeyboardService: Deleted $charsToDelete chars (word)")
        }
    }

    fun switchToPreviousKeyboard(token: IBinder?) {
        Log.i(TAG, "DictationKeyboardService: Switching to previous keyboard")
        DebugLog.i("DictationKeyboardService: Switching to previous keyboard")
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            DebugLog.d("DictationKeyboardService: Window token present: ${token != null}")
            if (imm != null && token != null) {
                var switched = imm.switchToLastInputMethod(token)
                DebugLog.d("DictationKeyboardService: switchToLastInputMethod result: $switched")
                if (!switched) {
                    switched = imm.switchToNextInputMethod(token, false)
                    DebugLog.d("DictationKeyboardService: switchToNextInputMethod result: $switched")
                }
                if (switched) {
                    Log.i(TAG, "Successfully switched keyboard")
                    DebugLog.i("DictationKeyboardService: Switched to another keyboard")
                } else {
                    Log.w(TAG, "Both switch methods returned false, showing picker")
                    DebugLog.w("DictationKeyboardService: Switch failed, showing picker")
                    showInputMethodPicker()
                }
            } else {
                Log.w(TAG, "No window token, showing picker")
                DebugLog.w("DictationKeyboardService: No window token, showing picker")
                showInputMethodPicker()
            }
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Error switching keyboard", e)
            DebugLog.e("DictationKeyboardService: Error switching keyboard - ${e.message}")
            showInputMethodPicker()
        } catch (e: SecurityException) {
            Log.e(TAG, "Error switching keyboard", e)
            DebugLog.e("DictationKeyboardService: Error switching keyboard - ${e.message}")
            showInputMethodPicker()
        }
    }

    fun buildErrorFallbackView(error: Throwable): View {
        Log.e(TAG, "Error creating keyboard view", error)
        val errorDetails = "Error: ${error.message}\n\n${error.stackTraceToString()}"
        DebugLog.e("DictationKeyboardService: Error creating view - ${error.message}\n${error.stackTraceToString()}")

        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ERROR_PADDING_PX, ERROR_PADDING_PX, ERROR_PADDING_PX, ERROR_PADDING_PX)
            setBackgroundColor(Color.BLACK)

            addView(TextView(context).apply {
                text = "Error: ${error.message}"
                textSize = ERROR_TEXT_SIZE_SP
                setTextColor(Color.RED)
                setPadding(0, 0, 0, ERROR_PADDING_PX)
            })

            addView(Button(context).apply {
                text = "Copy Error Details"
                setOnClickListener {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("Keyboard Error", errorDetails))
                    Toast.makeText(context, "Error copied to clipboard", Toast.LENGTH_SHORT).show()
                }
            })
        }
    }

    private fun showInputMethodPicker() {
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showInputMethodPicker()
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Error showing keyboard picker", e)
        } catch (e: SecurityException) {
            Log.e(TAG, "Error showing keyboard picker", e)
        }
    }
}

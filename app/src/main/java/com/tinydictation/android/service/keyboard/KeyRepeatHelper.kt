package com.tinydictation.android.service.keyboard

import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import com.tinydictation.android.util.DebugLog

class KeyRepeatHelper(
    private val onBackspace: () -> Unit,
    private val onDeleteWord: () -> Unit,
    private val onCursorKey: (Int) -> Unit
) {

    companion object {
        private const val INITIAL_DELAY_MS = 400L
        private const val REPEAT_DELAY_START_MS = 100L
        private const val REPEAT_DELAY_MIN_MS = 25L
        private const val ACCELERATION_TIME_MS = 1500L
        private const val WORD_DELETE_TIME_MS = 2000L
        private const val WORD_DELETE_DELAY_MS = 80L
        private const val LOG_INTERVAL = 10
    }

    private val backspaceHandler = Handler(Looper.getMainLooper())
    private val cursorHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var isBackspaceHeld = false
    private var backspaceStartTime = 0L
    private var backspaceCount = 0

    @Volatile
    private var isCursorKeyHeld = false
    private var cursorStartTime = 0L
    private var cursorKeyCode = 0
    private var cursorKeyCount = 0

    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            if (!isBackspaceHeld) {
                DebugLog.d("DictationKeyboardService: Backspace released after $backspaceCount deletions")
                return
            }

            val holdDuration = System.currentTimeMillis() - backspaceStartTime
            if (holdDuration >= WORD_DELETE_TIME_MS) {
                onDeleteWord()
                backspaceCount++
                backspaceHandler.postDelayed(this, WORD_DELETE_DELAY_MS)
            } else {
                onBackspace()
                backspaceCount++
                val delay = acceleratedDelay(holdDuration)
                if (backspaceCount % LOG_INTERVAL == 0) {
                    DebugLog.d(
                        "DictationKeyboardService: Backspace count=$backspaceCount, " +
                            "delay=${delay}ms, held=${holdDuration}ms"
                    )
                }
                backspaceHandler.postDelayed(this, delay)
            }
        }
    }

    private val cursorRepeatRunnable = object : Runnable {
        override fun run() {
            if (!isCursorKeyHeld) {
                DebugLog.d("DictationKeyboardService: Cursor key released after $cursorKeyCount presses")
                return
            }

            val holdDuration = System.currentTimeMillis() - cursorStartTime
            onCursorKey(cursorKeyCode)
            cursorKeyCount++
            val delay = acceleratedDelay(holdDuration)
            if (cursorKeyCount % LOG_INTERVAL == 0) {
                DebugLog.d(
                    "DictationKeyboardService: Cursor key count=$cursorKeyCount, " +
                        "delay=${delay}ms, held=${holdDuration}ms"
                )
            }
            cursorHandler.postDelayed(this, delay)
        }
    }

    fun handleBackspaceTouch(event: MotionEvent): Boolean {
        return when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                DebugLog.d("DictationKeyboardService: Backspace ACTION_DOWN")
                backspaceCount = 0
                onBackspace()
                backspaceCount++
                backspaceStartTime = System.currentTimeMillis()
                isBackspaceHeld = true
                backspaceHandler.removeCallbacks(backspaceRepeatRunnable)
                backspaceHandler.postDelayed(backspaceRepeatRunnable, INITIAL_DELAY_MS)
                true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val holdDuration = System.currentTimeMillis() - backspaceStartTime
                DebugLog.d(
                    "DictationKeyboardService: Backspace ACTION_UP/CANCEL after " +
                        "${holdDuration}ms, $backspaceCount deletions"
                )
                isBackspaceHeld = false
                backspaceHandler.removeCallbacks(backspaceRepeatRunnable)
                true
            }
            else -> false
        }
    }

    fun handleCursorKeyTouch(event: MotionEvent, keyCode: Int): Boolean {
        return when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                DebugLog.d("DictationKeyboardService: Cursor key $keyCode ACTION_DOWN")
                cursorKeyCount = 0
                cursorKeyCode = keyCode
                onCursorKey(keyCode)
                cursorKeyCount++
                cursorStartTime = System.currentTimeMillis()
                isCursorKeyHeld = true
                cursorHandler.removeCallbacks(cursorRepeatRunnable)
                cursorHandler.postDelayed(cursorRepeatRunnable, INITIAL_DELAY_MS)
                true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val holdDuration = System.currentTimeMillis() - cursorStartTime
                DebugLog.d(
                    "DictationKeyboardService: Cursor key $cursorKeyCode ACTION_UP/CANCEL after " +
                        "${holdDuration}ms, $cursorKeyCount presses"
                )
                isCursorKeyHeld = false
                cursorHandler.removeCallbacks(cursorRepeatRunnable)
                true
            }
            else -> false
        }
    }

    fun release() {
        isBackspaceHeld = false
        backspaceHandler.removeCallbacksAndMessages(null)
        isCursorKeyHeld = false
        cursorHandler.removeCallbacksAndMessages(null)
    }

    private fun acceleratedDelay(holdDuration: Long): Long {
        val progress = (holdDuration.toFloat() / ACCELERATION_TIME_MS).coerceIn(0f, 1f)
        return (REPEAT_DELAY_START_MS - (REPEAT_DELAY_START_MS - REPEAT_DELAY_MIN_MS) * progress).toLong()
    }
}

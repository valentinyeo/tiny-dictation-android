package com.tinydictation.android.service.keyboard

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.tinydictation.android.util.DebugLog
import kotlin.math.abs

internal class SpaceTrackpadHandler(
    private val context: Context,
    private val spaceKey: View?,
    private val host: KeyboardHost,
    private val aiAssist: AiAssistController
) {

    companion object {
        private const val TRACKPAD_LONG_PRESS_MS = 250L
        private const val TRACKPAD_MOVE_THRESHOLD_DP = 20f
        private const val TRACKPAD_VELOCITY_FACTOR = 1.5f
        private const val TRACKPAD_MAX_ACCEL = 4f
    }

    private val handler = Handler(Looper.getMainLooper())
    private var isTrackpadMode = false
    private var spaceDownWord = ""
    private var startX = 0f
    private var lastX = 0f
    private var accumulatedDelta = 0f
    private var lastMoveTime = 0L

    private val activateRunnable = Runnable {
        isTrackpadMode = true
        spaceKey?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        DebugLog.d("DictationKeyboardService: Cursor trackpad mode ACTIVATED")
    }

    fun handleTouch(event: MotionEvent): Boolean {
        val moveThreshold = TRACKPAD_MOVE_THRESHOLD_DP * context.resources.displayMetrics.density
        return when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                isTrackpadMode = false
                startX = event.rawX
                lastX = event.rawX
                accumulatedDelta = 0f
                lastMoveTime = System.currentTimeMillis()
                spaceDownWord = host.autocorrectManager()?.getCurrentWord() ?: ""
                host.autocorrectManager()?.onWordBoundary()
                handler.postDelayed(activateRunnable, TRACKPAD_LONG_PRESS_MS)
                true
            }
            MotionEvent.ACTION_MOVE -> {
                handleMove(event.rawX, moveThreshold)
                true
            }
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(activateRunnable)
                if (isTrackpadMode) {
                    DebugLog.d("DictationKeyboardService: Cursor trackpad mode DEACTIVATED")
                } else {
                    commitSpaceWithAutocorrect()
                }
                isTrackpadMode = false
                true
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(activateRunnable)
                isTrackpadMode = false
                true
            }
            else -> false
        }
    }

    fun release() {
        handler.removeCallbacksAndMessages(null)
        isTrackpadMode = false
    }

    private fun handleMove(rawX: Float, moveThreshold: Float) {
        if (!isTrackpadMode) {
            if (abs(rawX - startX) > moveThreshold * 2) {
                handler.removeCallbacks(activateRunnable)
            }
            return
        }
        val currentTime = System.currentTimeMillis()
        val timeDelta = (currentTime - lastMoveTime).coerceAtLeast(1)
        val deltaX = rawX - lastX
        val velocity = abs(deltaX) / timeDelta
        val acceleration = (1f + velocity * TRACKPAD_VELOCITY_FACTOR).coerceIn(1f, TRACKPAD_MAX_ACCEL)

        accumulatedDelta += deltaX * acceleration
        lastX = rawX
        lastMoveTime = currentTime

        while (abs(accumulatedDelta) >= moveThreshold) {
            val movingRight = accumulatedDelta >= moveThreshold
            host.sendKeyEvent(if (movingRight) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
            accumulatedDelta += if (movingRight) -moveThreshold else moveThreshold
            spaceKey?.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }

    private fun commitSpaceWithAutocorrect() {
        aiAssist.cancelNextWordPrediction()
        aiAssist.cancelAiCompletion()

        val typed = spaceDownWord
        if (host.isTerminalApp() || host.isUrlField() || !aiAssist.isAutocorrectEnabled) {
            host.inputConnection()?.commitText(" ", 1)
            host.trackTypedText(" ")
            return
        }

        val manager = host.autocorrectManager()
        val correction = if (typed.length >= 2 && manager?.isKnownWord(typed) != true) {
            manager?.tryCorrectWord(typed)
        } else {
            null
        }
        val ic = host.inputConnection()
        if (correction != null && ic != null) {
            val cased = if (typed.first().isUpperCase()) {
                correction.replaceFirstChar { it.uppercase() }
            } else {
                correction
            }
            ic.beginBatchEdit()
            ic.deleteSurroundingText(typed.length, 0)
            ic.commitText("$cased ", 1)
            ic.endBatchEdit()
            host.trackTypedText("$cased ")
            manager?.recordAutocorrect(typed, correction)
        } else if (typed == "i" && ic != null) {
            ic.beginBatchEdit()
            ic.deleteSurroundingText(1, 0)
            ic.commitText("I ", 1)
            ic.endBatchEdit()
            host.trackTypedText("I ")
        } else {
            ic?.commitText(" ", 1)
            host.trackTypedText(" ")
        }
        aiAssist.requestNextWordPrediction()
    }
}

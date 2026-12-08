package com.tinydictation.android.service.keyboard

import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import com.tinydictation.android.util.DebugLog

class MicGestureController(
    private val isPttMode: () -> Boolean,
    private val callbacks: Callbacks
) {

    interface Callbacks {
        fun onToggleMute()
        fun onEnterPttMode()
        fun onExitPttMode()
        fun onStartPttBuffering()
        fun onStartPttStreaming()
        fun onStopPtt(discard: Boolean)
    }

    companion object {
        private const val LONG_PRESS_THRESHOLD_MS = 500L
        private const val DOUBLE_TAP_TIMEOUT_MS = 300L
    }

    private val handler = Handler(Looper.getMainLooper())
    private var micTouchStartedInPttMode: Boolean? = null
    private var lastMicTapTime = 0L
    private var doubleTapRunnable: Runnable? = null
    private var pttStreamingRunnable: Runnable? = null

    var isPttRecording: Boolean = false
        private set
    var pttStreamingStarted: Boolean = false
        private set

    fun handleTouch(micView: View?, event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_DOWN) {
            micTouchStartedInPttMode = isPttMode()
        }
        val usePtt = micTouchStartedInPttMode ?: isPttMode()
        val handled = if (usePtt) handlePttTouch(micView, event) else handleNormalTouch(micView, event)
        if (event.action == MotionEvent.ACTION_UP || event.action == MotionEvent.ACTION_CANCEL) {
            micTouchStartedInPttMode = null
        }
        return handled
    }

    fun reset() {
        handler.removeCallbacksAndMessages(null)
        doubleTapRunnable = null
        pttStreamingRunnable = null
        isPttRecording = false
        pttStreamingStarted = false
        micTouchStartedInPttMode = null
        lastMicTapTime = 0L
    }

    private fun handleNormalTouch(micView: View?, event: MotionEvent): Boolean {
        return when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                micView?.parent?.requestDisallowInterceptTouchEvent(true)
                true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                micView?.parent?.requestDisallowInterceptTouchEvent(false)
                if (event.action == MotionEvent.ACTION_UP) {
                    val now = System.currentTimeMillis()
                    if (now - lastMicTapTime < DOUBLE_TAP_TIMEOUT_MS) {
                        lastMicTapTime = 0L
                        doubleTapRunnable?.let { handler.removeCallbacks(it) }
                        DebugLog.i("DictationKeyboardService: Double-tap detected - entering PTT")
                        callbacks.onEnterPttMode()
                    } else {
                        lastMicTapTime = now
                        val runnable = Runnable { callbacks.onToggleMute() }.also { doubleTapRunnable = it }
                        handler.postDelayed(runnable, DOUBLE_TAP_TIMEOUT_MS)
                    }
                }
                true
            }
            else -> false
        }
    }

    private fun handlePttTouch(micView: View?, event: MotionEvent): Boolean {
        return when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                micView?.parent?.requestDisallowInterceptTouchEvent(true)
                isPttRecording = true
                pttStreamingStarted = false
                callbacks.onStartPttBuffering()
                val runnable = Runnable {
                    pttStreamingStarted = true
                    callbacks.onStartPttStreaming()
                }.also { pttStreamingRunnable = it }
                handler.postDelayed(runnable, LONG_PRESS_THRESHOLD_MS)
                true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                micView?.parent?.requestDisallowInterceptTouchEvent(false)
                pttStreamingRunnable?.let { handler.removeCallbacks(it) }
                finishPttTouch(event.action == MotionEvent.ACTION_UP)
                true
            }
            else -> false
        }
    }

    private fun finishPttTouch(isActionUp: Boolean) {
        if (!pttStreamingStarted && isActionUp) {
            callbacks.onStopPtt(discard = true)
            isPttRecording = false
            val now = System.currentTimeMillis()
            if (now - lastMicTapTime < DOUBLE_TAP_TIMEOUT_MS) {
                lastMicTapTime = 0L
                doubleTapRunnable?.let { handler.removeCallbacks(it) }
                DebugLog.i("DictationKeyboardService: Double-tap detected - exiting PTT")
                callbacks.onExitPttMode()
            } else {
                lastMicTapTime = now
            }
        } else {
            callbacks.onStopPtt(discard = false)
            isPttRecording = false
            pttStreamingStarted = false
        }
    }
}

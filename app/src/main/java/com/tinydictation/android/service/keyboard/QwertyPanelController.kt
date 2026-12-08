package com.tinydictation.android.service.keyboard

import android.content.Context
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import com.tinydictation.android.R
import com.tinydictation.android.util.DebugLog
import com.tinydictation.android.util.PreferenceManager
import kotlin.math.hypot

class QwertyPanelController(
    private val context: Context,
    qwertyPanel: View,
    private val popupController: KeyboardPopupController,
    private val keyRepeatHelper: KeyRepeatHelper,
    private val host: KeyboardHost,
    private val aiAssist: AiAssistController
) {

    companion object {
        private const val POPUP_LONG_PRESS_MS = 200L
        private const val POPUP_MOVE_THRESHOLD_DP = 20f
        private const val DOUBLE_TAP_SHIFT_MS = 300L

        private val LONG_PRESS_NUMBERS = mapOf(
            R.id.key_q to "1", R.id.key_w to "2", R.id.key_e to "3", R.id.key_r to "4",
            R.id.key_t to "5", R.id.key_y to "6", R.id.key_u to "7", R.id.key_i to "8",
            R.id.key_o to "9", R.id.key_p to "0"
        )
    }

    private val display = QwertyKeyDisplay(context, qwertyPanel)
    private val spaceTrackpad = SpaceTrackpadHandler(context, display.spaceKey, host, aiAssist)
    private val handler = Handler(Looper.getMainLooper())

    private var isShiftActive = false
    private var isCapsLock = false
    private var isNumbersMode = false
    private var isGermanMode = false
    private var lastShiftTapTime = 0L

    private var isAKeyLongPressTriggered = false
    private var aKeyTouchStartX = 0f
    private var aKeyTouchStartY = 0f
    private var isOKeyLongPressTriggered = false
    private var isUKeyLongPressTriggered = false
    private var isShiftLongPressTriggered = false
    private var periodTouchStartX = 0f
    private var periodTouchStartY = 0f

    private val aKeyLongPressRunnable = Runnable {
        isAKeyLongPressTriggered = true
        if (!isNumbersMode) {
            val anchor = display.letterViews[R.id.key_a]
            if (isGermanMode && anchor != null) {
                val umlaut = if (isShiftActive || isCapsLock) "Ä" else "ä"
                popupController.show(anchor, umlaut, "@", "A key popup (ä / @)")
            } else {
                host.inputConnection()?.commitText("@", 1)
                host.trackTypedText("@")
                anchor?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
        }
    }

    private val oKeyLongPressRunnable = Runnable {
        isOKeyLongPressTriggered = true
        commitLongPressUmlaut("ö", "Ö", display.letterViews[R.id.key_o])
    }

    private val uKeyLongPressRunnable = Runnable {
        isUKeyLongPressTriggered = true
        commitLongPressUmlaut("ü", "Ü", display.letterViews[R.id.key_u])
    }

    private val shiftLongPressRunnable = Runnable {
        isShiftLongPressTriggered = true
        isGermanMode = !isGermanMode
        display.shiftKey?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        display.updateShiftKeyDisplay(isGermanMode, isCapsLock, isShiftActive)
        display.updateLongPressHints(isNumbersMode, isGermanMode)
        DebugLog.d("DictationKeyboardService: German mode ${if (isGermanMode) "ON" else "OFF"}")
    }

    private val periodLongPressRunnable = Runnable {
        val anchor = display.periodKey ?: return@Runnable
        popupController.show(anchor, "!", "?", "punctuation popup")
    }

    fun setup() {
        updateNumberRowVisibility()

        for ((button, number) in display.numberKeyViews) {
            button.setOnClickListener {
                host.inputConnection()?.commitText(number, 1)
                host.trackTypedText(number)
            }
        }

        for ((id, button) in display.letterViews) {
            button.setOnClickListener { commitKeyText(button.text.toString()) }
            LONG_PRESS_NUMBERS[id]?.let { number ->
                button.setOnLongClickListener {
                    if (!isNumbersMode) {
                        host.inputConnection()?.commitText(number, 1)
                        host.trackTypedText(number)
                    }
                    true
                }
            }
        }

        display.letterViews[R.id.key_a]?.setOnTouchListener { _, event -> handleAKeyTouch(event) }
        display.letterViews[R.id.key_o]?.setOnTouchListener { _, event -> handleUmlautKeyTouch(event, isOKey = true) }
        display.letterViews[R.id.key_u]?.setOnTouchListener { _, event -> handleUmlautKeyTouch(event, isOKey = false) }
        display.periodKey?.setOnTouchListener { _, event -> handlePeriodTouch(event) }
        display.spaceKey?.setOnTouchListener { _, event -> spaceTrackpad.handleTouch(event) }
        display.shiftKey?.setOnTouchListener { _, event -> handleShiftKeyTouch(event) }
        display.backspaceKey?.setOnTouchListener { _, event -> keyRepeatHelper.handleBackspaceTouch(event) }

        display.commaKey?.setOnClickListener {
            host.autocorrectManager()?.onWordBoundary()
            host.inputConnection()?.commitText(",", 1)
            host.trackTypedText(",")
        }
        display.enterKey?.setOnClickListener {
            host.autocorrectManager()?.onWordBoundary()
            host.sendKeyEvent(KeyEvent.KEYCODE_ENTER)
            host.replaceInternalBuffer("")
            DebugLog.d("DictationKeyboardService: Enter pressed, cleared internal buffer")
        }
        display.numbersKey?.setOnClickListener {
            isNumbersMode = !isNumbersMode
            display.updateKeyboardMode(isNumbersMode, isShiftActive, isCapsLock, isGermanMode)
            DebugLog.d("DictationKeyboardService: Numbers mode: $isNumbersMode")
        }

        updateLanguageLabel(PreferenceManager(context).getLanguage())
        display.setupProximityTouchOnRows()
    }

    fun applyTheme(colors: KeyboardThemeColors, rippleFactory: (Int) -> Drawable) {
        display.applyTheme(colors, rippleFactory)
    }

    fun updateNumberRowVisibility() {
        val showNumberRow = PreferenceManager(context).getShowNumberRow()
        DebugLog.d("DictationKeyboardService: updateNumberRowVisibility - showNumberRow=$showNumberRow")
        display.updateNumberRowVisibility(showNumberRow)
    }

    fun updateLanguageLabel(langCode: String) {
        val label = when (langCode) {
            "en" -> "English"
            "de" -> "Deutsch"
            else -> langCode.uppercase()
        }
        display.updateSpaceLabel(label)
    }

    fun resetOnPanelHidden() {
        if (isNumbersMode) {
            isNumbersMode = false
            isShiftActive = false
            display.updateKeyboardMode(isNumbersMode, isShiftActive, isCapsLock, isGermanMode)
        }
    }

    fun release() {
        handler.removeCallbacksAndMessages(null)
        spaceTrackpad.release()
        popupController.hide()
        keyRepeatHelper.release()
    }

    private fun commitKeyText(text: String) {
        host.inputConnection()?.commitText(text, 1)
        host.trackTypedText(text)

        val plainTextField = !isNumbersMode && !host.isTerminalApp() && !host.isUrlField()
        val isSingleLetter = text.length == 1 && text[0].isLetter()
        if (plainTextField && host.allowsCloudText() && isSingleLetter) {
            aiAssist.cancelNextWordPrediction()
            if (aiAssist.isAutocorrectEnabled || aiAssist.isPredictionStripEnabled) {
                host.autocorrectManager()?.onLetterTyped(text[0])
            }
            if (aiAssist.isPredictionStripEnabled) {
                aiAssist.requestAiCompletion()
            }
        }

        if (!isNumbersMode && isShiftActive && !isCapsLock) {
            isShiftActive = false
            display.updateShiftKeyDisplay(isGermanMode, isCapsLock, isShiftActive)
        }
    }

    private fun commitLongPressUmlaut(lower: String, upper: String, anchor: View?) {
        if (isNumbersMode) return
        val char = if (isShiftActive || isCapsLock) upper else lower
        host.inputConnection()?.commitText(char, 1)
        host.trackTypedText(char)
        anchor?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun handleAKeyTouch(event: MotionEvent): Boolean {
        val moveThreshold = POPUP_MOVE_THRESHOLD_DP * context.resources.displayMetrics.density
        return when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                isAKeyLongPressTriggered = false
                aKeyTouchStartX = event.rawX
                aKeyTouchStartY = event.rawY
                handler.postDelayed(aKeyLongPressRunnable, POPUP_LONG_PRESS_MS)
                true
            }
            MotionEvent.ACTION_MOVE -> {
                if (popupController.isShowing) {
                    popupController.updateSelection(event.rawX)
                } else if (hypot(event.rawX - aKeyTouchStartX, event.rawY - aKeyTouchStartY) > moveThreshold) {
                    handler.removeCallbacks(aKeyLongPressRunnable)
                }
                true
            }
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(aKeyLongPressRunnable)
                if (popupController.isShowing) {
                    val fallback = if (isShiftActive || isCapsLock) "Ä" else "ä"
                    val char = popupController.consumeSelection(fallback)
                    host.inputConnection()?.commitText(char, 1)
                    host.trackTypedText(char)
                    DebugLog.d("DictationKeyboardService: A key popup selected")
                } else if (!isAKeyLongPressTriggered) {
                    commitKeyText(display.letterViews[R.id.key_a]?.text?.toString() ?: "a")
                }
                true
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(aKeyLongPressRunnable)
                popupController.hide()
                true
            }
            else -> false
        }
    }

    private fun handleUmlautKeyTouch(event: MotionEvent, isOKey: Boolean): Boolean {
        val runnable = if (isOKey) oKeyLongPressRunnable else uKeyLongPressRunnable
        return when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                if (isOKey) isOKeyLongPressTriggered = false else isUKeyLongPressTriggered = false
                handler.postDelayed(runnable, POPUP_LONG_PRESS_MS)
                true
            }
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(runnable)
                val triggered = if (isOKey) isOKeyLongPressTriggered else isUKeyLongPressTriggered
                if (!triggered) {
                    val keyId = if (isOKey) R.id.key_o else R.id.key_u
                    val fallback = if (isOKey) "o" else "u"
                    commitKeyText(display.letterViews[keyId]?.text?.toString() ?: fallback)
                }
                true
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(runnable)
                true
            }
            else -> false
        }
    }

    private fun handlePeriodTouch(event: MotionEvent): Boolean {
        val moveThreshold = POPUP_MOVE_THRESHOLD_DP * context.resources.displayMetrics.density
        return when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                periodTouchStartX = event.rawX
                periodTouchStartY = event.rawY
                handler.postDelayed(periodLongPressRunnable, POPUP_LONG_PRESS_MS)
                true
            }
            MotionEvent.ACTION_MOVE -> {
                if (popupController.isShowing) {
                    popupController.updateSelection(event.rawX)
                } else if (hypot(event.rawX - periodTouchStartX, event.rawY - periodTouchStartY) > moveThreshold) {
                    handler.removeCallbacks(periodLongPressRunnable)
                }
                true
            }
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(periodLongPressRunnable)
                host.autocorrectManager()?.onWordBoundary()
                if (popupController.isShowing) {
                    val char = popupController.consumeSelection(".")
                    host.inputConnection()?.commitText(char, 1)
                    DebugLog.d("DictationKeyboardService: Punctuation popup selected")
                } else {
                    host.inputConnection()?.commitText(".", 1)
                }
                aiAssist.triggerAutoFix()
                true
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(periodLongPressRunnable)
                popupController.hide()
                true
            }
            else -> false
        }
    }

    private fun handleShiftKeyTouch(event: MotionEvent): Boolean {
        return when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                isShiftLongPressTriggered = false
                handler.postDelayed(shiftLongPressRunnable, POPUP_LONG_PRESS_MS)
                true
            }
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(shiftLongPressRunnable)
                if (!isShiftLongPressTriggered) handleShiftTap()
                true
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(shiftLongPressRunnable)
                true
            }
            else -> false
        }
    }

    private fun handleShiftTap() {
        if (isNumbersMode) {
            isShiftActive = !isShiftActive
            display.updateSymbolsDisplay(isShiftActive)
            return
        }
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastShiftTapTime < DOUBLE_TAP_SHIFT_MS) {
            isCapsLock = !isCapsLock
            isShiftActive = isCapsLock
            DebugLog.d("DictationKeyboardService: Caps lock ${if (isCapsLock) "ON" else "OFF"}")
        } else if (isCapsLock) {
            isCapsLock = false
            isShiftActive = false
        } else {
            isShiftActive = !isShiftActive
        }
        lastShiftTapTime = currentTime
        display.updateShiftKeyDisplay(isGermanMode, isCapsLock, isShiftActive)
    }
}

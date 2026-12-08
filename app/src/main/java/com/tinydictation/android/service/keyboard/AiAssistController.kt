package com.tinydictation.android.service.keyboard

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.tinydictation.android.R
import com.tinydictation.android.ai.NextWordPredictor
import com.tinydictation.android.ai.TextImprover
import com.tinydictation.android.util.DebugLog
import com.tinydictation.android.util.PreferenceManager
import com.tinydictation.core.PredictionStripOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class AiAssistController(
    private val context: Context,
    private val serviceScope: CoroutineScope,
    private val host: KeyboardHost
) {

    companion object {
        private const val SLOT_LEFT = 0
        private const val SLOT_CENTER = 1
        private const val SLOT_RIGHT = 2
        private const val STRIP_REDUCE_DP = 50f
        private const val NEXT_WORD_CONTEXT_CHARS = 100
        private const val LOG_CONTEXT_TAIL_CHARS = 30
        private const val AI_COMPLETION_DEBOUNCE_MS = 200L
        private const val COLOR_AUTO_FIX_RUNNING = "#5B4FCF"
        private const val COLOR_AUTO_FIX_DONE = "#2E7D32"
    }

    private val textImprover = TextImprover(context)
    private val nextWordPredictor = NextWordPredictor(context)
    private val fieldImprover = FieldImproveRunner(context, serviceScope, textImprover, host)
    private val autoFixRunner = AutoFixRunner(context, serviceScope, textImprover, host)
    private val aiCompletionHandler = Handler(Looper.getMainLooper())

    var isPredictionStripEnabled: Boolean = true
        private set
    var isAutocorrectEnabled: Boolean = true
        private set
    private var isAiNextWordEnabled = true
    private var isAiWordCompletionEnabled = true
    private var isAutoFixEnabled = true

    private var stripOwner: PredictionStripOwner = PredictionStripOwner.None
    private var predictionStrip: LinearLayout? = null
    private var prediction1: TextView? = null
    private var prediction2: TextView? = null
    private var prediction3: TextView? = null

    private var activeNextWordJob: Job? = null
    private var nextWordCandidates: List<String> = emptyList()

    private var aiCompletionJob: Job? = null
    private var aiCompletionWord: String? = null

    fun bindViews(qwertyPanel: View?, tabbedPanel: View?, improveIcon: ImageView?) {
        val prefs = PreferenceManager(context)
        isPredictionStripEnabled = prefs.getPredictionStripEnabled()
        isAutocorrectEnabled = prefs.getAutocorrectEnabled()
        isAiNextWordEnabled = prefs.getAiNextWordEnabled()
        isAiWordCompletionEnabled = prefs.getAiWordCompletionEnabled()
        isAutoFixEnabled = prefs.getAutoFixEnabled()

        predictionStrip = qwertyPanel?.findViewById(R.id.predictionStrip)
        prediction1 = qwertyPanel?.findViewById(R.id.prediction1)
        prediction2 = qwertyPanel?.findViewById(R.id.prediction2)
        prediction3 = qwertyPanel?.findViewById(R.id.prediction3)
        fieldImprover.bindIcon(improveIcon)

        if (!isPredictionStripEnabled) {
            predictionStrip?.visibility = View.GONE
            tabbedPanel?.findViewById<FrameLayout>(R.id.keyboardPagesContainer)?.let { container ->
                val reducePx = (STRIP_REDUCE_DP * context.resources.displayMetrics.density).toInt()
                container.layoutParams = container.layoutParams.apply { height -= reducePx }
            }
        }

        DebugLog.d(
            "setupAutocorrect: strip=${predictionStrip != null}, " +
                "predictions=$isPredictionStripEnabled, autocorrect=$isAutocorrectEnabled"
        )

        host.autocorrectManager()?.onSuggestionsUpdated = { typed, suggestions ->
            if (isPredictionStripEnabled) {
                updateAutocorrectSuggestions(typed, suggestions)
            }
        }

        prediction1?.setOnClickListener { handleSlotClick(SLOT_LEFT) }
        prediction2?.setOnClickListener { handleSlotClick(SLOT_CENTER) }
        prediction3?.setOnClickListener { handleSlotClick(SLOT_RIGHT) }
    }

    fun triggerAutoFix() {
        val featureReady = isAutoFixEnabled && !autoFixRunner.isRunning && !host.isTerminalApp()
        val eligible = featureReady && host.allowsCloudText() && stripOwner != PredictionStripOwner.AutoFixUndo
        if (!eligible) return

        autoFixRunner.trigger(
            onShowProgress = {
                stripOwner = PredictionStripOwner.AutoFixUndo
                showAutoFixBanner("AI fixing...", COLOR_AUTO_FIX_RUNNING)
            },
            onShowUndo = {
                stripOwner = PredictionStripOwner.AutoFixUndo
                showAutoFixBanner("Undo fix", COLOR_AUTO_FIX_DONE)
            },
            onClear = { resetStripToNone() }
        )
    }

    fun requestNextWordPrediction() {
        val eligible = isAiNextWordEnabled && !autoFixRunner.isRunning && !host.isTerminalApp()
        if (!eligible || !host.allowsCloudText()) return
        if (stripOwner == PredictionStripOwner.AutoFixUndo) {
            autoFixRunner.clear()
            resetStripToNone()
        }
        startNextWordRequest()
    }

    private fun startNextWordRequest() {
        if (!nextWordPredictor.isAvailable()) {
            DebugLog.d("NextWordPredictor: Not available (no API key)")
            return
        }

        activeNextWordJob?.cancel()
        val contextText = host.inputConnection()?.let { ic ->
            host.readEditorText { ic.getTextBeforeCursor(NEXT_WORD_CONTEXT_CHARS, 0)?.toString() }
        }
        if (contextText.isNullOrBlank()) return

        showNextWordPending()
        val tail = contextText.takeLast(LOG_CONTEXT_TAIL_CHARS)
        DebugLog.d("NextWordPredictor: Requesting prediction for:", "\"$tail\"")

        activeNextWordJob = serviceScope.launch {
            applyNextWordPredictions(contextText)
        }
    }

    private fun showNextWordPending() {
        stripOwner = PredictionStripOwner.AiNextWord
        nextWordCandidates = emptyList()
        prediction1?.text = ""
        prediction2?.text = "···"
        prediction3?.text = ""
    }

    private suspend fun applyNextWordPredictions(contextText: String) {
        val cloudAllowed = host.allowsCloudText()
        val predictions = if (cloudAllowed) nextWordPredictor.predict(contextText) else emptyList()
        val stillActive = cloudAllowed && stripOwner == PredictionStripOwner.AiNextWord
        if (!stillActive || predictions.isEmpty()) {
            if (stillActive) {
                DebugLog.d("NextWordPredictor: No predictions returned")
                resetStripToNone()
            }
            return
        }
        DebugLog.d("NextWordPredictor: Got predictions:", predictions.toString())
        nextWordCandidates = predictions
        prediction2?.text = predictions.getOrNull(0) ?: ""
        prediction1?.text = predictions.getOrNull(1) ?: ""
        prediction3?.text = predictions.getOrNull(SLOT_RIGHT) ?: ""
    }

    fun requestAiCompletion() {
        val eligible = isAiWordCompletionEnabled && !autoFixRunner.isRunning && !host.isTerminalApp()
        val allowed = eligible && host.allowsCloudText() && stripOwner != PredictionStripOwner.AiNextWord
        val partialWord = host.autocorrectManager()?.getCurrentWord()
        if (!allowed || !nextWordPredictor.isAvailable() || partialWord.isNullOrEmpty()) return

        aiCompletionHandler.removeCallbacksAndMessages(null)
        aiCompletionHandler.postDelayed({ launchDebouncedAiCompletion() }, AI_COMPLETION_DEBOUNCE_MS)
    }

    fun cancelNextWordPrediction() {
        activeNextWordJob?.cancel()
        activeNextWordJob = null
        nextWordCandidates = emptyList()
        if (stripOwner == PredictionStripOwner.AiNextWord) {
            resetStripToNone()
        }
    }

    fun cancelAiCompletion() {
        aiCompletionHandler.removeCallbacksAndMessages(null)
        aiCompletionJob?.cancel()
        aiCompletionJob = null
        aiCompletionWord = null
        if (stripOwner == PredictionStripOwner.AiCompletion) {
            prediction3?.text = ""
            stripOwner = PredictionStripOwner.Autocorrect
        }
    }

    fun improveText() {
        fieldImprover.improveText()
    }

    fun resetForInputChange(cancelImprove: Boolean) {
        cancelNextWordPrediction()
        cancelAiCompletion()
        autoFixRunner.clear()
        resetStripToNone()
        if (cancelImprove) {
            fieldImprover.cancel()
        }
    }

    fun release() {
        resetForInputChange(cancelImprove = true)
        aiCompletionHandler.removeCallbacksAndMessages(null)
    }

    private fun handleSlotClick(slot: Int) {
        when (stripOwner) {
            PredictionStripOwner.AutoFixUndo -> {
                if (slot == SLOT_CENTER && !autoFixRunner.isRunning) {
                    autoFixRunner.undo { resetStripToNone() }
                }
            }
            PredictionStripOwner.AiNextWord -> {
                val wordIndex = when (slot) {
                    SLOT_LEFT -> 1
                    SLOT_CENTER -> 0
                    else -> SLOT_RIGHT
                }
                applyNextWordPrediction(nextWordCandidates.getOrNull(wordIndex))
            }
            PredictionStripOwner.Autocorrect,
            PredictionStripOwner.AiCompletion -> applyWordPrediction(slot)
            PredictionStripOwner.None -> Unit
        }
    }

    private fun updateAutocorrectSuggestions(typed: String, suggestions: List<String>) {
        if (autoFixRunner.isRunning || stripOwner == PredictionStripOwner.AutoFixUndo) return
        if (typed.isEmpty() && suggestions.isEmpty()) {
            prediction1?.text = ""
            prediction2?.text = ""
            if (aiCompletionWord == null) {
                prediction3?.text = ""
                if (stripOwner == PredictionStripOwner.Autocorrect) {
                    stripOwner = PredictionStripOwner.None
                }
            }
            return
        }

        stripOwner = if (aiCompletionWord != null) {
            PredictionStripOwner.AiCompletion
        } else {
            PredictionStripOwner.Autocorrect
        }
        prediction1?.text = suggestions.getOrNull(1) ?: ""
        prediction2?.text = suggestions.getOrNull(0) ?: typed
    }

    private fun applyWordPrediction(slot: Int) {
        val manager = host.autocorrectManager()
        val typed = manager?.getCurrentWord().orEmpty()
        val replacement = when {
            slot == SLOT_RIGHT && aiCompletionWord != null -> aiCompletionWord
            slot == SLOT_LEFT -> manager?.getCachedSuggestions()?.getOrNull(1)
            slot == SLOT_CENTER -> manager?.getCachedSuggestions()?.getOrNull(0)
            else -> null
        }
        val ic = host.inputConnection()
        if (manager == null || replacement == null || ic == null) return
        if (typed.isEmpty()) return

        val cased = when {
            typed.first().isUpperCase() -> replacement.replaceFirstChar { it.uppercase() }
            replacement == "i" -> "I"
            else -> replacement
        }
        ic.beginBatchEdit()
        ic.deleteSurroundingText(typed.length, 0)
        ic.commitText("$cased ", 1)
        ic.endBatchEdit()

        host.trackTypedText("$cased ")
        manager.onPredictionTapped(replacement)
        cancelAiCompletion()
        requestNextWordPrediction()
    }

    private fun applyNextWordPrediction(word: String?) {
        val ic = host.inputConnection()
        if (word.isNullOrBlank() || ic == null) return

        ic.commitText("$word ", 1)
        host.trackTypedText("$word ")
        resetStripToNone()
        host.autocorrectManager()?.onWordBoundary()
        requestNextWordPrediction()
    }

    private fun launchDebouncedAiCompletion() {
        val currentWord = host.autocorrectManager()?.getCurrentWord().orEmpty()
        val ic = host.inputConnection()
        val contextText = if (host.allowsCloudText() && currentWord.isNotEmpty() && ic != null) {
            host.readEditorText { ic.getTextBeforeCursor(NEXT_WORD_CONTEXT_CHARS, 0)?.toString() }
        } else {
            null
        }
        if (contextText == null) return

        aiCompletionJob?.cancel()
        aiCompletionJob = serviceScope.launch {
            if (host.allowsCloudText()) {
                val completed = nextWordPredictor.completeWord(contextText, currentWord)
                val stillTyping = host.autocorrectManager()?.getCurrentWord().orEmpty()
                val matchesPrefix = completed != null &&
                    stillTyping.isNotEmpty() &&
                    completed.startsWith(stillTyping.lowercase())
                if (host.allowsCloudText() && matchesPrefix && stripOwner != PredictionStripOwner.AutoFixUndo) {
                    aiCompletionWord = completed
                    stripOwner = PredictionStripOwner.AiCompletion
                    prediction3?.text = completed
                }
            }
        }
    }

    private fun showAutoFixBanner(label: String, colorHex: String) {
        prediction1?.text = ""
        prediction2?.text = label
        prediction3?.text = ""
        predictionStrip?.setBackgroundColor(Color.parseColor(colorHex))
        prediction2?.setTextColor(Color.WHITE)
    }

    private fun resetStripToNone() {
        nextWordCandidates = emptyList()
        aiCompletionWord = null
        stripOwner = PredictionStripOwner.None

        val defaultColor = ContextCompat.getColor(context, R.color.keyboard_key_text)
        predictionStrip?.setBackgroundColor(Color.TRANSPARENT)
        prediction1?.setTextColor(defaultColor)
        prediction2?.setTextColor(defaultColor)
        prediction3?.setTextColor(defaultColor)
        prediction1?.text = ""
        prediction2?.text = ""
        prediction3?.text = ""
    }
}

package com.tinydictation.android.service

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import com.tinydictation.android.R
import com.tinydictation.android.SettingsActivity
import com.tinydictation.android.commands.VoiceCommandProcessor
import com.tinydictation.android.history.ClipboardHistoryManager
import com.tinydictation.android.history.TranscriptionHistoryManager
import com.tinydictation.android.service.keyboard.AiAssistController
import com.tinydictation.android.service.keyboard.DictationBarController
import com.tinydictation.android.service.keyboard.ImeActionsHelper
import com.tinydictation.android.service.keyboard.KeyRepeatHelper
import com.tinydictation.android.service.keyboard.KeyboardHost
import com.tinydictation.android.service.keyboard.KeyboardPopupController
import com.tinydictation.android.service.keyboard.MicGestureController
import com.tinydictation.android.service.keyboard.MicVisualState
import com.tinydictation.android.service.keyboard.PanelsController
import com.tinydictation.android.service.keyboard.QwertyPanelController
import com.tinydictation.android.transcription.TranscriptionManager
import com.tinydictation.android.util.DebugLog
import com.tinydictation.android.util.PreferenceManager
import com.tinydictation.core.PanelTab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.math.abs

class DictationKeyboardService : InputMethodService(), ClipboardHistoryManager.OnClipboardHistoryChangedListener {

    companion object {
        private const val TAG = "TinyDictation"
        private const val LANGUAGE_RESTART_DELAY_MS = 150L
        private const val AUTO_START_DELAY_MS = 100L
        private const val TERMINAL_DEDUP_WINDOW_MS = 2000L
        private const val INTERNAL_BUFFER_MAX_CHARS = 100

        const val ACTION_PASTE_TEXT = "com.tinydictation.ACTION_PASTE_TEXT"
        const val EXTRA_TEXT = "text"

        @Volatile
        private var instance: DictationKeyboardService? = null

        fun getInstance(): DictationKeyboardService? = instance

        fun isServiceRunning(): Boolean = instance != null

        fun commitText(text: String): Boolean {
            Log.d(TAG, "commitText requested: $text")
            return instance?.commitTextInternal(text) ?: run {
                Log.e(TAG, "Cannot commit text - keyboard service not running")
                false
            }
        }

        fun canCommitText(): Boolean = instance?.currentInputConnection != null

        fun pasteText(text: String): Boolean = instance?.commitTextInternal(text) ?: false

        @Volatile
        var pendingPasteText: String? = null
    }

    private val terminalPackages = setOf(
        "com.server.auditor",
        "com.termius",
        "org.connectbot",
        "com.sonelli.juicessh",
        "com.termux",
        "yarolegovich.materialterminal",
        "com.offsec.nethunter.kex"
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val dictationStartHandler = Handler(Looper.getMainLooper())
    private val languageSwitchHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var micButton: FrameLayout? = null
    private var dictationBarController: DictationBarController? = null
    private var qwertyPanelController: QwertyPanelController? = null
    private var panelsController: PanelsController? = null
    private var keyRepeatHelper: KeyRepeatHelper? = null
    private var aiAssistController: AiAssistController? = null
    private lateinit var imeActions: ImeActionsHelper
    private var autocorrectManager: AutocorrectManager? = null
    private var clipboardHistoryManager: ClipboardHistoryManager? = null
    private var transcriptionManager: TranscriptionManager? = null

    private var lastInterimLength = 0
    private var isRecording = false
    private var isProcessing = false
    private var isStandby = false
    private var isMuteLocked = false
    private var wasAutoMutedByPlayback = false
    private var audioPlaybackCallback: AudioManager.AudioPlaybackCallback? = null

    private var isPushToTalkMode = false
    private var languageSwitchRunnable: Runnable? = null

    private val micGestureController = MicGestureController(
        isPttMode = { isPushToTalkMode },
        callbacks = object : MicGestureController.Callbacks {
            override fun onToggleMute() = toggleMute()
            override fun onEnterPttMode() = enterPushToTalkMode()
            override fun onExitPttMode() = exitPushToTalkMode()
            override fun onStartPttBuffering() = startPttBuffering()
            override fun onStartPttStreaming() = startPttStreaming()
            override fun onStopPtt(discard: Boolean) = stopPttBuffering(discard)
        }
    )

    private var isTerminalApp = false
    private var isUrlField = false
    private var lastFinalText = ""
    private var lastFinalTime = 0L
    private var pendingBackspaceSelections = 0
    private val internalTextBuffer = StringBuilder()

    private var isScreenOffReceiverRegistered = false
    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF) {
                stopDictation()
            }
        }
    }

    private val pasteTextReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_PASTE_TEXT) {
                val text = intent.getStringExtra(EXTRA_TEXT)
                if (!text.isNullOrEmpty()) {
                    Log.i(TAG, "Received paste request: ${text.take(50)}...")
                    DebugLog.i("DictationKeyboardService: Pasting ${text.length} chars from history")
                    if (currentInputConnection != null) {
                        commitTextInternal(text)
                    } else {
                        Log.i(TAG, "No input connection, storing for pending paste")
                        DebugLog.i("DictationKeyboardService: Storing pending paste (keyboard hidden)")
                        pendingPasteText = text
                    }
                }
            }
        }
    }

    private val keyboardHost = object : KeyboardHost {
        override fun inputConnection(): InputConnection? = currentInputConnection
        override fun editorInfo(): EditorInfo? = currentInputEditorInfo
        override fun windowToken(): IBinder? = window?.window?.attributes?.token
        override fun allowsCloudText(): Boolean = this@DictationKeyboardService.allowsCloudText()
        override fun readEditorText(readText: () -> String?): String? =
            this@DictationKeyboardService.readEditorText(readText)
        override fun isTerminalApp(): Boolean = isTerminalApp
        override fun isUrlField(): Boolean = isUrlField
        override fun autocorrectManager(): AutocorrectManager? = autocorrectManager
        override fun commitText(text: String): Boolean = commitTextInternal(text)
        override fun trackTypedText(text: String) = this@DictationKeyboardService.trackTypedText(text)
        override fun internalBufferText(): String = internalTextBuffer.toString()
        override fun replaceInternalBuffer(text: String) {
            internalTextBuffer.clear()
            internalTextBuffer.append(text)
        }
        override fun sendKeyEvent(keyCode: Int) = sendDownUpKeyEvents(keyCode)
    }

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "DictationKeyboardService onCreate")
        DebugLog.i("DictationKeyboardService: Service created")
        instance = this

        ContextCompat.registerReceiver(
            this,
            screenOffReceiver,
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        isScreenOffReceiverRegistered = true
        LocalBroadcastManager.getInstance(this).registerReceiver(pasteTextReceiver, IntentFilter(ACTION_PASTE_TEXT))

        initializeTranscriptionManager()

        isPushToTalkMode = PreferenceManager(this).getPushToTalkEnabled()
        if (isPushToTalkMode) {
            DebugLog.i("DictationKeyboardService: PTT mode loaded from preferences")
        }

        clipboardHistoryManager = ClipboardHistoryManager.getInstance(this).also { it.startListening() }
        imeActions = ImeActionsHelper(this)
        aiAssistController = AiAssistController(this, serviceScope, keyboardHost)
        registerAudioPlaybackCallback()
    }

    override fun onDestroy() {
        Log.i(TAG, "DictationKeyboardService onDestroy")
        DebugLog.i("DictationKeyboardService: Service destroyed")

        stopDictation()
        transcriptionManager = null

        if (isScreenOffReceiverRegistered) {
            unregisterReceiver(screenOffReceiver)
            isScreenOffReceiverRegistered = false
        }

        clipboardHistoryManager?.removeOnHistoryChangedListener(this)
        clipboardHistoryManager?.stopListening()
        clipboardHistoryManager = null

        unregisterAudioPlaybackCallback()
        LocalBroadcastManager.getInstance(this).unregisterReceiver(pasteTextReceiver)

        if (::imeActions.isInitialized) {
            imeActions.releaseWakeLock()
        }

        instance = null
        aiAssistController?.release().also { aiAssistController = null }
        teardownViewControllers()
        serviceScope.cancel()
        mainHandler.removeCallbacksAndMessages(null)
        micGestureController.reset()
        dictationStartHandler.removeCallbacksAndMessages(null)
        languageSwitchHandler.removeCallbacksAndMessages(null)
        languageSwitchRunnable = null

        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        Log.i(TAG, "DictationKeyboardService onCreateInputView")
        DebugLog.d("DictationKeyboardService: Creating input view")

        window?.window?.let { w ->
            w.navigationBarColor = Color.BLACK
            w.decorView?.setBackgroundColor(Color.BLACK)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                w.isNavigationBarContrastEnforced = false
            }
        }

        return try {
            teardownViewControllers()
            val root = layoutInflater.inflate(R.layout.view_keyboard, null)
            micButton = root.findViewById(R.id.btnKeyboardMic)

            val currentLang = PreferenceManager(this).getLanguage()
            if (autocorrectManager == null) {
                autocorrectManager = AutocorrectManager(this, currentLang)
            }
            autocorrectManager?.setLanguage(currentLang)

            val aiAssist = aiAssistController ?: AiAssistController(this, serviceScope, keyboardHost).also {
                aiAssistController = it
            }
            val bar = DictationBarController(this, root).also { dictationBarController = it }
            val repeatHelper = KeyRepeatHelper(
                onBackspace = { sendBackspace() },
                onDeleteWord = { deleteWord() },
                onCursorKey = { keyCode -> sendDownUpKeyEvents(keyCode) }
            ).also { keyRepeatHelper = it }

            val tabbedPanel = root.findViewById<View>(R.id.keyboardTabbedPanel)
            val qwertyPanel = tabbedPanel?.findViewById<View>(R.id.qwertyPanel)
            val pagesContainer = tabbedPanel?.findViewById<FrameLayout>(R.id.keyboardPagesContainer)

            aiAssist.resetForInputChange(cancelImprove = false)
            aiAssist.bindViews(qwertyPanel, tabbedPanel, root.findViewById<ImageView>(R.id.ivImprove))

            if (qwertyPanel != null && tabbedPanel != null) {
                val popups = KeyboardPopupController(this, tabbedPanel, pagesContainer)
                qwertyPanelController = QwertyPanelController(
                    this, qwertyPanel, popups, repeatHelper, keyboardHost, aiAssist
                ).also { it.setup() }
            }

            val panels = PanelsController(
                context = this,
                rootView = root,
                keyRepeatHelper = repeatHelper,
                host = keyboardHost,
                onClipboardPanelReady = { clipboardHistoryManager?.addOnHistoryChangedListener(this) }
            ).also { panelsController = it }
            panels.setup(onSwipeDismiss = { toggleKeyboardPanel() })

            setupDictationBarHandlers(root, bar, repeatHelper)
            bar.setupSwipeUpToOpen(
                isPanelOpen = { panels.isKeyboardPanelVisible },
                onOpenPanel = { toggleKeyboardPanel() }
            )

            applyTheme()
            bar.applyCompactMode()
            bar.applyButtonVisibility()
            updateMicButton()
            updateLanguageButton()
            bar.setupVersionDisplay()
            bar.scrollDictationBarToDefault()

            root.post {
                var parentView = root.parent as? View
                while (parentView != null) {
                    parentView.setBackgroundColor(Color.BLACK)
                    parentView = parentView.parent as? View
                }
            }
            root
        } catch (e: Exception) {
            imeActions.buildErrorFallbackView(e)
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        Log.d(TAG, "DictationKeyboardService onStartInputView - field: ${info?.fieldName}")
        DebugLog.d("DictationKeyboardService: onStartInputView called, restarting=$restarting")

        val inputType = info?.inputType ?: 0
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        val wasUrlField = isUrlField
        isUrlField = variation == InputType.TYPE_TEXT_VARIATION_URI ||
            variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
            variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
        if (isUrlField != wasUrlField) {
            DebugLog.d("DictationKeyboardService: URL field detection: $isUrlField (variation=$variation)")
        }

        pendingBackspaceSelections = 0
        autocorrectManager?.onWordBoundary()
        if (!restarting) {
            internalTextBuffer.clear()
            DebugLog.d("DictationKeyboardService: Cleared internal text buffer (new session)")
        }

        val currentPackage = info?.packageName ?: ""
        val wasTerminalApp = isTerminalApp
        isTerminalApp = terminalPackages.any { currentPackage.startsWith(it) }
        if (isTerminalApp != wasTerminalApp) {
            transcriptionManager?.setTerminalMode(isTerminalApp)
            if (isTerminalApp) {
                lastFinalText = ""
                lastFinalTime = 0L
            }
        }

        pendingPasteText?.let { text ->
            Log.i(TAG, "Pasting pending text: ${text.take(50)}...")
            DebugLog.i("DictationKeyboardService: Pasting pending text (${text.length} chars)")
            pendingPasteText = null
            commitTextInternal(text)
        }

        updateMicButton()
        updateLanguageButton()
        dictationBarController?.updateKeyboardButtonState(panelsController?.isKeyboardPanelVisible == true)
        dictationBarController?.updateEmojiButtonState(panelsController?.isEmojiPanelVisible == true)
        qwertyPanelController?.updateNumberRowVisibility()
        panelsController?.onStartInputView(restarting)
        scheduleAutoStartDictation()
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        pendingBackspaceSelections = 0
        if (!restarting || !allowsCloudText()) {
            aiAssistController?.resetForInputChange(cancelImprove = false)
            autocorrectManager?.onWordBoundary()
            autocorrectManager?.clearUndoState()
            internalTextBuffer.clear()
        }
        Log.d(TAG, "DictationKeyboardService onStartInput - inputType: ${attribute?.inputType}")
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)

        val isExpectedBackspace = pendingBackspaceSelections > 0 &&
            oldSelStart == oldSelEnd &&
            newSelStart == newSelEnd &&
            oldSelStart - newSelStart == 1
        if (isExpectedBackspace) {
            pendingBackspaceSelections--
            return
        }
        pendingBackspaceSelections = 0

        if (abs(newSelStart - oldSelStart) > 2) {
            autocorrectManager?.clearUndoState()
            autocorrectManager?.onWordBoundary()
        }
        if (newSelStart < oldSelStart && autocorrectManager?.getCurrentWord()?.isNotEmpty() == true) {
            autocorrectManager?.onWordBoundary()
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        aiAssistController?.resetForInputChange(cancelImprove = true)
        qwertyPanelController?.release()
        Log.d(TAG, "DictationKeyboardService onFinishInputView")
        DebugLog.d("DictationKeyboardService: Finished input view")
        stopDictation()
    }

    override fun onClipboardHistoryChanged() {
        panelsController?.onClipboardHistoryChanged()
    }

    fun refreshStatus() {
        updateMicButton()
        updateLanguageButton()
    }

    fun refreshTheme() {
        DebugLog.i("DictationKeyboardService: Refreshing theme from settings change")
        applyTheme()
    }

    private fun teardownViewControllers() {
        clipboardHistoryManager?.removeOnHistoryChangedListener(this)
        qwertyPanelController?.release().also { qwertyPanelController = null }
        panelsController?.release().also { panelsController = null }
        dictationBarController?.release().also { dictationBarController = null }
        keyRepeatHelper?.release().also { keyRepeatHelper = null }
    }

    private fun applyTheme() {
        val bar = dictationBarController ?: return
        val colors = bar.applyTheme()
        val rippleFactory = bar::createKeyRippleDrawable
        qwertyPanelController?.applyTheme(colors, rippleFactory)
        panelsController?.applyTheme(colors, rippleFactory)
    }

    private fun setupDictationBarHandlers(
        root: View,
        bar: DictationBarController,
        repeatHelper: KeyRepeatHelper
    ) {
        micButton?.setOnTouchListener { view, event -> micGestureController.handleTouch(view, event) }
        root.findViewById<FrameLayout>(R.id.btnLanguage)?.setOnClickListener { toggleLanguage() }
        root.findViewById<FrameLayout>(R.id.btnBackspace)?.setOnTouchListener { _, event ->
            repeatHelper.handleBackspaceTouch(event)
        }
        root.findViewById<FrameLayout>(R.id.btnSelectAll)?.setOnClickListener { selectAll() }
        root.findViewById<FrameLayout>(R.id.btnHistory)?.let { historyBtn ->
            historyBtn.setOnClickListener {
                if (panelsController?.isKeyboardPanelVisible != true) {
                    toggleKeyboardPanel()
                }
                panelsController?.switchToTab(PanelTab.HISTORY)
            }
            historyBtn.setOnLongClickListener {
                openSettings()
                true
            }
        }
        root.findViewById<FrameLayout>(R.id.btnEnter)?.setOnClickListener { sendEnterKey() }
        root.findViewById<FrameLayout>(R.id.btnSpace)?.setOnClickListener {
            autocorrectManager?.onWordBoundary()
            currentInputConnection?.commitText(" ", 1)
        }
        root.findViewById<FrameLayout>(R.id.btnEmoji)?.setOnClickListener { toggleEmojiPanel() }
        root.findViewById<FrameLayout>(R.id.btnKeyboard)?.setOnClickListener { toggleKeyboardPanel() }
        root.findViewById<FrameLayout>(R.id.btnSwitchBack)?.setOnClickListener {
            imeActions.switchToPreviousKeyboard(window?.window?.attributes?.token)
        }
        root.findViewById<FrameLayout>(R.id.btnImprove)?.setOnClickListener { aiAssistController?.improveText() }
        root.findViewById<FrameLayout>(R.id.btnScreenAwake)?.setOnClickListener {
            bar.updateScreenAwakeButton(imeActions.toggleScreenAwake())
        }
        bar.updateScreenAwakeButton(imeActions.isScreenAwake)
    }

    private fun toggleEmojiPanel() {
        val visible = panelsController?.toggleEmojiPanel() == true
        dictationBarController?.updateKeyboardButtonState(panelsController?.isKeyboardPanelVisible == true)
        dictationBarController?.updateEmojiButtonState(visible)
    }

    private fun toggleKeyboardPanel() {
        val visible = panelsController?.toggleKeyboardPanel() == true
        if (visible) wasAutoMutedByPlayback = false
        dictationBarController?.updateKeyboardButtonState(visible)
        dictationBarController?.updateEmojiButtonState(panelsController?.isEmojiPanelVisible == true)

        if (visible && !isMuteLocked && !isPushToTalkMode) {
            isMuteLocked = true
            if (isRecording || isProcessing || isStandby) {
                transcriptionManager?.stopListening()
                isRecording = false
                isProcessing = false
                isStandby = false
            }
            updateMicButton()
            DebugLog.i("DictationKeyboardService: Auto-muted mic for typing")
        }

        if (visible) {
            qwertyPanelController?.updateNumberRowVisibility()
        } else {
            qwertyPanelController?.resetOnPanelHidden()
        }
    }

    private fun initializeTranscriptionManager() {
        val prefs = PreferenceManager(this)
        val apiKey = prefs.getApiKey().orEmpty()
        if (apiKey.isBlank() && !prefs.hasCohereApiKey()) {
            Log.w(TAG, "No API key configured, TranscriptionManager not initialized")
            DebugLog.w("DictationKeyboardService: No API key, skipping TranscriptionManager init")
            return
        }

        Log.i(TAG, "Initializing TranscriptionManager")
        DebugLog.i("DictationKeyboardService: Initializing TranscriptionManager")

        transcriptionManager = TranscriptionManager(
            apiKey = apiKey,
            onTranscript = { text, isFinal -> handleTranscript(text, isFinal, prefs) },
            onError = { error -> handleTranscriptionError(error) },
            onStateChange = { state -> handleTranscriptionState(state) },
            context = this,
            onSilenceAutoStop = {
                Log.i(TAG, "Silence auto-stop triggered")
                DebugLog.i("DictationKeyboardService: Silence auto-stop triggered")
                mainHandler.post {
                    transcriptionManager?.stopListening()
                    isRecording = false
                    isProcessing = false
                    updateMicButton()
                }
            }
        )

        if (isTerminalApp) {
            transcriptionManager?.setTerminalMode(true)
            DebugLog.i("DictationKeyboardService: Applied terminal mode to new TranscriptionManager")
        }
    }

    private fun handleTranscript(text: String, isFinal: Boolean, prefs: PreferenceManager) {
        Log.d(TAG, "Transcript received - isFinal: $isFinal, text: $text")
        mainHandler.post {
            if (text.isNotBlank()) {
                dictationBarController?.setTranscriptionError(null)
            }
            if (!isFinal && text.isNotBlank()) {
                if (isTerminalApp) return@post
                val ic = currentInputConnection ?: return@post
                if (lastInterimLength > 0) ic.deleteSurroundingText(lastInterimLength, 0)
                ic.commitText(text, 1)
                lastInterimLength = text.length
            } else if (isFinal && text.isNotBlank()) {
                val ic = currentInputConnection ?: return@post
                if (isTerminalApp) {
                    val now = System.currentTimeMillis()
                    if (text == lastFinalText && now - lastFinalTime < TERMINAL_DEDUP_WINDOW_MS) {
                        DebugLog.d("DictationKeyboardService: Skipping duplicate final in terminal:", "'$text'")
                        return@post
                    }
                    lastFinalText = text
                    lastFinalTime = now
                }
                if (lastInterimLength > 0) {
                    ic.deleteSurroundingText(lastInterimLength, 0)
                    lastInterimLength = 0
                }

                val result = VoiceCommandProcessor.process(text, currentInputConnection) { sendDownUpKeyEvents(it) }
                when (result) {
                    is VoiceCommandProcessor.CommandResult.Executed ->
                        DebugLog.i("DictationKeyboardService: Voice command executed for", "'$text'")
                    is VoiceCommandProcessor.CommandResult.Failed ->
                        DebugLog.w("DictationKeyboardService: Voice command failed -", result.reason)
                    is VoiceCommandProcessor.CommandResult.NotACommand -> {
                        commitTextInternal("$text ")
                        TranscriptionHistoryManager.getInstance(this).save(text, prefs.getLanguage())
                        DebugLog.i("DictationKeyboardService: Saved transcription to history")
                    }
                }
            }
        }
    }

    private fun handleTranscriptionError(error: String) {
        Log.e(TAG, "Transcription error: $error")
        DebugLog.e("DictationKeyboardService: Transcription error -", error)
        mainHandler.post {
            Toast.makeText(this, error, Toast.LENGTH_LONG).show()
            dictationBarController?.setTranscriptionError(error)
            val state = transcriptionManager?.getState()
            isRecording = transcriptionManager?.isListening() == true
            isProcessing = state == TranscriptionManager.TranscriptionState.TRANSCRIBING
            isStandby = state == TranscriptionManager.TranscriptionState.STANDBY
            updateMicButton()
        }
    }

    private fun handleTranscriptionState(state: TranscriptionManager.TranscriptionState) {
        Log.d(TAG, "Transcription state changed: $state")
        mainHandler.post {
            isRecording = state == TranscriptionManager.TranscriptionState.STANDBY ||
                state == TranscriptionManager.TranscriptionState.LISTENING ||
                state == TranscriptionManager.TranscriptionState.TRANSCRIBING
            isProcessing = state == TranscriptionManager.TranscriptionState.TRANSCRIBING
            isStandby = state == TranscriptionManager.TranscriptionState.STANDBY
            if (state == TranscriptionManager.TranscriptionState.IDLE) {
                lastInterimLength = 0
            }
            updateMicButton()
        }
    }

    private fun scheduleAutoStartDictation() {
        if (isRecording || isProcessing || isMuteLocked || isPushToTalkMode) return
        dictationStartHandler.postDelayed({
            if (!isRecording && !isProcessing && !isMuteLocked && !isPushToTalkMode) {
                Log.i(TAG, "Auto-starting dictation on keyboard open")
                DebugLog.i("DictationKeyboardService: Auto-starting dictation")
                startListeningIfPermitted("Auto-start failed", showToast = false)
                updateMicButton()
            }
        }, AUTO_START_DELAY_MS)
    }

    private fun startListeningIfPermitted(logContext: String, showToast: Boolean): Boolean {
        if (transcriptionManager == null) {
            initializeTranscriptionManager()
        }
        val manager = transcriptionManager ?: return false
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            return try {
                manager.startListening()
                true
            } catch (e: SecurityException) {
                Log.e(TAG, "$logContext - mic permission denied", e)
                DebugLog.e("DictationKeyboardService: $logContext - ${e.message}")
                false
            } catch (e: Exception) {
                Log.e(TAG, logContext, e)
                DebugLog.e("DictationKeyboardService: $logContext - ${e.message}")
                if (showToast) {
                    Toast.makeText(this, "Failed to start recording: ${e.message}", Toast.LENGTH_SHORT).show()
                }
                false
            }
        }
        return false
    }

    private fun toggleMute() {
        wasAutoMutedByPlayback = false
        isMuteLocked = !isMuteLocked
        if (isMuteLocked) {
            if (isRecording || isProcessing || isStandby) {
                transcriptionManager?.stopListening()
                isRecording = false
                isProcessing = false
                isStandby = false
            }
            Log.i(TAG, "Mic muted")
            DebugLog.i("DictationKeyboardService: Mic muted via tap")
        } else {
            Log.i(TAG, "Mic unmuted - starting dictation")
            DebugLog.i("DictationKeyboardService: Mic unmuted via tap")
            startListeningIfPermitted("Error starting listening after unmute", showToast = true)
        }
        updateMicButton()
    }

    private fun registerAudioPlaybackCallback() {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val callback = object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
                val hasActivePlayback = configs.isNotEmpty()
                mainHandler.post {
                    if (hasActivePlayback && !isMuteLocked && !isPushToTalkMode &&
                        (isRecording || isProcessing || isStandby)
                    ) {
                        wasAutoMutedByPlayback = true
                        isMuteLocked = true
                        transcriptionManager?.stopListening()
                        isRecording = false
                        isProcessing = false
                        isStandby = false
                        updateMicButton()
                        DebugLog.i("DictationKeyboardService: Auto-muted — phone playing audio")
                    } else if (!hasActivePlayback && wasAutoMutedByPlayback && isMuteLocked) {
                        wasAutoMutedByPlayback = false
                        isMuteLocked = false
                        startListeningIfPermitted("Error restarting after audio playback ended", showToast = false)
                        updateMicButton()
                        DebugLog.i("DictationKeyboardService: Auto-unmuted — phone audio stopped")
                    }
                }
            }
        }
        audioPlaybackCallback = callback
        audioManager.registerAudioPlaybackCallback(callback, mainHandler)
        DebugLog.d("DictationKeyboardService: Audio playback callback registered")
    }

    private fun unregisterAudioPlaybackCallback() {
        audioPlaybackCallback?.let { callback ->
            val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            audioManager?.unregisterAudioPlaybackCallback(callback)
            DebugLog.d("DictationKeyboardService: Audio playback callback unregistered")
        }
        audioPlaybackCallback = null
    }

    private fun enterPushToTalkMode() {
        wasAutoMutedByPlayback = false
        isPushToTalkMode = true
        PreferenceManager(this).setPushToTalkEnabled(true)

        if (isRecording || isProcessing || isStandby) {
            transcriptionManager?.stopListening()
            isRecording = false
            isProcessing = false
            isStandby = false
        }
        isMuteLocked = false

        performMicHaptic()
        Toast.makeText(this, "Push-to-talk mode", Toast.LENGTH_SHORT).show()
        Log.i(TAG, "Entered push-to-talk mode")
        DebugLog.i("DictationKeyboardService: Entered PTT mode")
        updateMicButton()
    }

    private fun exitPushToTalkMode() {
        isPushToTalkMode = false
        PreferenceManager(this).setPushToTalkEnabled(false)

        performMicHaptic()
        Toast.makeText(this, "Normal dictation mode", Toast.LENGTH_SHORT).show()
        Log.i(TAG, "Exited push-to-talk mode")
        DebugLog.i("DictationKeyboardService: Exited PTT mode")
        startListeningIfPermitted("Error starting after PTT exit", showToast = false)
        updateMicButton()
    }

    private fun startPttBuffering() {
        if (transcriptionManager == null) {
            initializeTranscriptionManager()
        }
        val manager = transcriptionManager ?: return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            try {
                manager.startBufferingOnly()
                updateMicButton()
            } catch (e: SecurityException) {
                Log.e(TAG, "PTT buffering missing audio permission", e)
                micGestureController.reset()
            } catch (e: Exception) {
                Log.e(TAG, "PTT buffering start failed", e)
                DebugLog.e("DictationKeyboardService: PTT buffering failed - ${e.message}")
                micGestureController.reset()
            }
        } else {
            micGestureController.reset()
        }
    }

    private fun startPttStreaming() {
        transcriptionManager?.let { manager ->
            manager.startDirectStreaming()
            performMicHaptic()
            updateMicButton()
        }
    }

    private fun stopPttBuffering(discard: Boolean) {
        transcriptionManager?.stopBuffering(discard)
        isRecording = false
        isProcessing = false
        isStandby = false
        updateMicButton()
    }

    private fun performMicHaptic() {
        micButton?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    private fun updateMicButton() {
        val visualState = when {
            isPushToTalkMode && micGestureController.isPttRecording && micGestureController.pttStreamingStarted ->
                MicVisualState.PTT_STREAMING
            isPushToTalkMode && micGestureController.isPttRecording -> MicVisualState.PTT_BUFFERING
            isPushToTalkMode -> MicVisualState.PTT_IDLE
            isMuteLocked -> MicVisualState.MUTED
            isProcessing -> MicVisualState.STREAMING
            isStandby -> MicVisualState.STANDBY
            isRecording -> MicVisualState.STREAMING
            else -> MicVisualState.IDLE
        }
        dictationBarController?.updateMicButton(visualState)
    }

    private fun toggleLanguage() {
        Log.i(TAG, "DictationKeyboardService: Toggle language")
        DebugLog.i("DictationKeyboardService: Toggling language")

        val prefs = PreferenceManager(this)
        val newLang = if (prefs.getLanguage() == "en") "de" else "en"
        prefs.setLanguage(newLang)
        autocorrectManager?.setLanguage(newLang)

        if (isRecording || isProcessing) {
            Log.i(TAG, "Restarting mic to apply language change")
            DebugLog.i("DictationKeyboardService: Restarting mic for language change")
            transcriptionManager?.stopListening()
            isRecording = false
            isProcessing = false
            isStandby = false
            updateMicButton()

            languageSwitchRunnable?.let { languageSwitchHandler.removeCallbacks(it) }
            val restartRunnable = Runnable {
                if (startListeningIfPermitted("Failed to restart after language change", showToast = false)) {
                    isRecording = true
                    isStandby = true
                    updateMicButton()
                    DebugLog.i("DictationKeyboardService: Restarted after language change")
                }
            }
            languageSwitchRunnable = restartRunnable
            languageSwitchHandler.postDelayed(restartRunnable, LANGUAGE_RESTART_DELAY_MS)
        } else {
            transcriptionManager?.setLanguage(newLang)
        }

        updateLanguageButton()
        Log.i(TAG, "Language changed to: $newLang")
    }

    private fun updateLanguageButton() {
        val lang = PreferenceManager(this).getLanguage()
        dictationBarController?.updateLanguageButton(lang)
        qwertyPanelController?.updateLanguageLabel(lang)
    }

    private fun openSettings() {
        Log.i(TAG, "DictationKeyboardService: Opening settings")
        DebugLog.i("DictationKeyboardService: Long press - opening settings")
        startActivity(Intent(this, SettingsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    private fun deleteWord() {
        if (!allowsCloudText()) {
            sendBackspace()
            return
        }
        Log.i(TAG, "DictationKeyboardService: Delete word")
        DebugLog.d("DictationKeyboardService: Deleting word")
        imeActions.deleteWordBeforeCursor(currentInputConnection)
    }

    private fun sendBackspace() {
        val undo = autocorrectManager?.lastAutocorrect
        if (undo != null && autocorrectManager?.onBackspace() == true) {
            val ic = currentInputConnection
            if (ic != null) {
                ic.beginBatchEdit()
                ic.deleteSurroundingText(undo.replacement.length + 1, 0)
                ic.commitText(undo.original, 1)
                ic.endBatchEdit()
                DebugLog.d("DictationKeyboardService: Undid autocorrect", "'${undo.replacement}' → '${undo.original}'")
                return
            }
        }

        autocorrectManager?.onBackspace()
        pendingBackspaceSelections++
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        val deleteCount = minOf(1, internalTextBuffer.length)
        if (deleteCount > 0) {
            internalTextBuffer.delete(internalTextBuffer.length - deleteCount, internalTextBuffer.length)
        }
    }

    private fun selectAll() {
        Log.i(TAG, "DictationKeyboardService: Select all")
        DebugLog.d("DictationKeyboardService: Selecting all text")
        currentInputConnection?.performContextMenuAction(android.R.id.selectAll)
    }

    private fun sendEnterKey() {
        Log.i(TAG, "DictationKeyboardService: Enter key")
        DebugLog.d("DictationKeyboardService: Sending enter key")
        sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
    }

    private fun trackTypedText(text: String) {
        if (!allowsCloudText()) return
        internalTextBuffer.append(text)
        if (internalTextBuffer.length > INTERNAL_BUFFER_MAX_CHARS) {
            internalTextBuffer.delete(0, internalTextBuffer.length - INTERNAL_BUFFER_MAX_CHARS)
        }
    }

    private fun allowsCloudText(): Boolean {
        val info = currentInputEditorInfo ?: return false
        return EditorPrivacy.allowsCloudText(info.inputType, info.imeOptions)
    }

    private fun readEditorText(readText: () -> String?): String? {
        val info = currentInputEditorInfo ?: return null
        return EditorPrivacy.readTextIfAllowed(info.inputType, info.imeOptions, readText)
    }

    private fun stopDictation() {
        if (wasAutoMutedByPlayback) {
            wasAutoMutedByPlayback = false
            isMuteLocked = false
        }
        dictationStartHandler.removeCallbacksAndMessages(null)
        languageSwitchHandler.removeCallbacksAndMessages(null)
        languageSwitchRunnable = null
        if (micGestureController.isPttRecording) {
            transcriptionManager?.stopBuffering(discard = true)
        }
        micGestureController.reset()
        transcriptionManager?.stopListening()
        isRecording = false
        isProcessing = false
        isStandby = false
        updateMicButton()
    }

    private fun commitTextInternal(text: String): Boolean {
        val ic = currentInputConnection
        if (ic == null) {
            Log.e(TAG, "Cannot commit text - no input connection")
            DebugLog.e("DictationKeyboardService: No input connection for commit")
            return false
        }

        return try {
            val result = ic.commitText(text, 1)
            if (result) {
                Log.d(TAG, "Text committed successfully: ${text.take(50)}...")
                DebugLog.d("DictationKeyboardService: Committed ${text.length} chars")
            } else {
                Log.e(TAG, "commitText returned false")
                DebugLog.e("DictationKeyboardService: commitText returned false")
            }
            result
        } catch (e: Exception) {
            Log.e(TAG, "Error committing text", e)
            DebugLog.e("DictationKeyboardService: Error committing - ${e.message}")
            false
        }
    }
}

package com.tinydictation.android.util

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.tinydictation.android.transcription.DeepgramUsage
import com.tinydictation.android.transcription.StreamedUsage
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

class PreferenceManager(context: Context) {

    companion object {
        private const val TAG = "TinyDictation"
        private val deepgramUsageLock = Any()
        private val prefsInitLock = Any()

        @Volatile
        private var cachedPlainPrefs: SharedPreferences? = null

        @Volatile
        private var cachedSecurePrefs: SharedPreferences? = null

        private const val STREAMED_BYTES_PREFIX = "deepgram_streamed_bytes_"
        private const val STREAMED_REQUESTS_PREFIX = "deepgram_streamed_requests_"

        private const val PLAIN_PREFS_FILE_NAME = "tiny_dictation_prefs"
        private const val SECURE_PREFS_FILE_NAME = "tiny_dictation_secure_prefs"
        private const val PREF_MIGRATED_PLAIN = "plain_prefs_migrated"

        private const val KEY_API_KEY = "deepgram_api_key"
        private const val KEY_VAD_SENSITIVITY = "vad_sensitivity"
        private const val KEY_AUTO_PUNCTUATION = "auto_punctuation"
        private const val KEY_SMART_FORMAT = "smart_format"
        private const val KEY_LANGUAGE = "language"
        private const val KEY_ENDPOINTING_MS = "endpointing_ms"
        private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"
        private const val KEY_TRANSCRIPTION_ENGINE = "transcription_engine"
        private const val KEY_USE_HEADPHONE_MIC = "use_headphone_mic"
        private const val KEY_SHOW_NOTE_BUBBLE = "show_note_bubble"
        private const val KEY_NOTE_APP_PACKAGE = "note_app_package"
        private const val KEY_SIMULATE_TYPING = "simulate_typing"
        private const val KEY_HIDE_BUBBLES = "hide_bubbles"
        private const val KEY_KEYBOARD_THEME = "keyboard_theme"
        private const val KEY_DICTATION_MODE = "dictation_mode"
        private const val KEY_PAUSE_MEDIA_DURING_DICTATION = "pause_media_during_dictation"
        private const val KEY_BAR_ORIENTATION = "bar_orientation"
        private const val KEY_BAR_TRANSPARENCY = "bar_transparency"
        private const val KEY_SILENCE_AUTO_STOP_MS = "silence_auto_stop_ms"
        
        private const val KEY_SHOW_NUMBER_ROW = "show_number_row"
        
        private const val KEY_COMPACT_DICTATION_BAR = "compact_dictation_bar"
        private const val KEY_PREDICTION_STRIP_ENABLED = "prediction_strip_enabled"
        private const val KEY_AUTOCORRECT_ENABLED = "autocorrect_enabled"
        private const val KEY_AI_NEXT_WORD_ENABLED = "ai_next_word_enabled"
        private const val KEY_AI_WORD_COMPLETION_ENABLED = "ai_word_completion_enabled"
        private const val KEY_AUTO_FIX_ENABLED = "auto_fix_enabled"
        private const val KEY_PUSH_TO_TALK = "push_to_talk_enabled"
        private const val KEY_PANEL_CLAUDE_ENABLED = "panel_claude_enabled"
        private const val KEY_PANEL_SHELL_ENABLED = "panel_shell_enabled"
        private const val KEY_PANEL_SNIPPETS_ENABLED = "panel_snippets_enabled"
        private const val KEY_PANEL_CLIPBOARD_ENABLED = "panel_clipboard_enabled"
        private const val KEY_PANEL_HISTORY_ENABLED = "panel_history_enabled"

        private const val KEY_BTN_SWITCH_BACK = "btn_switch_back_enabled"
        private const val KEY_BTN_SELECT_ALL = "btn_select_all_enabled"
        private const val KEY_BTN_EMOJI = "btn_emoji_enabled"
        private const val KEY_BTN_SPACE = "btn_space_enabled"
        private const val KEY_BTN_LANGUAGE = "btn_language_enabled"
        private const val KEY_BTN_BACKSPACE = "btn_backspace_enabled"
        private const val KEY_BTN_ENTER = "btn_enter_enabled"
        private const val KEY_BTN_KEYBOARD = "btn_keyboard_enabled"
        private const val KEY_BTN_HISTORY = "btn_history_enabled"
        private const val KEY_BTN_IMPROVE = "btn_improve_enabled"

        

        const val DEFAULT_SILENCE_AUTO_STOP_MS = 3000
        const val DEFAULT_VAD_SENSITIVITY = 0.5f
        const val DEFAULT_AUTO_PUNCTUATION = true
        const val DEFAULT_SMART_FORMAT = true
        const val DEFAULT_LANGUAGE = "en"
        const val DEFAULT_ENDPOINTING_MS = 300

        const val ENGINE_DEEPGRAM = "deepgram"

        private const val LEGACY_ENGINE_VOSK = "vosk"
        private const val LEGACY_ENGINE_SHERPA_ONNX = "sherpa-onnx"
        private const val LEGACY_UNIFIED_VOSK = "offline:vosk"
        private const val LEGACY_UNIFIED_WHISPER = "offline:whisper"

        const val THEME_SYSTEM = "system"
        const val THEME_LIGHT = "light"
        const val THEME_DARK = "dark"
        const val THEME_AMOLED = "amoled"

        const val MODE_KEYBOARD = "keyboard"
        @Deprecated("Archived - use MODE_KEYBOARD")
        const val MODE_BUBBLE = "bubble"
        @Deprecated("Archived - use MODE_KEYBOARD")
        const val MODE_COMPANION = "companion"

        @Deprecated("Archived with floating bar feature")
        const val ORIENTATION_VERTICAL = "vertical"
        @Deprecated("Archived with floating bar feature")
        const val ORIENTATION_HORIZONTAL = "horizontal"

        const val PROVIDER_DEEPGRAM = "deepgram"

        const val DEEPGRAM_NOVA_3 = "nova-3"
        const val DEEPGRAM_NOVA_2 = "nova-2"

        const val COHERE_TRANSCRIBE_2 = "cohere-transcribe-2.0"
        const val COHERE_TRANSCRIBE_2_NANO = "cohere-transcribe-2.0-nano"


        private const val KEY_ANTHROPIC_API_KEY = "anthropic_api_key"
        private const val KEY_COHERE_API_KEY = "cohere_api_key"
        private const val KEY_COHERE_MODEL = "cohere_model"
        private const val KEY_DEEPGRAM_MODEL = "deepgram_model"
        private const val KEY_AUTO_DETECT_LANGUAGE = "auto_detect_language"
        private const val KEY_UNIFIED_PROVIDER = "unified_provider"

        const val UNIFIED_DEEPGRAM = "cloud:deepgram"
        const val UNIFIED_COHERE = "cohere"

        private const val KEY_DEEPGRAM_NUMERALS = "deepgram_numerals"
        private const val KEY_DEEPGRAM_DICTATION = "deepgram_dictation"

        private val SECRET_KEYS = setOf(
            KEY_API_KEY,
            KEY_ANTHROPIC_API_KEY,
            KEY_COHERE_API_KEY
        )

        private fun getOrCreatePrefs(context: Context): Pair<SharedPreferences, SharedPreferences> {
            val existingPlain = cachedPlainPrefs
            val existingSecure = cachedSecurePrefs
            if (existingPlain != null && existingSecure != null) {
                return existingPlain to existingSecure
            }
            return synchronized(prefsInitLock) {
                val plain = cachedPlainPrefs ?: context.applicationContext.getSharedPreferences(
                    PLAIN_PREFS_FILE_NAME,
                    Context.MODE_PRIVATE
                ).also { cachedPlainPrefs = it }
                val secure = cachedSecurePrefs ?: createSecurePrefs(context.applicationContext).also {
                    cachedSecurePrefs = it
                }
                migrateNonSensitivePrefsIfNeeded(plain, secure)
                plain to secure
            }
        }

        private fun createSecurePrefs(appContext: Context): SharedPreferences {
            return try {
                openEncryptedPrefs(appContext)
            } catch (e: GeneralSecurityException) {
                Log.e(TAG, "EncryptedSharedPreferences corrupted, clearing and recreating", e)
                DebugLog.e("PreferenceManager: Secure prefs corrupted (${e.javaClass.simpleName}), recreating")
                recoverEncryptedPrefs(appContext)
            } catch (e: SecurityException) {
                Log.e(TAG, "EncryptedSharedPreferences security error, clearing and recreating", e)
                DebugLog.e("PreferenceManager: Secure prefs security error (${e.javaClass.simpleName}), recreating")
                recoverEncryptedPrefs(appContext)
            } catch (e: IOException) {
                Log.e(TAG, "EncryptedSharedPreferences IO error, clearing and recreating", e)
                DebugLog.e("PreferenceManager: Secure prefs IO error (${e.javaClass.simpleName}), recreating")
                recoverEncryptedPrefs(appContext)
            }
        }

        private fun openEncryptedPrefs(appContext: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()

            return EncryptedSharedPreferences.create(
                appContext,
                SECURE_PREFS_FILE_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }

        private fun recoverEncryptedPrefs(appContext: Context): SharedPreferences {
            appContext.deleteSharedPreferences(SECURE_PREFS_FILE_NAME)
            try {
                val keyStore = KeyStore.getInstance("AndroidKeyStore")
                keyStore.load(null)
                if (keyStore.containsAlias(MasterKey.DEFAULT_MASTER_KEY_ALIAS)) {
                    keyStore.deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
                }
            } catch (e: GeneralSecurityException) {
                Log.w(TAG, "Failed to clear master key alias during recovery", e)
            } catch (e: IOException) {
                Log.w(TAG, "IO error clearing master key alias during recovery", e)
            }
            return try {
                openEncryptedPrefs(appContext)
            } catch (e: GeneralSecurityException) {
                Log.e(TAG, "Secure prefs recreation failed; using in-memory fallback", e)
                DebugLog.e("PreferenceManager: Secure prefs fallback active (${e.javaClass.simpleName})")
                InMemorySharedPreferences()
            } catch (e: SecurityException) {
                Log.e(TAG, "Secure prefs recreation security failed; using in-memory fallback", e)
                DebugLog.e("PreferenceManager: Secure prefs fallback active (${e.javaClass.simpleName})")
                InMemorySharedPreferences()
            } catch (e: IOException) {
                Log.e(TAG, "Secure prefs recreation IO failed; using in-memory fallback", e)
                DebugLog.e("PreferenceManager: Secure prefs fallback active (${e.javaClass.simpleName})")
                InMemorySharedPreferences()
            }
        }

        private fun migrateNonSensitivePrefsIfNeeded(
            plain: SharedPreferences,
            secure: SharedPreferences
        ) {
            if (plain.getBoolean(PREF_MIGRATED_PLAIN, false)) return
            val allSecure = try {
                secure.all
            } catch (e: GeneralSecurityException) {
                Log.w(TAG, "Unable to read secure prefs for migration", e)
                emptyMap()
            } catch (e: SecurityException) {
                Log.w(TAG, "Unable to decrypt secure prefs for migration", e)
                emptyMap()
            }
            val plainEditor = plain.edit()
            val secureEditor = secure.edit()
            var migrated = 0
            for ((key, value) in allSecure) {
                if (key in SECRET_KEYS || value == null) continue
                if (!plain.contains(key)) {
                    putMigratedValue(plainEditor, key, value)
                }
                secureEditor.remove(key)
                migrated++
            }
            plainEditor.putBoolean(PREF_MIGRATED_PLAIN, true)
            plainEditor.apply()
            if (migrated > 0) {
                secureEditor.apply()
                DebugLog.i("PreferenceManager: Migrated $migrated non-sensitive settings to plain prefs")
            }
        }

        private fun putMigratedValue(editor: SharedPreferences.Editor, key: String, value: Any) {
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is String -> editor.putString(key, value)
                is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
            }
        }
    }

    private val prefs: SharedPreferences
    private val securePrefs: SharedPreferences

    init {
        val (plain, secure) = getOrCreatePrefs(context)
        prefs = plain
        securePrefs = secure
    }


    fun getApiKey(): String? {
        return securePrefs.getString(KEY_API_KEY, null)
    }

    fun setApiKey(key: String) {
        securePrefs.edit().putString(KEY_API_KEY, key).apply()
    }

    fun clearApiKey() {
        securePrefs.edit().remove(KEY_API_KEY).apply()
    }

    fun hasApiKey(): Boolean {
        return !getApiKey().isNullOrBlank()
    }


    fun getVadSensitivity(): Float {
        return prefs.getFloat(KEY_VAD_SENSITIVITY, DEFAULT_VAD_SENSITIVITY)
    }

    fun setVadSensitivity(sensitivity: Float) {
        val clampedValue = sensitivity.coerceIn(0.3f, 0.8f)
        prefs.edit().putFloat(KEY_VAD_SENSITIVITY, clampedValue).apply()
    }

    fun getSpeechThreshold(): Int {
        val sensitivity = getVadSensitivity()
        val normalized = (sensitivity - 0.3f) / 0.5f
        return (800 - (normalized * 600)).toInt().coerceIn(200, 800)
    }

    fun getSilenceThreshold(): Int {
        val sensitivity = getVadSensitivity()
        val normalized = (sensitivity - 0.3f) / 0.5f
        return (400 - (normalized * 300)).toInt().coerceIn(100, 400)
    }


    fun getAutoPunctuation(): Boolean {
        return prefs.getBoolean(KEY_AUTO_PUNCTUATION, DEFAULT_AUTO_PUNCTUATION)
    }

    fun setAutoPunctuation(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_PUNCTUATION, enabled).apply()
    }


    fun getSmartFormat(): Boolean {
        return prefs.getBoolean(KEY_SMART_FORMAT, DEFAULT_SMART_FORMAT)
    }

    fun setSmartFormat(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SMART_FORMAT, enabled).apply()
    }


    fun getLanguage(): String {
        return prefs.getString(KEY_LANGUAGE, DEFAULT_LANGUAGE) ?: DEFAULT_LANGUAGE
    }

    fun setLanguage(language: String) {
        prefs.edit().putString(KEY_LANGUAGE, language).apply()
    }


    fun getEndpointingMs(): Int {
        return prefs.getInt(KEY_ENDPOINTING_MS, DEFAULT_ENDPOINTING_MS)
    }

    fun setEndpointingMs(ms: Int) {
        val clampedValue = ms.coerceIn(100, 1000)
        prefs.edit().putInt(KEY_ENDPOINTING_MS, clampedValue).apply()
    }


    fun isOnboardingCompleted(): Boolean {
        return prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false)
    }

    fun setOnboardingCompleted() {
        prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETED, true).apply()
    }


    fun clearAll() {
        prefs.edit().clear().apply()
        securePrefs.edit().clear().apply()
    }


    fun getTranscriptionEngine(): String {
        val stored = prefs.getString(KEY_TRANSCRIPTION_ENGINE, ENGINE_DEEPGRAM) ?: ENGINE_DEEPGRAM
        return when (stored) {
            LEGACY_ENGINE_VOSK, LEGACY_ENGINE_SHERPA_ONNX -> ENGINE_DEEPGRAM
            else -> stored
        }
    }

    fun setTranscriptionEngine(engineId: String) {
        prefs.edit().putString(KEY_TRANSCRIPTION_ENGINE, engineId).apply()
    }


    fun getUseHeadphoneMic(): Boolean {
        return prefs.getBoolean(KEY_USE_HEADPHONE_MIC, false)
    }

    fun setUseHeadphoneMic(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_USE_HEADPHONE_MIC, enabled).apply()
    }


    fun getShowNoteBubble(): Boolean {
        return prefs.getBoolean(KEY_SHOW_NOTE_BUBBLE, false)
    }

    fun setShowNoteBubble(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_NOTE_BUBBLE, enabled).apply()
    }

    fun getNoteAppPackage(): String? {
        return prefs.getString(KEY_NOTE_APP_PACKAGE, null)
    }

    fun setNoteAppPackage(packageName: String?) {
        if (packageName == null) {
            prefs.edit().remove(KEY_NOTE_APP_PACKAGE).apply()
        } else {
            prefs.edit().putString(KEY_NOTE_APP_PACKAGE, packageName).apply()
        }
    }


    fun getSimulateTyping(): Boolean {
        return prefs.getBoolean(KEY_SIMULATE_TYPING, false)
    }

    fun setSimulateTyping(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SIMULATE_TYPING, enabled).apply()
    }


    fun getHideBubbles(): Boolean {
        return prefs.getBoolean(KEY_HIDE_BUBBLES, false)
    }

    fun setHideBubbles(hidden: Boolean) {
        prefs.edit().putBoolean(KEY_HIDE_BUBBLES, hidden).apply()
    }


    fun getKeyboardTheme(): String {
        return prefs.getString(KEY_KEYBOARD_THEME, THEME_SYSTEM) ?: THEME_SYSTEM
    }

    fun setKeyboardTheme(theme: String) {
        prefs.edit().putString(KEY_KEYBOARD_THEME, theme).apply()
    }


    fun getDictationMode(): String {
        return MODE_KEYBOARD
    }

    @Deprecated("Only keyboard mode is supported")
    fun setDictationMode(mode: String) {
        prefs.edit().putString(KEY_DICTATION_MODE, MODE_KEYBOARD).apply()
    }


    fun getPauseMediaDuringDictation(): Boolean {
        return prefs.getBoolean(KEY_PAUSE_MEDIA_DURING_DICTATION, true)
    }

    fun setPauseMediaDuringDictation(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PAUSE_MEDIA_DURING_DICTATION, enabled).apply()
    }


    @Deprecated("Floating bar feature is archived")
    fun getBarOrientation(): String {
        return prefs.getString(KEY_BAR_ORIENTATION, ORIENTATION_VERTICAL) ?: ORIENTATION_VERTICAL
    }

    @Deprecated("Floating bar feature is archived")
    fun setBarOrientation(orientation: String) {
        prefs.edit().putString(KEY_BAR_ORIENTATION, orientation).apply()
    }


    @Deprecated("Floating bar feature is archived")
    fun getBarTransparency(): Float {
        return prefs.getFloat(KEY_BAR_TRANSPARENCY, 0f)
    }

    @Deprecated("Floating bar feature is archived")
    fun setBarTransparency(value: Float) {
        prefs.edit().putFloat(KEY_BAR_TRANSPARENCY, value.coerceIn(0f, 50f)).apply()
    }


    fun getAnthropicApiKey(): String? {
        return securePrefs.getString(KEY_ANTHROPIC_API_KEY, null)
    }

    fun setAnthropicApiKey(key: String) {
        securePrefs.edit().putString(KEY_ANTHROPIC_API_KEY, key).apply()
    }

    fun hasAnthropicApiKey(): Boolean {
        return !getAnthropicApiKey().isNullOrBlank()
    }


    fun getDeepgramModel(): String {
        return prefs.getString(KEY_DEEPGRAM_MODEL, DEEPGRAM_NOVA_2) ?: DEEPGRAM_NOVA_2
    }

    fun setDeepgramModel(model: String) {
        prefs.edit().putString(KEY_DEEPGRAM_MODEL, model).apply()
    }


    fun getCohereApiKey(): String? {
        return securePrefs.getString(KEY_COHERE_API_KEY, null)
    }

    fun setCohereApiKey(key: String) {
        securePrefs.edit().putString(KEY_COHERE_API_KEY, key).apply()
    }

    fun clearCohereApiKey() {
        securePrefs.edit().remove(KEY_COHERE_API_KEY).apply()
    }

    fun hasCohereApiKey(): Boolean {
        return !getCohereApiKey().isNullOrBlank()
    }


    fun getCohereModel(): String {
        return prefs.getString(KEY_COHERE_MODEL, COHERE_TRANSCRIBE_2) ?: COHERE_TRANSCRIBE_2
    }

    fun setCohereModel(model: String) {
        prefs.edit().putString(KEY_COHERE_MODEL, model).apply()
    }


    fun getAutoDetectLanguage(): Boolean {
        return prefs.getBoolean(KEY_AUTO_DETECT_LANGUAGE, false)
    }

    fun setAutoDetectLanguage(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_DETECT_LANGUAGE, enabled).apply()
    }

    fun currentProviderSupportsAutoDetect(): Boolean {
        val provider = getUnifiedProvider()
        return provider == UNIFIED_COHERE ||
            (provider == UNIFIED_DEEPGRAM && getDeepgramModel() == DEEPGRAM_NOVA_3)
    }

    fun currentProviderNeedsLanguageToggle(): Boolean {
        return true
    }


    fun getUnifiedProvider(): String {
        val stored = prefs.getString(KEY_UNIFIED_PROVIDER, null)
        return when (stored) {
            null, LEGACY_UNIFIED_VOSK, LEGACY_UNIFIED_WHISPER -> UNIFIED_DEEPGRAM
            else -> stored
        }
    }

    fun isCohereSelected(): Boolean {
        return getUnifiedProvider() == UNIFIED_COHERE
    }

    fun setUnifiedProvider(provider: String) {
        prefs.edit().putString(KEY_UNIFIED_PROVIDER, provider).apply()

        if (provider.startsWith("cloud:")) {
            setTranscriptionEngine(ENGINE_DEEPGRAM)
        }
    }

    fun isCloudProvider(): Boolean {
        val provider = getUnifiedProvider()
        return provider == UNIFIED_COHERE || provider.startsWith("cloud:")
    }


    fun getSilenceAutoStopMs(): Int {
        return prefs.getInt(KEY_SILENCE_AUTO_STOP_MS, DEFAULT_SILENCE_AUTO_STOP_MS)
    }

    fun setSilenceAutoStopMs(ms: Int) {
        prefs.edit().putInt(KEY_SILENCE_AUTO_STOP_MS, ms).apply()
    }

    fun isSilenceAutoStopEnabled(): Boolean {
        return getSilenceAutoStopMs() > 0
    }


    fun getShowNumberRow(): Boolean {
        return prefs.getBoolean(KEY_SHOW_NUMBER_ROW, false)
    }

    fun setShowNumberRow(show: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_NUMBER_ROW, show).apply()
    }


    fun getCompactDictationBar(): Boolean {
        return prefs.getBoolean(KEY_COMPACT_DICTATION_BAR, false)
    }

    fun setCompactDictationBar(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_COMPACT_DICTATION_BAR, enabled).apply()
    }


    fun getPredictionStripEnabled(): Boolean {
        return prefs.getBoolean(KEY_PREDICTION_STRIP_ENABLED, true)
    }

    fun setPredictionStripEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PREDICTION_STRIP_ENABLED, enabled).apply()
    }

    fun getAutocorrectEnabled(): Boolean {
        return prefs.getBoolean(KEY_AUTOCORRECT_ENABLED, true)
    }

    fun setAutocorrectEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTOCORRECT_ENABLED, enabled).apply()
    }

    fun getAiNextWordEnabled(): Boolean {
        return prefs.getBoolean(KEY_AI_NEXT_WORD_ENABLED, true)
    }

    fun setAiNextWordEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AI_NEXT_WORD_ENABLED, enabled).apply()
    }

    fun getAiWordCompletionEnabled(): Boolean {
        return prefs.getBoolean(KEY_AI_WORD_COMPLETION_ENABLED, true)
    }

    fun setAiWordCompletionEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AI_WORD_COMPLETION_ENABLED, enabled).apply()
    }

    fun getAutoFixEnabled(): Boolean {
        return prefs.getBoolean(KEY_AUTO_FIX_ENABLED, true)
    }

    fun setAutoFixEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_FIX_ENABLED, enabled).apply()
    }


    fun getPushToTalkEnabled(): Boolean {
        return prefs.getBoolean(KEY_PUSH_TO_TALK, false)
    }

    fun setPushToTalkEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PUSH_TO_TALK, enabled).apply()
    }


    fun getPanelClaudeEnabled(): Boolean {
        return prefs.getBoolean(KEY_PANEL_CLAUDE_ENABLED, true)
    }

    fun setPanelClaudeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PANEL_CLAUDE_ENABLED, enabled).apply()
    }

    fun getPanelShellEnabled(): Boolean {
        return prefs.getBoolean(KEY_PANEL_SHELL_ENABLED, true)
    }

    fun setPanelShellEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PANEL_SHELL_ENABLED, enabled).apply()
    }

    fun getPanelSnippetsEnabled(): Boolean {
        return prefs.getBoolean(KEY_PANEL_SNIPPETS_ENABLED, true)
    }

    fun setPanelSnippetsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PANEL_SNIPPETS_ENABLED, enabled).apply()
    }

    fun getPanelClipboardEnabled(): Boolean {
        return prefs.getBoolean(KEY_PANEL_CLIPBOARD_ENABLED, true)
    }

    fun setPanelClipboardEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PANEL_CLIPBOARD_ENABLED, enabled).apply()
    }

    fun getPanelHistoryEnabled(): Boolean {
        return prefs.getBoolean(KEY_PANEL_HISTORY_ENABLED, true)
    }

    fun setPanelHistoryEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PANEL_HISTORY_ENABLED, enabled).apply()
    }


    fun getBtnSwitchBackEnabled(): Boolean = prefs.getBoolean(KEY_BTN_SWITCH_BACK, true)
    fun setBtnSwitchBackEnabled(enabled: Boolean) = prefs.edit().putBoolean(KEY_BTN_SWITCH_BACK, enabled).apply()

    fun getBtnSelectAllEnabled(): Boolean = prefs.getBoolean(KEY_BTN_SELECT_ALL, true)
    fun setBtnSelectAllEnabled(enabled: Boolean) = prefs.edit().putBoolean(KEY_BTN_SELECT_ALL, enabled).apply()

    fun getBtnEmojiEnabled(): Boolean = prefs.getBoolean(KEY_BTN_EMOJI, true)
    fun setBtnEmojiEnabled(enabled: Boolean) = prefs.edit().putBoolean(KEY_BTN_EMOJI, enabled).apply()

    fun getBtnSpaceEnabled(): Boolean = prefs.getBoolean(KEY_BTN_SPACE, true)
    fun setBtnSpaceEnabled(enabled: Boolean) = prefs.edit().putBoolean(KEY_BTN_SPACE, enabled).apply()

    fun getBtnLanguageEnabled(): Boolean = prefs.getBoolean(KEY_BTN_LANGUAGE, true)
    fun setBtnLanguageEnabled(enabled: Boolean) = prefs.edit().putBoolean(KEY_BTN_LANGUAGE, enabled).apply()

    fun getBtnBackspaceEnabled(): Boolean = prefs.getBoolean(KEY_BTN_BACKSPACE, true)
    fun setBtnBackspaceEnabled(enabled: Boolean) = prefs.edit().putBoolean(KEY_BTN_BACKSPACE, enabled).apply()

    fun getBtnEnterEnabled(): Boolean = prefs.getBoolean(KEY_BTN_ENTER, true)
    fun setBtnEnterEnabled(enabled: Boolean) = prefs.edit().putBoolean(KEY_BTN_ENTER, enabled).apply()

    fun getBtnKeyboardEnabled(): Boolean = prefs.getBoolean(KEY_BTN_KEYBOARD, true)
    fun setBtnKeyboardEnabled(enabled: Boolean) = prefs.edit().putBoolean(KEY_BTN_KEYBOARD, enabled).apply()

    fun getBtnHistoryEnabled(): Boolean = prefs.getBoolean(KEY_BTN_HISTORY, true)
    fun setBtnHistoryEnabled(enabled: Boolean) = prefs.edit().putBoolean(KEY_BTN_HISTORY, enabled).apply()

    fun getBtnImproveEnabled(): Boolean = prefs.getBoolean(KEY_BTN_IMPROVE, true)
    fun setBtnImproveEnabled(enabled: Boolean) = prefs.edit().putBoolean(KEY_BTN_IMPROVE, enabled).apply()


    fun getDeepgramNumerals(): Boolean {
        return prefs.getBoolean(KEY_DEEPGRAM_NUMERALS, true)
    }

    fun setDeepgramNumerals(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DEEPGRAM_NUMERALS, enabled).apply()
    }

    fun getDeepgramDictation(): Boolean {
        return prefs.getBoolean(KEY_DEEPGRAM_DICTATION, false)
    }

    fun setDeepgramDictation(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DEEPGRAM_DICTATION, enabled).apply()
    }

    fun getDeepgramKeywords(language: String): List<String> {
        val json = prefs.getString("deepgram_keywords_$language", null) ?: return emptyList()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).map { arr.getString(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun setDeepgramKeywords(language: String, keywords: List<String>) {
        val arr = JSONArray()
        keywords.forEach { arr.put(it) }
        prefs.edit().putString("deepgram_keywords_$language", arr.toString()).apply()
    }

    fun getDeepgramReplacements(language: String): List<Pair<String, String>> {
        val json = prefs.getString("deepgram_replace_$language", null) ?: return emptyList()
        return try {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                Pair(obj.getString("find"), obj.getString("replace"))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun setDeepgramReplacements(language: String, replacements: List<Pair<String, String>>) {
        val arr = JSONArray()
        replacements.forEach { (find, replace) ->
            val obj = JSONObject()
            obj.put("find", find)
            obj.put("replace", replace)
            arr.put(obj)
        }
        prefs.edit().putString("deepgram_replace_$language", arr.toString()).apply()
    }

    fun recordDeepgramUsage(
        audioBytes: Long,
        today: LocalDate = LocalDate.now()
    ): StreamedUsage = synchronized(deepgramUsageLock) {
        val previous = prefs.all.keys.filter { it.startsWith(STREAMED_BYTES_PREFIX) }
            .associate { key ->
                val date = key.removePrefix(STREAMED_BYTES_PREFIX)
                date to StreamedUsage(
                    prefs.getLong(key, 0),
                    prefs.getInt("$STREAMED_REQUESTS_PREFIX$date", 0)
                )
            }
        val totals = DeepgramUsage.accumulate(previous, audioBytes, today)
        val editor = prefs.edit()
        for (date in previous.keys - totals.keys) {
            editor.remove("$STREAMED_BYTES_PREFIX$date")
            editor.remove("$STREAMED_REQUESTS_PREFIX$date")
        }
        for ((date, usage) in totals) {
            editor.putLong("$STREAMED_BYTES_PREFIX$date", usage.audioBytes)
            editor.putInt("$STREAMED_REQUESTS_PREFIX$date", usage.requests)
        }
        editor.apply()
        totals.getValue(today.toString())
    }
}

private class InMemorySharedPreferences : SharedPreferences {
    private val values = ConcurrentHashMap<String, Any>()

    override fun getAll(): MutableMap<String, *> = HashMap(values)
    override fun getString(key: String?, defValue: String?): String? =
        key?.let { values[it] as? String } ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        key?.let { (values[it] as? Set<String>)?.toMutableSet() } ?: defValues
    override fun getInt(key: String?, defValue: Int): Int =
        key?.let { values[it] as? Int } ?: defValue
    override fun getLong(key: String?, defValue: Long): Long =
        key?.let { values[it] as? Long } ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float =
        key?.let { values[it] as? Float } ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean =
        key?.let { values[it] as? Boolean } ?: defValue
    override fun contains(key: String?): Boolean = key != null && values.containsKey(key)
    override fun edit(): SharedPreferences.Editor = InMemoryEditor(values)
    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?
    ) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?
    ) = Unit

    private class InMemoryEditor(
        private val target: ConcurrentHashMap<String, Any>
    ) : SharedPreferences.Editor {
        private val updates = HashMap<String, Any?>()
        private var clearRequested = false

        override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
            if (key != null) updates[key] = value
        }
        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply {
            if (key != null) updates[key] = values?.toSet()
        }
        override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
            if (key != null) updates[key] = value
        }
        override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
            if (key != null) updates[key] = value
        }
        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
            if (key != null) updates[key] = value
        }
        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
            if (key != null) updates[key] = value
        }
        override fun remove(key: String?): SharedPreferences.Editor = apply {
            if (key != null) updates[key] = null
        }
        override fun clear(): SharedPreferences.Editor = apply {
            clearRequested = true
        }
        override fun commit(): Boolean {
            apply()
            return true
        }
        override fun apply() {
            if (clearRequested) target.clear()
            for ((k, v) in updates) {
                if (v == null) target.remove(k) else target[k] = v
            }
        }
    }
}

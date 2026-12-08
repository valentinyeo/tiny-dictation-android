package com.tinydictation.android.service.keyboard

import android.animation.ObjectAnimator
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.tinydictation.android.R
import com.tinydictation.android.util.DebugLog
import com.tinydictation.android.util.PreferenceManager
import kotlin.math.abs

class DictationBarController(
    private val context: Context,
    private val rootView: View
) {

    companion object {
        private const val COLOR_MIC_STREAMING = "#ED2939"
        private const val COLOR_MIC_BUFFERING = "#FF8C00"
        private const val COLOR_MIC_PTT_IDLE = "#4169E1"
        private const val COLOR_MIC_MUTED = "#808080"
        private const val COLOR_MIC_STANDBY = "#8B1C26"
        private const val COLOR_AMOLED_BG = "#000000"
        private const val COLOR_AMOLED_BTN = "#2D2D2F"
        private const val COLOR_AMOLED_ICON = "#FFFFFF"
        private const val COLOR_LIGHT_BG = "#F5F5F5"
        private const val COLOR_LIGHT_BTN = "#E0E0E0"
        private const val COLOR_LIGHT_ICON = "#1C1B1F"
        private const val COLOR_SCREEN_AWAKE_ON = "#FFD700"

        private const val KEY_CORNER_RADIUS_DP = 6f
        private const val COMPACT_BUTTON_DP = 32f
        private const val COMPACT_ICON_DP = 16f
        private const val COMPACT_SMALL_BUTTON_DP = 24f
        private const val COMPACT_SMALL_ICON_DP = 12f
        private const val COMPACT_PADDING_DP = 4f
        private const val COMPACT_MARGIN_DP = 4f
        private const val COMPACT_MIN_HEIGHT_DP = 40f
        private const val COMPACT_LANG_TEXT_SP = 11f
        private const val PULSE_ALPHA_MIN = 0.4f
        private const val PULSE_DURATION_MS = 500L
        private const val SWIPE_OPEN_THRESHOLD_PX = 80f

        private val STANDARD_BUTTON_IDS = listOf(
            R.id.btnSelectAll, R.id.btnEmoji, R.id.btnSpace, R.id.btnLanguage,
            R.id.btnBackspace, R.id.btnKeyboardMic, R.id.btnEnter,
            R.id.btnKeyboard, R.id.btnHistory, R.id.btnImprove, R.id.btnScreenAwake
        )

        private val STANDARD_ICON_IDS = listOf(
            R.id.ivSelectAll, R.id.ivEmoji, R.id.ivSpace, R.id.ivBackspace,
            R.id.ivKeyboardMic, R.id.ivEnter, R.id.ivKeyboard, R.id.ivHistory,
            R.id.ivImprove, R.id.ivScreenAwake
        )
    }

    private val micButton: FrameLayout? = rootView.findViewById(R.id.btnKeyboardMic)
    private val micIcon: ImageView? = rootView.findViewById(R.id.ivKeyboardMic)
    private val languageButton: FrameLayout? = rootView.findViewById(R.id.btnLanguage)
    private val languageText: TextView? = rootView.findViewById(R.id.tvLanguage)
    private val keyboardIcon: ImageView? = rootView.findViewById(R.id.ivKeyboard)
    private val emojiIcon: ImageView? = rootView.findViewById(R.id.ivEmoji)
    private val screenAwakeIcon: ImageView? = rootView.findViewById(R.id.ivScreenAwake)
    private val errorBanner: TextView? = rootView.findViewById(R.id.tvTranscriptionError)
    private val scrollView: HorizontalScrollView? = rootView.findViewById(R.id.dictationBarScrollView)

    private var pulseAnimator: ObjectAnimator? = null

    fun applyTheme(): KeyboardThemeColors {
        val prefs = PreferenceManager(context)
        val themeSetting = prefs.getKeyboardTheme()
        val colors = resolveThemeColors(themeSetting)

        rootView.findViewById<LinearLayout>(R.id.keyboardRoot)?.setBackgroundColor(Color.BLACK)
        rootView.findViewById<LinearLayout>(R.id.keyboardContainer)?.setBackgroundColor(Color.BLACK)

        DebugLog.d("DictationKeyboardService: Applied theme - $themeSetting")
        return colors
    }

    fun getThemedIconColor(): Int {
        val themeSetting = PreferenceManager(context).getKeyboardTheme()
        return resolveThemeColors(themeSetting).iconColor
    }

    fun createKeyRippleDrawable(fillColor: Int): Drawable {
        val density = context.resources.displayMetrics.density
        val backgroundDrawable = GradientDrawable().apply {
            setColor(fillColor)
            cornerRadius = KEY_CORNER_RADIUS_DP * density
        }
        val rippleColor = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.primary))
        return RippleDrawable(rippleColor, backgroundDrawable, null).mutate()
    }

    fun applyCompactMode() {
        if (!PreferenceManager(context).getCompactDictationBar()) return

        val density = context.resources.displayMetrics.density
        val buttonSize = (COMPACT_BUTTON_DP * density).toInt()
        val iconSize = (COMPACT_ICON_DP * density).toInt()
        val smallButtonWidth = (COMPACT_SMALL_BUTTON_DP * density).toInt()
        val smallIconSize = (COMPACT_SMALL_ICON_DP * density).toInt()
        val padding = (COMPACT_PADDING_DP * density).toInt()
        val margin = (COMPACT_MARGIN_DP * density).toInt()
        val minHeight = (COMPACT_MIN_HEIGHT_DP * density).toInt()

        rootView.findViewById<LinearLayout>(R.id.keyboardContainer)?.apply {
            setPadding(paddingLeft, padding, paddingRight, padding)
            minimumHeight = minHeight
        }

        for (id in STANDARD_BUTTON_IDS) {
            rootView.findViewById<FrameLayout>(id)?.let { button ->
                val params = button.layoutParams as? LinearLayout.LayoutParams
                if (params != null) {
                    params.width = buttonSize
                    params.height = buttonSize
                    params.marginStart = margin
                    button.layoutParams = params
                }
            }
        }

        for (id in STANDARD_ICON_IDS) {
            rootView.findViewById<ImageView>(id)?.let { icon ->
                icon.layoutParams = icon.layoutParams.apply {
                    width = iconSize
                    height = iconSize
                }
            }
        }

        rootView.findViewById<FrameLayout>(R.id.btnSwitchBack)?.let { button ->
            val params = button.layoutParams as? LinearLayout.LayoutParams
            if (params != null) {
                params.width = smallButtonWidth
                params.height = buttonSize
                button.layoutParams = params
            }
        }
        rootView.findViewById<ImageView>(R.id.ivSwitchBack)?.let { icon ->
            icon.layoutParams = icon.layoutParams.apply {
                width = smallIconSize
                height = smallIconSize
            }
        }
        languageText?.textSize = COMPACT_LANG_TEXT_SP
        DebugLog.i("DictationKeyboardService: Compact mode applied")
    }

    fun applyButtonVisibility() {
        val prefs = PreferenceManager(context)
        val visibilityMap = mapOf(
            R.id.btnSwitchBack to prefs.getBtnSwitchBackEnabled(),
            R.id.btnSelectAll to prefs.getBtnSelectAllEnabled(),
            R.id.btnEmoji to prefs.getBtnEmojiEnabled(),
            R.id.btnSpace to prefs.getBtnSpaceEnabled(),
            R.id.btnLanguage to prefs.getBtnLanguageEnabled(),
            R.id.btnBackspace to prefs.getBtnBackspaceEnabled(),
            R.id.btnEnter to prefs.getBtnEnterEnabled(),
            R.id.btnKeyboard to prefs.getBtnKeyboardEnabled(),
            R.id.btnHistory to prefs.getBtnHistoryEnabled(),
            R.id.btnImprove to prefs.getBtnImproveEnabled()
        )
        for ((id, enabled) in visibilityMap) {
            rootView.findViewById<FrameLayout>(id)?.visibility = if (enabled) View.VISIBLE else View.GONE
        }
        DebugLog.i("DictationKeyboardService: Button visibility applied")
    }

    fun setupVersionDisplay() {
        val versionText = rootView.findViewById<TextView>(R.id.tvKeyboardVersion)
        try {
            val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            versionText?.text = "v${packageInfo.versionName}"
        } catch (e: PackageManager.NameNotFoundException) {
            DebugLog.e("DictationKeyboardService: Failed to get version - ${e.message}")
            versionText?.visibility = View.GONE
        }
    }

    fun scrollDictationBarToDefault() {
        val barScroll = scrollView ?: return
        val mic = micButton ?: return
        barScroll.post {
            val micCenter = mic.left + mic.width / 2
            val scrollTo = micCenter - barScroll.width / 2
            barScroll.smoothScrollTo(scrollTo.coerceAtLeast(0), 0)
        }
    }

    fun setupSwipeUpToOpen(isPanelOpen: () -> Boolean, onOpenPanel: () -> Unit) {
        var barDownY = 0f
        var barDownX = 0f
        var swipeHandled = false
        scrollView?.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    barDownY = event.rawY
                    barDownX = event.rawX
                    swipeHandled = false
                    v.onTouchEvent(event)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = barDownY - event.rawY
                    val dx = abs(event.rawX - barDownX)
                    if (!swipeHandled && dy > SWIPE_OPEN_THRESHOLD_PX && dy > dx) {
                        swipeHandled = true
                        if (!isPanelOpen()) onOpenPanel()
                    } else {
                        v.onTouchEvent(event)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!swipeHandled) v.onTouchEvent(event)
                }
                else -> v.onTouchEvent(event)
            }
            true
        }
    }

    fun updateMicButton(state: MicVisualState) {
        val color = when (state) {
            MicVisualState.PTT_STREAMING, MicVisualState.STREAMING -> Color.parseColor(COLOR_MIC_STREAMING)
            MicVisualState.PTT_BUFFERING -> Color.parseColor(COLOR_MIC_BUFFERING)
            MicVisualState.PTT_IDLE -> Color.parseColor(COLOR_MIC_PTT_IDLE)
            MicVisualState.MUTED -> Color.parseColor(COLOR_MIC_MUTED)
            MicVisualState.STANDBY -> Color.parseColor(COLOR_MIC_STANDBY)
            MicVisualState.IDLE -> getThemedIconColor()
        }
        micIcon?.imageTintList = ColorStateList.valueOf(color)
        if (state == MicVisualState.PTT_STREAMING) {
            startPulseAnimation()
        } else {
            stopPulseAnimation()
        }
    }

    fun updateLanguageButton(langCode: String) {
        languageButton?.visibility = View.VISIBLE
        languageText?.text = langCode.uppercase()
    }

    fun updateKeyboardButtonState(isVisible: Boolean) {
        val iconRes = if (isVisible) R.drawable.ic_keyboard_expanded else R.drawable.ic_keyboard
        keyboardIcon?.setImageResource(iconRes)
        val iconColor = if (isVisible) {
            ContextCompat.getColor(context, R.color.primary)
        } else {
            getThemedIconColor()
        }
        keyboardIcon?.imageTintList = ColorStateList.valueOf(iconColor)
    }

    fun updateEmojiButtonState(isVisible: Boolean) {
        val iconRes = if (isVisible) R.drawable.ic_emoji_expanded else R.drawable.ic_emoji
        emojiIcon?.setImageResource(iconRes)
        val iconColor = if (isVisible) {
            ContextCompat.getColor(context, R.color.primary)
        } else {
            getThemedIconColor()
        }
        emojiIcon?.imageTintList = ColorStateList.valueOf(iconColor)
    }

    fun updateScreenAwakeButton(isAwake: Boolean) {
        val color = if (isAwake) Color.parseColor(COLOR_SCREEN_AWAKE_ON) else Color.WHITE
        screenAwakeIcon?.imageTintList = ColorStateList.valueOf(color)
    }

    fun setTranscriptionError(error: String?) {
        if (error == null) {
            errorBanner?.visibility = View.GONE
        } else {
            errorBanner?.apply {
                text = error
                visibility = View.VISIBLE
            }
        }
    }

    fun release() {
        stopPulseAnimation()
    }

    private fun resolveThemeColors(themeSetting: String): KeyboardThemeColors {
        val darkColors = KeyboardThemeColors(
            backgroundColor = ContextCompat.getColor(context, R.color.surface_variant),
            buttonColor = ContextCompat.getColor(context, R.color.surface),
            iconColor = ContextCompat.getColor(context, R.color.on_surface)
        )
        val lightColors = KeyboardThemeColors(
            backgroundColor = Color.parseColor(COLOR_LIGHT_BG),
            buttonColor = Color.parseColor(COLOR_LIGHT_BTN),
            iconColor = Color.parseColor(COLOR_LIGHT_ICON)
        )
        return when (themeSetting) {
            PreferenceManager.THEME_AMOLED -> KeyboardThemeColors(
                backgroundColor = Color.parseColor(COLOR_AMOLED_BG),
                buttonColor = Color.parseColor(COLOR_AMOLED_BTN),
                iconColor = Color.parseColor(COLOR_AMOLED_ICON)
            )
            PreferenceManager.THEME_DARK -> darkColors
            PreferenceManager.THEME_LIGHT -> lightColors
            else -> {
                val nightFlags = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                if (nightFlags == Configuration.UI_MODE_NIGHT_YES) darkColors else lightColors
            }
        }
    }

    private fun startPulseAnimation() {
        val view = micIcon ?: return
        if (pulseAnimator?.isRunning == true) return
        pulseAnimator?.cancel()
        pulseAnimator = ObjectAnimator.ofFloat(view, "alpha", 1f, PULSE_ALPHA_MIN).apply {
            duration = PULSE_DURATION_MS
            repeatCount = ObjectAnimator.INFINITE
            repeatMode = ObjectAnimator.REVERSE
            start()
        }
    }

    private fun stopPulseAnimation() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        micIcon?.alpha = 1f
    }
}

enum class MicVisualState {
    PTT_STREAMING,
    PTT_BUFFERING,
    PTT_IDLE,
    MUTED,
    STREAMING,
    STANDBY,
    IDLE
}

data class KeyboardThemeColors(
    val backgroundColor: Int,
    val buttonColor: Int,
    val iconColor: Int
)

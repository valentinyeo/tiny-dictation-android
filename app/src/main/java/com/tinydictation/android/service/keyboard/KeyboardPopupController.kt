package com.tinydictation.android.service.keyboard

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.tinydictation.android.R
import com.tinydictation.android.util.DebugLog

class KeyboardPopupController(
    private val context: Context,
    private val panelRoot: View,
    private val popupContainer: FrameLayout?
) {

    companion object {
        private const val POPUP_WIDTH_DP = 120f
        private const val POPUP_HEIGHT_DP = 56f
        private const val OPTION_WIDTH_DP = 60f
        private const val POPUP_CORNER_DP = 12f
        private const val HIGHLIGHT_CORNER_DP = 8f
        private const val POPUP_STROKE_DP = 1f
        private const val POPUP_ELEVATION_DP = 8f
        private const val POPUP_OFFSET_DP = 8f
        private const val OPTION_TEXT_SP = 24f
    }

    private var popupView: View? = null
    private var leftOptionView: TextView? = null
    private var rightOptionView: TextView? = null
    private var leftOptionText: String? = null
    private var rightOptionText: String? = null
    private var anchorView: View? = null
    private var selectedOption: String? = null

    val isShowing: Boolean
        get() = popupView != null

    fun show(anchor: View, leftOption: String, rightOption: String, logLabel: String) {
        hide()
        anchorView = anchor
        leftOptionText = leftOption
        rightOptionText = rightOption
        selectedOption = null

        val popup = buildPopupView(leftOption, rightOption)
        popupView = popup
        popup.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )

        val density = context.resources.displayMetrics.density
        val anchorLocation = IntArray(2)
        val panelLocation = IntArray(2)
        anchor.getLocationInWindow(anchorLocation)
        panelRoot.getLocationInWindow(panelLocation)

        val relativeX = anchorLocation[0] - panelLocation[0]
        val relativeY = anchorLocation[1] - panelLocation[1]
        val params = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            leftMargin = (relativeX + anchor.width / 2 - popup.measuredWidth / 2).coerceAtLeast(0)
            topMargin = relativeY - popup.measuredHeight - (POPUP_OFFSET_DP * density).toInt()
        }

        popupContainer?.addView(popup, params)
        anchor.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        DebugLog.d("DictationKeyboardService: Showing $logLabel")
    }

    fun updateSelection(rawX: Float) {
        val popup = popupView
        val left = leftOptionText
        val right = rightOptionText
        if (popup == null || left == null || right == null) return

        val location = IntArray(2)
        popup.getLocationOnScreen(location)
        val popupCenterX = location[0] + popup.width / 2
        val newSelection = if (rawX < popupCenterX) left else right

        if (newSelection != selectedOption) {
            selectedOption = newSelection
            applyHighlight()
            anchorView?.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }

    fun consumeSelection(defaultOption: String): String {
        val chosen = selectedOption ?: defaultOption
        hide()
        return chosen
    }

    fun hide() {
        popupView?.let { popup ->
            (popup.parent as? ViewGroup)?.removeView(popup)
        }
        popupView = null
        leftOptionView = null
        rightOptionView = null
        leftOptionText = null
        rightOptionText = null
        anchorView = null
        selectedOption = null
    }

    private fun buildPopupView(leftOption: String, rightOption: String): View {
        val density = context.resources.displayMetrics.density
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                (POPUP_WIDTH_DP * density).toInt(),
                (POPUP_HEIGHT_DP * density).toInt()
            )
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(context, R.color.surface))
                cornerRadius = POPUP_CORNER_DP * density
                setStroke(
                    (POPUP_STROKE_DP * density).toInt(),
                    ContextCompat.getColor(context, R.color.outline)
                )
            }
            elevation = POPUP_ELEVATION_DP * density
        }

        val leftView = createOptionView(leftOption, density)
        val rightView = createOptionView(rightOption, density)
        container.addView(leftView)
        container.addView(rightView)
        leftOptionView = leftView
        rightOptionView = rightView
        return container
    }

    private fun createOptionView(label: String, density: Float): TextView = TextView(context).apply {
        layoutParams = LinearLayout.LayoutParams(
            (OPTION_WIDTH_DP * density).toInt(),
            LinearLayout.LayoutParams.MATCH_PARENT
        )
        text = label
        textSize = OPTION_TEXT_SP
        gravity = Gravity.CENTER
        setTextColor(ContextCompat.getColor(context, R.color.on_surface))
        tag = label
        id = View.generateViewId()
    }

    private fun applyHighlight() {
        updateOptionStyle(leftOptionView, selectedOption == leftOptionText)
        updateOptionStyle(rightOptionView, selectedOption == rightOptionText)
    }

    private fun updateOptionStyle(view: TextView?, selected: Boolean) {
        view ?: return
        val density = context.resources.displayMetrics.density
        if (selected) {
            view.setTextColor(ContextCompat.getColor(context, R.color.primary))
            view.background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(context, R.color.primary_container))
                cornerRadius = HIGHLIGHT_CORNER_DP * density
            }
        } else {
            view.setTextColor(ContextCompat.getColor(context, R.color.on_surface))
            view.background = null
        }
    }
}

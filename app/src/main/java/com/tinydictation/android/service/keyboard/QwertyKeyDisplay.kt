package com.tinydictation.android.service.keyboard

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.tinydictation.android.R

class QwertyKeyDisplay(
    private val context: Context,
    private val qwertyPanel: View
) {

    companion object {
        private val LETTER_LABELS = mapOf(
            R.id.key_q to "q", R.id.key_w to "w", R.id.key_e to "e", R.id.key_r to "r",
            R.id.key_t to "t", R.id.key_y to "y", R.id.key_u to "u", R.id.key_i to "i",
            R.id.key_o to "o", R.id.key_p to "p", R.id.key_a to "a", R.id.key_s to "s",
            R.id.key_d to "d", R.id.key_f to "f", R.id.key_g to "g", R.id.key_h to "h",
            R.id.key_j to "j", R.id.key_k to "k", R.id.key_l to "l", R.id.key_z to "z",
            R.id.key_x to "x", R.id.key_c to "c", R.id.key_v to "v", R.id.key_b to "b",
            R.id.key_n to "n", R.id.key_m to "m"
        )

        private val PRIMARY_SYMBOLS = mapOf(
            R.id.key_q to "1", R.id.key_w to "2", R.id.key_e to "3", R.id.key_r to "4",
            R.id.key_t to "5", R.id.key_y to "6", R.id.key_u to "7", R.id.key_i to "8",
            R.id.key_o to "9", R.id.key_p to "0", R.id.key_a to "@", R.id.key_s to "#",
            R.id.key_d to "$", R.id.key_f to "%", R.id.key_g to "&", R.id.key_h to "-",
            R.id.key_j to "+", R.id.key_k to "(", R.id.key_l to ")", R.id.key_z to "!",
            R.id.key_x to "\"", R.id.key_c to "'", R.id.key_v to ":", R.id.key_b to ";",
            R.id.key_n to "/", R.id.key_m to "?"
        )

        private val SECONDARY_SYMBOLS = mapOf(
            R.id.key_q to "~", R.id.key_w to "`", R.id.key_e to "|", R.id.key_r to "•",
            R.id.key_t to "√", R.id.key_y to "π", R.id.key_u to "÷", R.id.key_i to "×",
            R.id.key_o to "§", R.id.key_p to "∆", R.id.key_a to "€", R.id.key_s to "£",
            R.id.key_d to "¥", R.id.key_f to "^", R.id.key_g to "°", R.id.key_h to "=",
            R.id.key_j to "{", R.id.key_k to "}", R.id.key_l to "\\", R.id.key_z to "©",
            R.id.key_x to "®", R.id.key_c to "™", R.id.key_v to "✓", R.id.key_b to "[",
            R.id.key_n to "]", R.id.key_m to "_"
        )

        private val NUMBER_KEY_PAIRS = listOf(
            R.id.key_1 to "1", R.id.key_2 to "2", R.id.key_3 to "3",
            R.id.key_4 to "4", R.id.key_5 to "5", R.id.key_6 to "6",
            R.id.key_7 to "7", R.id.key_8 to "8", R.id.key_9 to "9",
            R.id.key_0 to "0"
        )

        private const val PROXIMITY_PRESS_MS = 100L

        private val LETTER_ROW_IDS = listOf(
            listOf(
                R.id.key_q, R.id.key_w, R.id.key_e, R.id.key_r, R.id.key_t,
                R.id.key_y, R.id.key_u, R.id.key_i, R.id.key_o, R.id.key_p
            ),
            listOf(
                R.id.key_a, R.id.key_s, R.id.key_d, R.id.key_f, R.id.key_g,
                R.id.key_h, R.id.key_j, R.id.key_k, R.id.key_l
            ),
            listOf(
                R.id.key_z, R.id.key_x, R.id.key_c, R.id.key_v,
                R.id.key_b, R.id.key_n, R.id.key_m
            )
        )

        private val NUMBER_HINT_IDS = listOf(
            R.id.hint_q, R.id.hint_w, R.id.hint_e, R.id.hint_r, R.id.hint_t,
            R.id.hint_y, R.id.hint_u, R.id.hint_i, R.id.hint_o, R.id.hint_p
        )
    }

    val letterViews: Map<Int, TextView> = LETTER_LABELS.keys.mapNotNull { id ->
        qwertyPanel.findViewById<TextView>(id)?.let { id to it }
    }.toMap()

    val numberKeyViews: List<Pair<TextView, String>> = NUMBER_KEY_PAIRS.mapNotNull { (id, label) ->
        qwertyPanel.findViewById<TextView>(id)?.let { it to label }
    }

    val shiftKey: TextView? = qwertyPanel.findViewById(R.id.key_shift)
    val numbersKey: TextView? = qwertyPanel.findViewById(R.id.key_numbers)
    val commaKey: TextView? = qwertyPanel.findViewById(R.id.key_comma)
    val spaceKey: TextView? = qwertyPanel.findViewById(R.id.key_space)
    val periodKey: TextView? = qwertyPanel.findViewById(R.id.key_period)
    val backspaceKey: ImageView? = qwertyPanel.findViewById(R.id.key_backspace)
    val enterKey: ImageView? = qwertyPanel.findViewById(R.id.key_enter)

    private val numberRow: LinearLayout? = qwertyPanel.findViewById(R.id.numberRow)
    private val numberHintViews: List<TextView> = NUMBER_HINT_IDS.mapNotNull {
        qwertyPanel.findViewById(it)
    }
    private val hintA: TextView? = qwertyPanel.findViewById(R.id.hint_a)
    private val umlautHintViews: List<TextView> = listOfNotNull(
        hintA,
        qwertyPanel.findViewById(R.id.hint_o_umlaut),
        qwertyPanel.findViewById(R.id.hint_u_umlaut)
    )

    fun updateKeyboardMode(
        isNumbersMode: Boolean,
        isShiftActive: Boolean,
        isCapsLock: Boolean,
        isGermanMode: Boolean
    ) {
        if (isNumbersMode) {
            applyLabels(PRIMARY_SYMBOLS, uppercase = false)
            numbersKey?.text = "ABC"
            shiftKey?.text = "#+="
        } else {
            applyLabels(LETTER_LABELS, uppercase = isShiftActive || isCapsLock)
            numbersKey?.text = "123"
            updateShiftKeyDisplay(isGermanMode, isCapsLock, isShiftActive)
        }
        updateLongPressHints(isNumbersMode, isGermanMode)
    }

    fun updateShiftKeyDisplay(isGermanMode: Boolean, isCapsLock: Boolean, isShiftActive: Boolean) {
        shiftKey?.text = when {
            isGermanMode && isCapsLock -> "DE⇪"
            isGermanMode && isShiftActive -> "DE⇧"
            isGermanMode -> "DE"
            isCapsLock -> "⇪"
            else -> "⇧"
        }
        applyLabels(LETTER_LABELS, uppercase = isShiftActive || isCapsLock)
    }

    fun updateSymbolsDisplay(isShiftActive: Boolean) {
        if (isShiftActive) {
            applyLabels(SECONDARY_SYMBOLS, uppercase = false)
            shiftKey?.text = "123"
        } else {
            applyLabels(PRIMARY_SYMBOLS, uppercase = false)
            shiftKey?.text = "#+="
        }
    }

    fun updateLongPressHints(isNumbersMode: Boolean, isGermanMode: Boolean) {
        val hintVisibility = if (isNumbersMode) View.GONE else View.VISIBLE
        for (hint in umlautHintViews) {
            hint.visibility = hintVisibility
        }
        hintA?.text = if (isGermanMode) "ä" else "@"
    }

    fun updateNumberRowVisibility(showNumberRow: Boolean) {
        numberRow?.visibility = if (showNumberRow) View.VISIBLE else View.GONE
        val hintVisibility = if (showNumberRow) View.GONE else View.VISIBLE
        for (hint in numberHintViews) {
            hint.visibility = hintVisibility
        }
    }

    fun updateSpaceLabel(label: String) {
        spaceKey?.text = label
    }

    fun applyTheme(colors: KeyboardThemeColors, rippleFactory: (Int) -> Drawable) {
        qwertyPanel.setBackgroundColor(colors.backgroundColor)

        val standardKeys = buildList {
            numberKeyViews.forEach { add(it.first) }
            addAll(letterViews.values)
            commaKey?.let { add(it) }
            spaceKey?.let { add(it) }
            periodKey?.let { add(it) }
        }
        for (key in standardKeys) {
            key.background = rippleFactory(colors.buttonColor)
            key.setTextColor(colors.iconColor)
        }

        val accentColor = ContextCompat.getColor(context, R.color.dictation_bar_button)
        for (key in listOfNotNull(shiftKey, numbersKey)) {
            key.background = rippleFactory(accentColor)
            key.setTextColor(colors.iconColor)
        }
        for (icon in listOfNotNull(backspaceKey, enterKey)) {
            icon.background = rippleFactory(accentColor)
            icon.setColorFilter(colors.iconColor)
        }
    }

    fun setupProximityTouchOnRows() {
        val panel = qwertyPanel as? LinearLayout ?: return
        for (i in 0 until panel.childCount) {
            val row = panel.getChildAt(i) as? LinearLayout
            val rowKeyIds = row?.let { targetRow ->
                LETTER_ROW_IDS.firstOrNull { ids -> ids.any { targetRow.findViewById<View>(it) != null } }
            }
            if (row != null && rowKeyIds != null) {
                val keyViews = rowKeyIds.mapNotNull { id ->
                    val view = row.findViewById<View>(id)
                    if (view?.parent is FrameLayout && view.parent != row) view.parent as View else view
                }
                attachProximityListener(row, keyViews)
            }
        }
    }

    private fun attachProximityListener(row: LinearLayout, keyViews: List<View>) {
        row.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                var nearest: View? = null
                var minDist = Float.MAX_VALUE
                for (key in keyViews) {
                    val dx = event.x - (key.left + key.width / 2f)
                    val dy = event.y - (key.top + key.height / 2f)
                    val dist = dx * dx + dy * dy
                    if (dist < minDist) {
                        minDist = dist
                        nearest = key
                    }
                }
                nearest?.let {
                    it.performClick()
                    it.isPressed = true
                    it.postDelayed({ it.isPressed = false }, PROXIMITY_PRESS_MS)
                }
                true
            } else {
                false
            }
        }
    }

    private fun applyLabels(labels: Map<Int, String>, uppercase: Boolean) {
        for ((id, label) in labels) {
            letterViews[id]?.text = if (uppercase) label.uppercase() else label
        }
    }
}

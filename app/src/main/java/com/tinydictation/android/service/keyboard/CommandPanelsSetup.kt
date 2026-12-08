package com.tinydictation.android.service.keyboard

import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.tinydictation.android.R
import com.tinydictation.android.util.DebugLog

internal class CommandPanelsSetup(
    private val keyRepeatHelper: KeyRepeatHelper,
    private val host: KeyboardHost
) {

    companion object {
        private val NUMPAD_KEYS = mapOf(
            R.id.numpad_0 to "0", R.id.numpad_1 to "1", R.id.numpad_2 to "2",
            R.id.numpad_3 to "3", R.id.numpad_4 to "4", R.id.numpad_5 to "5",
            R.id.numpad_6 to "6", R.id.numpad_7 to "7", R.id.numpad_8 to "8",
            R.id.numpad_9 to "9", R.id.numpad_dot to ".", R.id.numpad_equals to "="
        )

        private val NUMPAD_THEME_IDS = listOf(
            R.id.numpad_0, R.id.numpad_1, R.id.numpad_2, R.id.numpad_3,
            R.id.numpad_4, R.id.numpad_5, R.id.numpad_6, R.id.numpad_7,
            R.id.numpad_8, R.id.numpad_9, R.id.numpad_dot, R.id.numpad_equals,
            R.id.cursor_up, R.id.cursor_down, R.id.cursor_left, R.id.cursor_right,
            R.id.cursor_home, R.id.cursor_end, R.id.cursor_pgup, R.id.cursor_pgdn,
            R.id.cursor_tab, R.id.cursor_del, R.id.cursor_bksp, R.id.cursor_esc,
            R.id.cursor_space, R.id.cursor_enter
        )

        private val REPEATABLE_ARROWS = mapOf(
            R.id.cursor_up to KeyEvent.KEYCODE_DPAD_UP,
            R.id.cursor_down to KeyEvent.KEYCODE_DPAD_DOWN,
            R.id.cursor_left to KeyEvent.KEYCODE_DPAD_LEFT,
            R.id.cursor_right to KeyEvent.KEYCODE_DPAD_RIGHT
        )

        private val SIMPLE_CURSOR_KEYS = mapOf(
            R.id.cursor_home to KeyEvent.KEYCODE_MOVE_HOME,
            R.id.cursor_end to KeyEvent.KEYCODE_MOVE_END,
            R.id.cursor_pgup to KeyEvent.KEYCODE_PAGE_UP,
            R.id.cursor_pgdn to KeyEvent.KEYCODE_PAGE_DOWN,
            R.id.cursor_tab to KeyEvent.KEYCODE_TAB,
            R.id.cursor_del to KeyEvent.KEYCODE_FORWARD_DEL,
            R.id.cursor_esc to KeyEvent.KEYCODE_ESCAPE,
            R.id.cursor_enter to KeyEvent.KEYCODE_ENTER
        )

        private val SHELL_CTRL_COMBOS = mapOf(
            "ctrl_c" to KeyEvent.KEYCODE_C, "ctrl_u" to KeyEvent.KEYCODE_U,
            "ctrl_z" to KeyEvent.KEYCODE_Z, "ctrl_d" to KeyEvent.KEYCODE_D,
            "ctrl_l" to KeyEvent.KEYCODE_L, "ctrl_a" to KeyEvent.KEYCODE_A,
            "ctrl_e" to KeyEvent.KEYCODE_E, "ctrl_k" to KeyEvent.KEYCODE_K,
            "ctrl_r" to KeyEvent.KEYCODE_R
        )

        private val SHELL_NAV_KEYS = mapOf(
            "up" to KeyEvent.KEYCODE_DPAD_UP,
            "down" to KeyEvent.KEYCODE_DPAD_DOWN,
            "left" to KeyEvent.KEYCODE_DPAD_LEFT,
            "right" to KeyEvent.KEYCODE_DPAD_RIGHT,
            "home" to KeyEvent.KEYCODE_MOVE_HOME,
            "end" to KeyEvent.KEYCODE_MOVE_END,
            "pgup" to KeyEvent.KEYCODE_PAGE_UP,
            "pgdn" to KeyEvent.KEYCODE_PAGE_DOWN,
            "tab" to KeyEvent.KEYCODE_TAB,
            "esc" to KeyEvent.KEYCODE_ESCAPE
        )
    }

    fun setupCursorNumpad(panel: View?) {
        panel ?: return
        for ((id, char) in NUMPAD_KEYS) {
            panel.findViewById<TextView>(id)?.setOnClickListener {
                host.inputConnection()?.commitText(char, 1)
            }
        }
        for ((id, keyCode) in REPEATABLE_ARROWS) {
            panel.findViewById<TextView>(id)?.setOnTouchListener { _, event ->
                keyRepeatHelper.handleCursorKeyTouch(event, keyCode)
            }
        }
        for ((id, keyCode) in SIMPLE_CURSOR_KEYS) {
            panel.findViewById<TextView>(id)?.setOnClickListener { host.sendKeyEvent(keyCode) }
        }
        panel.findViewById<TextView>(R.id.cursor_bksp)?.setOnTouchListener { _, event ->
            keyRepeatHelper.handleBackspaceTouch(event)
        }
        panel.findViewById<TextView>(R.id.cursor_space)?.setOnClickListener {
            host.inputConnection()?.commitText(" ", 1)
        }
    }

    fun applyNumpadTheme(panel: View?, colors: KeyboardThemeColors, rippleFactory: (Int) -> Drawable) {
        panel?.setBackgroundColor(colors.backgroundColor)
        for (id in NUMPAD_THEME_IDS) {
            panel?.findViewById<TextView>(id)?.let { button ->
                button.background = rippleFactory(colors.buttonColor)
                button.setTextColor(colors.iconColor)
            }
        }
    }

    fun setupClaudePanel(viewGroup: ViewGroup) {
        for (i in 0 until viewGroup.childCount) {
            when (val child = viewGroup.getChildAt(i)) {
                is TextView -> {
                    val tag = child.tag as? String
                    if (tag != null) {
                        child.setOnClickListener {
                            host.inputConnection()?.commitText(tag, 1)
                            host.trackTypedText(tag)
                            host.sendKeyEvent(KeyEvent.KEYCODE_ENTER)
                            host.replaceInternalBuffer("")
                            DebugLog.d("DictationKeyboardService: Claude command inserted")
                        }
                    }
                }
                is ViewGroup -> setupClaudePanel(child)
            }
        }
    }

    fun setupShellPanel(panel: View?) {
        val layout = panel as? ViewGroup ?: return
        val rows = (0 until layout.childCount).mapNotNull { layout.getChildAt(it) as? ViewGroup }
        for (row in rows) {
            val buttons = (0 until row.childCount).mapNotNull { row.getChildAt(it) as? TextView }
            for (button in buttons) {
                val tag = button.tag as? String
                if (tag != null) {
                    button.setOnClickListener { handleShellKey(tag) }
                }
            }
        }
        DebugLog.i("DictationKeyboardService: Shell panel set up")
    }

    private fun handleShellKey(tag: String) {
        val ctrlKey = SHELL_CTRL_COMBOS[tag]
        val navKey = SHELL_NAV_KEYS[tag]
        when {
            ctrlKey != null -> sendMetaKey(ctrlKey, KeyEvent.META_CTRL_ON)
            tag == "shift_tab" -> sendMetaKey(KeyEvent.KEYCODE_TAB, KeyEvent.META_SHIFT_ON)
            navKey != null -> host.sendKeyEvent(navKey)
            else -> host.inputConnection()?.commitText(tag, 1)
        }
    }

    private fun sendMetaKey(keyCode: Int, metaState: Int) {
        val now = SystemClock.uptimeMillis()
        host.inputConnection()?.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, metaState))
        host.inputConnection()?.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, metaState))
    }
}

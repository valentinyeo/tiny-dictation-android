package com.tinydictation.android.service.keyboard

import android.content.Context
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.InflateException
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewStub
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.emoji2.emojipicker.EmojiPickerView
import com.tinydictation.android.R
import com.tinydictation.android.util.DebugLog
import com.tinydictation.android.util.PreferenceManager
import com.tinydictation.core.PanelTab
import kotlin.math.abs

class PanelsController(
    private val context: Context,
    rootView: View,
    keyRepeatHelper: KeyRepeatHelper,
    private val host: KeyboardHost,
    onClipboardPanelReady: () -> Unit
) {

    companion object {
        private const val TAG = "TinyDictation"
        private const val SWIPE_DISMISS_THRESHOLD_PX = 80f
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listTabs = ListTabsController(context, host, onClipboardPanelReady)
    private val commandPanels = CommandPanelsSetup(keyRepeatHelper, host)

    private val emojiPanelStub: ViewStub? = rootView.findViewById(R.id.emojiPanelStub)
    private val keyboardTabbedPanel: View? = rootView.findViewById(R.id.keyboardTabbedPanel)
    private val qwertyPanel: View? = keyboardTabbedPanel?.findViewById(R.id.qwertyPanel)
    private val cursorNumpadPanel: View? = keyboardTabbedPanel?.findViewById(R.id.cursorNumpadPanel)

    private val tabViews: Map<PanelTab, TextView?> = mapOf(
        PanelTab.ABC to keyboardTabbedPanel?.findViewById(R.id.tabABC),
        PanelTab.NUMPAD to keyboardTabbedPanel?.findViewById(R.id.tabNumpad),
        PanelTab.AGENT to keyboardTabbedPanel?.findViewById(R.id.tabClaude),
        PanelTab.SHELL to keyboardTabbedPanel?.findViewById(R.id.tabShell),
        PanelTab.SNIPPETS to keyboardTabbedPanel?.findViewById(R.id.tabSnippets),
        PanelTab.CLIPBOARD to keyboardTabbedPanel?.findViewById(R.id.tabClipboard),
        PanelTab.HISTORY to keyboardTabbedPanel?.findViewById(R.id.tabHistory)
    )

    private var emojiPanel: View? = null
    private var claudePanel: View? = null
    private var shellPanel: View? = null
    private var snippetsPanel: View? = null
    private var clipboardPanel: View? = null
    private var historyPanel: View? = null

    var isEmojiPanelVisible: Boolean = false
        private set
    var isKeyboardPanelVisible: Boolean = false
        private set
    var currentTab: PanelTab = PanelTab.ABC
        private set

    fun setup(onSwipeDismiss: () -> Unit) {
        commandPanels.setupCursorNumpad(cursorNumpadPanel)
        setupTabBar()
        setupSwipeOverlay(onSwipeDismiss)
        updateTabContent()
    }

    fun toggleEmojiPanel(): Boolean {
        if (isKeyboardPanelVisible) {
            isKeyboardPanelVisible = false
            keyboardTabbedPanel?.visibility = View.GONE
        }
        if (emojiPanel == null) {
            DebugLog.i("DictationKeyboardService: Lazy-inflating emoji panel...")
            emojiPanel = emojiPanelStub?.inflate()
            emojiPanel?.findViewById<EmojiPickerView>(R.id.emojiPicker)?.setOnEmojiPickedListener { item ->
                host.inputConnection()?.commitText(item.emoji, 1)
                Log.d(TAG, "Emoji inserted: ${item.emoji}")
            }
            DebugLog.i("DictationKeyboardService: Emoji panel initialized")
        }
        isEmojiPanelVisible = !isEmojiPanelVisible
        emojiPanel?.visibility = if (isEmojiPanelVisible) View.VISIBLE else View.GONE
        DebugLog.i("DictationKeyboardService: Emoji panel ${if (isEmojiPanelVisible) "shown" else "hidden"}")
        return isEmojiPanelVisible
    }

    fun toggleKeyboardPanel(): Boolean {
        if (isEmojiPanelVisible) {
            isEmojiPanelVisible = false
            emojiPanel?.visibility = View.GONE
        }
        isKeyboardPanelVisible = !isKeyboardPanelVisible
        keyboardTabbedPanel?.visibility = if (isKeyboardPanelVisible) View.VISIBLE else View.GONE
        if (isKeyboardPanelVisible && currentTab != PanelTab.ABC) {
            currentTab = PanelTab.ABC
            updateTabContent()
        }
        DebugLog.i("DictationKeyboardService: Keyboard panel ${if (isKeyboardPanelVisible) "shown" else "hidden"}")
        return isKeyboardPanelVisible
    }

    fun switchToTab(tab: PanelTab) {
        if (tab == currentTab) return
        currentTab = tab
        inflateTabIfNeeded(tab)
        if (tab == PanelTab.CLIPBOARD) listTabs.refreshClipboard()
        if (tab == PanelTab.HISTORY) listTabs.refreshHistory()
        updateTabContent()
    }

    fun applyTheme(colors: KeyboardThemeColors, rippleFactory: (Int) -> Drawable) {
        commandPanels.applyNumpadTheme(cursorNumpadPanel, colors, rippleFactory)
    }

    fun onStartInputView(restarting: Boolean) {
        if (!restarting && currentTab != PanelTab.ABC) {
            currentTab = PanelTab.ABC
            updateTabContent()
        }
    }

    fun onClipboardHistoryChanged() {
        mainHandler.post {
            if (clipboardPanel?.visibility == View.VISIBLE) {
                listTabs.refreshClipboard()
                DebugLog.d("DictationKeyboardService: Clipboard panel refreshed (real-time update)")
            }
        }
    }

    fun release() {
        mainHandler.removeCallbacksAndMessages(null)
        listTabs.reset()
    }

    private fun setupTabBar() {
        val prefs = PreferenceManager(context)
        val visibility = mapOf(
            PanelTab.AGENT to prefs.getPanelClaudeEnabled(),
            PanelTab.SHELL to prefs.getPanelShellEnabled(),
            PanelTab.SNIPPETS to prefs.getPanelSnippetsEnabled(),
            PanelTab.CLIPBOARD to prefs.getPanelClipboardEnabled(),
            PanelTab.HISTORY to prefs.getPanelHistoryEnabled()
        )
        for ((tab, view) in tabViews) {
            view?.setOnClickListener { switchToTab(tab) }
            val visible = visibility[tab] ?: true
            view?.visibility = if (visible) View.VISIBLE else View.GONE
            val params = view?.layoutParams as? LinearLayout.LayoutParams
            if (params != null) {
                params.weight = if (visible) 1f else 0f
                view.layoutParams = params
            }
        }
    }

    private fun setupSwipeOverlay(onSwipeDismiss: () -> Unit) {
        val swipeOverlay = keyboardTabbedPanel?.findViewById<View>(R.id.swipeOverlay)
        var overlayDownY = 0f
        var overlayDownX = 0f
        var swipeHandled = false

        swipeOverlay?.setOnTouchListener { _, event ->
            val targetPanel = when (currentTab) {
                PanelTab.ABC -> qwertyPanel
                PanelTab.NUMPAD -> cursorNumpadPanel
                PanelTab.AGENT -> claudePanel
                PanelTab.SHELL -> shellPanel
                PanelTab.SNIPPETS -> snippetsPanel
                PanelTab.CLIPBOARD -> clipboardPanel
                PanelTab.HISTORY -> historyPanel
            }
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    overlayDownY = event.rawY
                    overlayDownX = event.rawX
                    swipeHandled = false
                    targetPanel?.dispatchTouchEvent(event)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = event.rawY - overlayDownY
                    val dx = abs(event.rawX - overlayDownX)
                    if (!swipeHandled && dy > SWIPE_DISMISS_THRESHOLD_PX && dy > dx) {
                        swipeHandled = true
                        val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                        targetPanel?.dispatchTouchEvent(cancel)
                        cancel.recycle()
                        if (isKeyboardPanelVisible) onSwipeDismiss()
                    } else if (!swipeHandled) {
                        targetPanel?.dispatchTouchEvent(event)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!swipeHandled) targetPanel?.dispatchTouchEvent(event)
                }
                else -> targetPanel?.dispatchTouchEvent(event)
            }
            true
        }
    }

    private fun inflateTabIfNeeded(tab: PanelTab) {
        try {
            inflateTabPanel(tab)
        } catch (e: InflateException) {
            DebugLog.e("DictationKeyboardService: Failed to inflate $tab panel: ${e.message}")
            Log.e(TAG, "Failed to inflate $tab panel", e)
        } catch (e: Resources.NotFoundException) {
            DebugLog.e("DictationKeyboardService: Missing resource for $tab panel: ${e.message}")
            Log.e(TAG, "Missing resource for $tab panel", e)
        } catch (e: IllegalStateException) {
            DebugLog.e("DictationKeyboardService: Failed to setup $tab panel: ${e.message}")
            Log.e(TAG, "Failed to setup $tab panel", e)
        }
    }

    private fun inflateTabPanel(tab: PanelTab) {
        when (tab) {
            PanelTab.AGENT -> if (claudePanel == null) {
                claudePanel = keyboardTabbedPanel?.findViewById<ViewStub>(R.id.claudePanelStub)?.inflate()
                val content = (claudePanel as? ScrollView)?.getChildAt(0) as? ViewGroup
                if (content != null) commandPanels.setupClaudePanel(content)
                DebugLog.i("DictationKeyboardService: Claude panel inflated")
            }
            PanelTab.SHELL -> if (shellPanel == null) {
                shellPanel = keyboardTabbedPanel?.findViewById<ViewStub>(R.id.shellPanelStub)?.inflate()
                commandPanels.setupShellPanel(shellPanel)
                DebugLog.i("DictationKeyboardService: Shell panel inflated")
            }
            PanelTab.SNIPPETS -> if (snippetsPanel == null) {
                val stub = keyboardTabbedPanel?.findViewById<ViewStub>(R.id.snippetsPanelStub)
                val themed = ContextThemeWrapper(context, R.style.Theme_TinyDictation)
                stub?.layoutInflater = LayoutInflater.from(themed)
                snippetsPanel = stub?.inflate()
                snippetsPanel?.let { listTabs.setupSnippetsPanel(it) }
                DebugLog.i("DictationKeyboardService: Snippets panel inflated")
            }
            PanelTab.CLIPBOARD -> if (clipboardPanel == null) {
                clipboardPanel = keyboardTabbedPanel?.findViewById<ViewStub>(R.id.clipboardPanelStub)?.inflate()
                clipboardPanel?.let { listTabs.setupClipboardPanel(it) }
                DebugLog.i("DictationKeyboardService: Clipboard panel inflated")
            }
            PanelTab.HISTORY -> if (historyPanel == null) {
                historyPanel = keyboardTabbedPanel?.findViewById<ViewStub>(R.id.historyPanelStub)?.inflate()
                historyPanel?.let { listTabs.setupHistoryPanel(it) }
                DebugLog.i("DictationKeyboardService: History tab panel inflated")
            }
            PanelTab.ABC, PanelTab.NUMPAD -> Unit
        }
    }

    private fun updateTabContent() {
        val panels = mapOf(
            PanelTab.ABC to qwertyPanel,
            PanelTab.NUMPAD to cursorNumpadPanel,
            PanelTab.AGENT to claudePanel,
            PanelTab.SHELL to shellPanel,
            PanelTab.SNIPPETS to snippetsPanel,
            PanelTab.CLIPBOARD to clipboardPanel,
            PanelTab.HISTORY to historyPanel
        )
        for ((tab, view) in panels) {
            view?.visibility = if (tab == currentTab) View.VISIBLE else View.GONE
        }

        val activeColor = ContextCompat.getColor(context, R.color.tab_active)
        val inactiveColor = ContextCompat.getColor(context, R.color.tab_inactive)
        for ((tab, view) in tabViews) {
            view?.setTextColor(if (tab == currentTab) activeColor else inactiveColor)
        }
        DebugLog.d("DictationKeyboardService: Switched to keyboard tab ${currentTab.index}")
    }
}

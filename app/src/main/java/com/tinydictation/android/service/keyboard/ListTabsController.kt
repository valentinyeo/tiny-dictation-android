package com.tinydictation.android.service.keyboard

import android.content.Context
import android.provider.Settings
import android.text.InputType
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.tinydictation.android.R
import com.tinydictation.android.history.ClipboardHistoryManager
import com.tinydictation.android.history.TranscriptionHistoryManager
import com.tinydictation.android.snippet.SnippetManager
import com.tinydictation.android.util.DebugLog

class ListTabsController(
    private val context: Context,
    private val host: KeyboardHost,
    private val onClipboardPanelReady: () -> Unit
) {

    companion object {
        private const val TAG = "TinyDictation"
        private const val GRID_COLUMNS = 2
        private const val DIALOG_MIN_LINES = 3
        private const val DIALOG_MAX_LINES = 6
        private const val DIALOG_PAD_HORIZONTAL = 48
        private const val DIALOG_PAD_VERTICAL = 32
        private const val LOG_SNIPPET_PREVIEW = 30
    }

    private var snippetsRecycler: RecyclerView? = null
    private var snippetsEmpty: View? = null
    private var snippetsAdapter: SnippetsTabAdapter? = null

    private var clipboardRecycler: RecyclerView? = null
    private var clipboardEmpty: View? = null
    private var clipboardAdapter: ClipboardTabAdapter? = null

    private var historyRecycler: RecyclerView? = null
    private var historyEmpty: View? = null
    private var historyAdapter: HistoryTabAdapter? = null

    fun setupSnippetsPanel(panel: View) {
        val recycler = panel.findViewById<RecyclerView>(R.id.snippetsRecyclerView)
        if (recycler == null) {
            DebugLog.e("DictationKeyboardService: snippetsRecyclerView not found!")
            return
        }
        snippetsRecycler = recycler
        snippetsEmpty = panel.findViewById(R.id.snippetsEmptyState)
        recycler.layoutManager = GridLayoutManager(context, GRID_COLUMNS)

        val snippetManager = SnippetManager.getInstance(context)
        val adapter = SnippetsTabAdapter(
            context = context,
            onItemClick = { snippet -> host.commitText(snippet) },
            onItemDelete = { snippet ->
                snippetManager.delete(snippet)
                refreshSnippets()
                Toast.makeText(context, R.string.snippet_deleted, Toast.LENGTH_SHORT).show()
            }
        )
        snippetsAdapter = adapter
        recycler.adapter = adapter
        refreshSnippets()

        panel.findViewById<FloatingActionButton>(R.id.fabAddSnippet)?.setOnClickListener {
            showAddSnippetDialog()
        }
        panel.findViewById<MaterialButton>(R.id.btnCreateSnippetEmpty)?.setOnClickListener {
            showAddSnippetDialog()
        }
        DebugLog.i("DictationKeyboardService: Snippets panel set up")
    }

    fun refreshSnippets() {
        val recycler = snippetsRecycler ?: return
        val snippets = SnippetManager.getInstance(context).getAll()
        snippetsEmpty?.visibility = if (snippets.isEmpty()) View.VISIBLE else View.GONE
        recycler.visibility = if (snippets.isEmpty()) View.GONE else View.VISIBLE
        snippetsAdapter?.updateItems(snippets)
    }

    fun setupClipboardPanel(panel: View) {
        val recycler = panel.findViewById<RecyclerView>(R.id.clipboardRecyclerView)
        if (recycler == null) {
            DebugLog.e("DictationKeyboardService: clipboardRecyclerView not found!")
            return
        }
        clipboardRecycler = recycler
        clipboardEmpty = panel.findViewById(R.id.clipboardEmptyState)
        onClipboardPanelReady()
        recycler.layoutManager = GridLayoutManager(context, GRID_COLUMNS)

        val clipboardManager = ClipboardHistoryManager.getInstance(context)
        val adapter = ClipboardTabAdapter(
            context = context,
            onItemClick = { entry -> host.commitText(entry.text) },
            onPinToggle = { entry ->
                clipboardManager.togglePin(entry.id)
                refreshClipboard()
                val msg = if (entry.isPinned) R.string.item_unpinned else R.string.item_pinned
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            },
            onItemDelete = { entry ->
                clipboardManager.delete(entry.id)
                refreshClipboard()
            },
            onSaveAsSnippet = { entry ->
                val saved = SnippetManager.getInstance(context).add(entry.text)
                val msg = if (saved) R.string.snippet_saved else R.string.snippet_already_exists
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                if (saved) refreshSnippets()
            }
        )
        clipboardAdapter = adapter
        recycler.adapter = adapter
        refreshClipboard()
        DebugLog.i("DictationKeyboardService: Clipboard panel set up")
    }

    fun refreshClipboard() {
        val recycler = clipboardRecycler ?: return
        val entries = ClipboardHistoryManager.getInstance(context).getAll()
        clipboardEmpty?.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        recycler.visibility = if (entries.isEmpty()) View.GONE else View.VISIBLE
        clipboardAdapter?.updateItems(entries)
    }

    fun setupHistoryPanel(panel: View) {
        val recycler = panel.findViewById<RecyclerView>(R.id.historyRecyclerView)
        if (recycler == null) {
            DebugLog.e("DictationKeyboardService: historyRecyclerView not found!")
            return
        }
        historyRecycler = recycler
        historyEmpty = panel.findViewById(R.id.historyEmptyState)
        recycler.layoutManager = GridLayoutManager(context, GRID_COLUMNS)

        val adapter = HistoryTabAdapter(context) { entry ->
            host.commitText(entry.text)
        }
        historyAdapter = adapter
        recycler.adapter = adapter
        refreshHistory()
        DebugLog.i("DictationKeyboardService: History tab panel set up")
    }

    fun refreshHistory() {
        val recycler = historyRecycler ?: return
        val entries = TranscriptionHistoryManager.getInstance(context)
            .getAll()
            .sortedByDescending { it.timestamp }
        historyEmpty?.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        recycler.visibility = if (entries.isEmpty()) View.GONE else View.VISIBLE
        historyAdapter?.updateItems(entries)
    }

    fun reset() {
        snippetsRecycler = null
        snippetsEmpty = null
        snippetsAdapter = null
        clipboardRecycler = null
        clipboardEmpty = null
        clipboardAdapter = null
        historyRecycler = null
        historyEmpty = null
        historyAdapter = null
    }

    private fun showAddSnippetDialog() {
        try {
            val themedContext = ContextThemeWrapper(context, R.style.Theme_TinyDictation)
            val editText = EditText(themedContext).apply {
                hint = "Enter snippet text"
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                minLines = DIALOG_MIN_LINES
                maxLines = DIALOG_MAX_LINES
                setPadding(
                    DIALOG_PAD_HORIZONTAL,
                    DIALOG_PAD_VERTICAL,
                    DIALOG_PAD_HORIZONTAL,
                    DIALOG_PAD_VERTICAL
                )
            }

            val dialog = MaterialAlertDialogBuilder(themedContext)
                .setTitle("New Snippet")
                .setView(editText)
                .setPositiveButton("Save") { _, _ -> saveManualSnippet(editText.text.toString()) }
                .setNegativeButton("Cancel", null)
                .create()

            val window = dialog.window
            if (window != null && attachDialogWindow(window)) {
                dialog.show()
            } else {
                Toast.makeText(context, R.string.permission_overlay_desc, Toast.LENGTH_SHORT).show()
            }
        } catch (e: WindowManager.BadTokenException) {
            DebugLog.e("DictationKeyboardService: Failed to show add snippet dialog: ${e.message}")
            Log.e(TAG, "Failed to show add snippet dialog", e)
        } catch (e: IllegalStateException) {
            DebugLog.e("DictationKeyboardService: Failed to show add snippet dialog: ${e.message}")
            Log.e(TAG, "Failed to show add snippet dialog", e)
        }
    }

    private fun attachDialogWindow(window: android.view.Window): Boolean {
        return if (Settings.canDrawOverlays(context)) {
            window.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            true
        } else {
            val token = host.windowToken()
            if (token != null) {
                window.attributes = window.attributes.apply {
                    this.token = token
                    type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG
                }
                true
            } else {
                false
            }
        }
    }

    private fun saveManualSnippet(rawText: String) {
        val text = rawText.trim()
        if (text.isBlank()) return
        val saved = SnippetManager.getInstance(context).add(text)
        if (saved) {
            refreshSnippets()
            Toast.makeText(context, R.string.snippet_saved, Toast.LENGTH_SHORT).show()
            DebugLog.i("DictationKeyboardService: Snippet created manually:", "${text.take(LOG_SNIPPET_PREVIEW)}...")
        } else {
            Toast.makeText(context, R.string.snippet_already_exists, Toast.LENGTH_SHORT).show()
        }
    }
}

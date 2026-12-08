package com.tinydictation.android.service.keyboard

import android.content.Context
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.tinydictation.android.R
import com.tinydictation.android.history.ClipboardEntry
import com.tinydictation.android.history.TranscriptionEntry

class SnippetsTabAdapter(
    context: Context,
    private val onItemClick: (String) -> Unit,
    private val onItemDelete: (String) -> Unit
) : RecyclerView.Adapter<SnippetsTabAdapter.ViewHolder>() {

    private val inflater: LayoutInflater = LayoutInflater.from(
        ContextThemeWrapper(context, R.style.Theme_TinyDictation)
    )
    private var items: List<String> = emptyList()

    fun updateItems(newItems: List<String>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        return ViewHolder(inflater.inflate(R.layout.item_snippet, parent, false))
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvSnippetText: TextView? = itemView.findViewById(R.id.tvSnippetText)

        fun bind(snippet: String) {
            tvSnippetText?.text = snippet
            itemView.setOnClickListener { onItemClick(snippet) }
            itemView.setOnLongClickListener { view ->
                showMenu(view, snippet)
                true
            }
        }

        private fun showMenu(anchor: View, snippet: String) {
            val popup = PopupMenu(anchor.context, anchor)
            popup.menu.add(R.string.delete)
            popup.setOnMenuItemClickListener { item ->
                if (item.title == anchor.context.getString(R.string.delete)) {
                    onItemDelete(snippet)
                    true
                } else {
                    false
                }
            }
            popup.show()
        }
    }
}

class ClipboardTabAdapter(
    context: Context,
    private val onItemClick: (ClipboardEntry) -> Unit,
    private val onPinToggle: (ClipboardEntry) -> Unit,
    private val onItemDelete: (ClipboardEntry) -> Unit,
    private val onSaveAsSnippet: (ClipboardEntry) -> Unit
) : RecyclerView.Adapter<ClipboardTabAdapter.ViewHolder>() {

    private val inflater: LayoutInflater = LayoutInflater.from(
        ContextThemeWrapper(context, R.style.Theme_TinyDictation)
    )
    private var items: List<ClipboardEntry> = emptyList()

    fun updateItems(newItems: List<ClipboardEntry>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        return ViewHolder(inflater.inflate(R.layout.item_clipboard, parent, false))
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvTimestamp: TextView? = itemView.findViewById(R.id.tvTimestamp)
        private val tvText: TextView? = itemView.findViewById(R.id.tvText)
        private val ivPinned: ImageView? = itemView.findViewById(R.id.ivPinned)

        fun bind(entry: ClipboardEntry) {
            tvTimestamp?.text = KeyboardTimestampFormatter.format(entry.timestamp)
            tvText?.text = entry.text

            val iconRes = if (entry.isPinned) R.drawable.ic_pin else R.drawable.ic_pin_outline
            val tintRes = if (entry.isPinned) R.color.primary else R.color.on_surface_variant
            ivPinned?.setImageResource(iconRes)
            ivPinned?.setColorFilter(ContextCompat.getColor(itemView.context, tintRes))

            itemView.setOnClickListener { onItemClick(entry) }
            ivPinned?.setOnClickListener { onPinToggle(entry) }
            itemView.setOnLongClickListener { view ->
                showMenu(view, entry)
                true
            }
        }

        private fun showMenu(anchor: View, entry: ClipboardEntry) {
            val popup = PopupMenu(anchor.context, anchor)
            popup.menu.add(if (entry.isPinned) R.string.unpin else R.string.pin)
            popup.menu.add(R.string.save_as_snippet)
            popup.menu.add(R.string.delete)

            popup.setOnMenuItemClickListener { item ->
                when (item.title) {
                    anchor.context.getString(R.string.pin),
                    anchor.context.getString(R.string.unpin) -> {
                        onPinToggle(entry)
                        true
                    }
                    anchor.context.getString(R.string.save_as_snippet) -> {
                        onSaveAsSnippet(entry)
                        true
                    }
                    anchor.context.getString(R.string.delete) -> {
                        onItemDelete(entry)
                        true
                    }
                    else -> false
                }
            }
            popup.show()
        }
    }
}

class HistoryTabAdapter(
    context: Context,
    private val onItemClick: (TranscriptionEntry) -> Unit
) : RecyclerView.Adapter<HistoryTabAdapter.ViewHolder>() {

    private val inflater: LayoutInflater = LayoutInflater.from(
        ContextThemeWrapper(context, R.style.Theme_TinyDictation)
    )
    private var items: List<TranscriptionEntry> = emptyList()

    fun updateItems(newItems: List<TranscriptionEntry>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        return ViewHolder(inflater.inflate(R.layout.item_history, parent, false))
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvTimestamp: TextView? = itemView.findViewById(R.id.tvTimestamp)
        private val tvLanguage: TextView? = itemView.findViewById(R.id.tvLanguage)
        private val tvText: TextView? = itemView.findViewById(R.id.tvText)

        fun bind(entry: TranscriptionEntry) {
            tvTimestamp?.text = KeyboardTimestampFormatter.format(entry.timestamp)
            tvLanguage?.text = entry.language.uppercase()
            tvText?.text = entry.text
            itemView.setOnClickListener { onItemClick(entry) }
        }
    }
}

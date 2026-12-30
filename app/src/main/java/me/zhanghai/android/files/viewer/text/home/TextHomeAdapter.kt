/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Environment
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updatePaddingRelative
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import java.io.File
import java.text.NumberFormat
import java.time.Instant
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.CheckableFileItemBinding
import me.zhanghai.android.files.databinding.TextHomeKindsBinding
import me.zhanghai.android.files.design.dressRow
import me.zhanghai.android.files.design.pageMargin
import me.zhanghai.android.files.design.rowLines
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.file.bindFolderIcon
import me.zhanghai.android.files.file.formatShort
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.file.icon
import me.zhanghai.android.files.file.iconRes
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.getQuantityString
import me.zhanghai.android.files.viewer.text.TextEditorViewModel

sealed interface TextHomeRow {
    /** The kinds to choose from; [selected] is a [TextKind], [TextHomeViewModel.FOLDERS] or null for all. */
    class Kinds(val selected: Any?) : TextHomeRow
    class Heading(@StringRes val title: Int) : TextHomeRow
    class Text(val file: TextFile) : TextHomeRow
    class Folder(val path: String, val count: Int) : TextHomeRow
}

/** What the page shows for what is known and chosen. A phone can have a hundred thousand texts: not on the main thread. */
internal fun buildRows(
    library: TextHomeViewModel.Library?, results: TextHomeViewModel.Results?, query: String, folder: String?, filter: Any?
): List<TextHomeRow> = buildList {
    if (library == null) return@buildList
    if (query.isNotBlank()) {
        results?.texts?.mapTo(this) { TextHomeRow.Text(it) }
        return@buildList
    }
    fun section(@StringRes title: Int, texts: List<TextFile>) {
        if (texts.isEmpty()) return
        add(TextHomeRow.Heading(title))
        texts.mapTo(this) { TextHomeRow.Text(it) }
    }
    val texts = library.texts.orEmpty()
    if (folder != null) {
        texts.filter { it.folder == folder }.mapTo(this) { TextHomeRow.Text(it) }
        return@buildList
    }
    // What is not saved stays in sight whatever is chosen below.
    section(R.string.text_editor_unsaved, library.drafts)
    if (filter == null) {
        val unsaved = library.drafts.mapTo(HashSet()) { it.path }
        section(R.string.text_home_edited, library.edited.filter { it.path !in unsaved })
    }
    if (texts.isNotEmpty()) add(TextHomeRow.Kinds(filter))
    when (filter) {
        TextHomeViewModel.FOLDERS -> texts.groupingBy { it.folder }.eachCount().entries
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.key.substringAfterLast('/') })
            .mapTo(this) { TextHomeRow.Folder(it.key, it.value) }
        else -> texts.filter { filter == null || it.kind == filter }.mapTo(this) { TextHomeRow.Text(it) }
    }
}

internal class TextHomeAdapter(
    private val onOpen: (TextFile) -> Unit, private val onShowInFolder: (TextFile) -> Unit, private val onDiscard: (TextFile) -> Unit,
    private val onOpenFolder: (String) -> Unit, private val onFilter: (Any?) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private var rows = emptyList<TextHomeRow>()

    fun submit(rows: List<TextHomeRow>) {
        this.rows = rows
        notifyDataSetChanged()
    }

    fun isRow(position: Int): Boolean = rows.getOrNull(position).let { it is TextHomeRow.Text || it is TextHomeRow.Folder }

    override fun getItemCount(): Int = rows.size

    override fun getItemViewType(position: Int): Int = when (rows[position]) {
        is TextHomeRow.Kinds -> TYPE_KINDS
        is TextHomeRow.Heading -> TYPE_HEADING
        else -> TYPE_ROW
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_KINDS -> KindsHolder(TextHomeKindsBinding.inflate(inflater, parent, false))
            TYPE_HEADING -> object : RecyclerView.ViewHolder(inflater.inflate(
                if (Settings.isNewDesign) R.layout.text_home_heading else R.layout.analysis_header_item, parent, false
            )) {}
            else -> RowHolder(CheckableFileItemBinding.inflate(inflater, parent, false).apply {
                checkBox.isVisible = false
                root.clipToPadding = false
                // From edge to edge, with what is in it on the line of the title. The sign of the classic design has an edge of its own.
                val margin = pageMargin(root.context)
                if (Settings.isNewDesign) dressRow()
                root.updatePaddingRelative(start = if (Settings.isNewDesign) margin else margin - iconImage.paddingStart, end = margin)
                descriptionText.maxLines = rowLines(root.context)
            })
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is TextHomeRow.Kinds -> (holder as KindsHolder).bind(row)
            is TextHomeRow.Heading -> (holder.itemView as TextView).run {
                setText(row.title)
                ViewCompat.setAccessibilityHeading(this, true)
            }
            is TextHomeRow.Text -> (holder as RowHolder).bind(row.file)
            is TextHomeRow.Folder -> (holder as RowHolder).bind(row)
        }
    }

    private inner class KindsHolder(private val binding: TextHomeKindsBinding) : RecyclerView.ViewHolder(binding.root) {
        init {
            val kinds: List<Pair<Any?, Int>> = listOf(null to R.string.text_home_all) + TextKind.entries.map { it to it.labelRes } +
                (TextHomeViewModel.FOLDERS to R.string.text_home_folders)
            for ((kind, label) in kinds) binding.kinds.addView(
                Chip(itemView.context, null, com.google.android.material.R.attr.chipStyle).apply {
                    id = View.generateViewId()
                    tag = kind
                    setText(label)
                    isCheckable = true
                    setOnClickListener { onFilter(kind) }
                }
            )
        }

        fun bind(row: TextHomeRow.Kinds) = binding.kinds.children.forEach { (it as Chip).isChecked = it.tag == row.selected }
    }

    private inner class RowHolder(private val binding: CheckableFileItemBinding) : RecyclerView.ViewHolder(binding.root) {
        private val infoColor = binding.descriptionText.textColors

        fun bind(text: TextFile) {
            val context = itemView.context
            val type = MimeType.guessFromPath(text.path)
            binding.iconImage.setImageResource(type.iconRes)
            binding.iconImage.bindFolderIcon(text.file, false, tile = type.icon.takeIf { Settings.isNewDesign })
            // The page is drawn narrower than its picture (FilePageDrawable): it is the page that stands on the line of the title.
            if (Settings.isNewDesign) binding.iconImage.translationX = context.dpToDimension(if (itemView.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) 5 else -5)
            binding.nameText.text = text.name
            val time = Instant.ofEpochMilli(text.timeMs).formatShort(context)
            binding.descriptionText.text = listOfNotNull(
                text.line?.let { context.getString(R.string.text_home_line, NumberFormat.getIntegerInstance().format(it + 1)) }
                    ?: text.size.asFileSize().formatHumanReadable(context),
                time, folderLabel(context, text.folder)
            ).joinToString(" · ")
            if (text.draft != null) binding.descriptionText.setTextColor(context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary))
            else binding.descriptionText.setTextColor(infoColor)
            itemView.setOnClickListener { onOpen(text) }
            itemView.setOnLongClickListener {
                showActions(text)
                true
            }
            ViewCompat.replaceAccessibilityAction(
                itemView, AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
                context.getString(R.string.home_recent_file_actions, text.name), null
            )
        }

        private fun showActions(text: TextFile) = PopupMenu(itemView.context, binding.nameText).run {
            menu.add(R.string.file_action_show_in_folder).setOnMenuItemClickListener {
                onShowInFolder(text)
                true
            }
            // An open window decides itself about what is typed in it.
            if (text.draft != null && !TextEditorViewModel.isOpen(text.draft)) menu.add(R.string.discard).setOnMenuItemClickListener {
                onDiscard(text)
                true
            }
            show()
        }

        fun bind(row: TextHomeRow.Folder) {
            val context = itemView.context
            binding.iconImage.setImageResource(MimeType.DIRECTORY.iconRes)
            binding.iconImage.bindFolderIcon(Paths.get(row.path), true)
            binding.iconImage.translationX = 0f
            binding.nameText.text = folderLabel(context, row.path).substringAfterLast('/')
            binding.descriptionText.text = listOf(
                context.getQuantityString(R.plurals.text_home_count, row.count, row.count), folderLabel(context, row.path)
            ).joinToString(" · ")
            binding.descriptionText.setTextColor(infoColor)
            itemView.setOnClickListener { onOpenFolder(row.path) }
            itemView.setOnLongClickListener(null)
            itemView.isLongClickable = false
        }
    }

    private companion object {
        const val TYPE_KINDS = 0
        const val TYPE_HEADING = 1
        const val TYPE_ROW = 2
    }
}

/** Fine lines between the rows of a list that lies on the page itself, from where their text begins to the margin. */
internal class TextHomeLines(context: Context, private val columns: Int, private val isRow: (position: Int) -> Boolean) : RecyclerView.ItemDecoration() {
    private val margin = pageMargin(context)
    // Clear of the fade below the title.
    private val top = context.dpToDimensionPixelSize(13)
    private val line = Paint().apply {
        color = context.getColorByAttr(R.attr.ordoHairlineColor)
        strokeWidth = context.dpToDimension(1)
    }

    override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) =
        outRect.set(0, if (parent.getChildAdapterPosition(view) == 0) top else 0, 0, 0)

    override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        for (view in parent.children) {
            val position = parent.getChildAdapterPosition(view)
            // Not above the first row of a column.
            if (position < 0 || !(0..columns).all { isRow(position - it) }) continue
            val name = view.findViewById<View>(R.id.nameText)
            val text = Rect(0, 0, name.width, 0).also { (view as ViewGroup).offsetDescendantRectToMyCoords(name, it) }
            val y = view.top + view.translationY
            val (start, end) = if (view.layoutDirection == View.LAYOUT_DIRECTION_RTL) margin to text.right else text.left to view.width - margin
            canvas.drawLine((view.left + start).toFloat(), y, (view.left + end).toFloat(), y, line)
        }
    }
}

/** A folder as people know it: without the place where Android keeps the phone's own storage. */
private fun folderLabel(context: Context, path: String): String {
    @Suppress("DEPRECATION")
    val storage = Environment.getExternalStorageDirectory().path
    return when {
        path == storage -> context.getString(R.string.home_storage_internal)
        path.startsWith("$storage/") -> path.removePrefix("$storage/")
        else -> path.removePrefix("/storage/")
    }
}

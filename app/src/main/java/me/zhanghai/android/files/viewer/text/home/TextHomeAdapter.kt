/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text.home

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Environment
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupMenu
import androidx.annotation.StringRes
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePaddingRelative
import androidx.recyclerview.widget.RecyclerView
import java.text.Collator
import java.text.NumberFormat
import java.time.Instant
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.CheckableFileItemBinding
import me.zhanghai.android.files.databinding.PageListHeaderBinding
import me.zhanghai.android.files.design.dressRow
import me.zhanghai.android.files.design.pageMargin
import me.zhanghai.android.files.design.shrinkInto
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.file.bindFolderIcon
import me.zhanghai.android.files.file.formatShort
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.file.icon
import me.zhanghai.android.files.file.iconRes
import me.zhanghai.android.files.filelist.FileSortOptions
import me.zhanghai.android.files.filelist.FileSortOptions.By
import me.zhanghai.android.files.filelist.FileSortOptions.Order
import me.zhanghai.android.files.filelist.getCollationKeyForFileName
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.asFileName
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.getQuantityString
import me.zhanghai.android.files.viewer.text.TextEditorViewModel
import me.zhanghai.android.files.viewer.text.TextPalette

sealed interface TextHomeRow {
    class Heading(@StringRes val title: Int, val count: Int, val expanded: Boolean = false, val sort: FileSortOptions? = null) : TextHomeRow
    class Text(val file: TextFile) : TextHomeRow
    class Folder(val path: String, val count: Int) : TextHomeRow
}

private const val PREVIEW_LIMIT = 3

internal val SORT_ITEMS = mapOf(
    By.NAME to (R.id.action_sort_by_name to R.string.file_list_action_sort_by_name),
    By.LAST_MODIFIED to (R.id.action_sort_by_last_modified to R.string.file_list_action_sort_by_last_modified),
    By.TYPE to (R.id.action_sort_by_type to R.string.file_list_action_sort_by_type),
    By.SIZE to (R.id.action_sort_by_size to R.string.file_list_action_sort_by_size)
)

/** Use the file list's natural order without loading attributes from disk. Only ties need a name key when sorting by date. */
private fun FileSortOptions.textComparator(): Comparator<TextFile> {
    val collator = Collator.getInstance()
    val keys = mutableMapOf<TextFile, java.text.CollationKey>()
    val names = compareBy<TextFile> { it.name.startsWith('.') || it.name.startsWith('#') }
        .thenBy { keys.getOrPut(it) { collator.getCollationKeyForFileName(it.name) } }
    val comparator = when (by) {
        By.NAME -> names
        By.TYPE -> compareBy<TextFile, String>(String.CASE_INSENSITIVE_ORDER) { it.name.asFileName().extensions }.then(names)
        By.SIZE -> compareBy<TextFile> { it.size }.then(names)
        By.LAST_MODIFIED -> compareBy<TextFile> { it.timeMs }.then(names)
    }
    return if (order == Order.ASCENDING) comparator else comparator.reversed()
}

/** What the page shows for what is known and chosen. A phone can have a hundred thousand texts: not on the main thread. */
internal fun buildRows(
    library: TextHomeViewModel.Library?, results: TextHomeViewModel.Results?, query: String, folder: String?, filter: Any?,
    sort: FileSortOptions, expanded: Set<Int>
): List<TextHomeRow> = buildList {
    if (library == null) return@buildList
    if (query.isNotBlank()) {
        results?.texts?.mapTo(this) { TextHomeRow.Text(it) }
        return@buildList
    }
    fun preview(@StringRes title: Int, texts: List<TextFile>) {
        if (texts.isEmpty()) return
        val all = title in expanded
        add(TextHomeRow.Heading(title, texts.size, all))
        (if (all) texts else texts.take(PREVIEW_LIMIT)).mapTo(this) { TextHomeRow.Text(it) }
    }
    val texts = library.texts.orEmpty()
    if (folder != null) {
        texts.filter { it.folder == folder }.sortedWith(sort.textComparator()).mapTo(this) { TextHomeRow.Text(it) }
        return@buildList
    }
    if (filter != TextHomeViewModel.FOLDERS) {
        preview(R.string.text_editor_unsaved, library.drafts.filter { filter == null || it.kind == filter })
    }
    if (filter == null) {
        val unsaved = library.drafts.mapTo(HashSet()) { it.path }
        preview(R.string.text_home_edited, library.edited.filter { it.path !in unsaved })
    }
    if (texts.isEmpty()) return@buildList
    if (filter == TextHomeViewModel.FOLDERS) {
        val folders = texts.groupingBy { it.folder }.eachCount()
        add(TextHomeRow.Heading(R.string.text_home_folders, folders.size))
        folders.entries.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.key.substringAfterLast('/') })
            .mapTo(this) { TextHomeRow.Folder(it.key, it.value) }
    } else {
        val shown = if (filter == null) texts else texts.filter { it.kind == filter }
        if (shown.isEmpty()) return@buildList
        add(TextHomeRow.Heading((filter as? TextKind)?.labelRes ?: R.string.text_home_all_texts, shown.size, sort = sort))
        shown.sortedWith(sort.textComparator()).mapTo(this) { TextHomeRow.Text(it) }
    }
}

internal class TextHomeAdapter(
    private val palette: TextPalette,
    private val onOpen: (TextFile) -> Unit, private val onShowInFolder: (TextFile) -> Unit, private val onDiscard: (TextFile) -> Unit,
    private val onOpenFolder: (String) -> Unit, private val onExpand: (Int) -> Unit, private val onSort: (View) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private var rows = emptyList<TextHomeRow>()

    fun submit(rows: List<TextHomeRow>) {
        this.rows = rows
        notifyDataSetChanged()
    }

    fun isRow(position: Int): Boolean = rows.getOrNull(position).let { it is TextHomeRow.Text || it is TextHomeRow.Folder }

    override fun getItemCount(): Int = rows.size

    override fun getItemViewType(position: Int): Int = when (val row = rows[position]) {
        is TextHomeRow.Text -> if (row.file.line != null) TYPE_PREVIEW else TYPE_ROW
        is TextHomeRow.Heading -> TYPE_HEADING
        else -> TYPE_ROW
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_HEADING -> HeadingHolder(PageListHeaderBinding.inflate(inflater, parent, false))
            else -> RowHolder(CheckableFileItemBinding.inflate(inflater, parent, false).apply {
                checkBox.isVisible = false
                root.clipToPadding = false
                // From edge to edge, with what is in it on the line of the title. The sign of the classic design has an edge of its own.
                val margin = pageMargin(root.context)
                if (Settings.isNewDesign) dressRow()
                root.updatePaddingRelative(start = if (Settings.isNewDesign) margin else margin - iconImage.paddingStart, end = margin)
                root.minimumHeight = root.context.dpToDimensionPixelSize(64)
                if (viewType == TYPE_PREVIEW) {
                    if (Settings.isNewDesign) iconImage.setPaddingRelative(0, 0, root.context.dpToDimensionPixelSize(16), 0)
                    iconImage.clipToOutline = false
                    iconImage.imageTintList = ColorStateList.valueOf(palette.accent)
                }
                // Reserve the same two lines for fallback fonts and for dates that need smaller type.
                for (line in listOf(nameText, descriptionText)) {
                    line.minHeight = kotlin.math.ceil(line.textSize * 1.6f).toInt()
                    line.gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
                }
                descriptionText.maxLines = 1
                descriptionText.ellipsize = TextUtils.TruncateAt.END
            })
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is TextHomeRow.Heading -> (holder as HeadingHolder).bind(row)
            is TextHomeRow.Text -> (holder as RowHolder).bind(row.file)
            is TextHomeRow.Folder -> (holder as RowHolder).bind(row)
        }
    }

    private inner class HeadingHolder(private val binding: PageListHeaderBinding) : RecyclerView.ViewHolder(binding.root) {
        init {
            binding.headerText.isVisible = false
            binding.headerRow.minimumHeight = itemView.context.dpToDimensionPixelSize(48)
            ViewCompat.setAccessibilityHeading(binding.headerTitle, true)
            if (!Settings.isNewDesign) binding.headerTitle.setTextColor(palette.accent)
        }

        fun bind(row: TextHomeRow.Heading): Unit = with(binding) {
            val context = root.context
            val title = context.getString(row.title)
            val preview = row.title == R.string.text_editor_unsaved || row.title == R.string.text_home_edited
            headerTitle.text = if (preview) title else "$title · ${NumberFormat.getIntegerInstance().format(row.count)}"
            headerButton.isVisible = row.sort != null || preview && row.count > PREVIEW_LIMIT
            if (row.sort != null) {
                val ascending = row.sort.order == Order.ASCENDING
                val direction = context.getString(if (ascending) R.string.file_list_action_sort_order_ascending else R.string.text_home_descending)
                val by = context.getString(SORT_ITEMS.getValue(row.sort.by).second)
                headerButton.text = by
                headerButton.iconTint = headerButton.textColors
                headerButton.setIconResource(if (ascending) R.drawable.design_ascending_icon_24dp else R.drawable.design_descending_icon_24dp)
                headerButton.contentDescription = context.getString(R.string.file_list_sort_chip_format, by) + ", " + direction
                headerButton.setOnClickListener { onSort(it) }
            } else if (headerButton.isVisible) {
                headerButton.icon = null
                headerButton.setText(if (row.expanded) R.string.text_home_less else R.string.text_home_show_all)
                headerButton.contentDescription = "${headerButton.text}, $title"
                headerButton.setOnClickListener { onExpand(row.title) }
            }
            // Let long translations and large text take a second line before either word is cut.
            val available = (binding.root.parent as? View)?.width?.takeIf { it > 0 } ?: root.resources.displayMetrics.widthPixels
            val stacked = headerButton.isVisible && run {
                headerButton.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
                // Before attachment the button's start drawable may not yet count towards its measured width.
                val buttonWidth = with(headerButton) {
                    val iconWidth = icon?.let { (iconSize.takeIf { it > 0 } ?: it.intrinsicWidth) + iconPadding } ?: 0
                    maxOf(measuredWidth.toFloat(), paint.measureText(text.toString()) + paddingStart + paddingEnd + iconWidth)
                }
                buttonWidth + headerTitle.paint.measureText(headerTitle.text.toString()) + context.dpToDimensionPixelSize(8) >
                    available - 2 * pageMargin(context)
            }
            headerRow.orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            headerTitle.updateLayoutParams<LinearLayout.LayoutParams> {
                width = if (stacked) ViewGroup.LayoutParams.MATCH_PARENT else 0
                weight = if (stacked) 0f else 1f
            }
        }
    }

    private inner class RowHolder(private val binding: CheckableFileItemBinding) : RecyclerView.ViewHolder(binding.root) {
        private val infoColor = binding.descriptionText.textColors
        private val infoSize = binding.descriptionText.textSize
        private var details = ""
        private var folder = ""

        init {
            binding.descriptionText.addOnLayoutChangeListener { _, l, _, r, _, oldL, _, oldR, _ ->
                if (r - l != oldR - oldL) fitDetails()
            }
        }

        private fun describe(info: String, path: String) {
            details = info
            folder = folderLabel(itemView.context, path)
            binding.descriptionText.contentDescription = "$details · $folder"
            fitDetails()
        }

        /** Keep date and size intact. Only the folder gives up its middle, never its first and last parts. */
        private fun fitDetails() = with(binding.descriptionText) {
            if (width <= 0) {
                text = contentDescription
                return@with
            }
            val room = width - compoundPaddingLeft - compoundPaddingRight
            val prefix = "$details · "
            val reserve = context.dpToDimensionPixelSize(40)
            if (textSize != infoSize) setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, infoSize)
            if (paint.measureText(prefix) > room - reserve) {
                text = prefix
                shrinkInto(room - reserve, infoSize)
            }
            val space = room - paint.measureText(prefix) - 1
            text = prefix + TextUtils.ellipsize(folder, paint, space.coerceAtLeast(0f), TextUtils.TruncateAt.MIDDLE)
        }

        fun bind(text: TextFile) {
            val context = itemView.context
            if (text.line != null) {
                binding.iconImage.setImageResource(if (text.draft != null) R.drawable.edit_line_icon_24dp else R.drawable.history_icon_white_24dp)
            } else {
                val type = MimeType.guessFromPath(text.path)
                binding.iconImage.setImageResource(type.iconRes)
                binding.iconImage.bindFolderIcon(text.file, false, tile = type.icon.takeIf { Settings.isNewDesign })
                // The page is drawn narrower than its picture (FilePageDrawable): it is the page that stands on the line of the title.
                if (Settings.isNewDesign) binding.iconImage.translationX = context.dpToDimension(if (itemView.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) 5 else -5)
            }
            binding.nameText.text = text.title
            binding.nameText.ellipsize = if (text.title != text.name) TextUtils.TruncateAt.END else TextUtils.TruncateAt.MIDDLE
            val time = Instant.ofEpochMilli(text.timeMs).formatShort(context)
            val info = when {
                text.draft != null -> time
                text.line != null -> context.getString(R.string.text_home_line, NumberFormat.getIntegerInstance().format(text.line + 1)) + " · " + time
                else -> text.size.asFileSize().formatHumanReadable(context) + " · " + time
            }
            describe(info, text.folder)
            if (text.draft != null) binding.descriptionText.setTextColor(palette.accent)
            else binding.descriptionText.setTextColor(infoColor)
            itemView.setOnClickListener { onOpen(text) }
            itemView.setOnLongClickListener {
                showActions(text)
                true
            }
            ViewCompat.replaceAccessibilityAction(
                itemView, AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
                context.getString(R.string.home_recent_file_actions, text.title), null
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
            describe(context.getQuantityString(R.plurals.text_home_count, row.count, row.count), row.path)
            binding.descriptionText.setTextColor(infoColor)
            itemView.setOnClickListener { onOpenFolder(row.path) }
            itemView.setOnLongClickListener(null)
            itemView.isLongClickable = false
        }
    }

    private companion object {
        const val TYPE_PREVIEW = 0
        const val TYPE_HEADING = 1
        const val TYPE_ROW = 2
    }
}

/** Fine lines between the rows of a list that lies on the page itself, from where their text begins to the margin. */
internal class TextHomeLines(context: Context, private val columns: Int, private val isRow: (position: Int) -> Boolean) : RecyclerView.ItemDecoration() {
    private val margin = pageMargin(context)
    private val line = Paint().apply {
        color = context.getColorByAttr(R.attr.ordoHairlineColor)
        strokeWidth = context.dpToDimension(1)
    }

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

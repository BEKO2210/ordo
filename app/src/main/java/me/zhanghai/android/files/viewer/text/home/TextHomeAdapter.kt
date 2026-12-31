/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.recyclerview.widget.RecyclerView
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java8.nio.file.Paths
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.PageListHeaderBinding
import me.zhanghai.android.files.databinding.PdfBookItemBinding
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.file.bindFolderIcon
import me.zhanghai.android.files.file.formatShort
import me.zhanghai.android.files.file.iconRes
import me.zhanghai.android.files.filelist.FileSortOptions
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getQuantityString
import me.zhanghai.android.files.viewer.document.DocumentHeadingHolder
import me.zhanghai.android.files.viewer.document.DocumentRowHolder
import me.zhanghai.android.files.viewer.document.PREVIEW_LIMIT
import me.zhanghai.android.files.viewer.document.createDocumentRow
import me.zhanghai.android.files.viewer.document.documentComparator
import me.zhanghai.android.files.viewer.document.folderLabel
import me.zhanghai.android.files.viewer.text.TextPalette
import me.zhanghai.android.files.viewer.text.TextPaper

sealed interface TextHomeRow {
    class Heading(@StringRes val title: Int, val count: Int, val expanded: Boolean = false, val sort: FileSortOptions? = null) : TextHomeRow
    class Text(val file: TextFile, val resume: Boolean = false) : TextHomeRow
    class Folder(val path: String, val count: Int) : TextHomeRow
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
        texts.filter { it.folder == folder }.sortedWith(sort.documentComparator()).mapTo(this) { TextHomeRow.Text(it) }
        return@buildList
    }
    val unsaved = library.drafts.mapTo(HashSet()) { it.path }
    val edited = library.edited.filter { it.path !in unsaved }
    val resume = if (filter == null) listOfNotNull(library.drafts.firstOrNull(), edited.firstOrNull()).maxByOrNull { it.timeMs } else null
    if (resume != null) {
        add(TextHomeRow.Heading(R.string.text_tool_continue, 1))
        add(TextHomeRow.Text(resume, resume = true))
    }
    if (filter != TextHomeViewModel.FOLDERS) {
        preview(R.string.text_editor_unsaved, library.drafts.filter { it !== resume && (filter == null || it.kind == filter) })
    }
    if (filter == null) {
        preview(R.string.text_home_edited, edited.filter { it !== resume })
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
        shown.sortedWith(compareByDescending<TextFile> { it.path in library.pins }.then(sort.documentComparator())).mapTo(this) { TextHomeRow.Text(it) }
    }
}

internal class TextHomeAdapter(
    private val palette: TextPalette, private val scope: CoroutineScope, private val state: TextHomeViewModel,
    private val onOpen: (TextFile) -> Unit, private val onSelect: (TextFile) -> Unit,
    private val onOpenFolder: (String) -> Unit, private val onExpand: (Int) -> Unit, private val onSort: (View) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    var rows = emptyList<TextHomeRow>()
        private set
    var grid = true
    private val active = mutableSetOf<Card>()

    fun submit(rows: List<TextHomeRow>) {
        active.forEach { it.stop() }
        this.rows = rows
        notifyDataSetChanged()
    }

    fun spacing() = me.zhanghai.android.files.viewer.document.DocumentSpacing(GRID, LIST, RESUME)
    fun isRow(position: Int) = getItemViewType(position) == GRID
    override fun getItemCount() = rows.size
    override fun getItemViewType(position: Int) = when (val row = rows[position]) {
        is TextHomeRow.Heading -> HEADING
        is TextHomeRow.Folder -> FOLDER
        is TextHomeRow.Text -> when {
            row.resume -> RESUME
            grid && row.file.line == null -> GRID
            else -> LIST
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            HEADING -> DocumentHeadingHolder(PageListHeaderBinding.inflate(inflater, parent, false), palette, onExpand, onSort, videoStyle = true)
            FOLDER -> FolderHolder(parent)
            else -> Card(PdfBookItemBinding.inflate(inflater, parent, false), viewType)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is TextHomeRow.Heading -> (holder as DocumentHeadingHolder).bind(
                row.title, row.count, row.expanded, row.sort, row.sort == null && row.title != R.string.text_home_folders
            )
            is TextHomeRow.Text -> (holder as Card).bind(row.file)
            is TextHomeRow.Folder -> (holder as FolderHolder).bind(row)
        }
    }

    override fun onViewAttachedToWindow(holder: RecyclerView.ViewHolder) {
        if (holder is Card) { active += holder; holder.load() }
    }

    override fun onViewDetachedFromWindow(holder: RecyclerView.ViewHolder) {
        if (holder is Card) { active -= holder; holder.stop() }
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        if (holder is Card) holder.stop()
    }

    private inner class FolderHolder(parent: ViewGroup) : DocumentRowHolder(createDocumentRow(parent, palette)) {
        fun bind(row: TextHomeRow.Folder) {
            val context = itemView.context
            binding.iconImage.setImageResource(MimeType.DIRECTORY.iconRes)
            binding.iconImage.bindFolderIcon(Paths.get(row.path), true)
            binding.nameText.text = folderLabel(context, row.path).substringAfterLast('/')
            describe(context.getQuantityString(R.plurals.text_home_count, row.count, row.count), row.path)
            itemView.setOnClickListener { onOpenFolder(row.path) }
        }
    }

    private inner class Card(private val binding: PdfBookItemBinding, private val type: Int) : RecyclerView.ViewHolder(binding.root) {
        private val context = itemView.context
        private fun dp(value: Int) = context.dpToDimensionPixelSize(value)
        private lateinit var file: TextFile
        private var job: Job? = null
        private val page = Cover(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setLineSpacing(0f, 1.18f)
            isSaveEnabled = false
        }
        private val status = TextView(context).apply {
            setText(R.string.text_editor_unsaved)
            textSize = 12f
            setTextColor(palette.accent)
            setTypeface(typeface, Typeface.BOLD)
        }

        init {
            with(binding) {
                root.radius = dp(if (Settings.isNewDesign) 18 else 10).toFloat()
                words.addView(status, 0)
                cover.addView(page, 0, ViewGroup.LayoutParams(-1, -1))
                pinned.background = GradientDrawable().apply { setColor(palette.accent); shape = GradientDrawable.OVAL }
                pinned.setColorFilter(palette.onAccent)
                checkBox.background = GradientDrawable().apply { setColor(palette.paper); shape = GradientDrawable.OVAL }
                when (type) {
                    RESUME -> {
                        content.setPadding(dp(12), dp(12), dp(14), dp(12))
                        cover.updateLayoutParams { width = dp(122); height = dp(138) }
                        nameText.textSize = 18f
                        nameText.maxLines = 3
                        descriptionText.textSize = 13f
                        root.setCardBackgroundColor(androidx.core.graphics.ColorUtils.blendARGB(palette.paper, palette.accent, .12f))
                    }
                    GRID -> {
                        content.orientation = LinearLayout.VERTICAL
                        content.setPadding(dp(7), dp(7), dp(7), dp(10))
                        cover.updateLayoutParams { width = -1; height = dp(136) }
                        words.updateLayoutParams<LinearLayout.LayoutParams> { width = -1; weight = 0f }
                        words.setPadding(dp(5), dp(8), dp(5), 0)
                        nameText.textSize = 14f
                        nameText.maxLines = 1
                        nameText.ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
                        descriptionText.textSize = 12f
                        descriptionText.maxLines = 1
                    }
                    LIST -> {
                        cover.updateLayoutParams { width = dp(88); height = dp(76) }
                        content.setPadding(dp(8), dp(8), dp(12), dp(8))
                        descriptionText.textSize = 12f
                    }
                }
            }
        }

        fun bind(text: TextFile) = with(binding) {
            stop()
            file = text
            nameText.text = text.title
            status.isVisible = text.draft != null
            val date = Instant.ofEpochMilli(text.timeMs)
            val time = if (date.atZone(ZoneId.systemDefault()).toLocalDate() == LocalDate.now())
                context.getString(R.string.gallery_today).lowercase(java.util.Locale.getDefault()) else date.formatShort(context)
            val prefix = text.line?.let { context.getString(R.string.text_home_line, NumberFormat.getIntegerInstance().format(it + 1)) }
                ?: text.size.asFileSize().formatHumanReadable(context)
            descriptionText.text = "$prefix · $time" + if (type == LIST) " · " + folderLabel(context, text.folder) else ""
            pinned.isVisible = !state.selecting && state.library.value?.pins?.contains(text.path) == true
            checkBox.isVisible = state.selecting && text.draft == null
            checkBox.isChecked = text.path in state.selected && checkBox.isVisible
            root.strokeColor = palette.accent
            root.strokeWidth = if (checkBox.isChecked) dp(3) else 0
            if (type != GRID) words.setPaddingRelative(dp(12), 0, if (checkBox.isVisible || pinned.isVisible) dp(30) else 0, 0)
            root.setOnClickListener { onOpen(text) }
            root.setOnLongClickListener { onSelect(text); true }
            if (root.isAttachedToWindow) load()
        }

        fun load() {
            if (job != null) return
            val code = file.kind == TextKind.CODE
            val paper = if (code) TextPreviews.CODE_PAPER else when (val choice = TextPaper.current(context)) {
                TextPaper.DARK -> 0xFF313744.toInt()
                else -> choice.color
            }
            val colors = TextPalette(context, paper)
            val inset = dp(if (type == LIST) 5 else 10)
            page.apply {
                typeface = if (code) Typeface.MONOSPACE else Typeface.SANS_SERIF
                textSize = when { type == LIST -> 9f; code -> 10f; else -> 11f }
                maxLines = if (type == LIST) 3 else if (code) 9 else 7
                setTextColor(colors.ink)
                setPadding(inset, inset, inset, inset)
                background = GradientDrawable().apply { setColor(paper); cornerRadius = dp(10).toFloat() }
            }
            binding.iconImage.setColorFilter(colors.accent)
            val generation = TextHomeViewModel.gone.value
            val document = file
            job = scope.launch {
                val result = TextPreviews.load(document, colors.accent) ?: return@launch
                if (generation == TextHomeViewModel.gone.value && document === file && itemView.isAttachedToWindow) {
                    page.show(result)
                    binding.iconImage.isVisible = false
                }
            }
        }

        fun stop() {
            job?.cancel()
            job = null
            page.show(null)
            binding.iconImage.apply {
                isVisible = true
                setImageResource(R.drawable.text_file_icon_white_24dp)
                setColorFilter(palette.accent)
                scaleType = android.widget.ImageView.ScaleType.CENTER
            }
        }
    }

    private companion object {
        const val HEADING = 0
        const val FOLDER = 1
        const val RESUME = 2
        const val GRID = 3
        const val LIST = 4
    }
}

/** Keep the author's line breaks. Clip before the first baseline that would leave a partial line. */
private class Cover(context: Context) : AppCompatTextView(context) {
    private var prefix: CharSequence? = null

    init {
        setHorizontallyScrolling(true)
        includeFontPadding = false
    }

    fun show(content: CharSequence?) {
        prefix = content
        val room = width - paddingLeft - paddingRight
        if (content == null || room <= 0) {
            text = null
            return
        }
        val lines = SpannableStringBuilder()
        var start = 0
        for (index in 0 until maxLines) {
            if (start >= content.length) break
            if (index > 0) lines.append('\n')
            val end = content.indexOf('\n', start).takeIf { it >= 0 } ?: content.length
            lines.append(TextUtils.ellipsize(content.subSequence(start, end), paint, room.toFloat(), TextUtils.TruncateAt.END))
            start = end + 1
        }
        text = lines
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw) show(prefix)
    }

    override fun onDraw(canvas: Canvas) {
        val lines = layout ?: return
        val room = height - paddingTop - paddingBottom
        val last = (lines.lineCount - 1 downTo 0).firstOrNull { lines.getLineBottom(it) <= room } ?: return
        val checkpoint = canvas.save()
        canvas.clipRect(0, 0, width, paddingTop + lines.getLineBottom(last))
        super.onDraw(canvas)
        canvas.restoreToCount(checkpoint)
    }
}

/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf.home

import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.view.updateLayoutParams
import androidx.recyclerview.widget.GridLayoutManager
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import java.time.Instant
import java8.nio.file.Paths
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.PdfBookItemBinding
import me.zhanghai.android.files.databinding.PageListHeaderBinding
import me.zhanghai.android.files.design.pageMargin
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.file.bindFolderIcon
import me.zhanghai.android.files.file.formatShort
import me.zhanghai.android.files.file.iconRes
import me.zhanghai.android.files.filelist.FileSortOptions
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.viewer.document.DocumentHeadingHolder
import me.zhanghai.android.files.viewer.document.DocumentRowHolder
import me.zhanghai.android.files.viewer.document.createDocumentRow
import me.zhanghai.android.files.viewer.document.documentComparator
import me.zhanghai.android.files.viewer.document.folderLabel
import me.zhanghai.android.files.viewer.pdf.PdfFile
import me.zhanghai.android.files.viewer.pdf.PdfPreviews
import me.zhanghai.android.files.viewer.text.TextPalette

internal enum class PdfFilter(val label: Int) {
    ALL(R.string.text_home_all), PINNED(R.string.pdf_pinned), RECENT(R.string.pdf_recent), FOLDERS(R.string.text_home_folders)
}

internal sealed interface PdfRow {
    class Heading(val title: Int, val count: Int, val sort: FileSortOptions? = null) : PdfRow
    class Book(val pdf: PdfFile, val reading: Boolean = false, val resume: Boolean = false) : PdfRow
    class Folder(val path: String, val count: Int) : PdfRow
}

internal fun pdfRows(
    files: List<PdfFile>, filter: PdfFilter, folder: String?, query: String, sort: FileSortOptions
): List<PdfRow> = buildList {
    fun section(title: Int, docs: List<PdfFile>, recent: Boolean = false) {
        if (docs.isEmpty()) return
        add(PdfRow.Heading(title, docs.size, sort.takeUnless { recent }))
        val sorted = if (recent) docs.sortedByDescending { it.lastRead } else docs.sortedWith(sort.documentComparator())
        sorted.mapTo(this) { PdfRow.Book(it, recent) }
    }
    when {
        query.isNotBlank() -> section(R.string.search, files.filter { it.name.contains(query.trim(), ignoreCase = true) })
        folder != null -> section(R.string.pdf_all, files.filter { it.folder == folder })
        filter == PdfFilter.FOLDERS -> {
            val folders = files.groupingBy { it.folder }.eachCount()
            if (folders.isNotEmpty()) add(PdfRow.Heading(filter.label, folders.size))
            folders.entries.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.key.substringAfterLast('/') })
                .mapTo(this) { PdfRow.Folder(it.key, it.value) }
        }
        filter == PdfFilter.PINNED -> section(filter.label, files.filter { it.pinned })
        filter == PdfFilter.RECENT -> section(filter.label, files.filter { it.lastRead != null }, recent = true)
        else -> {
            files.asSequence().filter { (it.page ?: 0) > 0 }.maxByOrNull { it.lastRead ?: 0 }?.let {
                add(PdfRow.Heading(R.string.pdf_continue, 1))
                add(PdfRow.Book(it, reading = true, resume = true))
            }
            section(R.string.pdf_all, files)
        }
    }
}

internal class PdfHomeAdapter(
    private val palette: TextPalette, private val scope: CoroutineScope, private val selected: Set<String>,
    private val onOpen: (PdfFile) -> Unit, private val onSelect: (PdfFile) -> Unit, private val onFolder: (String) -> Unit,
    private val onSort: (View) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    var grid = false
    var rows = emptyList<PdfRow>()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun getItemCount() = rows.size
    fun isRow(position: Int) = (rows.getOrNull(position) as? PdfRow.Book)?.resume == false && grid
    override fun getItemViewType(position: Int) = when (val row = rows[position]) {
        is PdfRow.Heading -> HEADING
        is PdfRow.Book -> if (row.resume) RESUME else if (grid) GRID else LIST
        is PdfRow.Folder -> FOLDER
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            HEADING -> DocumentHeadingHolder(
                PageListHeaderBinding.inflate(inflater, parent, false), palette, {}, onSort, videoStyle = true
            )
            FOLDER -> FolderHolder(parent)
            else -> BookHolder(PdfBookItemBinding.inflate(inflater, parent, false), viewType, parent)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is PdfRow.Heading -> (holder as DocumentHeadingHolder).bind(
                row.title, row.count, false, row.sort, row.title == R.string.pdf_continue
            )
            is PdfRow.Folder -> (holder as FolderHolder).bind(row)
            is PdfRow.Book -> (holder as BookHolder).bind(row)
        }
    }

    override fun onViewAttachedToWindow(holder: RecyclerView.ViewHolder) { (holder as? BookHolder)?.preview() }
    override fun onViewDetachedFromWindow(holder: RecyclerView.ViewHolder) { (holder as? BookHolder)?.stop() }
    override fun onViewRecycled(holder: RecyclerView.ViewHolder) { (holder as? BookHolder)?.stop() }

    private inner class FolderHolder(parent: ViewGroup) : DocumentRowHolder(createDocumentRow(parent, palette)) {
        fun bind(row: PdfRow.Folder) = with(binding) {
            iconImage.setImageResource(MimeType.DIRECTORY.iconRes)
            iconImage.bindFolderIcon(Paths.get(row.path), true)
            nameText.text = folderLabel(root.context, row.path).substringAfterLast('/')
            describe(root.resources.getQuantityString(R.plurals.file_list_subtitle_file_count_format, row.count, row.count), row.path)
            root.setOnClickListener { onFolder(row.path) }
        }
    }

    /** All three presentations share the same selection, isolated preview and recycling rules. */
    private inner class BookHolder(
        private val binding: PdfBookItemBinding, private val type: Int, parent: ViewGroup
    ) : RecyclerView.ViewHolder(binding.root) {
        private lateinit var document: PdfFile
        private var job: Job? = null
        private val context = itemView.context
        private fun dp(value: Int) = context.dpToDimensionPixelSize(value)
        private fun pill(fill: Int) = GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(16).toFloat()
        }

        init {
            with(binding) {
                root.radius = dp(if (Settings.isNewDesign) 18 else 10).toFloat()
                pinned.background = pill(palette.accent)
                pinned.setColorFilter(palette.onAccent)
                pdfBadge.background = pill(0xff242832.toInt())
                pdfBadge.setPadding(dp(7), dp(3), dp(7), dp(3))
                checkBox.background = pill(palette.paper)
                when (type) {
                    RESUME -> {
                        content.setPadding(dp(12), dp(12), dp(16), dp(12))
                        nameText.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleLarge)
                        nameText.textSize = if (context.resources.configuration.screenWidthDp >= 600) 23f else 18f
                        readProgress.setIndicatorColor(palette.accent)
                        readProgress.trackColor = palette.mark
                    }
                    GRID -> {
                        val columns = (parent as RecyclerView).layoutManager.let { (it as GridLayoutManager).spanCount }
                        val gap = dp(13)
                        val width = (parent.width - 2 * pageMargin(context) - gap * (columns - 1)) / columns
                        content.orientation = LinearLayout.VERTICAL
                        cover.updateLayoutParams { this.width = ViewGroup.LayoutParams.MATCH_PARENT; height = (width * 1.35f).toInt() }
                        words.updateLayoutParams<LinearLayout.LayoutParams> { this.width = ViewGroup.LayoutParams.MATCH_PARENT; weight = 0f }
                        words.setPadding(dp(10), dp(8), dp(10), dp(10))
                        nameText.textSize = 14f
                        nameText.minLines = 2
                    }
                    LIST -> {
                        cover.updateLayoutParams { width = dp(48); height = dp(66) }
                        content.setPadding(dp(10), dp(8), dp(10), dp(8))
                    }
                }
            }
        }

        fun bind(row: PdfRow.Book) = with(binding) {
            stop()
            val pdf = row.pdf
            document = pdf
            nameText.text = pdf.name
            pinned.isVisible = pdf.pinned && type != RESUME && selected.isEmpty()
            val page = pdf.page
            val count = pdf.count
            descriptionText.isVisible = type != GRID || row.reading
            descriptionText.text = when {
                row.reading && page != null && count != null -> context.getString(R.string.pdf_viewer_page_format, page + 1, count)
                row.reading && page != null -> context.getString(R.string.pdf_viewer_resume_notice_format, page + 1)
                else -> pdf.size.asFileSize().formatHumanReadable(context) + " · " +
                    Instant.ofEpochMilli(pdf.timeMs).formatShort(context) + " · " + folderLabel(context, pdf.folder)
            }
            readProgress.isVisible = row.resume && count != null
            if (readProgress.isVisible) {
                readProgress.max = count!!
                readProgress.progress = (page ?: 0) + 1
            }
            checkBox.isVisible = selected.isNotEmpty()
            checkBox.isChecked = pdf.path in selected
            root.strokeColor = palette.accent
            root.strokeWidth = if (checkBox.isChecked) dp(3) else 0
            if (type != GRID) words.setPaddingRelative(words.paddingStart, words.paddingTop,
                if (checkBox.isVisible || pinned.isVisible) dp(34) else 0, words.paddingBottom)
            root.setOnClickListener { if (selected.isEmpty()) onOpen(pdf) else onSelect(pdf) }
            root.setOnLongClickListener { onSelect(pdf); true }
            if (root.isAttachedToWindow) preview()
        }

        fun preview() {
            if (job != null || !PdfPreviews.enabled) return
            job = scope.launch {
                val result = PdfPreviews.firstPage(document.path) ?: return@launch
                with(binding) {
                    iconImage.setPadding(0, 0, 0, 0)
                    iconImage.clearColorFilter()
                    iconImage.setImageBitmap(result.picture)
                    pdfBadge.isVisible = type == GRID
                    pdfBadge.text = context.getString(R.string.pdf_pages_badge, result.count)
                    if (type == RESUME && document.count == null) {
                        val page = document.page!! + 1
                        if (page <= result.count) {
                            descriptionText.text = context.getString(R.string.pdf_viewer_page_format, page, result.count)
                            readProgress.max = result.count
                            readProgress.progress = page
                            readProgress.isVisible = true
                        }
                    }
                }
            }
        }

        fun stop() = with(binding) {
            job?.cancel()
            job = null
            pdfBadge.isVisible = false
            val gap = dp(if (type == LIST) 4 else 20)
            iconImage.setPadding(gap, gap, gap, gap)
            iconImage.setImageResource(MimeType.PDF.iconRes)
            iconImage.setColorFilter(palette.accent)
        }
    }

    class Spacing : RecyclerView.ItemDecoration() {
        override fun getItemOffsets(rect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
            val type = parent.getChildViewHolder(view).itemViewType
            if (type != GRID && type != LIST && type != RESUME) return
            val edge = pageMargin(parent.context)
            val gap = parent.context.dpToDimensionPixelSize(13)
            val columns = if (type == GRID) (parent.layoutManager as GridLayoutManager).spanCount else 1
            val column = (view.layoutParams as GridLayoutManager.LayoutParams).spanIndex.coerceIn(0, columns - 1)
            val start = edge - column * (2 * edge - gap) / columns
            val end = edge - (columns - column - 1) * (2 * edge - gap) / columns
            val rtl = parent.layoutDirection == View.LAYOUT_DIRECTION_RTL
            rect.set(if (rtl) end else start, 0, if (rtl) start else end, gap)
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

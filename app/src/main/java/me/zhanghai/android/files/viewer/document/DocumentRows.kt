/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.document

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
import androidx.annotation.StringRes
import androidx.core.view.ViewCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePaddingRelative
import androidx.recyclerview.widget.RecyclerView
import java.text.Collator
import java.text.NumberFormat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.CheckableFileItemBinding
import me.zhanghai.android.files.databinding.PageListHeaderBinding
import me.zhanghai.android.files.design.dressRow
import me.zhanghai.android.files.design.pageMargin
import me.zhanghai.android.files.design.shrinkInto
import me.zhanghai.android.files.filelist.FileSortOptions
import me.zhanghai.android.files.filelist.FileSortOptions.By
import me.zhanghai.android.files.filelist.FileSortOptions.Order
import me.zhanghai.android.files.filelist.getCollationKeyForFileName
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.asFileName
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.viewer.text.TextPalette

interface DocumentFile {
    val path: String
    val size: Long
    val timeMs: Long
    val name: String get() = path.substringAfterLast('/')
    val folder: String get() = path.substringBeforeLast('/')
}

internal const val PREVIEW_LIMIT = 3

internal val SORT_ITEMS = mapOf(
    By.NAME to (R.id.action_sort_by_name to R.string.file_list_action_sort_by_name),
    By.LAST_MODIFIED to (R.id.action_sort_by_last_modified to R.string.file_list_action_sort_by_last_modified),
    By.TYPE to (R.id.action_sort_by_type to R.string.file_list_action_sort_by_type),
    By.SIZE to (R.id.action_sort_by_size to R.string.file_list_action_sort_by_size)
)

/** Use the file list's natural order without loading attributes from disk. Only ties need a name key when sorting by date. */
internal fun <T : DocumentFile> FileSortOptions.documentComparator(): Comparator<T> {
    val collator = Collator.getInstance()
    val keys = mutableMapOf<T, java.text.CollationKey>()
    val names = compareBy<T> { it.name.startsWith('.') || it.name.startsWith('#') }
        .thenBy { keys.getOrPut(it) { collator.getCollationKeyForFileName(it.name) } }
    val comparator = when (by) {
        By.NAME -> names
        By.TYPE -> compareBy<T, String>(String.CASE_INSENSITIVE_ORDER) { it.name.asFileName().extensions }.then(names)
        By.SIZE -> compareBy<T> { it.size }.then(names)
        By.LAST_MODIFIED -> compareBy<T> { it.timeMs }.then(names)
    }
    return if (order == Order.ASCENDING) comparator else comparator.reversed()
}

internal fun createDocumentRow(
    parent: ViewGroup, palette: TextPalette, preview: Boolean = false
): CheckableFileItemBinding =
    CheckableFileItemBinding.inflate(LayoutInflater.from(parent.context), parent, false).apply {
        checkBox.isVisible = false
        root.clipToPadding = false
        // From edge to edge, with what is in it on the line of the title. The sign of the classic design has an edge of its own.
        val margin = pageMargin(root.context)
        if (Settings.isNewDesign) dressRow()
        root.updatePaddingRelative(start = if (Settings.isNewDesign) margin else margin - iconImage.paddingStart, end = margin)
        root.minimumHeight = root.context.dpToDimensionPixelSize(64)
        if (preview) {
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
    }

internal class DocumentHeadingHolder(
    private val binding: PageListHeaderBinding, palette: TextPalette, private val onExpand: (Int) -> Unit, private val onSort: (View) -> Unit,
    videoStyle: Boolean = false
) : RecyclerView.ViewHolder(binding.root) {
    init {
        binding.headerText.isVisible = false
        binding.headerRow.minimumHeight = itemView.context.dpToDimensionPixelSize(48)
        ViewCompat.setAccessibilityHeading(binding.headerTitle, true)
        if (videoStyle) with(binding.headerTitle) {
            val wide = resources.configuration.screenWidthDp >= 600
            val tablet = resources.configuration.smallestScreenWidthDp >= 600
            setTextAppearance(if (Settings.isNewDesign) R.style.TextAppearance_Ordo_Display_Section
                else com.google.android.material.R.style.TextAppearance_MaterialComponents_Headline6)
            if (Settings.isNewDesign && wide) textSize = if (tablet) 24f else 21f
            val padding = context.dpToDimensionPixelSize(13)
            setPadding(0, if (Settings.isNewDesign) padding else padding * 2, 0,
                if (Settings.isNewDesign) context.dpToDimensionPixelSize(8) else padding)
            setTextColor(palette.ink)
        } else if (!Settings.isNewDesign) binding.headerTitle.setTextColor(palette.accent)
    }

    fun bind(@StringRes titleRes: Int, count: Int, expanded: Boolean, sort: FileSortOptions?, preview: Boolean): Unit = with(binding) {
        val context = root.context
        val title = context.getString(titleRes)
        headerTitle.text = if (preview) title else "$title · ${NumberFormat.getIntegerInstance().format(count)}"
        headerButton.isVisible = sort != null || preview && count > PREVIEW_LIMIT
        if (sort != null) {
            val ascending = sort.order == Order.ASCENDING
            val direction = context.getString(if (ascending) R.string.file_list_action_sort_order_ascending else R.string.text_home_descending)
            val by = context.getString(SORT_ITEMS.getValue(sort.by).second)
            headerButton.text = by
            headerButton.iconTint = headerButton.textColors
            headerButton.setIconResource(if (ascending) R.drawable.design_ascending_icon_24dp else R.drawable.design_descending_icon_24dp)
            headerButton.contentDescription = context.getString(R.string.file_list_sort_chip_format, by) + ", " + direction
            headerButton.setOnClickListener { onSort(it) }
        } else if (headerButton.isVisible) {
            headerButton.icon = null
            headerButton.setText(if (expanded) R.string.text_home_less else R.string.text_home_show_all)
            headerButton.contentDescription = "${headerButton.text}, $title"
            headerButton.setOnClickListener { onExpand(titleRes) }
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

internal open class DocumentRowHolder(protected val binding: CheckableFileItemBinding) : RecyclerView.ViewHolder(binding.root) {
    protected val infoColor = binding.descriptionText.textColors
    private val infoSize = binding.descriptionText.textSize
    private var details = ""
    private var folder = ""

    init {
        binding.descriptionText.addOnLayoutChangeListener { _, l, _, r, _, oldL, _, oldR, _ ->
            if (r - l != oldR - oldL) fitDetails()
        }
    }

    protected fun describe(info: String, path: String) {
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
}

/** Fine lines between the rows of a list that lies on the page itself, from where their text begins to the margin. */
internal class DocumentLines(context: Context, private val columns: Int, private val isRow: (position: Int) -> Boolean) : RecyclerView.ItemDecoration() {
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
internal fun folderLabel(context: Context, path: String): String {
    @Suppress("DEPRECATION")
    val storage = Environment.getExternalStorageDirectory().path
    return when {
        path == storage -> context.getString(R.string.home_storage_internal)
        path.startsWith("$storage/") -> path.removePrefix("$storage/")
        else -> path.removePrefix("/storage/")
    }
}

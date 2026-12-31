/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.view.doOnLayout
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.TextViewCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.CheckableFileItemBinding
import me.zhanghai.android.files.databinding.PageListHeaderBinding
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.layoutInflater

/** The row of a file with a box (trash, vault) on the measures of a page: a coloured tile, two quiet lines, the box. */
fun CheckableFileItemBinding.dressRow() {
    val context = root.context
    root.setBackgroundResource(R.drawable.ordo_row_ripple)
    root.updatePadding(left = context.dpToDimensionPixelSize(16), right = context.dpToDimensionPixelSize(4))
    iconImage.setPadding(0, 0, 0, 0)
    iconImage.clipToRoundRect(tileRadius(context.dpToDimension(40)))
    (iconImage.parent as ViewGroup).getChildAt(1).updateLayoutParams<LinearLayout.LayoutParams> {
        marginStart = context.dpToDimensionPixelSize(16)
    }
    TextViewCompat.setTextAppearance(nameText, R.style.TextAppearance_Ordo_Page_Row)
    nameText.setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface))
    TextViewCompat.setTextAppearance(descriptionText, R.style.TextAppearance_Ordo_Page_Info)
    // The place of a file needs a line of its own also where the date takes two.
    descriptionText.maxLines = rowLines(context)
    descriptionText.setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurfaceVariant))
}

/**
 * A row that can be dragged (storages, bookmarks): its sign, its two texts, the handle. It carries the colour of the card with
 * it, so that it stays a piece of card while it moves.
 */
fun ViewGroup.dressDragRow() {
    background = GradientDrawable().apply {
        cornerRadius = context.dpToDimension(21)
        setColor(context.getColorByAttr(R.attr.ordoCardColor))
    }
    getChildAt(0).updateLayoutParams<LinearLayout.LayoutParams> { marginStart = context.dpToDimensionPixelSize(21); marginEnd = context.dpToDimensionPixelSize(27) }
    val texts = getChildAt(1) as ViewGroup
    val name = texts.getChildAt(0) as TextView
    val colors = name.textColors
    TextViewCompat.setTextAppearance(name, R.style.TextAppearance_Ordo_Page_Row)
    name.setTextColor(colors)
    val description = texts.getChildAt(1) as TextView
    TextViewCompat.setTextAppearance(description, R.style.TextAppearance_Ordo_Page_Info)
    description.setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurfaceVariant))
    // Large text makes the row taller instead of being cut.
    minimumHeight = context.dpToDimensionPixelSize(72)
    updateLayoutParams { height = ViewGroup.LayoutParams.WRAP_CONTENT }
}

/**
 * A list in which every row lies on one and the same card, below [headerCount] views that do not; on a wide screen, unless
 * [isColumn], in columns of cards.
 */
fun RecyclerView.asOneCard(isColumn: Boolean = false, headerCount: () -> Int = { 0 }) {
    val columns = if (isColumn) 1 else pageColumns(context)
    fun placeOf(position: Int): CardPlace = when (position - headerCount()) {
        in Int.MIN_VALUE..-1 -> CardPlace.NONE
        0 -> CardPlace.FIRST
        else -> CardPlace.NEXT
    }
    if (columns > 1) layoutManager = GridLayoutManager(context, columns).apply {
        spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int = if (placeOf(position) == CardPlace.NONE) columns else 1
        }
    }
    addItemDecoration(CardGroups(context, columns, ::placeOf))
}

/** What stands above the one card of a list and scrolls away with it; shown while [isVisible]. */
class PageListHeader(private val bind: (PageListHeaderBinding) -> Unit) : RecyclerView.Adapter<PageListHeader.ViewHolder>() {
    class ViewHolder(val binding: PageListHeaderBinding) : RecyclerView.ViewHolder(binding.root)

    var isVisible = false
        set(value) {
            if (field == value) return
            field = value
            if (value) notifyItemInserted(0) else notifyItemRemoved(0)
        }

    override fun getItemCount(): Int = if (isVisible) 1 else 0

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(PageListHeaderBinding.inflate(parent.context.layoutInflater, parent, false).apply {
            if (parent.resources.configuration.fontScale > 1.3f) headerRow.run {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.START
                headerTitle.updateLayoutParams { width = ViewGroup.LayoutParams.MATCH_PARENT }
            }
        })

    override fun onBindViewHolder(holder: ViewHolder, position: Int) = bind(holder.binding)
}

/** The lines below a file's name: more of them for large text, so that none is cut. */
fun rowLines(context: Context): Int = if (context.resources.configuration.fontScale > 1.3f) 5 else 3

/** Large text on a narrow screen: the text becomes smaller before one of its words breaks. */
fun TextView.keepWordsWhole() {
    val size = textSize
    addOnLayoutChangeListener { view, left, _, right, _, oldLeft, _, oldRight, _ ->
        if (right - left == oldRight - oldLeft) return@addOnLayoutChangeListener
        view.post { shrinkWordsInto(width - totalPaddingLeft - totalPaddingRight, size) }
    }
}

/** Keep the example on empty pages and for TalkBack. Below existing entries only a short label is needed. */
fun TextView.asPageHint(@StringRes full: Int, @StringRes short: Int, empty: Boolean) {
    setText(if (empty) full else short)
    contentDescription = if (empty) null else context.getString(full)
    TextViewCompat.setTextAppearance(this, if (empty) R.style.TextAppearance_Ordo_Page_Row else R.style.TextAppearance_Ordo_Page_Info)
    setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnSurfaceVariant))
    gravity = Gravity.CENTER
    maxWidth = context.dpToDimensionPixelSize(377)
    val margin = context.dpToDimensionPixelSize(34)
    setPadding(margin, margin, margin, margin)
}

/** The round a sign stands on: one flat colour, as many of them stand below each other. */
fun signGround(tone: KindTone): Drawable = GradientDrawable().apply {
    shape = GradientDrawable.OVAL
    setColor(tone.at(0.4f))
}

/** What stands for the kind of an empty screen: its sign on a raised round, neutral, as there is nothing to do with it. */
fun FrameLayout.dressEmptySign() {
    background = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(context.getColorByAttr(R.attr.ordoCardColor))
    }
}

/** The surface of a bar that floats over a page. It is opaque: what passes behind it must not show through. */
fun floatingBar(context: Context): Drawable {
    val radius = context.dpToDimension(29)
    return LayerDrawable(
        arrayOf(
            GradientDrawable().apply {
                cornerRadius = radius
                setColor(context.getColorByAttr(com.google.android.material.R.attr.colorSurfaceContainerHighest))
            },
            GlassDrawable(context, radius)
        )
    )
}

/**
 * The actions of a selection as a bar that floats over the end of a list. [row] is the part of the bar with the buttons; what else is in it goes.
 */
fun ViewGroup.floatOverPage(row: View) {
    for (index in 0 until childCount) if (getChildAt(index) !== row) getChildAt(index).isVisible = false
    background = null
    elevation = 0f
    row.background = floatingBar(context)
    row.setPadding(context.dpToDimensionPixelSize(8), 0, context.dpToDimensionPixelSize(8), 0)
    val margin = context.dpToDimensionPixelSize(13)
    val room = resources.displayMetrics.widthPixels - 2 * margin
    row.updateLayoutParams<LinearLayout.LayoutParams> {
        width = minOf(room, context.dpToDimensionPixelSize(440))
        gravity = Gravity.CENTER_HORIZONTAL
        setMargins(margin, 0, margin, margin)
    }
}

/** Keeps [room] pixels free below the last row, so that nothing stays hidden behind what floats there. */
class TailRoom(room: Int = 0) : RecyclerView.ItemDecoration() {
    var room = room
        private set

    override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        outRect.setEmpty()
        if (parent.getChildAdapterPosition(view) == state.itemCount - 1) outRect.bottom = room
    }

    companion object {
        /** The room below the last row of [list] follows the height of [bar], which stands above the system's buttons. */
        fun follow(list: RecyclerView, bar: View, isShown: Boolean) {
            val tail = (0 until list.itemDecorationCount).map { list.getItemDecorationAt(it) }.filterIsInstance<TailRoom>()
                .firstOrNull() ?: TailRoom().also { list.addItemDecoration(it) }
            val fade = bar.rootView.findViewById<View>(R.id.pageBottomFade)
            fun set(room: Int) {
                if (tail.room == room) return
                tail.room = room
                list.invalidateItemDecorations()
            }
            if (isShown) {
                bar.doOnLayout {
                    set(bar.height - bar.paddingBottom + bar.context.dpToDimensionPixelSize(8))
                    fade?.updateLayoutParams { height = bar.height + bar.context.dpToDimensionPixelSize(21) }
                }
            } else {
                set(0)
                fade?.updateLayoutParams { height = bar.paddingBottom + bar.context.dpToDimensionPixelSize(13) }
            }
        }
    }
}

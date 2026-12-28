/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr

/** Where a row stands: alone on the ground, as the first of a card, or further down on the same one. */
enum class CardPlace { NONE, FIRST, NEXT }

/**
 * Rows that belong together lie on one card, parted by fine lines that begin where their text does. [placeOf] says it for a
 * position of the adapter; the card is drawn behind the rows, which stay as they are. In a grid (several [columns]) each row
 * is a card of its own.
 */
class CardGroups(
    context: Context, private val columns: Int = 1, private val placeOf: (position: Int) -> CardPlace
) : RecyclerView.ItemDecoration() {
    private val radius = context.dpToDimension(21)
    private val margin = pageMargin(context)
    private val top = context.dpToDimensionPixelSize(13)
    private val gap = context.dpToDimensionPixelSize(21)
    private val card = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColorByAttr(R.attr.ordoCardColor) }
    private val line = Paint().apply {
        color = context.getColorByAttr(R.attr.ordoHairlineColor)
        strokeWidth = context.dpToDimension(1)
    }
    private val text = Rect()

    private fun RecyclerView.place(position: Int): CardPlace =
        if (position in 0 until (adapter?.itemCount ?: 0)) placeOf(position) else CardPlace.NONE

    override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
        val position = parent.getChildAdapterPosition(view)
        val place = parent.place(position)
        if (columns > 1 && place != CardPlace.NONE) {
            val gutter = gap / 2
            val units = (parent.layoutManager as GridLayoutManager).spanCount
            val cell = view.layoutParams as GridLayoutManager.LayoutParams
            // The cells are equally wide, the cards stand between the margins: what a card cedes grows from cell to cell.
            val start = margin + cell.spanIndex * (gutter - 2 * margin) / units
            val end = gutter - margin - (cell.spanIndex + cell.spanSize) * (gutter - 2 * margin) / units
            val isRtl = parent.layoutDirection == View.LAYOUT_DIRECTION_RTL
            outRect.set(if (isRtl) end else start, 0, if (isRtl) start else end, gutter)
            return
        }
        when (place) {
            // Clear of the fade below the title.
            CardPlace.NONE -> outRect.set(0, if (position == 0) maxOf(0, top - parent.paddingTop) else 0, 0, 0)
            CardPlace.NEXT -> outRect.set(margin, 0, margin, 0)
            // Two cards without a heading between them.
            CardPlace.FIRST -> outRect.set(
                margin,
                when {
                    position == 0 -> maxOf(0, top - parent.paddingTop)
                    parent.place(position - 1) != CardPlace.NONE -> gap
                    else -> 0
                }, margin, 0
            )
        }
    }

    override fun onDraw(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        for (index in 0 until parent.childCount) {
            val view = parent.getChildAt(index)
            val position = parent.getChildAdapterPosition(view)
            val place = parent.place(position)
            if (place == CardPlace.NONE) continue
            val isLast = columns > 1 || parent.place(position + 1) != CardPlace.NEXT
            val top = view.top + view.translationY
            val bottom = view.bottom + view.translationY
            // Inside a card the corners lie under the neighbours, in the same colour.
            canvas.drawRoundRect(
                view.left.toFloat(), if (columns > 1 || place == CardPlace.FIRST) top else top - radius,
                view.right.toFloat(), if (isLast) bottom else bottom + radius, radius, radius, card
            )
        }
    }

    // Over the rows: some carry a surface of their own.
    override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
        if (columns > 1) return
        for (index in 0 until parent.childCount) {
            val view = parent.getChildAt(index)
            if (parent.place(parent.getChildAdapterPosition(view)) != CardPlace.NEXT) continue
            view.textBounds()
            val y = view.top + view.translationY
            val isRtl = parent.layoutDirection == View.LAYOUT_DIRECTION_RTL
            val end = margin.toFloat()
            if (isRtl) canvas.drawLine(view.left + end, y, view.left + text.right.toFloat(), y, line)
            else canvas.drawLine(view.left + text.left.toFloat(), y, view.right - end, y, line)
        }
    }

    private fun View.textBounds() {
        val name = findViewById<View>(android.R.id.title) ?: findViewById(R.id.nameText) ?: findViewById(R.id.titleText)
        if (name == null || this !is ViewGroup) {
            text.set(margin, 0, width - margin, 0)
            return
        }
        text.set(0, 0, name.width, name.height)
        offsetDescendantRectToMyCoords(name, text)
    }
}

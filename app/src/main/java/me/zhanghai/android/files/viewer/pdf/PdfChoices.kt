/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.LibrarySheet
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.getColorByAttr

internal enum class PdfChoice(val title: Int, val icon: Int, val first: Int, val second: Int) {
    VIEW(R.string.pdf_tool_view, R.drawable.design_grid_icon_24dp, R.string.file_list_action_view_list, R.string.file_list_action_view_grid),
    READING(R.string.pdf_tool_turn, R.drawable.video_chapters_line_icon_24dp, R.string.pdf_tool_single, R.string.pdf_tool_continuous),
    PAPER(R.string.pdf_tool_paper, R.drawable.image_editor_invert_icon_24dp, R.string.pdf_tool_light, R.string.pdf_viewer_dark);

    fun label(on: Boolean) = if (on) second else first

    fun show(activity: Activity, current: Boolean, change: (Boolean) -> Unit) {
        val sheet = LibrarySheet(activity, title, icon)
        sheet.choices { pdfChoice(activity, this@PdfChoice, current, change) }
        sheet.show()
    }
}

internal fun LibrarySheet.Group.pdfChoice(context: Context, choice: PdfChoice, selected: Boolean, change: (Boolean) -> Unit) =
    pair(selected, choice::label, { PdfExample(context, choice, it) }, change)

/** Fixed sample typesetting, never a bitmap or even a title from a user's document. */
internal class PdfExample(context: Context, private val choice: PdfChoice, private val on: Boolean, private val title: String = "Ordo PDF") : View(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val accent = context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
    private val ground = context.getColorByAttr(com.google.android.material.R.attr.colorSurface)
    private val text = context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface)
    private var offset = .5f
    private var animator: ValueAnimator? = null

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO // the whole row speaks the choice
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (choice == PdfChoice.READING && Motion.any) animator = ValueAnimator.ofFloat(0f, 1f, .5f).apply {
            duration = 2400
            addUpdateListener {
                offset = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) = with(canvas) {
        val scale = minOf(width / 89f, height / 55f)
        translate((width - scale * 89) / 2, (height - scale * 55) / 2)
        scale(scale, scale)
        ink.color = ground
        drawRoundRect(0f, 3f, 89f, 52f, 8f, 8f, ink)
        clipRect(3f, 4f, 86f, 51f)
        if (choice == PdfChoice.VIEW) {
            drawLibrary(ink, on, accent, text, title)
        } else {
            val dark = choice == PdfChoice.PAPER && on
            val vertical = choice == PdfChoice.READING && on
            for (index in 0..(if (choice == PdfChoice.READING) 1 else 0)) {
                val x = 26f + if (vertical || choice == PdfChoice.PAPER) 0f else (index - offset) * 41f
                val y = if (vertical) 17f + (index - offset) * 23f else 6f
                val height = if (vertical) 21f else 43f
                ink.color = if (dark) Color.BLACK else Color.WHITE
                drawRect(x, y, x + 37, y + height, ink)
                ink.color = if (dark) 0xFFA8C7FA.toInt() else 0xFF234A83.toInt()
                ink.textSize = 5f
                drawText("Ordo", x + 4, y + 8, ink)
                drawRect(x + 4, y + 10, x + 33, y + 11, ink)
                ink.color = if (dark) Color.WHITE else Color.BLACK
                ink.textSize = 3.2f
                drawText("PDF   /   0${index + 1}", x + 4, y + 16, ink)
                if (!vertical) repeat(4) { n -> drawRect(x + 4, y + 19 + 3*n, x + 32 - n%3*3, y + 20 + 3*n, ink) }
                if (!vertical) drawText("—  ${index + 1}  —", x + 13, y + 40, ink)
            }
        }
    }
}

/** The same shelves in the layout picker and the colour preview. Coordinates are in a 89 × 55 miniature. */
internal fun Canvas.drawLibrary(ink: Paint, grid: Boolean, accent: Int, text: Int, title: String = "Ordo PDF") {
    ink.color = text
    ink.textSize = 6f
    ink.isFakeBoldText = true
    drawText(title, 8f, 13f, ink)
    ink.isFakeBoldText = false
    ink.color = accent
    drawRoundRect(8f, 16f, 30f, 20f, 2f, 2f, ink)
    repeat(if (grid) 4 else 3) { n ->
        val x = if (grid) 8f + 19*n else 8f
        val y = if (grid) 24f else 24f + 9*n
        ink.color = accent
        drawRoundRect(x, y, x + if (grid) 15 else 5, y + if (grid) 18 else 7, 1f, 1f, ink)
        ink.color = text
        if (grid) drawRect(x, 44f, x + 13, 46f, ink)
        else drawRect(x + 9, y + 2, x + 54 - n*6, y + 4, ink)
    }
}

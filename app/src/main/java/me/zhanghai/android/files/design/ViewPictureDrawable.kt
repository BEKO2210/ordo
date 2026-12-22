/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import androidx.annotation.ColorInt
import me.zhanghai.android.files.filelist.FileItemSize

/** A folder shown as list or grid in one of the sizes, drawn as the small picture of itself. */
class ViewPictureDrawable(
    private val isGrid: Boolean, private val size: FileItemSize, @ColorInt color: Int
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    override fun draw(canvas: Canvas) {
        val scale = minOf(bounds.width() / 72f, bounds.height() / 45f)
        canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        canvas.scale(scale, scale)
        if (isGrid) drawGrid(canvas) else drawList(canvas)
        canvas.restore()
    }

    private fun drawGrid(canvas: Canvas) {
        val (columns, rows) = when (size) {
            FileItemSize.SMALL -> 5 to 3
            FileItemSize.MEDIUM -> 3 to 2
            FileItemSize.LARGE -> 2 to 1
        }
        val width = (60f - (columns - 1) * GAP) / columns
        val height = (39f - (rows - 1) * GAP) / rows
        for (row in 0 until rows) for (column in 0 until columns) {
            val left = 6f + column * (width + GAP)
            val top = 3f + row * (height + GAP)
            canvas.drawRoundRect(left, top, left + width, top + height, 3f, 3f, paint)
        }
    }

    private fun drawList(canvas: Canvas) {
        val rows = when (size) {
            FileItemSize.SMALL -> 5
            FileItemSize.MEDIUM -> 3
            FileItemSize.LARGE -> 2
        }
        val height = (39f - (rows - 1) * GAP) / rows
        for (row in 0 until rows) {
            val top = 3f + row * (height + GAP)
            canvas.drawRoundRect(6f, top, 6f + height, top + height, height / 4, height / 4, paint)
            val line = minOf(height * 0.382f, 5f)
            val middle = top + height / 2
            // The names end where the golden ratio cuts the row, every second one runs on.
            val end = if (row % 2 == 0) 66f else 50f
            canvas.drawRoundRect(10f + height, middle - line / 2, end, middle + line / 2, line / 2, line / 2, paint)
        }
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val GAP = 3f
    }
}

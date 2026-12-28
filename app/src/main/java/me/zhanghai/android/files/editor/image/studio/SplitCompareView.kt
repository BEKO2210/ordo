/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.SeekBar
import androidx.core.content.res.ResourcesCompat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.dpToDimension

/** Before and after side by side on the picture: the original lies left of a line that follows the finger. */
@SuppressLint("ViewConstructor")
internal class SplitCompareView(context: Context) : View(context) {
    private val picture = Paint(Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); strokeWidth = context.dpToDimension(2) }
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ON_LIGHT; strokeWidth = context.dpToDimension(2); strokeCap = Paint.Cap.ROUND
    }
    private val plate = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB30E0F11.toInt() }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textSize = context.dpToDimension(12)
        typeface = ResourcesCompat.getFont(context, R.font.ordo_display)
    }
    private val before = context.getString(R.string.image_editor_before)
    private val after = context.getString(R.string.image_editor_after)
    private val area = RectF()
    private var split = .5f

    var original: Bitmap? = null
        set(value) {
            field = value
            split = .5f
            invalidate()
        }
    var imageBounds = RectF()
        set(value) {
            field = RectF(value)
            invalidate()
        }
    /** Labels stand below the bar. */
    var labelTop = 0

    init {
        contentDescription = context.getString(R.string.image_editor_compare)
        isFocusable = true
    }

    override fun onDraw(canvas: Canvas) {
        val bitmap = original ?: return
        if (imageBounds.isEmpty) return
        val left = maxOf(0f, imageBounds.left)
        val right = minOf(width.toFloat(), imageBounds.right)
        val top = maxOf(0f, imageBounds.top)
        val bottom = minOf(height.toFloat(), imageBounds.bottom)
        val x = left + split * (right - left)
        canvas.save()
        canvas.clipRect(left, top, x, bottom)
        canvas.drawBitmap(bitmap, null, imageBounds, picture)
        canvas.restore()
        canvas.drawLine(x, top, x, bottom, line)
        val y = (top + bottom) / 2
        val radius = context.dpToDimension(17)
        canvas.drawCircle(x, y, radius, line)
        for (side in listOf(-1f, 1f)) {
            val tip = x + side * radius * .62f
            val tail = x + side * radius * .3f
            canvas.drawLine(tip, y, tail, y - radius * .3f, arrow)
            canvas.drawLine(tip, y, tail, y + radius * .3f, arrow)
        }
        val at = maxOf(top, labelTop.toFloat()) + context.dpToDimension(10)
        val edge = context.dpToDimension(10)
        // A name goes when the line has reached it.
        if (x - left > text.measureText(before) + 4 * edge) name(canvas, before, left + edge, at)
        if (right - x > text.measureText(after) + 4 * edge) name(canvas, after, right - edge - text.measureText(after) - 2 * edge * .8f, at)
    }

    private fun name(canvas: Canvas, name: String, x: Float, y: Float) {
        val side = context.dpToDimension(8)
        area.set(x, y, x + text.measureText(name) + 2 * side, y + context.dpToDimension(24))
        canvas.drawRoundRect(area, context.dpToDimension(6), context.dpToDimension(6), plate)
        canvas.drawText(name, x + side, area.centerY() + text.textSize * .35f, text)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && !imageBounds.contains(event.x, event.y)) return false
        val left = maxOf(0f, imageBounds.left)
        val right = minOf(width.toFloat(), imageBounds.right)
        move((event.x - left) / maxOf(1f, right - left))
        return true
    }

    private fun move(to: Float): Boolean {
        val old = split
        split = to.coerceIn(0f, 1f)
        invalidate()
        return split != old
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = SeekBar::class.java.name
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> move(split + .25f)
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> move(split - .25f)
        else -> super.performAccessibilityAction(action, arguments)
    }
}

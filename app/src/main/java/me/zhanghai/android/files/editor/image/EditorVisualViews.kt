/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

class CropOverlayView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var crop = NormalizedCrop(0f, 0f, 1f, 1f); set(value) { field = value; invalidate() }
    var onCropChanged: ((NormalizedCrop, Boolean) -> Unit)? = null
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 2 * resources.displayMetrics.density }
    private val shade = Paint().apply { color = 0x88000000.toInt() }
    private var corner = -1
    private val handle = 48 * resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        val r = rect()
        canvas.drawRect(0f, 0f, width.toFloat(), r.top, shade); canvas.drawRect(0f, r.bottom, width.toFloat(), height.toFloat(), shade)
        canvas.drawRect(0f, r.top, r.left, r.bottom, shade); canvas.drawRect(r.right, r.top, width.toFloat(), r.bottom, shade)
        canvas.drawRect(r, line)
        val thirdX = r.width() / 3; val thirdY = r.height() / 3
        for (i in 1..2) { canvas.drawLine(r.left + thirdX * i, r.top, r.left + thirdX * i, r.bottom, line); canvas.drawLine(r.left, r.top + thirdY * i, r.right, r.top + thirdY * i, line) }
        listOf(r.left to r.top, r.right to r.top, r.right to r.bottom, r.left to r.bottom).forEach { (x, y) -> canvas.drawCircle(x, y, 6 * resources.displayMetrics.density, line) }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val r = rect()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val points = listOf(r.left to r.top, r.right to r.top, r.right to r.bottom, r.left to r.bottom)
                corner = points.indexOfFirst { abs(event.x - it.first) <= handle && abs(event.y - it.second) <= handle }
                if (corner < 0) return false
                parent.requestDisallowInterceptTouchEvent(true); return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (corner < 0) return false
                val x = (event.x / width).coerceIn(0f, 1f); val y = (event.y / height).coerceIn(0f, 1f)
                crop = when (corner) {
                    0 -> crop.copy(left = x.coerceAtMost(crop.right - .05f), top = y.coerceAtMost(crop.bottom - .05f))
                    1 -> crop.copy(right = x.coerceAtLeast(crop.left + .05f), top = y.coerceAtMost(crop.bottom - .05f))
                    2 -> crop.copy(right = x.coerceAtLeast(crop.left + .05f), bottom = y.coerceAtLeast(crop.top + .05f))
                    else -> crop.copy(left = x.coerceAtMost(crop.right - .05f), bottom = y.coerceAtLeast(crop.top + .05f))
                }
                onCropChanged?.invoke(crop, false); return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (corner >= 0) onCropChanged?.invoke(crop, true)
                corner = -1; return true
            }
        }
        return false
    }
    private fun rect() = RectF(crop.left * width, crop.top * height, crop.right * width, crop.bottom * height)
}

class CurveEditorView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var points: List<CurvePoint> = IDENTITY_CURVE; set(value) { field = value; invalidate() }
    var onPointsChanged: ((List<CurvePoint>, Boolean) -> Unit)? = null
    var curveColor: Int = Color.WHITE; set(value) { field = value; invalidate() }
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55ffffff; strokeWidth = resources.displayMetrics.density }
    private val curve = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * resources.displayMetrics.density }
    private var active = -1
    private var downAt = 0L
    private val radius get() = 20 * resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        for (i in 0..4) { val x = width * i / 4f; val y = height * i / 4f; canvas.drawLine(x, 0f, x, height.toFloat(), grid); canvas.drawLine(0f, y, width.toFloat(), y, grid) }
        curve.color = curveColor
        for (i in 0 until points.lastIndex) canvas.drawLine(points[i].x * width, (1 - points[i].y) * height, points[i + 1].x * width, (1 - points[i + 1].y) * height, curve)
        points.forEach { canvas.drawCircle(it.x * width, (1 - it.y) * height, 6 * resources.displayMetrics.density, curve) }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                active = nearest(event.x, event.y)
                if (active < 0) {
                    val added = CurvePoint((event.x / width).coerceIn(.01f, .99f), (1 - event.y / height).coerceIn(0f, 1f))
                    val candidate = (points + added).sortedBy { it.x }
                    if (candidate.zipWithNext().all { it.first.y <= it.second.y }) { points = candidate; active = points.indexOf(added); onPointsChanged?.invoke(points, false) }
                }
                downAt = SystemClock.uptimeMillis(); parent.requestDisallowInterceptTouchEvent(true); return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (active <= 0 || active >= points.lastIndex) return true
                val list = points.toMutableList()
                val before = list[active - 1]; val after = list[active + 1]
                list[active] = CurvePoint((event.x / width).coerceIn(before.x + .01f, after.x - .01f), (1 - event.y / height).coerceIn(before.y, after.y))
                points = list; onPointsChanged?.invoke(points, false); return true
            }
            MotionEvent.ACTION_UP -> {
                if (active in 1 until points.lastIndex && SystemClock.uptimeMillis() - downAt >= 500) points = points.toMutableList().also { it.removeAt(active) }
                onPointsChanged?.invoke(points, true); active = -1; return true
            }
            MotionEvent.ACTION_CANCEL -> { active = -1; return true }
        }
        return false
    }
    private fun nearest(x: Float, y: Float): Int = points.indices.minByOrNull { i -> abs(points[i].x * width - x) + abs((1 - points[i].y) * height - y) }?.takeIf { i -> abs(points[i].x * width - x) <= radius && abs((1 - points[i].y) * height - y) <= radius } ?: -1
}

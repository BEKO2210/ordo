/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.graphics.withTranslation
import kotlin.math.abs
import kotlin.math.roundToInt
import me.zhanghai.android.files.util.getColorByAttr

/**
 * A fixed-mark value ruler: a drag along the scale scrolls it under the mark, −/+ step it finely. Upright ([vertical])
 * it stands beside the picture in a side panel; the scale then runs upwards, so it is drawn and read rotated.
 */
class ValueRulerView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    var minimum = -1f
    var maximum = 1f
    var step = 0.1f
    var neutral = 0f
    var value = 0f
        set(newValue) {
            val clamped = ((newValue / step).roundToInt() * step).coerceIn(minimum, maximum)
            if (field == clamped) return
            field = clamped
            updateAccessibility()
            invalidate()
        }
    var vertical = false
        set(newValue) {
            if (field == newValue) return
            field = newValue
            requestLayout()
            invalidate()
        }
    var valueLabel: (Float) -> String = { String.format("%+.1f", it) }
    var onValueChanged: ((Float, Boolean) -> Unit)? = null

    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = resources.displayMetrics.density }
    private val outsidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = resources.displayMetrics.density }
    private val majorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1.5f * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
    }
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 3 * resources.displayMetrics.density
        strokeCap = Paint.Cap.ROUND
    }
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var dragOrigin = 0f
    private var active = false
    private var releasedToParent = false
    private var lastTap = 0L

    init {
        minimumHeight = (64 * resources.displayMetrics.density).roundToInt()
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        updateAccessibility()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val tickColor = context.getColorByAttr(android.R.attr.textColorSecondary)
        // Minor marks stay quiet so that every fifth mark and the centre read at a glance.
        tickPaint.color = tickColor and 0xffffff or (0x66 shl 24)
        // Beyond the range the scale continues faintly, so the ruler never looks cut off at an end.
        outsidePaint.color = tickColor and 0xffffff or (0x26 shl 24)
        majorPaint.color = tickColor
        markPaint.color = context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
        // Upright, the canvas turns a quarter: the scale's length is the view's height and higher values lie above.
        if (vertical) {
            canvas.save()
            canvas.translate(0f, height.toFloat())
            canvas.rotate(-90f)
        }
        val length = if (vertical) height else width
        val height = if (vertical) width else height
        val centre = length / 2f
        val pixelsPerStep = 12f * resources.displayMetrics.density
        val centreStep = (value / step).roundToInt()
        canvas.withTranslation(centre, 0f) {
            val count = (length / pixelsPerStep / 2).toInt() + 2
            for (offset in -count..count) {
                val tickValue = (centreStep + offset) * step
                val major = (centreStep + offset) % 5 == 0
                val x = offset * pixelsPerStep
                if (tickValue < minimum - step / 2 || tickValue > maximum + step / 2) {
                    drawLine(x, height * .48f, x, height * .66f, outsidePaint)
                } else if (abs(tickValue - neutral) < step / 2 && minimum < 0f && maximum > 0f) {
                    // The neutral point of a two-sided value: a dot above it, so +60 reads as "60 right of zero".
                    drawLine(x, height * .34f, x, height * .74f, majorPaint)
                    drawCircle(x, height * .22f, 2.5f * resources.displayMetrics.density, majorPaint)
                } else if (major) drawLine(x, height * .34f, x, height * .74f, majorPaint)
                else drawLine(x, height * .48f, x, height * .66f, tickPaint)
            }
            drawLine(0f, height * .16f, 0f, height * .84f, markPaint)
        }
        if (vertical) canvas.restore()
    }

    /** Position along the scale in the turned frame: upright, moving the finger down reads like moving it left. */
    private fun along(event: MotionEvent) = if (vertical) height - event.y else event.x

    private fun across(event: MotionEvent) = if (vertical) event.x else event.y

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(false)
                isPressed = true
                active = false
                releasedToParent = false
                downX = along(event)
                downY = across(event)
                lastX = along(event)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (releasedToParent) return false
                if (!active) {
                    val dx = abs(along(event) - downX)
                    val dy = abs(across(event) - downY)
                    // Axis lock: a move mostly across the scale belongs to the panel, one along it drags the scale.
                    if (dy > slop && dy > dx) {
                        releasedToParent = true
                        isPressed = false
                        return false
                    }
                    if (dx > slop) {
                        active = true
                        // Count from the touch-down point, so a quick flick with few move events still moves the scale.
                        lastX = downX
                        dragOrigin = value
                        parent.requestDisallowInterceptTouchEvent(true)
                        performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
                if (active) {
                    val pixelsPerStep = 12f * resources.displayMetrics.density
                    // The scale follows the finger tick by tick, the value lands on every fifth tick; −/+ step by one.
                    val old = value
                    value = dragValue(dragOrigin, (lastX - along(event)) / pixelsPerStep, step)
                    if (old != value) {
                        performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                        onValueChanged?.invoke(value, false)
                    }
                }
                return active
            }
            MotionEvent.ACTION_UP -> {
                val wasActive = active
                active = false
                isPressed = false
                if (wasActive) onValueChanged?.invoke(value, true)
                else if (!releasedToParent) {
                    if (event.eventTime - lastTap <= ViewConfiguration.getDoubleTapTimeout()) {
                        value = neutral
                        onValueChanged?.invoke(value, true)
                        lastTap = 0L
                    } else lastTap = event.eventTime
                    performClick()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (active) onValueChanged?.invoke(value, true)
                active = false
                isPressed = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.SeekBar"
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
            AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_FLOAT, minimum, maximum, value
        )
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> adjust(step)
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> adjust(-step)
        else -> super.performAccessibilityAction(action, arguments)
    }

    private fun adjust(delta: Float): Boolean {
        val old = value
        value += delta
        if (old == value) return false
        onValueChanged?.invoke(value, true)
        announceForAccessibility(contentDescription)
        return true
    }

    private fun updateAccessibility() {
        stateDescription = valueLabel(value)
    }
}

/** A drag of [steps] (fractional) from [origin]: the nearest multiple of [DRAG_SNAP_STEPS] steps. */
internal fun dragValue(origin: Float, steps: Float, step: Float): Float {
    val snap = step * DRAG_SNAP_STEPS
    return ((origin + steps * step) / snap).roundToInt() * snap
}

internal const val DRAG_SNAP_STEPS = 5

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

/** A deliberate fixed-mark value ruler. Dragging is enabled only after a 250 ms hold. */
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
    var valueLabel: (Float) -> String = { String.format("%+.1f", it) }
    var onValueChanged: ((Float, Boolean) -> Unit)? = null

    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = resources.displayMetrics.density }
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2 * resources.displayMetrics.density }
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var lastX = 0f
    private var downTime = 0L
    private var active = false
    private var movedBeforeHold = false
    private var lastTap = 0L
    private val activate = Runnable {
        if (!movedBeforeHold && isPressed) {
            active = true
            performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            onValueChanged?.invoke(value, true)
        }
    }

    init {
        minimumHeight = (56 * resources.displayMetrics.density).roundToInt()
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        updateAccessibility()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        tickPaint.color = currentTextColor(false)
        markPaint.color = currentTextColor(true)
        val centre = width / 2f
        val pixelsPerStep = 12f * resources.displayMetrics.density
        val centreStep = (value / step).roundToInt()
        canvas.withTranslation(centre, 0f) {
            val count = (width / pixelsPerStep / 2).toInt() + 2
            for (offset in -count..count) {
                val tickValue = (centreStep + offset) * step
                if (tickValue < minimum || tickValue > maximum) continue
                val major = (centreStep + offset) % 5 == 0
                val x = offset * pixelsPerStep
                drawLine(x, height * if (major) .42f else .52f, x, height * .72f, tickPaint)
            }
            drawLine(0f, height * .22f, 0f, height * .78f, markPaint)
        }
    }

    private fun currentTextColor(strong: Boolean): Int {
        val array = context.obtainStyledAttributes(intArrayOf(if (strong) android.R.attr.textColorPrimary else android.R.attr.textColorSecondary))
        return array.getColor(0, 0xffffffff.toInt()).also { array.recycle() }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(false)
                isPressed = true
                active = false
                movedBeforeHold = false
                downX = event.x
                lastX = event.x
                downTime = event.eventTime
                postDelayed(activate, RULER_HOLD_MILLIS)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!active && abs(event.x - downX) > slop) {
                    movedBeforeHold = true
                    removeCallbacks(activate)
                    isPressed = false
                    return false
                }
                if (active) {
                    parent.requestDisallowInterceptTouchEvent(true)
                    val deltaSteps = ((lastX - event.x) / (12f * resources.displayMetrics.density)).roundToInt()
                    if (deltaSteps != 0) {
                        val old = value
                        value += deltaSteps * step
                        lastX = event.x
                        if (old != value) {
                            performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                            onValueChanged?.invoke(value, false)
                        }
                    }
                }
                return active
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(activate)
                val wasActive = active
                active = false
                isPressed = false
                if (wasActive) onValueChanged?.invoke(value, true)
                else if (!movedBeforeHold) {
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
                removeCallbacks(activate)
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

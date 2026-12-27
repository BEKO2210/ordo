/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.OverScroller
import androidx.core.graphics.withTranslation
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sign
import me.zhanghai.android.files.util.getColorByAttr

/**
 * A fixed-mark value ruler: a drag along the scale scrolls it under the mark, one step per [STEP_DP], following the
 * finger without jumps; a flick runs on and settles on a step; the neutral value holds briefly. −/+ step it too. Upright ([vertical])
 * it stands beside the picture in a side panel; the scale then runs upwards, so it is drawn and read rotated.
 */
class ValueRulerView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    var minimum = -1f
    var maximum = 1f
    var step = 0.1f
    var neutral = 0f
    private var current = 0f
    var value: Float
        get() = current
        set(newValue) {
            // Set from outside (−/+, another slider chosen): a running flick ends first, on the old slider.
            if (!active && !notifying) settle()
            assign(newValue)
        }
    var vertical = false
        set(newValue) {
            if (field == newValue) return
            field = newValue
            requestLayout()
            invalidate()
        }
    /** New design: name and value stand on the ruler, and this one colour marks the value. */
    var accent: Int? = null
        set(newValue) {
            field = newValue
            invalidate()
        }
    /** False where a circle above the ruler already shows name and value. */
    var titled = true
        set(newValue) {
            field = newValue
            invalidate()
        }
    private val display by lazy { androidx.core.content.res.ResourcesCompat.getFont(context, me.zhanghai.android.files.R.font.ordo_display) }
    private val namePaint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = display; color = 0xFFFFFFFF.toInt() } }
    private val valuePaint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = display; color = 0xFFFFFFFF.toInt(); textAlign = Paint.Align.CENTER; fontFeatureSettings = "tnum" } }
    private val rangePaint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND } }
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
    private var active = false
    private var notifying = false
    /** The scale's exact position while dragged or flicked, with the neutral hold; NaN at rest (then [value]). */
    private var raw = Float.NaN
    private val scroller = OverScroller(context)
    private var velocityTracker: VelocityTracker? = null
    private val minimumFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val maximumFling = ViewConfiguration.get(context).scaledMaximumFlingVelocity
    /** New design: the ruler's width spans at most a third of the range, so one swipe gets somewhere on a long one. */
    private val pixelsPerStep: Float
        get() {
            val usual = STEP_DP * resources.displayMetrics.density
            val steps = (maximum - minimum) / step
            return if (accent == null || width == 0) usual else minOf(usual, width * SWIPES_PER_RANGE / steps)
        }
    private var lastMove = 0L
    /** The finger's speed in dp per second, evened out over the last moves. */
    private var speed = 0f
    private var settling = false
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
        // The scale sits at its exact position, between steps while it moves, so it follows the finger smoothly.
        accent?.let { return drawStudio(canvas, it) }
        val shown = if (raw.isNaN()) value else heldValue(raw, neutral, holdWidth()).coerceIn(minimum, maximum)
        val position = shown / step
        val centreStep = floor(position).toInt()
        canvas.withTranslation(centre, 0f) {
            val count = (length / pixelsPerStep / 2).toInt() + 2
            for (offset in -count..count) {
                val tickValue = (centreStep + offset) * step
                val major = (centreStep + offset) % 5 == 0
                val x = (centreStep + offset - position) * pixelsPerStep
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

    /**
     * The new design: the name at the start, the value at the end, under them the fine scale with a small triangle at the
     * value. The scale ends where the range ends.
     */
    private fun drawStudio(canvas: Canvas, accent: Int) {
        val density = resources.displayMetrics.density
        val centre = width / 2f
        val header = if (titled) height - 38 * density else height / 2f - 12 * density
        if (titled) drawTitle(canvas, header, density)

        val shown = if (raw.isNaN()) value else heldValue(raw, neutral, holdWidth()).coerceIn(minimum, maximum)
        // On a long range a tick stands for several steps, or they would run into one another.
        val every = TICK_STEPS.first { it * pixelsPerStep >= 7 * density || it == TICK_STEPS.last() }
        val tickWidth = pixelsPerStep * every
        val position = shown / (step * every)
        val first = floor(position).toInt()
        val top = header + 7 * density
        val count = (centre / tickWidth).toInt() + 2
        for (index in first - count..first + count) {
            val tick = index * step * every
            // The scale ends where the range ends.
            if (tick < minimum - step / 2 || tick > maximum + step / 2) continue
            val x = centre + (index - position) * tickWidth
            val near = (1f - abs(x - centre) / centre).coerceIn(0f, 1f).let { it * (2f - it) }
            val major = index % 5 == 0
            tickPaint.color = 0xffffff or ((if (major) 0xD9 else 0x66) * near).roundToInt().shl(24)
            canvas.drawLine(x, top + (if (major) 0 else 3) * density, x, top + (if (major) 14 else 11) * density, tickPaint)
        }
        rangePaint.color = accent
        pointer.rewind()
        pointer.moveTo(centre - 4.5f * density, header - density)
        pointer.lineTo(centre + 4.5f * density, header - density)
        pointer.lineTo(centre, header + 5 * density)
        pointer.close()
        canvas.drawPath(pointer, rangePaint)

        val colours = colours ?: return
        // Where a colour goes when the value moves: the whole range in its own colours, with a mark at the value.
        val y = height - 5 * density
        val edge = 3 * density
        if (coloursFor !== colours || coloursWidth != width) {
            coloursShader = LinearGradient(edge, 0f, width - edge, 0f, colours, null, Shader.TileMode.CLAMP)
            coloursFor = colours
            coloursWidth = width
        }
        rangePaint.shader = coloursShader
        rangePaint.strokeWidth = 5 * density
        rangePaint.color = 0xFFFFFFFF.toInt()
        canvas.drawLine(edge, y, width - edge, y, rangePaint)
        rangePaint.shader = null
        val x = edge + (shown - minimum) / (maximum - minimum) * (width - 2 * edge)
        canvas.drawCircle(x, y, 5 * density, rangePaint)
        rangePaint.color = 0xFF0E0F11.toInt()
        canvas.drawCircle(x, y, 3 * density, rangePaint)
    }

    /** The colours from the lowest value to the highest, for a value that is about colour; else null. */
    var colours: IntArray? = null
        set(newValue) {
            field = newValue
            invalidate()
        }
    private var coloursFor: IntArray? = null
    private var coloursWidth = 0
    private var coloursShader: Shader? = null
    private fun drawTitle(canvas: Canvas, header: Float, density: Float) {
        val scaled = density * resources.configuration.fontScale
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val text = valueLabel(value)
        valuePaint.textSize = 16 * scaled
        val valueWidth = valuePaint.measureText(text)
        val baseline = header / 2 + valuePaint.textSize * .38f
        val name = contentDescription?.toString().orEmpty()
        namePaint.textSize = 13 * scaled
        val room = width - valueWidth - 12 * density
        val needed = namePaint.measureText(name)
        if (needed > room) namePaint.textSize *= room / needed
        valueAt = if (rtl) valueWidth / 2 + density else width - valueWidth / 2 - density
        canvas.drawText(text, valueAt, baseline, valuePaint)
        namePaint.textAlign = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
        canvas.drawText(name, if (rtl) width - density else density, baseline, namePaint)
    }

    private val pointer = android.graphics.Path()
    private var valueAt = 0f

    private fun isOnValue(event: MotionEvent) = accent != null && titled &&
        event.y < height - 34 * resources.displayMetrics.density && abs(event.x - valueAt) < 60 * resources.displayMetrics.density

    /** Position along the scale in the turned frame: upright, moving the finger down reads like moving it left. */
    private fun along(event: MotionEvent) = if (vertical) height - event.y else event.x

    private fun across(event: MotionEvent) = if (vertical) event.x else event.y

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // A touch stops a running flick where it is.
                settle()
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                parent.requestDisallowInterceptTouchEvent(false)
                isPressed = true
                active = false
                releasedToParent = false
                downX = along(event)
                downY = across(event)
                lastX = along(event)
                lastMove = event.eventTime
                speed = 0f
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (releasedToParent) return false
                velocityTracker?.addMovement(event)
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
                        raw = rawValue(value, neutral, holdWidth())
                        parent.requestDisallowInterceptTouchEvent(true)
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
                if (active) {
                    val way = lastX - along(event)
                    val millis = (event.eventTime - lastMove).coerceAtLeast(1)
                    val now = abs(way) / resources.displayMetrics.density / millis * 1000
                    speed = if (speed == 0f) now else speed * .6f + now * .4f
                    lastMove = event.eventTime
                    moveTo(raw + way * (if (accent == null) 1f else dragGain(speed)) / pixelsPerStep * step)
                    lastX = along(event)
                }
                return active
            }
            MotionEvent.ACTION_UP -> {
                val wasActive = active
                active = false
                isPressed = false
                if (wasActive) {
                    val tracker = velocityTracker
                    tracker?.addMovement(event)
                    tracker?.computeCurrentVelocity(1000, maximumFling.toFloat())
                    // The finger's speed along the scale (upright: upwards is along); the scale runs the other way.
                    val velocity = if (tracker == null) 0f else if (vertical) -tracker.yVelocity else tracker.xVelocity
                    tracker?.recycle()
                    velocityTracker = null
                    if (abs(velocity) > minimumFling) fling(-velocity) else snap()
                } else if (!releasedToParent) {
                    // In the new design a tap on the large value is enough.
                    if (isOnValue(event) || event.eventTime - lastTap <= ViewConfiguration.getDoubleTapTimeout()) {
                        value = neutral
                        onValueChanged?.invoke(value, true)
                        lastTap = 0L
                    } else lastTap = event.eventTime
                    performClick()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (active) {
                    raw = Float.NaN
                    invalidate()
                    notify(true)
                }
                active = false
                isPressed = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    /** The neutral value holds for [STEP_DP], at least one step, but only on a scale that runs through it. */
    private fun holdWidth() = if (neutral > minimum && neutral < maximum) {
        step * (STEP_DP * resources.displayMetrics.density / pixelsPerStep).roundToInt()
    } else 0f

    /** Moves the scale to [newRaw]: the value follows to the nearest step, with a tick for each step passed. */
    private fun moveTo(newRaw: Float) {
        val hold = holdWidth()
        // At an end the scale stops: further pull is not stored, so turning back moves it at once.
        raw = newRaw.coerceIn(rawValue(minimum, neutral, hold), rawValue(maximum, neutral, hold))
        val old = value
        assign(heldValue(raw, neutral, hold))
        invalidate()
        if (old != value) {
            val stop = value == neutral || value == minimum || value == maximum
            performHapticFeedback(if (stop) HapticFeedbackConstants.CONTEXT_CLICK else HapticFeedbackConstants.CLOCK_TICK)
            notify(false)
        }
    }

    private fun fling(velocity: Float) {
        val hold = holdWidth()
        val start = (raw / step * pixelsPerStep).roundToInt()
        scroller.fling(
            start, 0, velocity.roundToInt(), 0, (rawValue(minimum, neutral, hold) / step * pixelsPerStep).toInt(),
            (rawValue(maximum, neutral, hold) / step * pixelsPerStep).toInt(), 0, 0
        )
        settling = false
        postInvalidateOnAnimation()
    }

    /** Glides the scale onto the step it shows, then reports the value as final. */
    private fun snap() {
        val target = rawValue(value, neutral, holdWidth())
        val start = (raw / step * pixelsPerStep).roundToInt()
        val end = (target / step * pixelsPerStep).roundToInt()
        settling = true
        scroller.startScroll(start, 0, end - start, 0, SNAP_MILLIS)
        postInvalidateOnAnimation()
    }

    override fun computeScroll() {
        if (raw.isNaN() || active) return
        if (scroller.computeScrollOffset()) {
            moveTo(scroller.currX / pixelsPerStep * step)
            postInvalidateOnAnimation()
        } else if (!settling) snap()
        else finishMotion()
    }

    private fun finishMotion() {
        raw = Float.NaN
        settling = false
        invalidate()
        notify(true)
    }

    /** Ends a running flick at once, on the value it shows, as a final change. */
    private fun settle() {
        if (raw.isNaN() || active) return
        scroller.forceFinished(true)
        finishMotion()
    }

    override fun onDetachedFromWindow() {
        settle()
        super.onDetachedFromWindow()
    }

    private fun assign(newValue: Float) {
        val clamped = ((newValue / step).roundToInt() * step).coerceIn(minimum, maximum)
        if (current == clamped) return
        current = clamped
        updateAccessibility()
        invalidate()
    }

    private fun notify(final: Boolean) {
        notifying = true
        try {
            onValueChanged?.invoke(value, final)
        } finally {
            notifying = false
        }
    }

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

/** The value a scale position shows: within [hold] of [neutral] it stays there, beyond it moves on without a gap. */
internal fun heldValue(raw: Float, neutral: Float, hold: Float): Float {
    val distance = raw - neutral
    return if (abs(distance) <= hold) neutral else raw - sign(distance) * hold
}

/** The scale position that shows [value]: the inverse of [heldValue], at the middle of the neutral hold. */
internal fun rawValue(value: Float, neutral: Float, hold: Float): Float {
    val distance = value - neutral
    return if (distance == 0f) neutral else value + sign(distance) * hold
}

/** Scale spacing: a fingertip moves one step at a time without effort, a flick crosses the range. */
internal const val STEP_DP = 10f

private const val SNAP_MILLIS = 150

private const val SWIPES_PER_RANGE = 3
private val TICK_STEPS = listOf(1, 2, 5, 10, 20, 50)

/** How far a drag at [speed] dp per second moves the scale: a slow finger sets single steps, a fast one crosses the range. */
internal fun dragGain(speed: Float): Float =
    if (speed < 240f) .3f + .7f * ((speed - 40f) / 200f).coerceIn(0f, 1f) else 1f + .6f * ((speed - 240f) / 960f).coerceAtMost(1f)

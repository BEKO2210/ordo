/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import androidx.core.view.OneShotPreDrawListener
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs
import kotlin.math.roundToInt
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.getColorByAttr

private const val SCROLL_MILLIS = 800L
private const val FADE_IN = 350f
private const val HOLD = 150f
private const val FADE_OUT = 450f
private const val PAUSE = 200f
private const val BLINK = FADE_IN + HOLD + FADE_OUT
internal const val REVEAL_BLINKS_MILLIS = (2 * BLINK + PAUSE).toLong()
internal const val REVEAL_STEADY_MILLIS = 1500L

/** How strong the fill is [millis] after the first blink began, 0 to 1. */
internal fun revealStrength(millis: Float): Float {
    val inBlink = if (millis < BLINK + PAUSE) millis else millis - BLINK - PAUSE
    return when {
        inBlink < FADE_IN -> inBlink / FADE_IN
        inBlink < FADE_IN + HOLD -> 1f
        else -> 1f - (inBlink - FADE_IN - HOLD) / FADE_OUT
    }.coerceIn(0f, 1f)
}

/**
 * "Show in folder": the list scrolls calmly to a file, which then blinks twice. The fill is drawn over the list, never
 * into a row, so a recycled or rebound row cannot keep it. A touch ends everything at once.
 */
internal class FileListReveal(private val list: RecyclerView, private val cornerRadius: () -> Float) {
    private val layoutManager get() = list.layoutManager as LinearLayoutManager
    private var position = RecyclerView.NO_POSITION
    private var animator: ValueAnimator? = null
    private var pendingLayout: OneShotPreDrawListener? = null
    private val endSteady = Runnable(::stop)

    private var strength = 0f
        set(value) {
            field = value
            list.invalidate()
        }

    private val fill = object : RecyclerView.ItemDecoration() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = list.context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
        }
        private val inset = list.context.dpToDimension(4f)

        override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
            val row = layoutManager.findViewByPosition(position)?.takeIf { strength > 0f } ?: return
            paint.alpha = (strength * FILL_ALPHA).roundToInt()
            val radius = cornerRadius()
            canvas.drawRoundRect(
                row.left + inset, row.top + inset, row.right - inset, row.bottom - inset, radius, radius, paint
            )
        }
    }

    private val touch = object : RecyclerView.SimpleOnItemTouchListener() {
        override fun onInterceptTouchEvent(list: RecyclerView, event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) list.post(::stop)
            return false
        }
    }

    val isRunning get() = position != RecyclerView.NO_POSITION

    fun reveal(position: Int) {
        stop()
        this.position = position
        list.addItemDecoration(fill)
        list.addOnItemTouchListener(touch)
        afterLayout(::approach)
    }

    /** The list was loaded or sorted anew while this ran: the file is at [position] now, or gone. */
    fun onListChanged(position: Int) {
        if (!isRunning) return
        if (position < 0) stop() else this.position = position
    }

    fun stop() {
        if (!isRunning) return
        position = RecyclerView.NO_POSITION
        pendingLayout?.removeListener()
        pendingLayout = null
        animator?.removeAllListeners()
        animator?.cancel()
        animator = null
        list.removeCallbacks(endSteady)
        list.removeOnItemTouchListener(touch)
        list.removeItemDecoration(fill)
    }

    private fun afterLayout(action: () -> Unit) {
        list.requestLayout()
        pendingLayout = OneShotPreDrawListener.add(list) {
            pendingLayout = null
            if (isRunning) action()
        }
    }

    private fun approach() {
        val height = viewport
        if (layoutManager.findViewByPosition(position)?.let { it.top >= list.paddingTop && it.bottom <= list.paddingTop + height } == true) {
            blink()
            return
        }
        if (!Motion.any) {
            jumpToMiddle(::blink)
            return
        }
        val distance = distanceToMiddle(3 * height / 2)
        if (distance != null) {
            scroll(distance)
            return
        }
        // Too far to see it pass: about one and a half screens before the file, the rest is scrolled.
        val first = layoutManager.findFirstVisibleItemPosition()
        val shown = layoutManager.findLastVisibleItemPosition() - first + 1
        val before = (3 * shown / 2).coerceAtLeast(1)
        val start = if (position > first) (position - before).coerceAtLeast(0) else (position + before).coerceAtMost(list.adapter!!.itemCount - 1)
        layoutManager.scrollToPositionWithOffset(start, 0)
        afterLayout { distanceToMiddle(3 * height)?.let(::scroll) ?: jumpToMiddle(::blink) }
    }

    private val viewport get() = (list.height - list.paddingTop - list.paddingBottom).coerceAtLeast(1)

    /**
     * How far the file is from the middle of the list, or null when it is further away than [limit]. Rows have different
     * heights, so the list is scrolled there and back before this frame is drawn.
     */
    private fun distanceToMiddle(limit: Int): Int? {
        val direction = if (position > layoutManager.findFirstVisibleItemPosition()) 1 else -1
        // Counted by the list itself: at its end a step is shorter than asked for.
        var moved = 0
        val counter = object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                moved += dy
            }
        }
        list.addOnScrollListener(counter)
        while (layoutManager.findViewByPosition(position) == null && abs(moved) < limit && list.canScrollVertically(direction)) {
            list.scrollBy(0, direction * (viewport / 4).coerceAtLeast(1))
        }
        val distance = layoutManager.findViewByPosition(position)
            ?.let { moved + (it.top + it.bottom) / 2 - (list.paddingTop + viewport / 2) }
        list.scrollBy(0, -moved)
        list.removeOnScrollListener(counter)
        return distance
    }

    private fun jumpToMiddle(then: () -> Unit) {
        layoutManager.scrollToPositionWithOffset(position, viewport / 2)
        afterLayout {
            layoutManager.findViewByPosition(position)?.let { list.scrollBy(0, (it.top + it.bottom) / 2 - (list.paddingTop + viewport / 2)) }
            then()
        }
    }

    private fun scroll(distance: Int) {
        var done = 0
        animate(SCROLL_MILLIS, AccelerateDecelerateInterpolator(), {
            val next = (distance * it).roundToInt()
            list.scrollBy(0, next - done)
            done = next
        }) {
            // Loaded or sorted anew on the way.
            if (layoutManager.findViewByPosition(position) == null) jumpToMiddle(::blink) else blink()
        }
    }

    private fun blink() {
        layoutManager.findViewByPosition(position)?.findViewById<View>(R.id.itemLayout)
            ?.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
        if (Motion.any) {
            animate(REVEAL_BLINKS_MILLIS, LinearInterpolator(), { strength = revealStrength(it * REVEAL_BLINKS_MILLIS) }, ::stop)
        } else {
            strength = 1f
            list.postDelayed(endSteady, REVEAL_STEADY_MILLIS)
        }
    }

    private fun animate(millis: Long, curve: android.animation.TimeInterpolator, update: (Float) -> Unit, end: () -> Unit) {
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = millis
            interpolator = curve
            addUpdateListener { update(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = end()
            })
            start()
        }
    }

    private companion object {
        const val FILL_ALPHA = 0.30f * 255
    }
}

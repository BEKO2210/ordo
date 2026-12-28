/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.MotionEvent
import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearSmoothScroller
import androidx.recyclerview.widget.RecyclerView
import java8.nio.file.Path
import me.zhanghai.android.files.R
import me.zhanghai.android.files.compat.foregroundCompat
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.asColor
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.getDrawableCompat

internal enum class FocusRevealOutcome { READY, HIDDEN, MISSING }

internal fun focusRevealOutcome(path: Path, visible: List<FileItem>, allInFolder: List<FileItem>): FocusRevealOutcome {
    val index = focusedFileIndex(visible, path)
    if (index >= 0) return FocusRevealOutcome.READY
    if (focusedFileIndex(allInFolder, path) >= 0) return FocusRevealOutcome.HIDDEN
    return FocusRevealOutcome.MISSING
}

internal object FileListRevealTiming {
    const val SCROLL_MIN_MS = 600
    const val SCROLL_MAX_MS = 900
    const val FADE_IN_MS = 350L
    const val HOLD_MS = 150L
    const val FADE_OUT_MS = 450L
    const val PAUSE_MS = 200L
    const val STEADY_FILL_MS = 1500L

    fun scrollDurationMs(rowDistance: Int): Int {
        if (rowDistance <= 0) return SCROLL_MIN_MS
        val t = SCROLL_MIN_MS + (SCROLL_MAX_MS - SCROLL_MIN_MS) * (rowDistance.coerceAtMost(40) / 40f)
        return t.toInt()
    }
}

internal fun revealWaypointIndex(from: Int, to: Int, visibleRows: Int): Int? {
    val distance = kotlin.math.abs(to - from)
    val threshold = (visibleRows * 2f).toInt().coerceAtLeast(2)
    if (distance <= threshold) return null
    val step = (visibleRows * 1.5f).toInt().coerceAtLeast(1)
    return (if (to > from) to - step else to + step).coerceIn(0, Int.MAX_VALUE)
}

internal fun centerScrollOffset(viewportHeight: Int, paddingTop: Int, paddingBottom: Int, itemHeight: Int): Int {
    val inner = (viewportHeight - paddingTop - paddingBottom).coerceAtLeast(0)
    return paddingTop + (inner - itemHeight) / 2
}

internal fun isRowFullyVisible(
    itemTop: Int,
    itemBottom: Int,
    viewportTop: Int,
    viewportBottom: Int
): Boolean = itemTop >= viewportTop && itemBottom <= viewportBottom

/**
 * Scrolls a folder list calmly to a file, then blinks its row without selecting it.
 * Touch, user scroll, or [cancel] stop everything; one running reveal replaces another.
 */
internal class FileListReveal(
    private val list: RecyclerView,
    private val layoutManager: GridLayoutManager,
    private val isGrid: () -> Boolean,
) {
    private var programmaticScroll = false
    private var highlight: RowHighlight? = null
    private var scrollListener: RecyclerView.OnScrollListener? = null
    private var touchListener: RecyclerView.SimpleOnItemTouchListener? = null
    private var cancelled = false

    private val scrollWatcher = object : RecyclerView.OnScrollListener() {
        override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
            if (newState == RecyclerView.SCROLL_STATE_DRAGGING && !programmaticScroll) cancel()
        }
    }

    fun reveal(index: Int, file: FileItem) {
        cancel(keepHandled = false)
        cancelled = false
        list.addOnScrollListener(scrollWatcher)
        if (touchListener == null) {
            touchListener = object : RecyclerView.SimpleOnItemTouchListener() {
                override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                    if (e.actionMasked == MotionEvent.ACTION_DOWN) cancel()
                    return false
                }
            }.also { list.addOnItemTouchListener(it) }
        }
        val animate = Motion.any
        val rowHeight = list.getChildAt(0)?.height?.takeIf { it > 0 }
            ?: list.context.dpToDimension(64f).toInt()
        val visibleRows = ((list.height - list.paddingTop - list.paddingBottom) / rowHeight).coerceAtLeast(1)
        val first = layoutManager.findFirstVisibleItemPosition()
        val alreadyVisible = layoutManager.findViewByPosition(index)?.let { child ->
            isRowFullyVisible(
                child.top, child.bottom, list.paddingTop, list.height - list.paddingBottom
            )
        } == true
        if (alreadyVisible) {
            startHighlight(index, file, animate)
            return
        }
        val from = first.coerceAtLeast(0)
        val legs = buildScrollLegs(from, index, visibleRows)
        if (!animate) {
            jumpTo(index, rowHeight)
            startHighlight(index, file, animate = false)
            return
        }
        runScrollLegs(legs, rowHeight) {
            if (!cancelled) startHighlight(index, file, animate = true)
        }
    }

    fun cancel(keepHandled: Boolean = true) {
        if (keepHandled) cancelled = true
        programmaticScroll = false
        list.stopScroll()
        list.removeOnScrollListener(scrollWatcher)
        highlight?.stop()
        highlight = null
        scrollListener?.let { list.removeOnScrollListener(it) }
        scrollListener = null
        touchListener?.let { list.removeOnItemTouchListener(it) }
        touchListener = null
    }

    private fun buildScrollLegs(from: Int, to: Int, visibleRows: Int): List<Int> {
        val waypoint = revealWaypointIndex(from, to, visibleRows)
        return if (waypoint == null) listOf(to) else listOf(waypoint, to)
    }

    private fun jumpTo(index: Int, rowHeight: Int) {
        val offset = centerScrollOffset(list.height, list.paddingTop, list.paddingBottom, rowHeight)
        layoutManager.scrollToPositionWithOffset(index, offset)
    }

    private fun runScrollLegs(targets: List<Int>, rowHeight: Int, onDone: () -> Unit) {
        if (targets.isEmpty()) {
            onDone()
            return
        }
        val target = targets.first()
        val rest = targets.drop(1)
        val distanceRows = kotlin.math.abs(
            target - layoutManager.findFirstVisibleItemPosition().coerceAtLeast(0)
        )
        val durationMs = FileListRevealTiming.scrollDurationMs(distanceRows)
        val scroller = object : LinearSmoothScroller(list.context) {
            override fun calculateDtToFit(
                viewStart: Int,
                viewEnd: Int,
                boxStart: Int,
                boxEnd: Int,
                snapPreference: Int
            ): Int {
                val boxMid = (boxStart + boxEnd) / 2
                val viewMid = (viewStart + viewEnd) / 2
                return boxMid - viewMid
            }

            override fun calculateTimeForScrolling(dx: Int): Int {
                val total = kotlin.math.abs(distanceRows) * rowHeight.coerceAtLeast(1)
                if (total == 0) return durationMs
                return (durationMs * kotlin.math.abs(dx) / total).coerceIn(50, durationMs)
            }

            override fun calculateTimeForDeceleration(dx: Int): Int =
                (durationMs * 0.35f).toInt().coerceAtLeast(50)
        }.apply { targetPosition = target }
        scrollListener = object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    recyclerView.removeOnScrollListener(this)
                    scrollListener = null
                    programmaticScroll = false
                    if (rest.isEmpty()) onDone() else runScrollLegs(rest, rowHeight, onDone)
                }
            }
        }.also { list.addOnScrollListener(it) }
        programmaticScroll = true
        layoutManager.startSmoothScroll(scroller)
    }

    private fun startHighlight(index: Int, file: FileItem, animate: Boolean) {
        list.post {
            if (cancelled) return@post
            val row = layoutManager.findViewByPosition(index) ?: return@post
            val itemLayout = row.findItemLayout() ?: return@post
            focusForTalkBack(itemLayout, file.name)
            highlight = RowHighlight(itemLayout, list.context, isGrid()).also {
                if (animate) it.blinkTwice() else it.showSteady()
            }
        }
    }

    private fun View.findItemLayout(): View? =
        if (id == R.id.itemLayout) this else (this as? android.view.ViewGroup)?.findViewById(R.id.itemLayout)

    private fun focusForTalkBack(itemLayout: View, name: String) {
        itemLayout.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED)
        ViewCompat.performAccessibilityAction(
            itemLayout,
            AccessibilityNodeInfoCompat.ACTION_ACCESSIBILITY_FOCUS,
            null
        )
        itemLayout.contentDescription = name
        itemLayout.announceForAccessibility(name)
    }

    private class RowHighlight(
        private val itemLayout: View,
        context: Context,
        grid: Boolean,
    ) {
        private val baseForeground = itemLayout.foregroundCompat
        private val fillAlpha = 0.22f
        private val cornerDp = if (grid) 12f else 17f
        private val insetDp = if (grid) 4f else 4f
        private val fillColor = context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary).asColor().value
        private val fillDrawable = GradientDrawable().apply {
            cornerRadius = context.dpToDimension(cornerDp)
            setColor(ColorUtils.setAlphaComponent(fillColor, (fillAlpha * 255).toInt()))
        }
        private var animator: Animator? = null

        init {
            val ripple = baseForeground ?: context.getDrawableCompat(R.drawable.file_item_ripple)
                ?: ColorDrawable(Color.TRANSPARENT)
            val layer = LayerDrawable(arrayOf(ripple, fillDrawable))
            val inset = context.dpToDimension(insetDp).toInt()
            layer.setLayerInset(1, inset, inset, inset, inset)
            itemLayout.foregroundCompat = layer
            fillDrawable.alpha = 0
        }

        fun blinkTwice() {
            val totalMs = (FileListRevealTiming.FADE_IN_MS + FileListRevealTiming.HOLD_MS +
                FileListRevealTiming.FADE_OUT_MS + FileListRevealTiming.PAUSE_MS +
                FileListRevealTiming.FADE_IN_MS + FileListRevealTiming.HOLD_MS +
                FileListRevealTiming.FADE_OUT_MS).toInt()
            animator = ValueAnimator.ofInt(0, totalMs).apply {
                duration = totalMs.toLong()
                addUpdateListener { updateFill((it.animatedValue as Int).toFloat()) }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) = stop()
                })
                start()
            }
        }

        fun showSteady() {
            fillDrawable.alpha = (fillAlpha * 255).toInt()
            itemLayout.postDelayed({
                stop()
            }, FileListRevealTiming.STEADY_FILL_MS)
        }

        fun stop() {
            animator?.cancel()
            animator = null
            itemLayout.foregroundCompat = baseForeground
        }

        private fun updateFill(ms: Float) {
            val cycle = FileListRevealTiming.FADE_IN_MS + FileListRevealTiming.HOLD_MS +
                FileListRevealTiming.FADE_OUT_MS
            val alpha = when {
                ms < FileListRevealTiming.FADE_IN_MS -> ms / FileListRevealTiming.FADE_IN_MS
                ms < FileListRevealTiming.FADE_IN_MS + FileListRevealTiming.HOLD_MS -> 1f
                ms < cycle -> 1f - (ms - FileListRevealTiming.FADE_IN_MS - FileListRevealTiming.HOLD_MS) /
                    FileListRevealTiming.FADE_OUT_MS
                ms < cycle + FileListRevealTiming.PAUSE_MS -> 0f
                ms < cycle + FileListRevealTiming.PAUSE_MS + FileListRevealTiming.FADE_IN_MS ->
                    (ms - cycle - FileListRevealTiming.PAUSE_MS) / FileListRevealTiming.FADE_IN_MS
                ms < cycle + FileListRevealTiming.PAUSE_MS + FileListRevealTiming.FADE_IN_MS +
                    FileListRevealTiming.HOLD_MS -> 1f
                else -> 1f - (ms - cycle - FileListRevealTiming.PAUSE_MS - FileListRevealTiming.FADE_IN_MS -
                    FileListRevealTiming.HOLD_MS) / FileListRevealTiming.FADE_OUT_MS
            }.coerceIn(0f, 1f)
            fillDrawable.alpha = (alpha * fillAlpha * 255).toInt()
        }

    }
}
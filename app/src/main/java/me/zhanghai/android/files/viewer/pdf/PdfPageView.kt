/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.ActionMode
import android.view.HapticFeedbackConstants
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.toRect
import androidx.core.view.ViewCompat
import com.github.chrisbanes.photoview.PhotoView
import kotlin.math.roundToInt
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.getDrawableByAttr

/** A page: its picture, and over it what is selected and what the search has found. */
@SuppressLint("ViewConstructor")
internal class PdfPageView(context: Context, private val host: Host) : PhotoView(context) {
    interface Host {
        fun onPageTap()

        /** Reads the page's text and hands it over if [view] still shows that page; says so when there is none. */
        fun askForText(view: PdfPageView, use: (PdfText) -> Unit)

        fun copy(text: String)

        /** Whether a page has something selected now. */
        fun onSelectionChange(isSelected: Boolean)
    }

    /** The part of the text between two places, and where the finger holds a handle: [grab] is from there to the middle of the row. */
    private class Selection(val text: PdfText, var start: Int, var end: Int) {
        var rows = emptyList<RectF>()
    }

    private class Drag(val isStart: Boolean, val grab: PointF)

    private var selection: Selection? = null
        set(value) {
            val hadSelection = field != null
            field = value
            if (hadSelection != (value != null)) host.onSelectionChange(value != null)
        }
    private var drag: Drag? = null
    /** The word under a finger that has not left the screen since: moving on takes whole words. */
    private var firstWord: IntRange? = null
    private var mode: ActionMode? = null
    private var found = emptyList<PdfHit>()
    private var current: PdfHit? = null
    private val finger = PointF()
    private var isFingerDown = false

    private val selectionPaint = Paint().apply {
        color = ColorUtils.setAlphaComponent(context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary), 0x60)
    }
    private val foundPaint = Paint().apply { color = 0x70FFD500 }
    private val currentPaint = Paint().apply { color = 0xA0FF7A00.toInt() }
    private val startHandle by lazy { context.getDrawableByAttr(android.R.attr.textSelectHandleLeft) }
    private val endHandle by lazy { context.getDrawableByAttr(android.R.attr.textSelectHandleRight) }

    val hasSelection get() = selection != null

    init {
        maximumScale = 6f
        isClickable = true
        isFocusable = true
        setOnViewTapListener { _, _, _ -> performClick() }
        setOnLongClickListener {
            selectWordAt(finger.x, finger.y)
            true
        }
        // TalkBack has no place on the page to press: it takes the whole text.
        ViewCompat.addAccessibilityAction(this, context.getString(R.string.select_all)) { _, _ ->
            selectAll()
            true
        }
        setOnMatrixChangeListener { mode?.invalidateContentRect() }
    }

    /** Also what TalkBack and a keyboard do; the view has no listener of its own. */
    override fun performClick(): Boolean {
        super.performClick()
        if (selection != null) clearSelection() else host.onPageTap()
        return true
    }

    fun selectAll() = host.askForText(this) {
        firstWord = null
        select(it, 0, it.chars.length)
        showMode()
    }

    fun copySelection(): Boolean {
        val selected = selection ?: return false
        host.copy(selected.text.plain(selected.start, selected.end))
        clearSelection()
        return true
    }

    fun clearSelection() {
        selection = null
        drag = null
        firstWord = null
        // Ends in onDestroyActionMode, which finds nothing left to clear.
        mode?.finish()
        mode = null
        update()
    }

    fun showFound(hits: List<PdfHit>, current: PdfHit?) {
        found = hits
        this.current = current
        invalidate()
    }

    /** Moves an enlarged page so that this part of it can be seen. */
    fun reveal(place: RectF) {
        val shown = displayRect ?: return
        val target = shown.at(place)
        if (scale <= 1f || RectF(0f, 0f, width.toFloat(), height.toFloat()).contains(target)) return
        moveBy(width / 2f - target.centerX(), height / 2f - target.centerY())
    }

    private fun moveBy(x: Float, y: Float) {
        val matrix = Matrix().also(::getSuppMatrix)
        matrix.postTranslate(x, y)
        setSuppMatrix(matrix)
    }

    /** The picture view starts over with each new size; the bar comes and goes, and an enlarged page stays where it is. */
    override fun layout(l: Int, t: Int, r: Int, b: Int) {
        val shown = displayRect.takeIf { scale > 1f && width > 0 && (r - l != width || b - t != height) }
        val zoom = scale
        val x = shown?.run { (this@PdfPageView.width / 2f - left) / width() }
        val y = shown?.run { (this@PdfPageView.height / 2f - top) / height() }
        super.layout(l, t, r, b)
        if (x == null || y == null) return
        setScale(zoom.coerceIn(minimumScale, maximumScale), false)
        displayRect?.let { moveBy(width / 2f - it.left - x * it.width(), height / 2f - it.top - y * it.height()) }
    }

    private fun RectF.at(place: RectF) = RectF(
        left + place.left * width(), top + place.top * height(), left + place.right * width(), top + place.bottom * height()
    )

    private fun RectF.x(x: Float) = (x - left) / width()
    private fun RectF.y(y: Float) = (y - top) / height()
    private fun RectF.aspect() = height() / width()

    private fun selectWordAt(x: Float, y: Float) = host.askForText(this) { text ->
        val shown = displayRect ?: return@askForText
        val index = text.at(shown.x(x), shown.y(y), shown.aspect())
        // Far from any text a long press means nothing.
        val near = index >= 0 && shown.at(text.box(index)).apply { inset(-dp(24), -dp(24)) }.contains(x, y)
        if (!near) return@askForText
        val word = text.word(index)
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        select(text, word.first, word.last + 1)
        if (isFingerDown) {
            firstWord = word
            parent?.requestDisallowInterceptTouchEvent(true)
        } else {
            showMode()
        }
    }

    private fun select(text: PdfText, start: Int, end: Int) {
        selection = Selection(text, start, end).also { it.rows = text.rows(start, end) }
        update()
    }

    private fun update() {
        // The back gesture must not take a handle at the edge.
        if (Build.VERSION.SDK_INT >= 29) {
            systemGestureExclusionRects = listOfNotNull(handleArea(true), handleArea(false)).map { it.toRect() }
        }
        invalidate()
    }

    private fun dp(value: Int) = context.dpToDimension(value)

    /** The outer edge of the first or last selected character, from the top to the bottom of its row. */
    private fun edge(isStart: Boolean): RectF? {
        val selected = selection ?: return null
        val shown = displayRect ?: return null
        val row = selected.rows.run { if (isStart) firstOrNull() else lastOrNull() } ?: return null
        val isLeft = isStart != isRightToLeft(selected, isStart)
        // The row of a line that runs both ways ends where it is seen to end.
        val x = if (isLeft) row.left else row.right
        return shown.at(RectF(x, row.top, x, row.bottom))
    }

    private fun isRightToLeft(selected: Selection, isStart: Boolean): Boolean {
        val range = selected.start until selected.end
        val letters = (if (isStart) range else range.reversed()).firstOrNull { selected.text.chars[it].isLetter() }
        return letters != null && selected.text.isRightToLeft(letters)
    }

    private fun handle(isStart: Boolean): Pair<Drawable, Rect>? {
        val edge = edge(isStart) ?: return null
        val isLeft = isStart != isRightToLeft(selection!!, isStart)
        val handle = if (isLeft) startHandle else endHandle
        // The tip of Android's handles is at three quarters of the left one and at one quarter of the right one.
        val left = (edge.left - handle.intrinsicWidth * if (isLeft) 0.75f else 0.25f).roundToInt()
        val top = edge.bottom.roundToInt()
        return handle to Rect(left, top, left + handle.intrinsicWidth, top + handle.intrinsicHeight)
    }

    private fun handleArea(isStart: Boolean): RectF? = handle(isStart)?.let { (_, bounds) ->
        RectF(bounds).apply { inset(-maxOf(0f, dp(48) - width()) / 2, -maxOf(0f, dp(48) - height()) / 2) }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                finger.set(event.x, event.y)
                isFingerDown = true
                val isStart = listOf(false, true).filter { handleArea(it)?.contains(event.x, event.y) == true }
                    .minByOrNull { Math.abs(edge(it)!!.left - event.x) }
                if (isStart != null) {
                    val edge = edge(isStart)!!
                    drag = Drag(isStart, PointF(edge.left - event.x, edge.centerY() - event.y))
                    parent?.requestDisallowInterceptTouchEvent(true)
                    hideMode()
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> if (drag != null || firstWord != null) {
                drag?.let { moveHandle(it, event.x + it.grab.x, event.y + it.grab.y) }
                    ?: extendTo(event.x, event.y)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isFingerDown = false
                if (drag != null || firstWord != null) {
                    val wasFirst = firstWord != null
                    drag = null
                    firstWord = null
                    showMode()
                    // The picture view has seen the beginning of the long press and must not wait for its end.
                    if (wasFirst) MotionEvent.obtain(event).run {
                        action = MotionEvent.ACTION_CANCEL
                        super.dispatchTouchEvent(this)
                        recycle()
                    }
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private fun moveHandle(held: Drag, x: Float, y: Float) {
        val selected = selection ?: return
        val shown = displayRect ?: return
        val place = selected.text.boundary(shown.x(x), shown.y(y), shown.aspect())
        val other = if (held.isStart) selected.end else selected.start
        // Something stays selected.
        if (place == other) return
        // Past the other one it becomes the other one.
        if (held.isStart != (place < other)) drag = Drag(!held.isStart, held.grab)
        select(selected.text, minOf(place, other), maxOf(place, other))
    }

    private fun extendTo(x: Float, y: Float) {
        val selected = selection ?: return
        val shown = displayRect ?: return
        val first = firstWord ?: return
        val index = selected.text.at(shown.x(x), shown.y(y), shown.aspect())
        if (index < 0) return
        val word = selected.text.word(index)
        select(selected.text, minOf(first.first, word.first), maxOf(first.last, word.last) + 1)
    }

    private fun hideMode() {
        val shown = mode
        mode = null
        shown?.finish()
    }

    private fun showMode() {
        if (selection == null || mode != null) return
        mode = startActionMode(object : ActionMode.Callback2() {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                menu.add(Menu.NONE, android.R.id.copy, 0, R.string.copy)
                menu.add(Menu.NONE, android.R.id.selectAll, 1, R.string.select_all)
                return true
            }

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu) = false

            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                if (item.itemId == android.R.id.copy) copySelection() else {
                    hideMode()
                    selectAll()
                }
                return true
            }

            // Back, or another window's: the selection goes with it. A handle in the hand only puts it away.
            override fun onDestroyActionMode(destroyed: ActionMode) {
                if (mode === destroyed) {
                    mode = null
                    clearSelection()
                }
            }

            override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
                val shown = displayRect
                val area = selection?.rows?.takeIf { it.isNotEmpty() && shown != null }
                    ?.let { rows -> RectF(rows[0]).apply { rows.forEach(::union) } }?.let { shown!!.at(it) } ?: RectF()
                area.bottom += endHandle.intrinsicHeight
                outRect.set(area.toRect())
                // Everything is off the screen or all over it: over the middle of what can be seen.
                if (!outRect.intersect(0, 0, view.width, view.height)) outRect.set(0, 0, view.width, view.height)
            }
        }, ActionMode.TYPE_FLOATING)
    }

    override fun setImageDrawable(drawable: Drawable?) {
        // Another page comes into this view.
        if (drawable == null && selection != null) clearSelection()
        super.setImageDrawable(drawable)
    }

    override fun onDetachedFromWindow() {
        if (selection != null) clearSelection()
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val shown = displayRect ?: return
        for (hit in found) {
            val paint = if (hit === current) currentPaint else foundPaint
            for (row in hit.rows) canvas.drawRect(shown.at(row), paint)
        }
        val selected = selection ?: return
        for (row in selected.rows) canvas.drawRect(shown.at(row), selectionPaint)
        for (isStart in listOf(true, false)) handle(isStart)?.let { (drawable, bounds) ->
            drawable.bounds = bounds
            drawable.draw(canvas)
        }
    }
}

/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.ActionMode
import android.view.GestureDetector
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
internal class PdfPageView(
    context: Context,
    private val host: Host,
    /** The page is as large as this view and moves with the [PdfFlow] it lies in; else it moves within the view. */
    private val isInFlow: Boolean
) : PhotoView(context) {
    interface Host {
        fun onPageTap()

        /** Whether a link at this place of the page was followed. */
        fun followLink(view: PdfPageView, x: Float, y: Float): Boolean

        /** Draws the part and hands it to [showPart], unless another one is asked for before. */
        fun askForPart(view: PdfPageView, part: PdfPart)

        /** Reads the page's text and hands it over if [view] still shows that page; says so when there is none. */
        fun askForText(view: PdfPageView, use: (PdfText) -> Unit)

        fun copy(text: String)

        /** Whether a page has something selected now. */
        fun onSelectionChange(isSelected: Boolean)
    }

    /** The part of the text between two places, and where the finger holds a handle: [grab] is from there to the middle of the row. */
    private class Selection(val text: PdfText, val start: Int, val end: Int) {
        val part = text.Part(start, end)
    }

    private class Drag(val isStart: Boolean, val grab: PointF)

    private var retry: (() -> Unit)? = null
    val canRetry get() = retry != null
    private val retryLabel by lazy {
        android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 16 * resources.displayMetrics.scaledDensity
            isUnderlineText = true
        }
    }

    /** The entire failed page is the retry target, including for a keyboard and TalkBack. */
    fun offerRetry(message: String, action: () -> Unit) {
        retry = action
        contentDescription = message
        ViewCompat.replaceAccessibilityAction(
            this, androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK,
            context.getString(R.string.retry), null
        )
        invalidate()
    }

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
    private var found: PdfBoxes? = null
    private var current: PdfHit? = null
    private val finger = PointF()
    private var isFingerDown = false
    private var isRolling = false
    /** Over the picture of the whole page the part that is seen, as fine as the screen. */
    private var part: Pair<PdfPart, Bitmap>? = null
    /** Also one that is still being drawn, or could not be. */
    private var askedPart: PdfPart? = null
    private val partRequest = Runnable { askForPart() }

    private val selectionPaint = Paint().apply {
        color = ColorUtils.setAlphaComponent(context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary), 0x60)
    }
    private val partPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    // Tint the paper while keeping black ink black (or white ink white on inverted pages).
    private class SearchMarks(dark: Boolean, density: Float) {
        private val blend = PorterDuffXfermode(if (dark) PorterDuff.Mode.SCREEN else PorterDuff.Mode.MULTIPLY)
        val found = Paint().apply {
            color = if (dark) 0xff322b04.toInt() else 0xfffff3a8.toInt()
            xfermode = blend
        }
        val current = Paint(found).apply {
            color = if (dark) 0xff281200.toInt() else 0xffffeabe.toInt()
        }
        val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * density
            color = if (dark) 0xffffba60.toInt() else 0xff994000.toInt()
        }
    }

    private val lightMarks by lazy { SearchMarks(false, resources.displayMetrics.density) }
    private val darkMarks by lazy { SearchMarks(true, resources.displayMetrics.density) }
    private val startHandle by lazy { context.getDrawableByAttr(android.R.attr.textSelectHandleLeft) }
    private val endHandle by lazy { context.getDrawableByAttr(android.R.attr.textSelectHandleRight) }

    val hasSelection get() = selection != null

    init {
        isClickable = true
        isFocusable = true
        val taps = object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(event: MotionEvent) = true

            override fun onSingleTapConfirmed(event: MotionEvent): Boolean {
                val shown = shown
                if (selection != null || shown == null || !host.followLink(this@PdfPageView, shown.x(event.x), shown.y(event.y))) performClick()
                return true
            }

            override fun onDoubleTap(event: MotionEvent): Boolean {
                if (isInFlow) flow?.toggleZoom(left + event.x, top + event.y)
                else setScale(if (scale > 1.05f) 1f else PDF_DOUBLE_TAP_ZOOM, event.x, event.y, true)
                return true
            }

            override fun onLongPress(event: MotionEvent) = selectWordAt(event.x, event.y)
        }
        if (isInFlow) {
            scaleType = ScaleType.FIT_XY
            // Without the picture view's own moving and enlarging.
            val detector = GestureDetector(context, taps)
            @SuppressLint("ClickableViewAccessibility")
            setOnTouchListener { _, event -> detector.onTouchEvent(event) }
        } else {
            maximumScale = PDF_MAX_ZOOM
            setOnDoubleTapListener(taps)
            setOnLongClickListener {
                selectWordAt(finger.x, finger.y)
                true
            }
        }
        // TalkBack has no place on the page to press: it takes the whole text.
        ViewCompat.addAccessibilityAction(this, context.getString(R.string.select_all)) { _, _ ->
            selectAll()
            true
        }
        setOnMatrixChangeListener { placeChanged() }
    }

    private val flow get() = parent as? PdfFlow

    /** Where the page is in this view. */
    private val shown: RectF?
        get() = if (isInFlow) RectF(0f, 0f, width.toFloat(), height.toFloat()).takeIf { drawable != null && !it.isEmpty } else displayRect

    /** The page was moved or enlarged. */
    fun placeChanged() {
        mode?.invalidateContentRect()
        if (retry != null) invalidate()
        if (selection != null) update()
        // Only once it stands still.
        removeCallbacks(partRequest)
        postDelayed(partRequest, PART_DELAY_MS)
    }

    private fun askForPart() {
        val shown = shown ?: return
        val picture = (drawable as? BitmapDrawable)?.bitmap ?: return
        if (shown.width() <= picture.width * 1.1f) {
            if (part != null) invalidate()
            part = null
            askedPart = null
            return
        }
        val seen = Rect()
        if (!getLocalVisibleRect(seen)) return
        val wanted = PdfPart.of(
            RectF(shown.x(seen.left.toFloat()), shown.y(seen.top.toFloat()), shown.x(seen.right.toFloat()), shown.y(seen.bottom.toFloat())),
            shown.width(), shown.height()
        ) ?: return
        if (wanted == askedPart) return
        askedPart = wanted
        host.askForPart(this, wanted)
    }

    fun showPart(part: PdfPart, picture: Bitmap) {
        if (drawable == null) return
        this.part = part to picture
        invalidate()
    }

    /** Also what TalkBack and a keyboard do; the view has no listener of its own. */
    override fun performClick(): Boolean {
        super.performClick()
        val action = retry
        if (action != null) {
            retry = null
            invalidate()
            action()
        } else if (selection != null) clearSelection() else host.onPageTap()
        return true
    }

    fun selectAll() = host.askForText(this) {
        firstWord = null
        select(it, 0, it.chars.length)
        showMode()
    }

    /** What is selected, to have it again after a rotation. */
    val selectedRange get() = selection?.run { start to end }

    fun select(start: Int, end: Int) = host.askForText(this) { text ->
        val last = end.coerceAtMost(text.chars.length)
        if (start in 0 until last) {
            select(text, start, last)
            showMode()
        }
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

    fun showFound(hits: PdfBoxes?, current: PdfHit?) {
        found = hits
        this.current = current
        invalidate()
    }

    /** Moves an enlarged page so that this part of it can be seen. */
    fun reveal(place: RectF) {
        val target = shown?.at(place) ?: return
        if (scale <= 1f || RectF(0f, 0f, width.toFloat(), height.toFloat()).contains(target)) return
        moveBy(width / 2f - target.centerX(), height / 2f - target.centerY())
    }

    private fun moveBy(x: Float, y: Float) {
        val matrix = Matrix().also(::getSuppMatrix)
        matrix.postTranslate(x, y)
        setSuppMatrix(matrix)
    }

    /** Outside of a [PdfFlow]; the page is the caller's to know. */
    fun placeOn(page: Int): PdfPlace? = shown?.let { PdfPlace(page, scale, it.x(width / 2f), it.y(height / 2f)) }

    fun goTo(place: PdfPlace) {
        setScale(place.zoom.coerceIn(minimumScale, maximumScale), false)
        shown?.let { moveBy(width / 2f - it.left - place.x * it.width(), height / 2f - it.top - place.y * it.height()) }
    }

    /** The picture view starts over with each new size; the bar comes and goes, and an enlarged page stays where it is. */
    override fun layout(l: Int, t: Int, r: Int, b: Int) {
        val place = if (!isInFlow && scale > 1f && width > 0 && (r - l != width || b - t != height)) placeOn(0) else null
        super.layout(l, t, r, b)
        place?.let(::goTo)
    }

    private fun RectF.at(place: RectF) = RectF(
        left + place.left * width(), top + place.top * height(), left + place.right * width(), top + place.bottom * height()
    )

    private fun RectF.x(x: Float) = (x - left) / width()
    private fun RectF.y(y: Float) = (y - top) / height()
    private fun RectF.aspect() = height() / width()

    private fun selectWordAt(x: Float, y: Float) = host.askForText(this) { text ->
        val shown = shown ?: return@askForText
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
        selection = Selection(text, start, end)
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
        val shown = shown ?: return null
        val row = selected.part.run { if (isStart) firstRow else lastRow } ?: return null
        val isLeft = isStart != isRightToLeft(selected, isStart)
        // The row of a line that runs both ways ends where it is seen to end.
        val x = if (isLeft) row.left else row.right
        return shown.at(RectF(x, row.top, x, row.bottom))
    }

    private fun isRightToLeft(selected: Selection, isStart: Boolean) =
        selected.part.run { if (isStart) startsRightToLeft else endsRightToLeft }

    private class Handle(val drawable: Drawable, val bounds: Rect, val above: Boolean)

    private fun handle(isStart: Boolean): Handle? {
        val edge = edge(isStart) ?: return null
        val isLeft = isStart != isRightToLeft(selection!!, isStart)
        val handle = if (isLeft) startHandle else endHandle
        // The tip of Android's handles is at three quarters of the left one and at one quarter of the right one.
        val left = (edge.left - handle.intrinsicWidth * if (isLeft) 0.75f else 0.25f).roundToInt()
        val bottom = flow?.let { minOf(height, it.height - top).toFloat() } ?: minOf(height.toFloat(), shown?.bottom ?: height.toFloat())
        val above = edge.bottom + handle.intrinsicHeight > bottom
        val y = if (above) edge.top.roundToInt() - handle.intrinsicHeight else edge.bottom.roundToInt()
        return Handle(handle, Rect(left, y, left + handle.intrinsicWidth, y + handle.intrinsicHeight), above)
    }

    private fun handleArea(isStart: Boolean): RectF? = handle(isStart)?.let { handle ->
        RectF(handle.bounds).apply { inset(-maxOf(0f, dp(48) - width()) / 2, -maxOf(0f, dp(48) - height()) / 2) }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (retry != null) return onTouchEvent(event)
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
                finger.set(event.x, event.y)
                follow()
                if (!isRolling) roll()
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

    /** The selection goes to where the finger is. */
    private fun follow() {
        drag?.let { moveHandle(it, finger.x + it.grab.x, finger.y + it.grab.y) } ?: extendTo(finger.x, finger.y)
    }

    /** With the finger at the edge of the screen the page moves on under it. */
    private fun roll() {
        isRolling = false
        if (drag == null && firstWord == null) return
        val flow = flow.takeIf { isInFlow }
        val frame: View = flow ?: this
        val edge = dp(40)
        fun step(at: Float, size: Int) = when {
            at < edge -> -dp(6)
            at > size - edge -> dp(6)
            else -> 0f
        }
        val offsetX = if (flow != null) left else 0
        val offsetY = if (flow != null) top else 0
        val before = shown?.let { RectF(it).apply { offset(offsetX.toFloat(), offsetY.toFloat()) } } ?: return
        // Only as far as there is more of this page: the selection does not go into the next one.
        val x = step(offsetX + finger.x, frame.width).takeIf { if (it < 0) before.left < 0 else before.right > frame.width } ?: 0f
        val y = step(offsetY + finger.y, frame.height).takeIf { if (it < 0) before.top < 0 else before.bottom > frame.height } ?: 0f
        if (x == 0f && y == 0f) return
        if (flow != null) {
            flow.scrollBy(x.roundToInt(), y.roundToInt())
            // The finger stays on the screen, the view moves away under it.
            finger.offset((offsetX - left).toFloat(), (offsetY - top).toFloat())
        } else {
            moveBy(-x, -y)
        }
        val after = shown?.let { RectF(it).apply { if (flow != null) offset(left.toFloat(), top.toFloat()) } }
        if (after == before) return
        follow()
        isRolling = true
        postOnAnimation(::roll)
    }

    private fun moveHandle(held: Drag, x: Float, y: Float) {
        val selected = selection ?: return
        val shown = shown ?: return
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
        val shown = shown ?: return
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
                val shown = shown
                val area = shown?.let { page -> selection?.part?.around()?.let { page.at(it) } } ?: RectF()
                area.bottom += endHandle.intrinsicHeight
                outRect.set(area.toRect())
                // Everything is off the screen or all over it: over the middle of what can be seen.
                if (!outRect.intersect(0, 0, view.width, view.height)) outRect.set(0, 0, view.width, view.height)
            }
        }, ActionMode.TYPE_FLOATING)
    }

    override fun setImageDrawable(drawable: Drawable?) {
        // Another page comes into this view.
        retry = null
        if (drawable == null) {
            if (selection != null) clearSelection()
            part = null
            askedPart = null
        }
        super.setImageDrawable(drawable)
    }

    override fun onDetachedFromWindow() {
        if (selection != null) clearSelection()
        removeCallbacks(partRequest)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (retry != null) {
            val area = Rect()
            if (!getLocalVisibleRect(area)) return
            val label = context.getString(R.string.retry)
            val layout = android.text.StaticLayout.Builder.obtain(label, 0, label.length, retryLabel, area.width())
                .setAlignment(android.text.Layout.Alignment.ALIGN_CENTER).build()
            canvas.save()
            canvas.translate(area.left.toFloat(), area.exactCenterY() - layout.height / 2f)
            val pad = retryLabel.textSize * .55f
            val half = layout.width / 2f
            val side = minOf(half, (0 until layout.lineCount).maxOf { layout.getLineWidth(it) } / 2 + pad * 2)
            canvas.drawRoundRect(half - side, -pad, half + side, layout.height + pad, pad, pad,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xff303338.toInt() })
            layout.draw(canvas)
            canvas.restore()
            return
        }
        val shown = shown ?: return
        part?.let { (part, picture) ->
            partPaint.colorFilter = colorFilter
            canvas.drawBitmap(picture, null, shown.at(part.place), partPaint)
        }
        if (found == null && selection == null) return
        val clip = canvas.clipBounds
        val seen = RectF(shown.x(clip.left.toFloat()), shown.y(clip.top.toFloat()), shown.x(clip.right.toFloat()), shown.y(clip.bottom.toFloat()))
        found?.let { hits ->
            val marks = if (colorFilter == null) lightMarks else darkMarks
            hits.draw(canvas, marks.found, shown, seen)
            current?.rows?.forEach { row ->
                val area = shown.at(row)
                canvas.drawRect(area, marks.current)
                // The glyphs can touch the edges of the PDF's bounding box.
                val width = marks.frame.strokeWidth
                area.inset(-width / 2, -width / 2)
                canvas.drawRoundRect(area, width, width, marks.frame)
            }
        }
        val selected = selection ?: return
        selected.part.draw(canvas, selectionPaint, shown, seen)
        for (isStart in listOf(true, false)) handle(isStart)?.let { handle ->
            canvas.save()
            if (handle.above) canvas.scale(1f, -1f, handle.bounds.exactCenterX(), handle.bounds.exactCenterY())
            handle.drawable.bounds = handle.bounds
            handle.drawable.draw(canvas)
            canvas.restore()
        }
    }

    private companion object {
        const val PART_DELAY_MS = 120L
    }
}

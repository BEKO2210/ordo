/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Rect
import android.graphics.RectF
import android.os.Parcelable
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import androidx.core.view.children
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.roundToInt
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/** What is in the middle of the screen: the place [x], [y] of a [page], whose sides are 1 long, and how far it is enlarged. */
@Parcelize
internal class PdfPlace(val page: Int, val zoom: Float, val x: Float, val y: Float) : Parcelable

internal const val PDF_MAX_ZOOM = 12f
internal const val PDF_DOUBLE_TAP_ZOOM = 2.5f

/** The pages below each other, as wide as the screen, that scroll without a stop and are enlarged together. */
internal class PdfFlow(context: Context, attrs: AttributeSet?) : RecyclerView(context, attrs) {
    /** Height by width of each page. */
    var shapes = FloatArray(0)
    var onPage: (Int) -> Unit = {}

    private var zoom = 1f
    /** How far the pages are moved to the left. */
    private var shift = 0
    /** The width the pages were laid out for. */
    private var room = 0
    /** The page that was asked for, until something moves on: a short one at the end never gets to the top. */
    private var asked: Int? = null
    private var pending: PdfPlace? = null
    /** Only the page of [pending] counts, which then begins at the top of the screen. */
    private var isPendingAtTop = false
    private var isPinching = false
    private var zooming: ValueAnimator? = null
    private val pages = object : LinearLayoutManager(context) {
        // RecyclerView can bring a cached, already bound page back at an earlier zoom.
        // LinearLayoutManager measures every page here, including those without a new bind.
        override fun measureChildWithMargins(child: View, widthUsed: Int, heightUsed: Int) {
            val page = getPosition(child)
            if (page in shapes.indices) {
                child.layoutParams.width = fullWidth
                child.layoutParams.height = heightOf(page)
            }
            super.measureChildWithMargins(child, widthUsed, heightUsed)
        }

        override fun canScrollHorizontally() = zoom > 1f

        override fun scrollHorizontallyBy(dx: Int, recycler: Recycler, state: State): Int {
            val moved = (shift + dx).coerceIn(0, maxShift) - shift
            shift += moved
            offsetChildrenHorizontal(-moved)
            return moved
        }

        // An enlarged page is wider than the screen, in every reading direction.
        override fun layoutDecoratedWithMargins(child: View, left: Int, top: Int, right: Int, bottom: Int) =
            super.layoutDecoratedWithMargins(child, -shift, top, right - left - shift, bottom)
    }

    private val fullWidth get() = (room * zoom).roundToInt()
    private val maxShift get() = (fullWidth - room).coerceAtLeast(0)
    private fun heightOf(page: Int) = (fullWidth * shapes[page]).roundToInt().coerceAtLeast(1)

    init {
        layoutManager = pages
        // A page that comes or goes must not fade: it would show the ground through.
        itemAnimator = null
        val gap = context.dpToDimensionPixelSize(8)
        addItemDecoration(object : ItemDecoration() {
            override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: State) {
                outRect.bottom = gap
            }
        })
        addOnScrollListener(object : OnScrollListener() {
            // A finger, a wheel, a key or TalkBack; going to a page comes here without a distance.
            override fun onScrolled(view: RecyclerView, dx: Int, dy: Int) {
                if (dx != 0 || dy != 0) asked = null
                placeChanged()
            }
        })
    }

    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        private var x = 0f
        private var y = 0f

        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            x = detector.focusX
            y = detector.focusY
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoomTo(zoom * detector.scaleFactor, x, y, detector.focusX, detector.focusY)
            x = detector.focusX
            y = detector.focusY
            return true
        }
    })

    /** The page the screen shows: the first of which half is seen, else the one in the middle. */
    val page: Int
        get() {
            asked?.let { return it }
            if (childCount > 0 && !canScrollVertically(1)) return shapes.lastIndex
            val seen = children.firstOrNull {
                minOf(it.bottom, height) - maxOf(it.top, 0) >= it.height / 2
            } ?: middle()
            return seen?.let(::getChildAdapterPosition)?.coerceAtLeast(0) ?: 0
        }

    private fun middle(y: Float = height / 2f) = children.minByOrNull { maxOf(it.top - y, y - it.bottom, 0f) }

    val place: PdfPlace
        get() {
            pending?.let { return it }
            val child = middle() ?: return PdfPlace(0, 1f, 0.5f, 0f)
            return PdfPlace(
                getChildAdapterPosition(child).coerceAtLeast(0), zoom, (shift + room / 2f) / fullWidth.coerceAtLeast(1),
                ((height / 2f - child.top) / child.height.coerceAtLeast(1)).coerceIn(0f, 1f)
            )
        }

    fun goTo(place: PdfPlace) {
        if (room == 0) {
            pending = place
            isPendingAtTop = false
            return
        }
        pending = null
        asked = null
        zoom = place.zoom.coerceIn(1f, PDF_MAX_ZOOM)
        put(place.page.coerceIn(0, shapes.lastIndex), place.x, place.y, room / 2f, height / 2f)
    }

    /** The top of a page, as far as it is enlarged. */
    fun goToPage(page: Int) {
        if (room == 0) {
            pending = PdfPlace(page, zoom, 0.5f, 0f)
            isPendingAtTop = true
            return
        }
        pending = null
        stopScroll()
        asked = page
        pages.scrollToPositionWithOffset(page, 0)
        onPage(page)
    }

    /** Almost a screen on or back, or a small [step] of it. */
    fun turn(by: Int, step: Boolean = false) {
        asked = null
        smoothScrollBy(0, by * if (step) height / 8 else height * 9 / 10)
    }

    /** Scrolls only when this part of the page cannot be seen. */
    fun reveal(page: Int, part: RectF) {
        val child = pages.findViewByPosition(page)
        val seen = child != null && child.top + part.top * child.height >= 0 && child.top + part.bottom * child.height <= height &&
            child.left + part.left * child.width >= 0 && child.left + part.right * child.width <= width
        if (!seen) goTo(PdfPlace(page, zoom, part.centerX(), part.centerY()))
        asked = page
        onPage(page)
    }

    fun toggleZoom(x: Float, y: Float) {
        val to = if (zoom > 1.05f) 1f else PDF_DOUBLE_TAP_ZOOM
        zooming?.cancel()
        zooming = ValueAnimator.ofFloat(zoom, to).apply {
            duration = 200
            addUpdateListener { zoomTo(it.animatedValue as Float, x, y, x, y) }
            start()
        }
    }

    /** Enlarges the pages so that what was at [x], [y] of the screen comes to [toX], [toY]. */
    private fun zoomTo(wanted: Float, x: Float, y: Float, toX: Float, toY: Float) {
        val child = middle(y) ?: return
        val page = getChildAdapterPosition(child)
        if (page < 0) return
        val partX = (shift + x) / fullWidth
        val partY = ((y - child.top) / child.height).coerceIn(0f, 1f)
        zoom = wanted.coerceIn(1f, PDF_MAX_ZOOM)
        put(page, partX, partY, toX, toY)
    }

    private fun put(page: Int, partX: Float, partY: Float, x: Float, y: Float) {
        shift = (partX * fullWidth - x).roundToInt().coerceIn(0, maxShift)
        pages.scrollToPositionWithOffset(page, (y - partY * heightOf(page)).roundToInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == room || w == 0) return
        val before = place.takeIf { room != 0 || pending != null }
        val atTop = pending != null && isPendingAtTop
        room = w
        // Not while the sizes are being given out.
        if (before != null) post { if (atTop) goToPage(before.page) else goTo(before) }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        placeChanged()
    }

    private fun placeChanged() {
        for (child in children) (child as? PdfPageView)?.placeChanged()
        if (childCount > 0 && pending == null) onPage(page)
    }

    /** Two fingers belong to the enlarging, also when one of them has left. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        pinch.onTouchEvent(event)
        val isLast = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL
        if (event.pointerCount > 1 && !isPinching) {
            isPinching = true
            zooming?.cancel()
            asked = null
            MotionEvent.obtain(event).run {
                action = MotionEvent.ACTION_CANCEL
                super.dispatchTouchEvent(this)
                recycle()
            }
        }
        if (isPinching) {
            isPinching = !isLast
            return true
        }
        return super.dispatchTouchEvent(event)
    }
}

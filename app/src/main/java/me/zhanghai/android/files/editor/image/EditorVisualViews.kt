/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import me.zhanghai.android.files.R
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.shape.ShapeAppearanceModel
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import me.zhanghai.android.files.util.getColorByAttr

/** One entry of the Looks row: [LookTileView], or the tall card of the new design. */
internal interface LookTile {
    val view: View
    val tileWidth: Int
    var lookSelected: Boolean
    fun bind(text: CharSequence, bitmap: Bitmap?, placeholder: Drawable? = null)
    fun setPicture(bitmap: Bitmap)
}

/** A fixed-width Looks item whose picture, outline and label are independent of button icon tinting. */
internal class LookTileView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : LinearLayout(context, attrs), LookTile {
    override val view get() = this
    private val density = resources.displayMetrics.density
    private val selectedColor = context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
    private val outlineColor = MaterialColors.getColor(
        this, com.google.android.material.R.attr.colorOutline, selectedColor
    )
    private val previewCard = MaterialCardView(context).apply {
        radius = dp(10).toFloat()
        cardElevation = 0f
        strokeColor = outlineColor
        strokeWidth = dp(1).coerceAtLeast(1)
        setCardBackgroundColor(MaterialColors.getColor(
            this, com.google.android.material.R.attr.colorSurfaceVariant, Color.DKGRAY
        ))
    }
    private val image = ShapeableImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        shapeAppearanceModel = ShapeAppearanceModel.builder().setAllCornerSizes(dp(10).toFloat()).build()
    }
    private val label = TextView(context).apply {
        gravity = Gravity.CENTER
        maxLines = 2
        ellipsize = null
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(context.getColorByAttr(android.R.attr.textColorPrimary))
    }

    override var lookSelected: Boolean = false
        set(value) {
            field = value
            isSelected = value
            previewCard.strokeColor = if (value) selectedColor else outlineColor
            previewCard.strokeWidth = dp(if (value) 2 else 1).coerceAtLeast(1)
        }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        isClickable = true
        isFocusable = true
        minimumHeight = dp(100)
        val selectable = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        background = selectable.getDrawable(0)
        selectable.recycle()
        previewCard.addView(image, LayoutParams(dp(60), dp(60)))
        addView(previewCard, LayoutParams(dp(60), dp(60)))
        // Two lines at any font size: 36 dp is their height at the default size.
        label.minHeight = dp(36)
        addView(label, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    /** 80 dp, or as wide as the label's longest word needs at a large font, so no name breaks inside a word. */
    override val tileWidth: Int
        get() = maxOf(
            dp(80),
            label.text.split(' ').maxOf { label.paint.measureText(it) }.toInt() + dp(8)
        )

    /** In a tile of [width] the name gets smaller rather than breaking inside a word. */
    fun fitName(width: Int) {
        val longest = label.text.split(' ').maxOf { label.paint.measureText(it) }
        if (longest > width) label.setTextSize(TypedValue.COMPLEX_UNIT_PX, label.textSize * (width - 1) / longest)
    }

    override fun bind(text: CharSequence, bitmap: Bitmap?, placeholder: Drawable?) {
        label.text = text
        image.setImageBitmap(bitmap)
        if (bitmap == null) image.setImageDrawable(placeholder)
        image.imageTintList = if (bitmap == null && placeholder != null) {
            ColorStateList.valueOf(selectedColor)
        } else null
        contentDescription = text
    }

    override fun setPicture(bitmap: Bitmap) {
        image.setImageBitmap(bitmap)
        image.imageTintList = null
    }

    override fun onInitializeAccessibilityNodeInfo(info: android.view.accessibility.AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
        info.isSelected = lookSelected
    }

    private fun dp(value: Int) = (value * density).toInt()
}

/** Scrolls what does not fit and is never taller than what it holds, so in a column the next thing stands right under it. */
internal class FittingScrollView(context: Context) : ScrollView(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = super.onMeasure(
        widthMeasureSpec,
        if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY) heightMeasureSpec
        else MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(heightMeasureSpec), MeasureSpec.AT_MOST)
    )
}

class HslColorSwatchView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    var swatchColor = Color.WHITE
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    /** Of the dot, in dp; the ring stands 3 dp outside it. */
    var dotRadius = 20f
    var selectedColor = context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)

    init {
        isClickable = true
        isFocusable = true
        val attributes = context.obtainStyledAttributes(
            intArrayOf(android.R.attr.selectableItemBackgroundBorderless)
        )
        background = attributes.getDrawable(0)
        attributes.recycle()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val centerX = width / 2f
        val centerY = height / 2f
        paint.style = Paint.Style.FILL
        paint.color = swatchColor
        canvas.drawCircle(centerX, centerY, dotRadius * density, paint)
        if (isSelected) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2 * density
            paint.color = selectedColor
            canvas.drawCircle(centerX, centerY, (dotRadius + 3) * density, paint)
        }
    }

    override fun onInitializeAccessibilityNodeInfo(info: android.view.accessibility.AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
        info.isSelected = isSelected
    }
}

class CropOverlayView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var crop = NormalizedCrop(0f, 0f, 1f, 1f)
        set(value) {
            field = value
            invalidate()
            updateSystemGestureExclusion()
        }
    var onCropChanged: ((NormalizedCrop, Boolean) -> Unit)? = null

    /** Where the picture is actually drawn inside the preview. Empty means the whole view. */
    var imageBounds = RectF()
        set(value) {
            field = RectF(value)
            invalidate()
            updateSystemGestureExclusion()
        }

    /** Locked width-over-height in image pixels; null means free. */
    var lockedAspect: Float? = null

    private val density = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 1.5f * density }
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66ffffff; style = Paint.Style.STROKE; strokeWidth = density }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 4 * density; strokeCap = Paint.Cap.ROUND
    }
    private val shade = Paint().apply { color = 0x99000000.toInt() }
    /** New design: only the picture darkens around the frame, and the thirds show while a corner is moved. */
    var studio = false
    private var active = -1
    val isDragging: Boolean get() = active >= 0
    private val touchTarget = 24 * density
    private val handleLength = 22 * density
    private val panStart = PointF()
    private val cropAtDown = NormalizedCrop(0f, 0f, 1f, 1f)
    private val exclusion = mutableListOf<android.graphics.Rect>()
    private val accessibility = CropAccessibility()

    init {
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            systemGestureExclusionRects = exclusion
        }
    }

    /** Last rects passed to the system for tests; empty when the tool is closed. */
    val systemGestureExclusionRectsForTest: List<android.graphics.Rect> get() = exclusion.toList()

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility != VISIBLE) clearSystemGestureExclusion()
    }

    fun clearSystemGestureExclusion() {
        if (exclusion.isEmpty()) return
        exclusion.clear()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            systemGestureExclusionRects = exclusion
        }
    }

    /** The crop frame in this view's coordinates. */
    fun frameRect(): RectF = rect()

    fun hitsCrop(x: Float, y: Float): Boolean = rect().contains(x, y)

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = accessibility

    override fun onDraw(canvas: Canvas) {
        val r = rect()
        val all = if (studio) bounds() else RectF(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRect(all.left, all.top, all.right, r.top, shade); canvas.drawRect(all.left, r.bottom, all.right, all.bottom, shade)
        canvas.drawRect(all.left, r.top, r.left, r.bottom, shade); canvas.drawRect(r.right, r.top, all.right, r.bottom, shade)
        canvas.drawRect(r, line)
        val thirdX = r.width() / 3; val thirdY = r.height() / 3
        if (!studio || isDragging) for (i in 1..2) { canvas.drawLine(r.left + thirdX * i, r.top, r.left + thirdX * i, r.bottom, grid); canvas.drawLine(r.left, r.top + thirdY * i, r.right, r.top + thirdY * i, grid) }
        val arm = min(handleLength, min(r.width(), r.height()) / 3f)
        val inset = handlePaint.strokeWidth / 2
        corners(r).forEachIndexed { index, (x, y) ->
            val towardsRight = if (index == 0 || index == 3) 1f else -1f
            val towardsBottom = if (index <= 1) 1f else -1f
            val cornerX = x + towardsRight * inset
            val cornerY = y + towardsBottom * inset
            canvas.drawLine(cornerX, cornerY, cornerX + towardsRight * arm, cornerY, handlePaint)
            canvas.drawLine(cornerX, cornerY, cornerX, cornerY + towardsBottom * arm, handlePaint)
        }
        val edgeArm = min(arm, touchTarget)
        edges(r).forEachIndexed { index, point ->
            when (index) {
                0, 2 -> canvas.drawLine(point.x - edgeArm / 2, point.y, point.x + edgeArm / 2, point.y, handlePaint)
                else -> canvas.drawLine(point.x, point.y - edgeArm / 2, point.x, point.y + edgeArm / 2, handlePaint)
            }
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        updateSystemGestureExclusion()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val bounds = bounds()
        val aspect = cropAspect()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val frame = rect()
                active = pickHandle(event.x, event.y, frame)
                if (active == NO_HANDLE && frame.contains(event.x, event.y)) active = DRAG_MOVE
                if (active < 0) return false
                cropAtDown = crop
                panStart.set(event.x, event.y)
                parent.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (active < 0) return false
                val x = cropFractionForPosition(event.x, bounds.left, bounds.width())
                val y = cropFractionForPosition(event.y, bounds.top, bounds.height())
                crop = when {
                    active in 0..3 -> moveCropCorner(crop, active, x, y, aspect)
                    active in 4..7 -> moveCropEdge(crop, active - 4, x, y, aspect)
                    else -> {
                        val dx = (event.x - panStart.x) / bounds.width()
                        val dy = (event.y - panStart.y) / bounds.height()
                        moveCropFrame(cropAtDown, dx, dy)
                    }
                }
                onCropChanged?.invoke(crop, false)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (active >= 0) onCropChanged?.invoke(crop, true)
                active = -1
                invalidate()
                return true
            }
        }
        return false
    }

    private fun pickHandle(x: Float, y: Float, frame: RectF): Int {
        corners(frame).forEachIndexed { index, (cx, cy) ->
            if (kotlin.math.hypot(x - cx, y - cy) <= touchTarget) return index
        }
        if (nearEdge(x, y, frame, 0)) return 4
        if (nearEdge(x, y, frame, 1)) return 5
        if (nearEdge(x, y, frame, 2)) return 6
        if (nearEdge(x, y, frame, 3)) return 7
        return NO_HANDLE
    }

    private fun nearEdge(x: Float, y: Float, frame: RectF, edge: Int): Boolean {
        val thickness = touchTarget
        return when (edge) {
            0 -> y in frame.top - thickness..frame.top + thickness && x in frame.left..frame.right
            1 -> x in frame.right - thickness..frame.right + thickness && y in frame.top..frame.bottom
            2 -> y in frame.bottom - thickness..frame.bottom + thickness && x in frame.left..frame.right
            else -> x in frame.left - thickness..frame.left + thickness && y in frame.top..frame.bottom
        }
    }

    private fun cropAspect(): Float? {
        val locked = lockedAspect ?: return null
        val b = bounds()
        return normalizedCropAspect(locked, b.width(), b.height())
    }

    private fun updateSystemGestureExclusion() {
        if (visibility != VISIBLE || width == 0) {
            clearSystemGestureExclusion()
            return
        }
        exclusion.clear()
        exclusion += cropGestureExclusionRects(rect(), width, height, density)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            systemGestureExclusionRects = exclusion
        }
    }

    private fun corners(r: RectF) = listOf(r.left to r.top, r.right to r.top, r.right to r.bottom, r.left to r.bottom)

    private fun edges(r: RectF) = listOf(
        PointF((r.left + r.right) / 2, r.top),
        PointF(r.right, (r.top + r.bottom) / 2),
        PointF((r.left + r.right) / 2, r.bottom),
        PointF(r.left, (r.top + r.bottom) / 2)
    )

    private fun bounds() =
        if (imageBounds.isEmpty) RectF(0f, 0f, width.toFloat(), height.toFloat()) else imageBounds

    private fun rect(): RectF {
        val b = bounds()
        return RectF(
            b.left + crop.left * b.width(), b.top + crop.top * b.height(),
            b.left + crop.right * b.width(), b.top + crop.bottom * b.height()
        )
    }

    private inner class CropAccessibility : AccessibilityNodeProvider() {
        override fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfo? {
            if (virtualViewId !in 0 until HANDLE_COUNT) return null
            val info = AccessibilityNodeInfo.obtain()
            info.setSource(this@CropOverlayView, virtualViewId)
            info.className = android.widget.SeekBar::class.java.name
            info.contentDescription = handleLabel(virtualViewId)
            info.isFocusable = true
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
            val bounds = handleBounds(virtualViewId)
            info.setBoundsInParent(android.graphics.Rect(
                bounds.left.toInt(), bounds.top.toInt(), bounds.right.toInt(), bounds.bottom.toInt()
            ))
            return info
        }

        override fun performAction(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
            if (virtualViewId !in 0 until HANDLE_COUNT) return false
            if (action != AccessibilityNodeInfo.ACTION_SCROLL_FORWARD &&
                action != AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            ) return false
            val step = if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) ACCESSIBILITY_STEP else -ACCESSIBILITY_STEP
            val aspect = cropAspect()
            crop = nudgeCropHandle(crop, virtualViewId, step, aspect)
            onCropChanged?.invoke(crop, true)
            invalidate()
            return true
        }
    }

    private fun handleLabel(id: Int) = context.getString(
        when (id) {
            0 -> R.string.image_editor_crop_corner_top_left
            1 -> R.string.image_editor_crop_corner_top_right
            2 -> R.string.image_editor_crop_corner_bottom_right
            3 -> R.string.image_editor_crop_corner_bottom_left
            4 -> R.string.image_editor_crop_edge_top
            5 -> R.string.image_editor_crop_edge_right
            6 -> R.string.image_editor_crop_edge_bottom
            7 -> R.string.image_editor_crop_edge_left
            else -> R.string.image_editor_crop_move
        }
    )

    private fun handleBounds(id: Int): RectF {
        val frame = rect()
        val size = touchTarget * 2
        return when (id) {
            in 0..3 -> {
                val (x, y) = corners(frame)[id]
                RectF(x - touchTarget, y - touchTarget, x + touchTarget, y + touchTarget)
            }
            4 -> RectF(frame.left, frame.top - touchTarget, frame.right, frame.top + touchTarget)
            5 -> RectF(frame.right - touchTarget, frame.top, frame.right + touchTarget, frame.bottom)
            6 -> RectF(frame.left, frame.bottom - touchTarget, frame.right, frame.bottom + touchTarget)
            7 -> RectF(frame.left - touchTarget, frame.top, frame.left + touchTarget, frame.bottom)
            else -> RectF(
                frame.centerX() - size / 2, frame.centerY() - size / 2,
                frame.centerX() + size / 2, frame.centerY() + size / 2
            )
        }
    }

    private companion object {
        const val NO_HANDLE = -1
        const val DRAG_MOVE = 8
        const val HANDLE_COUNT = 9
        const val ACCESSIBILITY_STEP = 0.02f
    }
}

/** Rects along handles that touch the screen edge so back gestures do not steal crop drags (API 29+). */
internal fun cropGestureExclusionRects(
    frame: RectF, viewWidth: Int, viewHeight: Int, density: Float
): List<android.graphics.Rect> {
    val edgeLimit = (200 * density).toInt()
    val pad = (24 * density).toInt().coerceAtLeast(1)
    val edgeSpan = (48 * density).toInt().coerceAtLeast(1)
    val corners = listOf(
        PointF(frame.left, frame.top),
        PointF(frame.right, frame.top),
        PointF(frame.right, frame.bottom),
        PointF(frame.left, frame.bottom)
    )
    val edges = listOf(
        PointF((frame.left + frame.right) / 2, frame.top),
        PointF(frame.right, (frame.top + frame.bottom) / 2),
        PointF((frame.left + frame.right) / 2, frame.bottom),
        PointF(frame.left, (frame.top + frame.bottom) / 2)
    )
    fun nearLeft(x: Float) = x <= pad * 2
    fun nearRight(x: Float) = x >= viewWidth - pad * 2
    fun rectAround(x: Float, y: Float) = android.graphics.Rect(
        (x - edgeSpan).toInt().coerceAtLeast(0),
        (y - edgeSpan).toInt().coerceAtLeast(0),
        (x + edgeSpan).toInt().coerceAtMost(viewWidth),
        (y + edgeSpan).toInt().coerceAtMost(viewHeight)
    )
    val out = mutableListOf<android.graphics.Rect>()
    var leftBudget = edgeLimit
    var rightBudget = edgeLimit
    for (index in listOf(0, 3, 2, 1)) {
        val p = corners[index]
        if (nearLeft(p.x) && leftBudget > 0) {
            val r = rectAround(p.x, p.y)
            out += r
            leftBudget -= r.width()
        }
        if (nearRight(p.x) && rightBudget > 0) {
            val r = rectAround(p.x, p.y)
            out += r
            rightBudget -= r.width()
        }
    }
    if (nearLeft(frame.left) && leftBudget > 0) {
        val p = edges[3]
        val r = rectAround(p.x, p.y)
        out += r
    }
    if (nearRight(frame.right) && rightBudget > 0) {
        val p = edges[1]
        out += rectAround(p.x, p.y)
    }
    return out
}

internal fun nudgeCropHandle(crop: NormalizedCrop, handle: Int, step: Float, aspect: Float?): NormalizedCrop =
    when (handle) {
        0 -> moveCropCorner(crop, 0, crop.left - step, crop.top - step, aspect)
        1 -> moveCropCorner(crop, 1, crop.right + step, crop.top - step, aspect)
        2 -> moveCropCorner(crop, 2, crop.right + step, crop.bottom + step, aspect)
        3 -> moveCropCorner(crop, 3, crop.left - step, crop.bottom + step, aspect)
        4 -> moveCropEdge(crop, 0, crop.left, crop.top - step, aspect)
        5 -> moveCropEdge(crop, 1, crop.right + step, crop.top, aspect)
        6 -> moveCropEdge(crop, 2, crop.left, crop.bottom + step, aspect)
        7 -> moveCropEdge(crop, 3, crop.left - step, crop.top, aspect)
        else -> moveCropFrame(crop, step, 0f)
    }

/** Mask editor aligned to the actual displayed picture, including its letterbox. */
class LocalMaskOverlayView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    var mask: Mask? = null; set(value) { field = value; invalidate() }
    var imageBounds = RectF(); set(value) { field = RectF(value); invalidate() }
    var showMask = true; set(value) { field = value; invalidate() }
    /** What the affected part is veiled in. */
    var tint = MASK_COLOR; set(value) { field = value; invalidate() }
    /** New design: lines across a gradient show its full side (solid) and where it ends (dashed), on a darker halo. */
    var studio = false
        set(value) {
            field = value
            haloPaint.strokeWidth = (if (value) 4.5f else 3.5f) * density
            haloPaint.color = if (value) 0x99000000.toInt() else 0x66000000
        }
    var brushSize = .15f
    var brushSoftness = .5f
    var brushErase = false
    /** Maximum points allowed in this mask after accounting for every other brush mask in the recipe. */
    var brushPointBudget = MAX_BRUSH_POINTS_TOTAL
    var maximumBrushStrokes = MAX_BRUSH_STROKES
    var onBrushPointBudgetReached: (() -> Unit)? = null
    var onBrushStrokeLimitReached: (() -> Unit)? = null
    var onMaskChanged: ((Mask, Boolean) -> Unit)? = null
    var onPanZoom: ((scale: Float, focusX: Float, focusY: Float, dx: Float, dy: Float) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = tint; style = Paint.Style.FILL; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 2f * density
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.FILL
    }
    private val workingPoints = mutableListOf<MaskPoint>()
    private var activeHandle = -1
    private var handleStarted = false
    private var down = PointF()
    private var multiTouch = false
    private var previousSpan = 0f
    private var previousFocus = PointF()
    private var brushBlocked = false
    private var budgetHintShown = false
    private val touchSlop = 10f * density
    private val handleRadius = 7f * density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bounds = bounds()
        val current = mask ?: return
        if (showMask || current is BrushMask && workingPoints.isNotEmpty()) {
            canvas.save()
            canvas.clipRect(bounds)
            when (current) {
                is LinearGradientMask -> drawLinearMask(canvas, current, bounds)
                is RadialGradientMask -> drawRadialMask(canvas, current, bounds)
                is BrushMask -> drawBrushMask(canvas, if (showMask) current else BrushMask(), bounds)
                WholePictureMask -> Unit
            }
            canvas.restore()
        }
        when (current) {
            is LinearGradientMask -> drawLineHandles(canvas, current, bounds)
            is RadialGradientMask -> drawRadialHandles(canvas, current, bounds)
            is BrushMask, WholePictureMask -> Unit
        }
    }

    private fun drawLinearMask(canvas: Canvas, value: LinearGradientMask, bounds: RectF) {
        val start = point(value.start, bounds); val end = point(value.end, bounds)
        overlayPaint.shader = android.graphics.LinearGradient(
            start.x, start.y, end.x, end.y, if (value.invert) Color.TRANSPARENT else tint,
            if (value.invert) tint else Color.TRANSPARENT, Shader.TileMode.CLAMP
        )
        canvas.drawRect(bounds, overlayPaint)
        overlayPaint.shader = null
    }

    private fun drawRadialMask(canvas: Canvas, value: RadialGradientMask, bounds: RectF) {
        val center = point(value.center, bounds)
        val radiusX = value.radiusX * bounds.width()
        val radiusY = value.radiusY * bounds.height()
        canvas.save()
        canvas.rotate(value.rotationDegrees, center.x, center.y)
        canvas.scale(1f, radiusY / radiusX, center.x, center.y)
        val inner = (1f - value.feather).coerceIn(0f, 1f)
        val colors = if (value.invert) intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, tint)
            else intArrayOf(tint, tint, Color.TRANSPARENT)
        overlayPaint.shader = android.graphics.RadialGradient(
            center.x, center.y, radiusX.coerceAtLeast(1f), colors,
            floatArrayOf(0f, inner.coerceIn(.0001f, .9999f), 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(bounds, overlayPaint)
        overlayPaint.shader = null
        canvas.restore()
    }

    private fun drawBrushMask(canvas: Canvas, value: BrushMask, bounds: RectF) {
        val layer = canvas.saveLayer(bounds, null)
        val strokes = workingStroke()?.let { value.strokes + it } ?: value.strokes
        strokes.forEach { stroke ->
            val radius = stroke.size * min(bounds.width(), bounds.height()) / 2f
            val blur = radius * stroke.softness / 2f
            overlayPaint.maskFilter = blur.takeIf { it > 0f }?.let {
                android.graphics.BlurMaskFilter(it, android.graphics.BlurMaskFilter.Blur.NORMAL)
            }
            overlayPaint.strokeWidth = (radius - blur) * 2f
            overlayPaint.style = Paint.Style.STROKE
            overlayPaint.color = if (stroke.erase) Color.TRANSPARENT else tint
            overlayPaint.xfermode = if (stroke.erase) {
                android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.CLEAR)
            } else null
            val path = Path()
            stroke.points.forEachIndexed { index, maskPoint ->
                val p = point(maskPoint, bounds)
                if (index == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
            canvas.drawPath(path, overlayPaint)
            if (stroke.points.size == 1) {
                overlayPaint.style = Paint.Style.FILL
                val p = point(stroke.points[0], bounds)
                canvas.drawCircle(p.x, p.y, radius - blur, overlayPaint)
            }
        }
        overlayPaint.xfermode = null; overlayPaint.maskFilter = null
        overlayPaint.style = Paint.Style.FILL; overlayPaint.color = tint
        canvas.restoreToCount(layer)
    }

    private fun drawLineHandles(canvas: Canvas, value: LinearGradientMask, bounds: RectF) {
        val first = point(value.start, bounds); val second = point(value.end, bounds)
        if (studio) {
            val length = hypot(second.x - first.x, second.y - first.y).coerceAtLeast(1f)
            val reach = maxOf(bounds.width(), bounds.height()) * 2
            val acrossX = -(second.y - first.y) / length * reach
            val acrossY = (second.x - first.x) / length * reach
            canvas.save()
            canvas.clipRect(bounds)
            for ((at, paint) in listOf(first to outlinePaint, second to dashedOutlinePaint)) {
                canvas.drawLine(at.x - acrossX, at.y - acrossY, at.x + acrossX, at.y + acrossY, haloPaint)
                canvas.drawLine(at.x - acrossX, at.y - acrossY, at.x + acrossX, at.y + acrossY, paint)
            }
            canvas.restore()
        }
        canvas.drawLine(first.x, first.y, second.x, second.y, linePaint)
        drawHandle(canvas, first); drawHandle(canvas, second)
    }

    private fun drawRadialHandles(canvas: Canvas, value: RadialGradientMask, bounds: RectF) {
        val center = point(value.center, bounds)
        val radians = Math.toRadians(value.rotationDegrees.toDouble())
        val x = PointF(
            center.x + cos(radians).toFloat() * value.radiusX * bounds.width(),
            center.y + sin(radians).toFloat() * value.radiusX * bounds.width()
        )
        val y = PointF(
            center.x - sin(radians).toFloat() * value.radiusY * bounds.height(),
            center.y + cos(radians).toFloat() * value.radiusY * bounds.height()
        )
        // The ellipse shows where the area ends, a dashed inner one where the full effect starts; a dark halo under
        // each keeps the outline visible on bright skies and façades.
        val radiusX = value.radiusX * bounds.width()
        val radiusY = value.radiusY * bounds.height()
        val inner = (1f - value.feather).coerceIn(0f, 1f)
        canvas.save()
        canvas.rotate(value.rotationDegrees, center.x, center.y)
        val outer = RectF(center.x - radiusX, center.y - radiusY, center.x + radiusX, center.y + radiusY)
        canvas.drawOval(outer, haloPaint)
        canvas.drawOval(outer, outlinePaint)
        if (inner in .05f..0.95f) {
            val core = RectF(center.x - radiusX * inner, center.y - radiusY * inner,
                center.x + radiusX * inner, center.y + radiusY * inner)
            canvas.drawOval(core, haloPaint)
            canvas.drawOval(core, dashedOutlinePaint)
        }
        canvas.restore()
        canvas.drawLine(center.x, center.y, x.x, x.y, linePaint)
        canvas.drawLine(center.x, center.y, y.x, y.y, linePaint)
        drawHandle(canvas, center); drawHandle(canvas, x); drawHandle(canvas, y)
    }

    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 1.5f * density; color = Color.WHITE
    }
    private val dashedOutlinePaint = Paint(outlinePaint).apply {
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(6f * density, 4f * density), 0f)
    }
    private val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 3.5f * density; color = 0x66000000
    }

    private fun drawHandle(canvas: Canvas, point: PointF) {
        canvas.drawCircle(point.x, point.y, handleRadius + 2f * density, linePaint)
        canvas.drawCircle(point.x, point.y, handleRadius, handlePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val current = mask ?: return false
        val bounds = bounds()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                multiTouch = false; down = PointF(event.x, event.y)
                handleStarted = false
                if (!bounds.contains(event.x, event.y)) return false
                if (current is BrushMask) {
                    if (current.strokes.size >= maximumBrushStrokes) {
                        // Or moving on would paint one too many, and the picture's edits could not be read any more.
                        brushBlocked = true
                        workingPoints.clear()
                        onBrushStrokeLimitReached?.invoke()
                        return true
                    }
                    brushBlocked = current.pointCount() >= brushPointBudget
                    budgetHintShown = false
                    if (brushBlocked) {
                        showBrushBudgetHint()
                        return true
                    }
                    workingPoints.clear(); workingPoints += fraction(event.x, event.y, bounds)
                } else activeHandle = nearestHandle(event.x, event.y, current, bounds)
                parent.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                multiTouch = true; workingPoints.clear(); activeHandle = -1
                previousSpan = pointerSpan(event)
                previousFocus = pointerFocus(event)
                parent.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2 && multiTouch) {
                    val focus = pointerFocus(event)
                    val span = pointerSpan(event)
                    val scale = if (previousSpan > 0f) span / previousSpan else 1f
                    onPanZoom?.invoke(scale.coerceIn(.8f, 1.25f), focus.x, focus.y,
                        focus.x - previousFocus.x, focus.y - previousFocus.y)
                    previousSpan = span; previousFocus = focus
                    return true
                }
                if (event.pointerCount != 1 || multiTouch) return true
                if (current is BrushMask) {
                    if (brushBlocked) return true
                    val next = fraction(event.x, event.y, bounds)
                    val mayAdd = current.pointCount() + workingPoints.size < brushPointBudget &&
                        workingPoints.size < MAX_BRUSH_POINTS
                    if (!mayAdd) {
                        showBrushBudgetHint()
                    } else if (workingPoints.lastOrNull()?.let { previous ->
                            brushPointDistance(previous, next, bounds.width(), bounds.height()) >=
                                MIN_BRUSH_POINT_DISTANCE
                        } != false) {
                        workingPoints += next
                    }
                    invalidate(); return true
                }
                if (activeHandle < 0) return true
                // A handle follows the finger at once. It used to wait for a quarter of a second, and a drag that began
                // earlier did nothing at all: nobody holds still before pulling.
                if (!handleStarted && hypot(event.x - down.x, event.y - down.y) < touchSlop) return true
                if (!handleStarted) {
                    handleStarted = true
                    performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                }
                val updated = moveHandle(current, activeHandle, fraction(event.x, event.y, bounds), bounds)
                mask = updated; onMaskChanged?.invoke(updated, false); return true
            }
            MotionEvent.ACTION_UP -> {
                if (!multiTouch && current is BrushMask && workingPoints.isNotEmpty()) {
                    val updated = current.copy(strokes = current.strokes + requireNotNull(workingStroke()))
                    workingPoints.clear(); mask = updated; onMaskChanged?.invoke(updated, true)
                } else if (!multiTouch && activeHandle >= 0 && mask != null) {
                    onMaskChanged?.invoke(mask!!, true)
                }
                activeHandle = -1; workingPoints.clear(); invalidate(); return true
            }
            MotionEvent.ACTION_CANCEL -> {
                activeHandle = -1; workingPoints.clear(); invalidate(); return true
            }
        }
        return false
    }

    private fun nearestHandle(x: Float, y: Float, value: Mask, bounds: RectF): Int {
        val handles = when (value) {
            is LinearGradientMask -> listOf(point(value.start, bounds), point(value.end, bounds))
            is RadialGradientMask -> {
                val center = point(value.center, bounds)
                val radians = Math.toRadians(value.rotationDegrees.toDouble())
                listOf(center, PointF(center.x + cos(radians).toFloat() * value.radiusX * bounds.width(), center.y + sin(radians).toFloat() * value.radiusX * bounds.width()),
                    PointF(center.x - sin(radians).toFloat() * value.radiusY * bounds.height(), center.y + cos(radians).toFloat() * value.radiusY * bounds.height()))
            }
            is BrushMask, WholePictureMask -> emptyList()
        }
        return handles.indices.minByOrNull { hypot(x - handles[it].x, y - handles[it].y) }
            ?.takeIf { hypot(x - handles[it].x, y - handles[it].y) <= 32f * density } ?: -1
    }

    private fun moveHandle(value: Mask, handle: Int, point: MaskPoint, bounds: RectF): Mask = when (value) {
        is LinearGradientMask -> {
            val updated = if (handle == 0) value.copy(start = point) else value.copy(end = point)
            updated.takeIf { it.start != it.end } ?: value
        }
        is RadialGradientMask -> if (handle == 0) value.copy(center = point) else {
            val center = this.point(value.center, bounds)
            val target = this.point(point, bounds)
            val dx = target.x - center.x; val dy = target.y - center.y
            if (handle == 1) value.copy(
                radiusX = (hypot(dx, dy) / bounds.width()).coerceIn(.01f, 1f),
                rotationDegrees = Math.toDegrees(kotlin.math.atan2(dy, dx).toDouble()).toFloat()
            ) else value.copy(radiusY = (hypot(dx, dy) / bounds.height()).coerceIn(.01f, 1f))
        }
        is BrushMask, WholePictureMask -> value
    }

    private fun workingStroke(): BrushStroke? = workingPoints.takeIf { it.isNotEmpty() }?.let {
        BrushStroke(it.toList(), brushSize, brushSoftness, brushErase)
    }
    private fun showBrushBudgetHint() {
        if (!budgetHintShown) {
            budgetHintShown = true
            onBrushPointBudgetReached?.invoke()
        }
    }
    private fun bounds() = if (imageBounds.isEmpty) RectF(0f, 0f, width.toFloat(), height.toFloat()) else imageBounds
    private fun point(value: MaskPoint, bounds: RectF) = PointF(bounds.left + value.x * bounds.width(), bounds.top + value.y * bounds.height())
    private fun fraction(x: Float, y: Float, bounds: RectF) = MaskPoint(
        ((x - bounds.left) / bounds.width()).coerceIn(0f, 1f),
        ((y - bounds.top) / bounds.height()).coerceIn(0f, 1f)
    )
    private fun pointerFocus(event: MotionEvent) = PointF(
        (event.getX(0) + event.getX(1)) / 2f, (event.getY(0) + event.getY(1)) / 2f
    )
    private fun pointerSpan(event: MotionEvent) = hypot(
        event.getX(0) - event.getX(1), event.getY(0) - event.getY(1)
    )

    private companion object { const val MASK_COLOR = 0x66ff0000 }
}

class CurveEditorView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var points: List<CurvePoint> = IDENTITY_CURVE; set(value) { field = value; invalidate() }
    var onPointsChanged: ((List<CurvePoint>, Boolean) -> Unit)? = null
    var curveColor: Int = Color.WHITE; set(value) { field = value; invalidate() }

    /** The colour the grid, the frame and the identity diagonal are drawn from, at low alpha. */
    var lineColor: Int = Color.WHITE; set(value) { field = value; invalidate() }

    /** New design: the plot is as wide as its panel, the tones of the picture stand in it and shades of grey at its axes. */
    var studio = false
    var histogram: Histogram? = null
        set(value) {
            if (field === value) return
            field = value
            tones.reset()
            invalidate()
        }
    private val tones = Path()
    private val tonePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1FFFFFFF }
    private val axis = Paint(Paint.ANTI_ALIAS_FLAG)

    private val density = resources.displayMetrics.density
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = density }
    private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = density }
    private val identity = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = density }
    private val curve = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * density; strokeCap = Paint.Cap.ROUND }
    private val point = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var active = -1
    private var downAt = 0L
    private var moved = false
    private var changedDuringGesture = false
    private var pointsAtDown: List<CurvePoint> = IDENTITY_CURVE
    private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private val radius get() = 20 * density
    private val plot = RectF()

    /** A square plot, as tall as it is wide and never taller than what is left above the tool bar. */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val limit = (MAXIMUM_SIDE_DP * density).toInt()
        val available = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) limit
            else min(limit, MeasureSpec.getSize(heightMeasureSpec))
        setMeasuredDimension(width, if (studio) available else min(width, available).coerceAtLeast(0))
    }

    override fun onDraw(canvas: Canvas) {
        updatePlot()
        grid.color = lineColor and 0xffffff or (0x22 shl 24)
        frame.color = lineColor and 0xffffff or (0x44 shl 24)
        identity.color = lineColor and 0xffffff or (0x33 shl 24)
        curve.color = curveColor
        point.color = curveColor
        if (studio) drawTones(canvas)
        for (i in 1..3) {
            val x = plot.left + plot.width() * i / 4f; val y = plot.top + plot.height() * i / 4f
            canvas.drawLine(x, plot.top, x, plot.bottom, grid); canvas.drawLine(plot.left, y, plot.right, y, grid)
        }
        canvas.drawRect(plot, frame)
        canvas.drawLine(plot.left, plot.bottom, plot.right, plot.top, identity)
        for (i in 0 until points.lastIndex) {
            canvas.drawLine(xOf(points[i]), yOf(points[i]), xOf(points[i + 1]), yOf(points[i + 1]), curve)
        }
        points.forEach { canvas.drawCircle(xOf(it), yOf(it), 5 * density, point) }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        updatePlot()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pointsAtDown = points
                moved = false
                changedDuringGesture = false
                downX = event.x
                downY = event.y
                active = nearest(event.x, event.y)
                if (active < 0) {
                    val added = CurvePoint(fractionX(event.x).coerceIn(.01f, .99f), fractionY(event.y))
                    insertCurvePoint(points, added)?.let {
                        points = it; active = it.indexOf(added); changedDuringGesture = true
                        onPointsChanged?.invoke(points, false)
                    }
                }
                downAt = SystemClock.uptimeMillis(); parent.requestDisallowInterceptTouchEvent(true); return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!moved && hypot(event.x - downX, event.y - downY) >= touchSlop) moved = true
                if (active <= 0 || active >= points.lastIndex) return true
                points = moveCurvePoint(points, active, fractionX(event.x), fractionY(event.y))
                changedDuringGesture = true
                onPointsChanged?.invoke(points, false); return true
            }
            MotionEvent.ACTION_UP -> {
                // A held point without movement goes; a dragged one stays, even past half a second.
                if (shouldRemoveHeldCurvePoint(active, points.size, SystemClock.uptimeMillis() - downAt, moved)) {
                    points = points.toMutableList().also { it.removeAt(active) }
                }
                if (points != pointsAtDown || changedDuringGesture) onPointsChanged?.invoke(points, true)
                active = -1; return true
            }
            MotionEvent.ACTION_CANCEL -> { active = -1; return true }
        }
        return false
    }

    private fun updatePlot() {
        if (studio) {
            val axis = 8 * density
            val left = 21 * density
            if (plot.left == left && plot.right == width - 13 * density && plot.bottom == height - left) return
            plot.set(left, 13 * density, width - 13 * density, height - left)
            tones.reset()
            acrossGradient = null
            upGradient = null
            across.set(plot.left, plot.bottom + axis / 2, plot.right, plot.bottom + axis)
            up.set(plot.left - axis, plot.top, plot.left - axis / 2, plot.bottom)
            return
        }
        val side = (min(width, height) - 2 * INSET_DP * density).coerceAtLeast(0f)
        val left = (width - side) / 2f
        val top = (height - side) / 2f
        plot.set(left, top, left + side, top + side)
    }

    private val across = RectF()
    private val up = RectF()

    private fun drawTones(canvas: Canvas) {
        val values = histogram
        if (values != null && tones.isEmpty) {
            val highest = values.luminance.max().coerceAtLeast(1)
            tones.moveTo(plot.left, plot.bottom)
            values.luminance.forEachIndexed { index, count ->
                // The root keeps one full bin from pressing all others to the ground.
                tones.lineTo(plot.left + index / 255f * plot.width(), plot.bottom - kotlin.math.sqrt(count / highest.toFloat()) * plot.height() * .8f)
            }
            tones.lineTo(plot.right, plot.bottom)
            tones.close()
        }
        canvas.drawPath(tones, tonePaint)
        axis.shader = acrossGradient ?: LinearGradient(plot.left, 0f, plot.right, 0f, Color.BLACK, curveTint, Shader.TileMode.CLAMP).also { acrossGradient = it }
        canvas.drawRoundRect(across, 2 * density, 2 * density, axis)
        axis.shader = upGradient ?: LinearGradient(0f, plot.bottom, 0f, plot.top, Color.BLACK, curveTint, Shader.TileMode.CLAMP).also { upGradient = it }
        canvas.drawRoundRect(up, 2 * density, 2 * density, axis)
    }

    private var acrossGradient: Shader? = null
    private var upGradient: Shader? = null
    /** The light end of the axes: white, or the channel's own colour. */
    var curveTint = Color.WHITE

    private fun xOf(p: CurvePoint) = plot.left + p.x * plot.width()
    private fun yOf(p: CurvePoint) = plot.bottom - p.y * plot.height()
    private fun fractionX(x: Float) = if (plot.width() <= 0f) 0f else ((x - plot.left) / plot.width()).coerceIn(0f, 1f)
    private fun fractionY(y: Float) = if (plot.height() <= 0f) 0f else ((plot.bottom - y) / plot.height()).coerceIn(0f, 1f)

    private fun nearest(x: Float, y: Float): Int = points.indices.minByOrNull { i -> abs(xOf(points[i]) - x) + abs(yOf(points[i]) - y) }?.takeIf { i -> abs(xOf(points[i]) - x) <= radius && abs(yOf(points[i]) - y) <= radius } ?: -1

    private companion object {
        const val MAXIMUM_SIDE_DP = 240
        const val INSET_DP = 8
    }
}

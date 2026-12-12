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
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.shape.ShapeAppearanceModel
import kotlin.math.abs
import kotlin.math.min
import me.zhanghai.android.files.util.getColorByAttr

/** A fixed-width Looks item whose picture, outline and label are independent of button icon tinting. */
class LookTileView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {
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

    var lookSelected: Boolean = false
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
        addView(label, LayoutParams(LayoutParams.MATCH_PARENT, dp(36)))
    }

    fun bind(text: CharSequence, bitmap: Bitmap?, placeholder: Drawable? = null) {
        label.text = text
        image.setImageBitmap(bitmap)
        if (bitmap == null) image.setImageDrawable(placeholder)
        image.imageTintList = if (bitmap == null && placeholder != null) {
            ColorStateList.valueOf(selectedColor)
        } else null
        contentDescription = text
    }

    override fun onInitializeAccessibilityNodeInfo(info: android.view.accessibility.AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
        info.isSelected = lookSelected
    }

    private fun dp(value: Int) = (value * density).toInt()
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
    private val selectedColor = context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)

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
        canvas.drawCircle(centerX, centerY, 20 * density, paint)
        if (isSelected) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2 * density
            paint.color = selectedColor
            canvas.drawCircle(centerX, centerY, 23 * density, paint)
        }
    }

    override fun onInitializeAccessibilityNodeInfo(info: android.view.accessibility.AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Button::class.java.name
        info.isSelected = isSelected
    }
}

class CropOverlayView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var crop = NormalizedCrop(0f, 0f, 1f, 1f); set(value) { field = value; invalidate() }
    var onCropChanged: ((NormalizedCrop, Boolean) -> Unit)? = null

    /** Where the picture is actually drawn inside the preview. Empty means the whole view. */
    var imageBounds = RectF(); set(value) { field = RectF(value); invalidate() }

    private val density = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 1.5f * density }
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66ffffff; style = Paint.Style.STROKE; strokeWidth = density }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 4 * density; strokeCap = Paint.Cap.ROUND
    }
    private val shade = Paint().apply { color = 0x99000000.toInt() }
    private var corner = -1
    private val touchSlack = 32 * density
    private val handleLength = 22 * density

    override fun onDraw(canvas: Canvas) {
        val r = rect()
        canvas.drawRect(0f, 0f, width.toFloat(), r.top, shade); canvas.drawRect(0f, r.bottom, width.toFloat(), height.toFloat(), shade)
        canvas.drawRect(0f, r.top, r.left, r.bottom, shade); canvas.drawRect(r.right, r.top, width.toFloat(), r.bottom, shade)
        canvas.drawRect(r, line)
        val thirdX = r.width() / 3; val thirdY = r.height() / 3
        for (i in 1..2) { canvas.drawLine(r.left + thirdX * i, r.top, r.left + thirdX * i, r.bottom, grid); canvas.drawLine(r.left, r.top + thirdY * i, r.right, r.top + thirdY * i, grid) }
        // Brackets rather than dots: they show which corner is grabbed even over a bright picture.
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
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                corner = corners(rect()).indexOfFirst { abs(event.x - it.first) <= touchSlack && abs(event.y - it.second) <= touchSlack }
                if (corner < 0) return false
                parent.requestDisallowInterceptTouchEvent(true); return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (corner < 0) return false
                val bounds = bounds()
                crop = moveCropCorner(
                    crop, corner,
                    cropFractionForPosition(event.x, bounds.left, bounds.width()),
                    cropFractionForPosition(event.y, bounds.top, bounds.height())
                )
                onCropChanged?.invoke(crop, false); return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (corner >= 0) onCropChanged?.invoke(crop, true)
                corner = -1; return true
            }
        }
        return false
    }

    private fun corners(r: RectF) = listOf(r.left to r.top, r.right to r.top, r.right to r.bottom, r.left to r.bottom)

    private fun bounds() =
        if (imageBounds.isEmpty) RectF(0f, 0f, width.toFloat(), height.toFloat()) else imageBounds

    private fun rect(): RectF {
        val b = bounds()
        return RectF(
            b.left + crop.left * b.width(), b.top + crop.top * b.height(),
            b.left + crop.right * b.width(), b.top + crop.bottom * b.height()
        )
    }
}

class CurveEditorView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var points: List<CurvePoint> = IDENTITY_CURVE; set(value) { field = value; invalidate() }
    var onPointsChanged: ((List<CurvePoint>, Boolean) -> Unit)? = null
    var curveColor: Int = Color.WHITE; set(value) { field = value; invalidate() }

    /** The colour the grid, the frame and the identity diagonal are drawn from, at low alpha. */
    var lineColor: Int = Color.WHITE; set(value) { field = value; invalidate() }

    private val density = resources.displayMetrics.density
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = density }
    private val frame = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = density }
    private val identity = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = density }
    private val curve = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * density; strokeCap = Paint.Cap.ROUND }
    private val point = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private var active = -1
    private var downAt = 0L
    private val radius get() = 20 * density
    private val plot = RectF()

    /** A square plot, as tall as it is wide and never taller than what is left above the tool bar. */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val limit = (MAXIMUM_SIDE_DP * density).toInt()
        val available = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) limit
            else min(limit, MeasureSpec.getSize(heightMeasureSpec))
        setMeasuredDimension(width, min(width, available).coerceAtLeast(0))
    }

    override fun onDraw(canvas: Canvas) {
        updatePlot()
        grid.color = lineColor and 0xffffff or (0x22 shl 24)
        frame.color = lineColor and 0xffffff or (0x44 shl 24)
        identity.color = lineColor and 0xffffff or (0x33 shl 24)
        curve.color = curveColor
        point.color = curveColor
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
                active = nearest(event.x, event.y)
                if (active < 0) {
                    val added = CurvePoint(fractionX(event.x).coerceIn(.01f, .99f), fractionY(event.y))
                    val candidate = (points + added).sortedBy { it.x }
                    if (candidate.zipWithNext().all { it.first.y <= it.second.y }) { points = candidate; active = points.indexOf(added); onPointsChanged?.invoke(points, false) }
                }
                downAt = SystemClock.uptimeMillis(); parent.requestDisallowInterceptTouchEvent(true); return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (active <= 0 || active >= points.lastIndex) return true
                val list = points.toMutableList()
                val before = list[active - 1]; val after = list[active + 1]
                list[active] = CurvePoint(fractionX(event.x).coerceIn(before.x + .01f, after.x - .01f), fractionY(event.y).coerceIn(before.y, after.y))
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

    private fun updatePlot() {
        val side = (min(width, height) - 2 * INSET_DP * density).coerceAtLeast(0f)
        val left = (width - side) / 2f
        val top = (height - side) / 2f
        plot.set(left, top, left + side, top + side)
    }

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

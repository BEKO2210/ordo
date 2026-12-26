/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import android.view.animation.PathInterpolator
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension

/**
 * The colours of the tools in Ordo's own apps (picture editor, music, video, pictures) in the new design: each tool keeps
 * its colour everywhere. With a [ColourWorld] they come from that world.
 */
enum class StudioTone(@ColorInt private val light: Int, @ColorInt private val deep: Int, private val step: Int) {
    VIOLET(0xFFC084FC.toInt(), 0xFF7C3AED.toInt(), 0),
    BLUE(0xFF60A5FA.toInt(), 0xFF2563EB.toInt(), 1),
    CYAN(0xFF67E8F9.toInt(), 0xFF0E7490.toInt(), 2),
    GREEN(0xFF6EE7B7.toInt(), 0xFF0B7A4B.toInt(), 3),
    GOLD(0xFFFCD34D.toInt(), 0xFFB45309.toInt(), 4),
    ORANGE(0xFFFDBA74.toInt(), 0xFFC2410C.toInt(), 3),
    RED(0xFFFDA4AF.toInt(), 0xFFBE123C.toInt(), 1),
    PINK(0xFFF9A8D4.toInt(), 0xFFBE185D.toInt(), 0);

    fun tone(world: ColourWorld? = ColourWorld.current): KindTone = world?.tone(step) ?: KindTone(light, deep)
}

/** A round button face in a tool's two tones: light from above, a bright rim, and with [glow] its colour shining around it. */
class OrbDrawable(
    context: Context, private val tone: KindTone, private val icon: Drawable? = null, private val glow: Boolean = false
) : Drawable() {
    private val rimWidth = context.dpToDimension(1.2f)
    private val glowWidth = if (glow) context.dpToDimension(8f) else 0f
    private val face = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = rimWidth }
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
    private var radius = 0f

    init {
        icon?.mutate()?.setTint(onTile(tone.at(0.5f)))
    }

    override fun onBoundsChange(bounds: Rect) {
        radius = minOf(bounds.width(), bounds.height()) / 2f - glowWidth
        val top = bounds.exactCenterY() - radius
        val bottom = bounds.exactCenterY() + radius
        face.shader = LinearGradient(0f, top, 0f, bottom, tone.light, tone.deep, Shader.TileMode.CLAMP)
        rim.shader = LinearGradient(0f, top, 0f, bottom, 0x99FFFFFF.toInt(), 0x00FFFFFF, Shader.TileMode.CLAMP)
        halo.shader = if (!glow) null else RadialGradient(
            bounds.exactCenterX(), bounds.exactCenterY(), maxOf(1f, radius + glowWidth),
            intArrayOf(ColorUtils.setAlphaComponent(tone.light, 0xAA), ColorUtils.setAlphaComponent(tone.deep, 0)),
            floatArrayOf(radius / maxOf(1f, radius + glowWidth) * 0.9f, 1f), Shader.TileMode.CLAMP
        )
        val half = (radius * 0.5f).toInt()
        icon?.setBounds(bounds.centerX() - half, bounds.centerY() - half, bounds.centerX() + half, bounds.centerY() + half)
    }

    override fun draw(canvas: Canvas) {
        val x = bounds.exactCenterX()
        val y = bounds.exactCenterY()
        if (glow) canvas.drawCircle(x, y, radius + glowWidth, halo)
        canvas.drawCircle(x, y, radius, face)
        canvas.drawCircle(x, y, radius - rimWidth / 2, rim)
        icon?.draw(canvas)
    }

    override fun setAlpha(alpha: Int) {
        listOf(face, rim, halo).forEach { it.alpha = alpha }
        icon?.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * The value of one adjustment as a ring around its number. The ring starts at the top and runs clockwise for positive values,
 * the other way for negative ones; it glides to a new value. Draws only; the caller sets text size, content description and
 * click listener. The selected one is bigger, filled and glows.
 */
class RingDialView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    androidx.appcompat.widget.AppCompatTextView(context, attrs) {
    private val stroke = context.dpToDimension(3.5f)
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = stroke; color = 0x24FFFFFF }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = stroke; strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val oval = RectF()
    private var shown = 0f
    private var animator: ValueAnimator? = null

    var tone: KindTone = StudioTone.GOLD.tone()
        set(value) {
            field = value
            arc.color = value.light
            updateFill()
        }

    /** From -1 to 1. */
    var share = 0f
        set(value) {
            if (field == value) return
            field = value
            animator?.cancel()
            // A finger on the ruler sends many small steps: they follow at once, only a jump glides.
            if (!Motion.any || !isAttachedToWindow || abs(value - shown) < 0.06f) {
                shown = value
                invalidate()
                return
            }
            animator = ValueAnimator.ofFloat(shown, value).apply {
                duration = 340
                interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
                addUpdateListener { shown = it.animatedValue as Float; invalidate() }
                start()
            }
        }

    init {
        gravity = android.view.Gravity.CENTER
        setTextColor(0xFFFFFFFF.toInt())
        arc.color = tone.light
    }

    override fun setSelected(selected: Boolean) {
        super.setSelected(selected)
        updateFill()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateFill()
    }

    private fun updateFill() {
        if (width == 0) return
        fill.shader = RadialGradient(
            width / 2f, height * 0.3f, width * 0.7f, ColorUtils.setAlphaComponent(tone.deep, if (isSelected) 0xCC else 0x26),
            0x14FFFFFF, Shader.TileMode.CLAMP
        )
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val inset = stroke / 2 + 1
        val size = minOf(width, height)
        oval.set((width - size) / 2f + inset, (height - size) / 2f + inset, (width + size) / 2f - inset, (height + size) / 2f - inset)
        canvas.drawOval(oval, fill)
        canvas.drawOval(oval, track)
        if (shown != 0f) canvas.drawArc(oval, -90f, shown.coerceIn(-1f, 1f) * 360f, false, arc)
        super.onDraw(canvas)
    }

    override fun onDetachedFromWindow() {
        animator?.end()
        super.onDetachedFromWindow()
    }
}

/**
 * What lies behind a picture, a cover or a film in the new design: the picture itself, far out of focus and dark, so the screen
 * takes its colours. [picture] is drawn from a copy a few pixels wide, which costs nothing and needs no blur of the system.
 */
class PictureBackdropDrawable(picture: Bitmap) : Drawable() {
    private val small: Bitmap = Bitmap.createScaledBitmap(picture, 24, maxOf(1, 24 * picture.height / maxOf(1, picture.width)), true)
        .let { soft ->
            val out = Bitmap.createBitmap(soft.width, soft.height, Bitmap.Config.ARGB_8888)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            val canvas = Canvas(out)
            canvas.drawBitmap(soft, 0f, 0f, paint)
            // Three soft passes over a tiny picture, then the scaling to the screen blurs the rest.
            paint.alpha = 0x55
            for ((dx, dy) in listOf(1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f, 2f to 1f, -2f to -1f)) canvas.drawBitmap(soft, dx, dy, paint)
            out
        }
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint()
    private val target = RectF()

    override fun onBoundsChange(bounds: Rect) {
        val scale = maxOf(bounds.width() / small.width.toFloat(), bounds.height() / small.height.toFloat()) * 1.2f
        val w = small.width * scale
        val h = small.height * scale
        target.set(bounds.exactCenterX() - w / 2, bounds.exactCenterY() - h / 2, bounds.exactCenterX() + w / 2, bounds.exactCenterY() + h / 2)
        shade.shader = LinearGradient(
            0f, bounds.top.toFloat(), 0f, bounds.bottom.toFloat(), intArrayOf(0x73060814, 0xE0060814.toInt()), floatArrayOf(0f, 0.7f),
            Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas) {
        canvas.drawBitmap(small, null, target, paint)
        canvas.drawPaint(shade)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}

/** Presses in softly under a finger and springs back, for cards and orbs. Nothing moves with motion switched off. */
fun View.springOnTouch() {
    setOnTouchListener { view, event ->
        if (Motion.any) when (event.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.95f).scaleY(0.95f).setDuration(90).start()
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL ->
                view.animate().scaleX(1f).scaleY(1f).setDuration(340).setInterpolator(android.view.animation.OvershootInterpolator(2f)).start()
        }
        false
    }
}

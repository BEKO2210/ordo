/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.core.graphics.ColorUtils
import me.zhanghai.android.files.theme.custom.ComboCatalogue

/**
 * The cover of music that has none: rings like those of a record, each φ times smaller than the one around it, in the
 * [ColourWorld] that belongs to the title. The same title always looks the same, and white text is readable on it.
 */
class TitleCoverDrawable(title: String?, private val glyph: Drawable? = null) : Drawable() {
    private val world = checkNotNull(ColourWorld.of(numberOf(title)))
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ground = Paint(Paint.ANTI_ALIAS_FLAG)
    private val light = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        glyph?.mutate()?.setTint(0xFFFFFFFF.toInt())
    }

    override fun onBoundsChange(bounds: Rect) {
        val top = bounds.top.toFloat()
        ground.shader = LinearGradient(
            0f, top, 0f, bounds.bottom.toFloat(), world.tone(0).at(0.25f), world.tone(4).deep, Shader.TileMode.CLAMP
        )
        light.shader = RadialGradient(
            bounds.exactCenterX(), top, maxOf(1f, bounds.width() * 0.809f), 0x40FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP
        )
        val half = (minOf(bounds.width(), bounds.height()) * 0.118f).toInt()
        glyph?.setBounds(
            bounds.centerX() - half, bounds.centerY() - half, bounds.centerX() + half, bounds.centerY() + half
        )
    }

    override fun draw(canvas: Canvas) {
        val x = bounds.exactCenterX()
        val y = bounds.exactCenterY()
        canvas.save()
        canvas.clipRect(bounds)
        canvas.drawRect(bounds, ground)
        var radius = minOf(bounds.width(), bounds.height()) * 0.447f
        for (ring in 0 until RINGS) {
            val tone = world.tone(ring % ColourWorld.STEPS)
            val top = tone.at(0.3f)
            paint.shader = LinearGradient(
                0f, y - radius, 0f, y + radius, ColorUtils.setAlphaComponent(top, 0xE6), tone.deep, Shader.TileMode.CLAMP
            )
            canvas.drawCircle(x, y, radius, paint)
            radius *= 0.618f
        }
        canvas.drawRect(bounds, light)
        glyph?.draw(canvas)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        ground.alpha = alpha
        light.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        ground.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        private const val RINGS = 4

        internal fun numberOf(title: String?): Int =
            Math.floorMod(nameOf(title)?.lowercase().hashCode() * -0x61c8864f, ComboCatalogue.SIZE) + 1

        /** The player shows an untagged song by its file name, the library without the extension: one cover for both. */
        fun nameOf(title: String?): String? = title?.trim()?.replace(EXTENSION, "")

        private val EXTENSION = Regex("\\.[A-Za-z0-9]{2,4}$")
    }
}

/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home.tour

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

/**
 * Landscapes painted by code, for the places of the tour that show a photo: the app ships no pictures of its own. Mountains in
 * the haze behind each other, a low sun, a lake that mirrors them and dark firs in front.
 */
internal enum class Scenery(
    private val sky: IntArray, private val sun: Int, private val far: Int, private val near: Int, private val front: Int,
    private val sunX: Float, private val sunY: Float, private val lake: Boolean, private val seed: Int
) {
    EVENING(
        intArrayOf(0xFF2B2A6B.toInt(), 0xFFB4508F.toInt(), 0xFFFF9A5A.toInt(), 0xFFFFD79A.toInt()), 0xFFFFF1C9.toInt(),
        0xFFC77B9E.toInt(), 0xFF3B2A6B.toInt(), 0xFF120D2E.toInt(), 0.64f, 0.47f, true, 4
    ),
    MORNING(
        intArrayOf(0xFF3E8FD8.toInt(), 0xFF86C5EE.toInt(), 0xFFDDF1F5.toInt(), 0xFFFFF3D6.toInt()), 0xFFFFFFFF.toInt(),
        0xFF9CC4D8.toInt(), 0xFF2C7A5B.toInt(), 0xFF0E3B2E.toInt(), 0.28f, 0.34f, false, 11
    ),
    LAKE(
        intArrayOf(0xFF0F5C7A.toInt(), 0xFF2A9BA6.toInt(), 0xFF8FDCCB.toInt(), 0xFFE9F7DD.toInt()), 0xFFFFFFF0.toInt(),
        0xFF6DB7B7.toInt(), 0xFF12606E.toInt(), 0xFF062A36.toInt(), 0.45f, 0.44f, true, 23
    ),
    NIGHT(
        intArrayOf(0xFF070B26.toInt(), 0xFF1B1F5E.toInt(), 0xFF4B3B93.toInt(), 0xFF8E6BC4.toInt()), 0xFFF6F2FF.toInt(),
        0xFF5A4A9A.toInt(), 0xFF1C1850.toInt(), 0xFF070720.toInt(), 0.72f, 0.24f, true, 37
    );

    fun paint(width: Int, height: Int): Bitmap =
        createBitmap(maxOf(1, width), maxOf(1, height)).also { paint(Canvas(it), it.width.toFloat(), it.height.toFloat()) }

    private fun paint(canvas: Canvas, w: Float, h: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        val shore = if (lake) 0.66f * h else h
        fun vertical(from: Float, to: Float, vararg colours: Int) {
            paint.shader = LinearGradient(0f, from, 0f, to, colours, null, Shader.TileMode.CLAMP)
        }
        vertical(0f, (if (lake) 0.66f else 0.78f) * h, *sky)
        canvas.drawRect(0f, 0f, w, h, paint)
        val x = sunX * w
        val y = sunY * h
        val unit = minOf(w, h)
        paint.shader = RadialGradient(
            x, y, unit * 0.85f, intArrayOf(sun.withAlpha(0.85f), sun.withAlpha(0.28f), sun.withAlpha(0f)),
            floatArrayOf(0f, 0.28f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
        paint.color = sun
        canvas.drawCircle(x, y, unit * 0.052f, paint)
        clouds(canvas, w, h, paint)

        // Far mountains take the colour of the haze, near ones their own.
        for (layer in 0 until LAYERS) {
            val share = layer / (LAYERS - 1f)
            val colour = ColorUtils.blendARGB(far, near, share)
            val foot = if (lake) shore else h * (0.72f + 0.12f * layer)
            val height = h * (0.36f - 0.075f * layer)
            val ridge = ridge(w, foot, height, layer)
            ridge.lineTo(w, foot)
            ridge.lineTo(0f, foot)
            ridge.close()
            vertical(
                foot - height, foot, ColorUtils.blendARGB(colour, sky[2], 0.10f), colour,
                ColorUtils.blendARGB(colour, sky[3], 0.42f - 0.16f * share)
            )
            canvas.drawPath(ridge, paint)
            // The side towards the sun is lit.
            canvas.save()
            canvas.clipPath(ridge)
            paint.shader = RadialGradient(x, y + unit * 0.05f, unit * 0.62f, sun.withAlpha(0.34f - 0.09f * layer), sun.withAlpha(0f), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, paint)
            canvas.restore()
        }
        if (lake) water(canvas, w, h, shore, x, paint) else meadow(canvas, w, h, paint)
        firs(canvas, w, h, paint)
        paint.shader = null
    }

    private fun clouds(canvas: Canvas, w: Float, h: Float, paint: Paint) {
        val random = Random(seed * 3)
        repeat(7) {
            val cx = random.nextFloat() * w
            val cy = h * (0.06f + 0.30f * random.nextFloat())
            val long = w * (0.16f + 0.22f * random.nextFloat())
            canvas.save()
            canvas.translate(cx, cy)
            canvas.scale(1f, 0.10f + 0.06f * random.nextFloat())
            paint.shader = RadialGradient(0f, 0f, long, sky[3].withAlpha(0.42f), sky[3].withAlpha(0f), Shader.TileMode.CLAMP)
            canvas.drawCircle(0f, 0f, long, paint)
            canvas.restore()
        }
    }

    /** The crest line from the left to the right edge: a few octaves of noise, folded so that it gets peaks. */
    private fun ridge(w: Float, foot: Float, height: Float, layer: Int): Path {
        val path = Path()
        val steps = 220
        for (i in 0..steps) {
            val at = i / steps.toFloat()
            var sum = 0f
            var part = 0.62f
            var waves = 1.7f + layer * 0.7f
            for (octave in 0 until 5) {
                val folded = 1 - abs(2 * noise(at * waves + layer * 17.3f + octave * 5.1f) - 1)
                sum += part * (if (octave == 0) folded else folded - 0.5f)
                part *= 0.46f
                waves *= 2.15f
            }
            val y = foot - height * (0.18f + 0.95f * sum.coerceIn(0f, 1f))
            if (i == 0) path.moveTo(0f, y) else path.lineTo(at * w, y)
        }
        return path
    }

    private fun noise(x: Float): Float {
        val cell = kotlin.math.floor(x).toInt()
        val t = (x - cell).let { it * it * (3 - 2 * it) }
        return mix(value(cell), value(cell + 1), t)
    }

    private fun value(cell: Int): Float {
        var n = cell * 374761393 + seed * 668265263
        n = (n xor (n ushr 13)) * 1274126177
        return ((n xor (n ushr 16)) and 0xFFFF) / 65535f
    }

    private fun water(canvas: Canvas, w: Float, h: Float, shore: Float, sunX: Float, paint: Paint) {
        paint.shader = LinearGradient(
            0f, shore, 0f, h,
            intArrayOf(ColorUtils.blendARGB(sky[3], near, 0.25f), ColorUtils.blendARGB(sky[1], near, 0.35f), ColorUtils.blendARGB(sky[0], front, 0.45f)),
            floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, shore, w, h, paint)
        // The mountains again, upside down and pressed flat.
        canvas.save()
        canvas.clipRect(0f, shore, w, h)
        canvas.scale(1f, -0.62f, 0f, shore)
        for (layer in 1 until LAYERS) {
            val ridge = ridge(w, shore, h * (0.36f - 0.075f * layer), layer)
            ridge.lineTo(w, shore)
            ridge.lineTo(0f, shore)
            ridge.close()
            paint.shader = null
            paint.color = ColorUtils.blendARGB(far, near, layer / (LAYERS - 1f)).withAlpha(0.42f)
            canvas.drawPath(ridge, paint)
        }
        canvas.restore()
        val random = Random(seed)
        paint.shader = null
        // Ripples everywhere, and the sun's glitter below the sun.
        repeat(90) {
            val down = random.nextFloat()
            val y = shore + (h - shore) * down
            val long = w * (0.02f + 0.10f * random.nextFloat()) * (0.4f + down)
            paint.color = (if (it % 3 == 0) front else sky[3]).withAlpha(0.06f + 0.07f * random.nextFloat())
            val x = random.nextFloat() * w
            canvas.drawRoundRect(x, y, x + long, y + h * 0.0035f * (0.6f + down), 4f, 4f, paint)
        }
        repeat(110) {
            val down = it / 110f
            val y = shore + (h - shore) * down * 0.92f
            val long = w * (0.012f + 0.055f * random.nextFloat()) * (0.5f + 0.8f * down)
            val x = sunX + (random.nextFloat() - 0.5f) * w * (0.04f + 0.13f * down)
            paint.color = sun.withAlpha((0.62f - 0.42f * down) * (0.35f + 0.65f * random.nextFloat()))
            canvas.drawRoundRect(x - long / 2, y, x + long / 2, y + h * (0.0022f + 0.0022f * down), 4f, 4f, paint)
        }
    }

    private fun meadow(canvas: Canvas, w: Float, h: Float, paint: Paint) {
        val hill = Path().apply {
            moveTo(0f, h * 0.86f)
            cubicTo(w * 0.3f, h * 0.70f, w * 0.55f, h * 0.98f, w, h * 0.78f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        paint.shader = LinearGradient(
            0f, h * 0.74f, 0f, h, ColorUtils.blendARGB(near, 0xFFD9F26B.toInt(), 0.55f), ColorUtils.blendARGB(near, front, 0.4f), Shader.TileMode.CLAMP
        )
        canvas.drawPath(hill, paint)
    }

    private fun firs(canvas: Canvas, w: Float, h: Float, paint: Paint) {
        paint.shader = null
        paint.color = front
        val random = Random(seed + 1)
        val ground = Path().apply {
            moveTo(0f, h * 0.90f)
            cubicTo(w * 0.16f, h * 0.90f, w * 0.30f, h * 0.985f, w * 0.52f, h)
            lineTo(0f, h)
            close()
            moveTo(w, h * 0.92f)
            cubicTo(w * 0.90f, h * 0.92f, w * 0.82f, h * 0.99f, w * 0.70f, h)
            lineTo(w, h)
            close()
        }
        canvas.drawPath(ground, paint)
        val places = listOf(0.02f, 0.075f, 0.13f, 0.20f, 0.265f, 0.90f, 0.955f, 1.0f)
        for (place in places) {
            val left = place < 0.5f
            val depth = if (left) place / 0.3f else (1 - place) / 0.12f
            val tall = h * (0.30f - 0.15f * depth) * (0.85f + 0.3f * random.nextFloat())
            fir(canvas, place * w, h * (0.93f + 0.045f * depth), tall, paint)
        }
    }

    private fun fir(canvas: Canvas, x: Float, foot: Float, tall: Float, paint: Paint) {
        val path = Path()
        val rows = 8
        val wide = tall * 0.21f
        path.moveTo(x, foot - tall)
        for (row in 1..rows) {
            val y = foot - tall + tall * 0.94f * row / rows
            val half = wide * row / rows
            path.lineTo(x + half * (1 + 0.08f * sin(row * PI.toFloat() * 1.7f)), y)
            path.lineTo(x + half * 0.52f, y - tall * 0.012f)
        }
        path.lineTo(x + tall * 0.016f, foot)
        path.lineTo(x - tall * 0.016f, foot)
        for (row in rows downTo 1) {
            val y = foot - tall + tall * 0.94f * row / rows
            val half = wide * row / rows
            path.lineTo(x - half * 0.52f, y - tall * 0.012f)
            path.lineTo(x - half * (1 + 0.08f * sin(row * PI.toFloat() * 2.3f)), y)
        }
        path.close()
        canvas.drawPath(path, paint)
    }

    private companion object {
        const val LAYERS = 4
    }
}

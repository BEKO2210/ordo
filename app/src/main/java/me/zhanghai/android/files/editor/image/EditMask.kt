/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

sealed interface Mask

data class MaskPoint(val x: Float, val y: Float)

/** Full effect at [start], falling linearly to no effect at [end]. */
data class LinearGradientMask(val start: MaskPoint, val end: MaskPoint) : Mask

data class RadialGradientMask(
    val center: MaskPoint,
    val radiusX: Float,
    val radiusY: Float,
    val rotationDegrees: Float = 0f,
    val feather: Float = 1f,
    val invert: Boolean = false
) : Mask

data class BrushStroke(
    val points: List<MaskPoint>,
    /** Diameter relative to the shorter side of the cropped/rotated picture. */
    val size: Float,
    val softness: Float,
    val erase: Boolean = false
)

data class BrushMask(val strokes: List<BrushStroke> = emptyList()) : Mask

data class LocalAdjustmentOperation(
    val mask: Mask,
    val adjustments: List<EditOperation>
) : EditOperation {
    override val type = "local_adjustment"

    override fun apply(input: PixelBuffer): PixelBuffer {
        val prepared = adjustments.map { it.preparePixelOperation() }
        val preparedMask = mask.prepare(input.width, input.height)
        val output = FloatArray(input.pixels.size)
        val original = FloatArray(4)
        val first = FloatArray(4)
        val second = FloatArray(4)
        for (y in 0 until input.height) for (x in 0 until input.width) {
            input.copyPixel(x, y, original)
            var source = original
            var destination = first
            prepared.forEach { operation ->
                operation.apply(source, destination)
                source = destination.also { destination = if (destination === first) second else first }
            }
            val amount = preparedMask.valueAt(x, y)
            val offset = (y * input.width + x) * 4
            for (channel in 0..2) output[offset + channel] =
                original[channel] + (source[channel] - original[channel]) * amount
            output[offset + 3] = original[3]
        }
        return PixelBuffer(input.width, input.height, output)
    }
}

/** Mask values use pixel centres in the final cropped/rotated picture. */
internal fun Mask.valueAt(normalizedX: Float, normalizedY: Float, aspect: Float = 1f): Float =
    prepare(4096, max(1, (4096f / aspect).toInt())).valueAtNormalized(normalizedX, normalizedY)

internal interface PreparedMask {
    fun valueAt(x: Int, y: Int): Float
    fun valueAtNormalized(x: Float, y: Float): Float
}

internal fun Mask.prepare(width: Int, height: Int): PreparedMask {
    require(width > 0 && height > 0)
    return when (this) {
        is LinearGradientMask -> object : PreparedMask {
            private val startX = start.x * width
            private val startY = start.y * height
            private val dx = (end.x - start.x) * width
            private val dy = (end.y - start.y) * height
            private val lengthSquared = dx * dx + dy * dy
            override fun valueAt(x: Int, y: Int) =
                valueAtNormalized((x + .5f) / width, (y + .5f) / height)
            override fun valueAtNormalized(x: Float, y: Float): Float =
                (1f - ((x * width - startX) * dx + (y * height - startY) * dy) /
                    lengthSquared).coerceIn(0f, 1f)
        }
        is RadialGradientMask -> object : PreparedMask {
            private val radians = Math.toRadians(rotationDegrees.toDouble())
            private val cosine = cos(radians).toFloat()
            private val sine = sin(radians).toFloat()
            override fun valueAt(x: Int, y: Int) =
                valueAtNormalized((x + .5f) / width, (y + .5f) / height)
            override fun valueAtNormalized(x: Float, y: Float): Float {
                val dx = x - center.x
                val dy = y - center.y
                val rotatedX = dx * cosine + dy * sine
                val rotatedY = -dx * sine + dy * cosine
                val distance = hypot(rotatedX / radiusX, rotatedY / radiusY)
                val inner = 1f - feather
                val value = when {
                    distance <= inner -> 1f
                    distance >= 1f -> 0f
                    feather == 0f -> 0f
                    else -> (1f - distance) / feather
                }
                return if (invert) 1f - value else value
            }
        }
        is BrushMask -> PreparedBrushMask(this, width, height)
    }
}

private class PreparedBrushMask(mask: BrushMask, private val width: Int, private val height: Int) : PreparedMask {
    private val shortSide = min(width, height).toFloat()
    private val strokes = mask.strokes.map { stroke ->
        val points = stroke.points.map { Point(it.x * width, it.y * height) }
        val radius = stroke.size * shortSide / 2f
        PreparedStroke(
            points, radius, stroke.softness, stroke.erase,
            points.minOf { it.x } - radius, points.minOf { it.y } - radius,
            points.maxOf { it.x } + radius, points.maxOf { it.y } + radius
        )
    }
    // Row bands match the renderer's normal tile height and avoid even visiting vertically distant strokes.
    private val rowBands = Array((height + BRUSH_BAND_HEIGHT - 1) / BRUSH_BAND_HEIGHT) { band ->
        val top = band * BRUSH_BAND_HEIGHT
        val bottom = min(height, top + BRUSH_BAND_HEIGHT)
        strokes.filter { it.bottom >= top && it.top < bottom }
    }

    override fun valueAt(x: Int, y: Int): Float = valueAtPixel(x + .5f, y + .5f)

    override fun valueAtNormalized(x: Float, y: Float): Float = valueAtPixel(x * width, y * height)

    private fun valueAtPixel(x: Float, y: Float): Float {
        var value = 0f
        val band = (y.toInt().coerceIn(0, height - 1) / BRUSH_BAND_HEIGHT)
        for (stroke in rowBands[band]) {
            if (x < stroke.left || y < stroke.top || x > stroke.right || y > stroke.bottom) continue
            var distance = Float.POSITIVE_INFINITY
            if (stroke.points.size == 1) {
                distance = hypot(x - stroke.points[0].x, y - stroke.points[0].y)
            } else {
                for (index in 0 until stroke.points.lastIndex) {
                    distance = min(distance, distanceToSegment(x, y, stroke.points[index], stroke.points[index + 1]))
                }
            }
            val inner = stroke.radius * (1f - stroke.softness)
            val coverage = when {
                distance <= inner -> 1f
                distance >= stroke.radius -> 0f
                stroke.softness == 0f -> 0f
                else -> (stroke.radius - distance) / (stroke.radius - inner)
            }
            value = if (stroke.erase) value * (1f - coverage) else max(value, coverage)
        }
        return value.coerceIn(0f, 1f)
    }

    private data class Point(val x: Float, val y: Float)
    private data class PreparedStroke(
        val points: List<Point>, val radius: Float, val softness: Float, val erase: Boolean,
        val left: Float, val top: Float, val right: Float, val bottom: Float
    )

    private fun distanceToSegment(x: Float, y: Float, first: Point, second: Point): Float {
        val dx = second.x - first.x
        val dy = second.y - first.y
        val lengthSquared = dx * dx + dy * dy
        if (lengthSquared == 0f) return hypot(x - first.x, y - first.y)
        val t = (((x - first.x) * dx + (y - first.y) * dy) / lengthSquared).coerceIn(0f, 1f)
        return hypot(x - (first.x + t * dx), y - (first.y + t * dy))
    }

    private companion object { const val BRUSH_BAND_HEIGHT = 64 }
}

internal fun EditOperation.isLocalAdjustmentValue(): Boolean =
    this is ExposureOperation || this is ContrastOperation || this is WhiteBalanceOperation ||
        this is VibranceSaturationOperation

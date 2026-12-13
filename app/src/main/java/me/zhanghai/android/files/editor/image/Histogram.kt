/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import kotlin.math.ln
import kotlin.math.pow

data class Histogram(
    val luminance: IntArray,
    val red: IntArray,
    val green: IntArray,
    val blue: IntArray,
    val pixelCount: Int
) {
    val clippedHighlights: Float get() = if (pixelCount == 0) 0f else
        (luminance[254] + luminance[255]).toFloat() / pixelCount
    val clippedShadows: Float get() = if (pixelCount == 0) 0f else
        (luminance[0] + luminance[1]).toFloat() / pixelCount
}

/** Computes display-space RGB and luminance bins, sampling every [step]th packed ARGB pixel. */
fun histogramOf(pixels: IntArray, step: Int): Histogram {
    require(step > 0)
    val luminance = IntArray(256)
    val red = IntArray(256)
    val green = IntArray(256)
    val blue = IntArray(256)
    var count = 0
    for (index in pixels.indices step step) {
        val color = pixels[index]
        val r = color ushr 16 and 0xff
        val g = color ushr 8 and 0xff
        val b = color and 0xff
        // Integer Rec. 709 weights keep binning deterministic and sum to exactly 256.
        val l = (54 * r + 183 * g + 19 * b + 128) ushr 8
        ++luminance[l]
        ++red[r]
        ++green[g]
        ++blue[b]
        ++count
    }
    return Histogram(luminance, red, green, blue, count)
}

/** Conservative automatic light correction based only on the unedited image histogram. */
fun autoAdjust(histogram: Histogram): List<EditOperation> {
    if (histogram.pixelCount == 0) return emptyList()
    val medianSrgb = percentile(histogram, .5f).coerceAtLeast(1) / 255f
    val medianLinear = if (medianSrgb <= .04045f) medianSrgb / 12.92f
        else ((medianSrgb + .055f) / 1.055f).pow(2.4f)
    val exposure = (ln(.18f / medianLinear) / ln(2f)).coerceIn(-1.5f, 1.5f)

    val low = percentile(histogram, .001f) / 255f
    val high = percentile(histogram, .999f) / 255f
    val black = ((.02f - low) / .12f).coerceIn(-.35f, .35f)
    val white = ((.98f - high) / .12f).coerceIn(-.35f, .35f)
    val shadows = ((.10f - percentile(histogram, .10f) / 255f) * .5f).coerceIn(-.2f, .2f)
    val highlights = ((.90f - percentile(histogram, .90f) / 255f) * .5f).coerceIn(-.2f, .2f)
    val range = (high - low).coerceAtLeast(.1f)
    val contrast = (1f + ((.90f / range) - 1f) * .15f).coerceIn(.9f, 1.1f)
    return listOf(
        ExposureOperation(exposure),
        ToneOperation(highlights = highlights, shadows = shadows, whites = white, blacks = black),
        ContrastOperation(contrast)
    )
}

private fun percentile(histogram: Histogram, fraction: Float): Int {
    val target = (histogram.pixelCount * fraction).toInt().coerceIn(0, histogram.pixelCount - 1)
    var cumulative = 0
    histogram.luminance.forEachIndexed { index, count ->
        cumulative += count
        if (cumulative > target) return index
    }
    return 255
}

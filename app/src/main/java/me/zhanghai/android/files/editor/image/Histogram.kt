/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import kotlin.math.log2
import kotlin.math.roundToInt
import kotlin.random.Random

data class Histogram(
    val luminance: IntArray,
    val red: IntArray,
    val green: IntArray,
    val blue: IntArray,
    val pixelCount: Int,
    val meanSaturation: Float = 0f,
    internal val sample: IntArray = intArrayOf()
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
    var saturation = 0.0
    var count = 0
    for (index in pixels.indices step step) {
        val color = pixels[index]
        if (color ushr 24 == 0) continue
        val r = color ushr 16 and 0xff
        val g = color ushr 8 and 0xff
        val b = color and 0xff
        // Integer Rec. 709 weights keep binning deterministic and sum to exactly 256.
        val l = (54 * r + 183 * g + 19 * b + 128) ushr 8
        saturation += saturationOf(r, g, b)
        ++luminance[l]
        ++red[r]
        ++green[g]
        ++blue[b]
        ++count
    }
    // A regular stride can miss the same stripes in every row. Take one visible colour
    // per interval, with a reproducible offset. Marginal RGB bins alone cannot predict clipping.
    val sample = IntArray(minOf(count, 8192))
    val random = Random(0)
    var visible = 0
    var index = 0
    var next = 0
    var end = 0
    for (i in pixels.indices step step) {
        if (pixels[i] ushr 24 == 0) continue
        if (visible == end) {
            end = ((index + 1L) * count / sample.size).toInt()
            next = if (end == visible + 1) visible else random.nextInt(visible, end)
        }
        if (visible++ == next) sample[index++] = pixels[i]
    }
    return Histogram(luminance, red, green, blue, count, (saturation / maxOf(1, count)).toFloat(), sample)
}

// HSV saturation in display space. Grey and black contribute zero.
private fun saturationOf(r: Int, g: Int, b: Int): Float {
    val peak = maxOf(r, g, b)
    return if (peak == 0) 0f else (peak - minOf(r, g, b)).toFloat() / peak
}

/** One recipe for the light tool and the automatic enhancement card. All values remain editable. */
fun autoAdjust(histogram: Histogram): List<EditOperation> {
    if (histogram.pixelCount == 0) return emptyList()
    val low = percentile(histogram, .01f)
    val dark = percentile(histogram, .05f)
    val median = percentile(histogram, .50f)
    val light = percentile(histogram, .95f)
    val high = percentile(histogram, .99f)
    val saturation = histogram.meanSaturation
    val flat = ((145 - (light - dark)) / 65f).coerceIn(0f, 1f)
    val narrow = ((195 - (high - low)) / 65f).coerceIn(0f, 1f)
    val under = ((105 - median) / 40f).coerceIn(0f, 1f)
    // A black floor or very dark median suggests a night or silhouette. A high floor with
    // little colour is often mist. Neither is evidence for stretching the whole histogram.
    val floor = ((dark - 6) / 20f).coerceIn(0f, 1f)
    val detail = ((light - dark - 8) / 24f).coerceIn(0f, 1f)
    val daylight = ((median - 24) / 26f).coerceIn(0f, 1f) * detail
    val colour = ((saturation - .035f) / .09f).coerceIn(0f, 1f)
    val muted = ((.40f - saturation) / .22f).coerceIn(0f, 1f) * colour
    val highlightRoom = ((230 - high) / 50f).coerceIn(0f, 1f)
    val flatScene = daylight * floor * flat * narrow * highlightRoom
    val lift = flatScene * under
    val flatDay = flatScene * maxOf(under, colour)
    val ev = if (lift > 0f && histogram.clippedHighlights < .001f) {
        // Exposure multiplies linear light. Leave room for contrast above the 99th percentile.
        val desired = log2(srgbByteToLinear(105) / srgbByteToLinear(median))
        val limit = log2(srgbByteToLinear(220) / srgbByteToLinear(high))
        minOf(desired, limit, 1.85f).coerceAtLeast(0f) * lift
    } else 0f
    val contrast = if (histogram.clippedShadows < .001f) {
        (.035f * flatDay + .055f * lift) * ((low - 12) / 10f).coerceIn(0f, 1f)
    } else 0f
    // When the sky is already bright, confine the lift to shadows with visible detail.
    val backlight = daylight * under * ((light - 140) / 50f).coerceIn(0f, 1f) *
        ((dark - 2) / 7f).coerceIn(0f, 1f)
    val vibrance = muted * (.14f * flatDay + .15f * backlight)
    fun recipe(strength: Float, stretch: Boolean): List<EditOperation> {
        fun slider(value: Float) = (value * strength * 100).roundToInt() / 100f
        return buildList {
            // Vibrance uses HSL and must see in-gamut RGB, before exposure or contrast.
            val boost = slider(vibrance)
            if (boost > 0f) add(VibranceSaturationOperation(vibrance = boost))
            add(ExposureOperation(slider(if (stretch) ev else 0f)))
            add(ToneOperation(
                shadows = slider(.65f * backlight + (if (stretch) .12f else .50f) * lift),
                highlights = slider((if (stretch) .10f * flatDay * (1f - under) else 0f) - .10f * backlight)
            ))
            add(ContrastOperation(1f + slider(if (stretch) contrast else 0f)))
        }
    }
    val proposed = recipe(1f, true)
    if (proposed.all { it.isNeutral() } || histogram.accepts(proposed)) return proposed
    // A small but saturated patch can run out of headroom well before luminance does.
    val gentle = recipe(.75f, false)
    return if (histogram.accepts(gentle)) gentle else recipe(0f, false)
}

private fun Histogram.accepts(operations: List<EditOperation>): Boolean {
    val steps = operations.filterNot { it.isNeutral() }.map { it.preparePixelOperation() }
    if (steps.isEmpty()) return true
    if (sample.isEmpty()) return false
    val pixel = floatArrayOf(0f, 0f, 0f, 1f)
    var saturationChange = 0.0
    var shadows = 0
    var highlights = 0
    var blacks = 0
    var whites = 0
    for (color in sample) {
        val r = color ushr 16 and 255
        val g = color ushr 8 and 255
        val b = color and 255
        pixel[0] = srgbByteToLinear(r)
        pixel[1] = srgbByteToLinear(g)
        pixel[2] = srgbByteToLinear(b)
        for (i in steps.indices) steps[i].apply(pixel, pixel)
        val red = linearToSrgbByte(pixel[0])
        val green = linearToSrgbByte(pixel[1])
        val blue = linearToSrgbByte(pixel[2])
        saturationChange += saturationOf(red, green, blue) - saturationOf(r, g, b)
        val before = (54 * r + 183 * g + 19 * b + 128) ushr 8
        val after = (54 * red + 183 * green + 19 * blue + 128) ushr 8
        if (after <= 1 && before > 1) shadows++
        if (after >= 254 && before < 254) highlights++
        if (minOf(red, green, blue) == 0 && minOf(r, g, b) > 0) blacks++
        if (maxOf(red, green, blue) == 255 && maxOf(r, g, b) < 255) whites++
    }
    // Count newly clipped pixels separately at each end. Recovering a shadow cannot buy a blown sky.
    val margin = if (sample.size < pixelCount && meanSaturation > 0f) .0005 * sample.size else 0.0
    return saturationChange >= margin && maxOf(shadows, highlights, blacks, whites) <= sample.size / 2000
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

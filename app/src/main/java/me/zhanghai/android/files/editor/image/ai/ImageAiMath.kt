/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.ai

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A pixel rectangle, [right] and [bottom] exclusive. */
internal data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
}

/** ARGB pixels (Bitmap.getPixels order) to a 1 × 3 × h × w RGB plane in 0..1. */
internal fun argbToPlanes(pixels: IntArray, width: Int, height: Int): FloatArray {
    val plane = width * height
    val out = FloatArray(plane * 3)
    for (i in 0 until plane) {
        val color = pixels[i]
        out[i] = (color ushr 16 and 0xff) / 255f
        out[plane + i] = (color ushr 8 and 0xff) / 255f
        out[2 * plane + i] = (color and 0xff) / 255f
    }
    return out
}

private fun byte(value: Float) = (value.coerceIn(0f, 1f) * 255f + .5f).toInt()

/**
 * Upscales a [width] × [height] picture by [scale] through [model] in tiles of [tile] pixels. Each tile reads
 * [overlap] more pixels on every side and keeps only its own part of the result, so the tiles meet without a seam
 * as long as the model looks no further than [overlap] pixels. [read] returns the ARGB pixels of a box of the source,
 * [model] maps a 3-plane tile (0..1) to its 3-plane result, [write] receives each finished ARGB block at output
 * coordinates. Alpha is taken over from the nearest source pixel.
 */
internal fun upscaleTiled(
    width: Int,
    height: Int,
    scale: Int,
    tile: Int,
    overlap: Int,
    read: (Box) -> IntArray,
    model: (planes: FloatArray, width: Int, height: Int) -> FloatArray,
    write: (x: Int, y: Int, width: Int, height: Int, argb: IntArray) -> Unit,
    shouldCancel: () -> Boolean = { false },
    onProgress: (Float) -> Unit = {}
) {
    require(width > 0 && height > 0 && scale > 0 && tile > 0 && overlap >= 0)
    val columns = (width + tile - 1) / tile
    val rows = (height + tile - 1) / tile
    for (row in 0 until rows) for (column in 0 until columns) {
        if (shouldCancel()) throw kotlinx.coroutines.CancellationException()
        val core = Box(column * tile, row * tile, min(width, (column + 1) * tile), min(height, (row + 1) * tile))
        val input = Box(max(0, core.left - overlap), max(0, core.top - overlap),
            min(width, core.right + overlap), min(height, core.bottom + overlap))
        val pixels = read(input)
        val result = model(argbToPlanes(pixels, input.width, input.height), input.width, input.height)
        val resultWidth = input.width * scale
        val plane = resultWidth * input.height * scale
        require(result.size == plane * 3) { "Model returned ${result.size} values, expected ${plane * 3}" }
        val outWidth = core.width * scale
        val outHeight = core.height * scale
        val offsetX = (core.left - input.left) * scale
        val offsetY = (core.top - input.top) * scale
        val block = IntArray(outWidth * outHeight)
        for (y in 0 until outHeight) for (x in 0 until outWidth) {
            val i = (offsetY + y) * resultWidth + offsetX + x
            val alpha = pixels[((offsetY + y) / scale) * input.width + (offsetX + x) / scale] ushr 24
            block[y * outWidth + x] = (alpha shl 24) or (byte(result[i]) shl 16) or
                (byte(result[plane + i]) shl 8) or byte(result[2 * plane + i])
        }
        write(core.left * scale, core.top * scale, outWidth, outHeight, block)
        onProgress((row * columns + column + 1).toFloat() / (rows * columns))
    }
}

/**
 * The largest input that stays within [maxPixels] (the output of a × 4 model is 16 times as many pixels): the picture
 * itself when it fits, otherwise scaled down at its aspect ratio.
 */
internal fun upscaleInputSize(width: Int, height: Int, maxPixels: Long): Pair<Int, Int> {
    if (width.toLong() * height <= maxPixels) return width to height
    val factor = sqrt(maxPixels.toDouble() / (width.toLong() * height))
    return max(1, floor(width * factor).toInt()) to max(1, floor(height * factor).toInt())
}

/**
 * The part of a [width] × [height] picture an inpainting model sees around [mask]'s bounds: a square [margin] times
 * the mask's longer side (at least [minSide]), centred on the mask and moved inside the picture. Where the picture is
 * smaller than that square, the box takes the whole side, so it may not be square.
 * shortcut: a non-square box is stretched to the model's square input, fine for the mild ratios of real photos.
 */
internal fun cropAroundMask(mask: Box, width: Int, height: Int, margin: Float = 1.75f, minSide: Int = 256): Box {
    require(mask.width > 0 && mask.height > 0 && mask.left >= 0 && mask.top >= 0 && mask.right <= width && mask.bottom <= height)
    val side = max((max(mask.width, mask.height) * margin).roundToInt(), minSide)
    val boxWidth = min(side, width)
    val boxHeight = min(side, height)
    val left = ((mask.left + mask.right - boxWidth) / 2).coerceIn(0, width - boxWidth)
    val top = ((mask.top + mask.bottom - boxHeight) / 2).coerceIn(0, height - boxHeight)
    return Box(left, top, left + boxWidth, top + boxHeight)
}

/** [source] (a [width] × [height] plane) at the normalized point [u], [v] (0..1 across the picture), bilinear. */
internal fun samplePlane(source: FloatArray, width: Int, height: Int, u: Float, v: Float): Float {
    val sx = (u * width - .5f).coerceIn(0f, (width - 1).toFloat())
    val sy = (v * height - .5f).coerceIn(0f, (height - 1).toFloat())
    val x0 = sx.toInt(); val x1 = min(x0 + 1, width - 1); val fx = sx - x0
    val y0 = sy.toInt(); val y1 = min(y0 + 1, height - 1); val fy = sy - y0
    val top = source[y0 * width + x0] * (1 - fx) + source[y0 * width + x1] * fx
    val bottom = source[y1 * width + x0] * (1 - fx) + source[y1 * width + x1] * fx
    return top * (1 - fy) + bottom * fy
}

/** Bilinear resize of one float plane, sampling pixel centres. */
internal fun resizePlane(source: FloatArray, width: Int, height: Int, newWidth: Int, newHeight: Int): FloatArray {
    val out = FloatArray(newWidth * newHeight)
    for (y in 0 until newHeight) for (x in 0 until newWidth) {
        out[y * newWidth + x] = samplePlane(source, width, height, (x + .5f) / newWidth, (y + .5f) / newHeight)
    }
    return out
}

/**
 * Pixel bounds of brush strokes in a [width] × [height] picture: their points (0..1) plus half the brush diameter,
 * which is relative to the shorter side as in [me.zhanghai.android.files.editor.image.BrushStroke]. Null without points.
 */
internal fun strokeBounds(strokes: List<me.zhanghai.android.files.editor.image.BrushStroke>, width: Int, height: Int): Box? {
    val points = strokes.filterNot { it.erase }.flatMap { stroke -> stroke.points.map { it to stroke.size } }
    if (points.isEmpty()) return null
    val shortSide = min(width, height)
    fun radius(size: Float) = ceil(size * shortSide / 2f).toInt() + 1
    val left = points.minOf { (point, size) -> floor(point.x * width).toInt() - radius(size) }.coerceIn(0, width - 1)
    val top = points.minOf { (point, size) -> floor(point.y * height).toInt() - radius(size) }.coerceIn(0, height - 1)
    val right = points.maxOf { (point, size) -> ceil(point.x * width).toInt() + radius(size) }.coerceIn(left + 1, width)
    val bottom = points.maxOf { (point, size) -> ceil(point.y * height).toInt() + radius(size) }.coerceIn(top + 1, height)
    return Box(left, top, right, bottom)
}

/** [resizePlane] for every plane of a planar RGB (or any [planes]-channel) tensor. */
internal fun resizePlanes(source: FloatArray, planes: Int, width: Int, height: Int, newWidth: Int, newHeight: Int): FloatArray {
    val out = FloatArray(planes * newWidth * newHeight)
    for (p in 0 until planes) {
        resizePlane(source.copyOfRange(p * width * height, (p + 1) * width * height), width, height, newWidth, newHeight)
            .copyInto(out, p * newWidth * newHeight)
    }
    return out
}

/**
 * Pastes [generated] (3 planes, [box]'s size) over [pixels] (ARGB, [width] wide) only where [mask] (box-sized, 0..1)
 * is set, blending by its value, so everything outside the painted area keeps its exact original pixels.
 */
internal fun pasteMasked(pixels: IntArray, width: Int, box: Box, generated: FloatArray, mask: FloatArray) {
    val plane = box.width * box.height
    for (y in 0 until box.height) for (x in 0 until box.width) {
        val m = mask[y * box.width + x].coerceIn(0f, 1f)
        if (m <= 0f) continue
        val i = (box.top + y) * width + box.left + x
        val color = pixels[i]
        val j = y * box.width + x
        fun mix(original: Int, value: Float) = byte(original / 255f * (1 - m) + value * m)
        pixels[i] = (color and 0xff000000.toInt()) or
            (mix(color ushr 16 and 0xff, generated[j]) shl 16) or
            (mix(color ushr 8 and 0xff, generated[plane + j]) shl 8) or
            mix(color and 0xff, generated[2 * plane + j])
    }
}

/** SAM's input frame: the long side scaled to [target], the short side at the same scale (rounded). */
internal fun samResize(width: Int, height: Int, target: Int = 1024): Pair<Int, Int> {
    val scale = target.toFloat() / max(width, height)
    return max(1, (width * scale + .5f).toInt()) to max(1, (height * scale + .5f).toInt())
}

/** Rounds a model's mask of a tiny threshold away, so faint noise does not leave a veil around a cut-out. */
internal fun cutoutAlpha(mask: Float): Int = if (mask < 0.02f) 0 else byte(mask)


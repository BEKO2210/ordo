/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.ai

import me.zhanghai.android.files.editor.image.BrushStroke
import me.zhanghai.android.files.editor.image.MaskPoint
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** Tiling, crop-around-mask and the other picture-AI arithmetic, with synthetic models instead of ONNX files. */
class ImageAiMathTest {
    private fun picture(width: Int, height: Int, seed: Int = 1): IntArray {
        val random = Random(seed)
        return IntArray(width * height) { (random.nextInt(256) shl 24) or random.nextInt(0x1000000) }
    }

    /** A × 4 "model" that copies every input pixel into 4 × 4 output pixels. */
    private fun nearest(planes: FloatArray, width: Int, height: Int): FloatArray {
        val out = FloatArray(planes.size * 16)
        val plane = width * height
        for (c in 0..2) for (y in 0 until height * 4) for (x in 0 until width * 4) {
            out[c * plane * 16 + y * width * 4 + x] = planes[c * plane + (y / 4) * width + x / 4]
        }
        return out
    }

    /** A × 4 model that looks one pixel around (3 × 3 mean, edges clamped), like a real model's receptive field. */
    private fun blurred(planes: FloatArray, width: Int, height: Int): FloatArray {
        val plane = width * height
        val blur = FloatArray(planes.size)
        for (c in 0..2) for (y in 0 until height) for (x in 0 until width) {
            var sum = 0f
            for (dy in -1..1) for (dx in -1..1) {
                sum += planes[c * plane + (y + dy).coerceIn(0, height - 1) * width + (x + dx).coerceIn(0, width - 1)]
            }
            blur[c * plane + y * width + x] = sum / 9f
        }
        return nearest(blur, width, height)
    }

    private fun upscale(
        pixels: IntArray, width: Int, height: Int, tile: Int, overlap: Int,
        model: (FloatArray, Int, Int) -> FloatArray
    ): IntArray {
        val out = IntArray(width * 4 * height * 4)
        upscaleTiled(width, height, 4, tile, overlap,
            read = { box ->
                IntArray(box.width * box.height) { i -> pixels[(box.top + i / box.width) * width + box.left + i % box.width] }
            },
            model = model,
            write = { x, y, w, h, argb ->
                for (row in 0 until h) argb.copyInto(out, (y + row) * width * 4 + x, row * w, (row + 1) * w)
            })
        return out
    }

    @Test
    fun tilesOfAnIdentityModelGiveTheWholePictureUpscaled() {
        val width = 203
        val height = 117
        val pixels = picture(width, height)
        val tiled = upscale(pixels, width, height, tile = 64, overlap = 16, model = ::nearest)
        for (y in 0 until height * 4) for (x in 0 until width * 4) {
            val source = pixels[(y / 4) * width + x / 4]
            assertEquals("pixel $x,$y", source, tiled[y * width * 4 + x])
        }
    }

    @Test
    fun overlappingTilesLeaveNoSeam() {
        val width = 150
        val height = 97
        val pixels = picture(width, height, seed = 7)
        val whole = upscale(pixels, width, height, tile = 1000, overlap = 0, model = ::blurred)
        assertArrayEquals(whole, upscale(pixels, width, height, tile = 48, overlap = 16, model = ::blurred))
        // Without the overlap the same tiles show their edges: the check above can see a seam.
        assertNotEquals(whole.toList(), upscale(pixels, width, height, tile = 48, overlap = 0, model = ::blurred).toList())
    }

    @Test
    fun tilingCostsLittleBesideTheModel() {
        // 2 MP in, 32 MP out: the largest upscale the app makes. Timing for the record, not a limit.
        val width = 1632
        val height = 1224
        val pixels = picture(width, height)
        var blocks = 0
        val started = System.nanoTime()
        upscaleTiled(width, height, 4, 192, 16,
            read = { box -> IntArray(box.width * box.height) { i -> pixels[(box.top + i / box.width) * width + box.left + i % box.width] } },
            model = ::nearest,
            write = { _, _, _, _, _ -> blocks++ })
        println("Tiled × 4 of ${width}x$height with a copying model: ${(System.nanoTime() - started) / 1_000_000} ms, $blocks tiles")
        assertEquals(9 * 7, blocks)
    }

    @Test
    fun upscaleInputStaysWithinTheCap() {
        assertEquals(1600 to 1200, upscaleInputSize(1600, 1200, ImageAi.UPSCALE_MAX_INPUT))
        val (width, height) = upscaleInputSize(4000, 3000, ImageAi.UPSCALE_MAX_INPUT)
        assertTrue(width.toLong() * height <= ImageAi.UPSCALE_MAX_INPUT)
        assertTrue(width.toLong() * height * 16 <= 32_000_000L)
        assertEquals(4f / 3f, width.toFloat() / height, .01f)
        val (wide, flat) = upscaleInputSize(20000, 100, ImageAi.UPSCALE_MAX_INPUT)
        assertTrue(wide.toLong() * flat <= ImageAi.UPSCALE_MAX_INPUT && flat >= 1)
    }

    @Test
    fun theCropIsASquareAroundTheMaskWithMargin() {
        val box = cropAroundMask(Box(1000, 800, 1200, 900), 4000, 3000)
        assertEquals(350, box.width)
        assertEquals(350, box.height)
        assertEquals(1100, (box.left + box.right) / 2)
        assertEquals(850, (box.top + box.bottom) / 2)
    }

    @Test
    fun aTinyMaskStillGetsContext() {
        val box = cropAroundMask(Box(500, 500, 510, 504), 4000, 3000)
        assertEquals(256, box.width)
        assertEquals(256, box.height)
    }

    @Test
    fun theCropMovesInsideThePictureAndAlwaysHoldsTheMask() {
        val mask = Box(0, 2900, 300, 3000)
        val box = cropAroundMask(mask, 4000, 3000)
        assertEquals(0, box.left)
        assertEquals(3000, box.bottom)
        assertTrue(box.left <= mask.left && box.top <= mask.top && box.right >= mask.right && box.bottom >= mask.bottom)
        // Larger than the picture's short side: the box takes the whole side and is no longer square.
        val wide = cropAroundMask(Box(100, 100, 1900, 500), 2000, 600)
        assertEquals(Box(0, 0, 2000, 600), wide)
    }

    @Test
    fun strokeBoundsCoverTheBrush() {
        val stroke = BrushStroke(listOf(MaskPoint(.5f, .5f)), size = .1f, softness = .5f)
        // 1000 × 500: the diameter is 10 % of 500 px, a 25 px radius plus a pixel of rounding.
        assertEquals(Box(474, 224, 526, 276), strokeBounds(listOf(stroke), 1000, 500))
        assertNull(strokeBounds(emptyList(), 1000, 500))
        assertNull(strokeBounds(listOf(stroke.copy(erase = true)), 1000, 500))
        val edge = strokeBounds(listOf(stroke.copy(points = listOf(MaskPoint(0f, 1f)))), 1000, 500)!!
        assertEquals(0, edge.left)
        assertEquals(500, edge.bottom)
    }

    @Test
    fun onlyMaskedPixelsChange() {
        val width = 8
        val original = picture(width, 6, seed = 3)
        val pixels = original.copyOf()
        val box = Box(2, 1, 6, 5)
        val generated = FloatArray(3 * 16) { .5f }
        val mask = FloatArray(16).also { it[5] = 1f; it[6] = .5f }
        pasteMasked(pixels, width, box, generated, mask)
        for (i in pixels.indices) {
            val inBox = (i % width) - box.left to (i / width) - box.top
            val j = inBox.second * box.width + inBox.first
            val masked = inBox.first in 0 until box.width && inBox.second in 0 until box.height && mask[j] > 0f
            if (!masked) assertEquals(original[i], pixels[i])
        }
        val full = pixels[(box.top + 1) * width + box.left + 1]
        assertEquals(original[(box.top + 1) * width + box.left + 1] ushr 24, full ushr 24)
        assertEquals(0x80, full ushr 16 and 0xff)
    }

    @Test
    fun samFrameKeepsTheAspect() {
        assertEquals(1024 to 768, samResize(4000, 3000))
        assertEquals(576 to 1024, samResize(1080, 1920))
    }

    @Test
    fun resizingAPlaneToItsOwnSizeKeepsIt() {
        val plane = FloatArray(12) { it / 12f }
        assertArrayEquals(plane, resizePlane(plane, 4, 3, 4, 3), 1e-6f)
        assertEquals(.5f, samplePlane(floatArrayOf(0f, 1f), 2, 1, .5f, .5f), 1e-6f)
    }

    @Test
    fun faintMaskNoiseIsCutAway() {
        assertEquals(0, cutoutAlpha(.01f))
        assertEquals(255, cutoutAlpha(1f))
        assertEquals(128, cutoutAlpha(.5f))
    }
}

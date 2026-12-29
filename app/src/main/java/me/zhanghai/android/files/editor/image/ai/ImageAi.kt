/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.ai

import android.content.Context
import android.graphics.Bitmap
import me.zhanghai.android.files.editor.image.BrushMask
import me.zhanghai.android.files.editor.image.prepare
import java.io.Closeable
import kotlin.math.exp

/**
 * The picture AI steps on bitmaps. Every model is loaded for its step and closed after it, so only one is in memory
 * at a time; the models' input and output layout is fixed by the conversion (model card in Ordo's model repo).
 */
object ImageAi {
    /** Cut-out by tap: the encoder runs once per picture, then each tap only runs the small decoder. */
    class TapCutout(context: Context, private val picture: Bitmap) : Closeable {
        private val decoder: OnnxModel
        private val embeddings: FloatArray
        private val scale: Float

        init {
            val (width, height) = samResize(picture.width, picture.height, SAM_SIDE)
            scale = width.toFloat() / picture.width
            val input = FloatArray(3 * SAM_SIDE * SAM_SIDE)
            // The pad below and right of the picture is SAM's mean colour, which its normalization turns into zero.
            for (c in 0..2) input.fill(SAM_MEAN[c], c * SAM_SIDE * SAM_SIDE, (c + 1) * SAM_SIDE * SAM_SIDE)
            val planes = argbToPlanes(scaledPixels(picture, width, height), width, height)
            for (c in 0..2) for (y in 0 until height) {
                planes.copyInto(input, c * SAM_SIDE * SAM_SIDE + y * SAM_SIDE, c * width * height + y * width,
                    c * width * height + (y + 1) * width)
            }
            embeddings = ImageAiModel.MOBILE_SAM.load(context, 0).use { encoder ->
                encoder.run(mapOf("image" to (input to longArrayOf(1, 3, SAM_SIDE.toLong(), SAM_SIDE.toLong()))))
                    .getValue("embeddings")
            }
            decoder = ImageAiModel.MOBILE_SAM.load(context, 1)
        }

        /** The mask (0..1, the picture's size) of what the taps at [points] (0..1) select. */
        fun mask(points: List<Pair<Float, Float>>): FloatArray {
            require(points.isNotEmpty())
            // SAM wants a padding point (label -1) when no box is given.
            val coordinates = FloatArray((points.size + 1) * 2)
            val labels = FloatArray(points.size + 1) { if (it < points.size) 1f else -1f }
            points.forEachIndexed { i, (x, y) ->
                coordinates[2 * i] = x * picture.width * scale
                coordinates[2 * i + 1] = y * picture.height * scale
            }
            val logits = decoder.run(mapOf(
                "image_embeddings" to (embeddings to longArrayOf(1, 256, 64, 64)),
                "point_coords" to (coordinates to longArrayOf(1, labels.size.toLong(), 2)),
                "point_labels" to (labels to longArrayOf(1, labels.size.toLong())),
                "mask_input" to (FloatArray(256 * 256) to longArrayOf(1, 1, 256, 256)),
                "has_mask_input" to (floatArrayOf(0f) to longArrayOf(1)),
                "orig_im_size" to (floatArrayOf(picture.height.toFloat(), picture.width.toFloat()) to longArrayOf(2))
            )).getValue("masks")
            for (i in logits.indices) logits[i] = 1f / (1f + exp(-logits[i]))
            cleanCutoutMask(logits, picture.width, picture.height, points)
            return logits
        }

        override fun close() = decoder.close()
    }

    /** Automatic cut-out of the main subject with [model] (u2netp or BiRefNet): a mask at the picture's size. */
    fun autoMask(context: Context, model: ImageAiModel, picture: Bitmap): FloatArray {
        val side = if (model == ImageAiModel.BIREFNET_LITE) 1024 else 320
        val planes = argbToPlanes(scaledPixels(picture, side, side), side, side)
        val mask = model.load(context).use {
            it.run(mapOf("image" to (planes to longArrayOf(1, 3, side.toLong(), side.toLong())))).getValue("mask")
        }
        cleanCutoutMask(mask, side, side)
        return resizePlane(mask, side, side, picture.width, picture.height)
    }

    /** [picture] with alpha from [mask] (a [maskWidth] × [maskHeight] plane, usually from the smaller preview). */
    fun applyCutout(picture: Bitmap, mask: FloatArray, maskWidth: Int, maskHeight: Int) {
        picture.setHasAlpha(true)
        val row = IntArray(picture.width)
        for (y in 0 until picture.height) {
            picture.getPixels(row, 0, picture.width, 0, y, picture.width, 1)
            for (x in 0 until picture.width) {
                val alpha = cutoutAlpha(samplePlane(mask, maskWidth, maskHeight,
                    (x + .5f) / picture.width, (y + .5f) / picture.height)) * (row[x] ushr 24) / 255
                row[x] = (alpha shl 24) or (row[x] and 0xffffff)
            }
            picture.setPixels(row, 0, picture.width, 0, y, picture.width, 1)
        }
    }

    /**
     * Fills the area [strokes] paint on the mutable [picture] with [model] (MI-GAN or LaMa), which sees a 512 × 512 copy
     * of the area and its surroundings; only the painted pixels change.
     */
    fun erase(context: Context, model: ImageAiModel, picture: Bitmap, strokes: BrushMask) {
        val width = picture.width
        val height = picture.height
        val bounds = strokeBounds(strokes.strokes, width, height) ?: return
        val box = cropAroundMask(bounds, width, height)
        val mask = strokes.prepare(width, height)
        val crop = Bitmap.createBitmap(INPAINT_SIDE, INPAINT_SIDE, Bitmap.Config.ARGB_8888)
        val planes = try {
            android.graphics.Canvas(crop).drawBitmap(picture,
                android.graphics.Rect(box.left, box.top, box.right, box.bottom),
                android.graphics.Rect(0, 0, INPAINT_SIDE, INPAINT_SIDE), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
            argbToPlanes(scaledPixels(crop, INPAINT_SIDE, INPAINT_SIDE), INPAINT_SIDE, INPAINT_SIDE)
        } finally {
            crop.recycle()
        }
        // Every model pixel that touches paint is a hole: a soft brush edge must not leave half the object behind.
        val hole = FloatArray(INPAINT_SIDE * INPAINT_SIDE) { i ->
            val x = box.left + ((i % INPAINT_SIDE) + .5f) * box.width / INPAINT_SIDE
            val y = box.top + ((i / INPAINT_SIDE) + .5f) * box.height / INPAINT_SIDE
            if (mask.valueAtNormalized(x / width, y / height) > 0f) 1f else 0f
        }
        val generated = model.load(context).use {
            it.run(mapOf(
                "image" to (planes to longArrayOf(1, 3, INPAINT_SIDE.toLong(), INPAINT_SIDE.toLong())),
                "mask" to (hole to longArrayOf(1, 1, INPAINT_SIDE.toLong(), INPAINT_SIDE.toLong()))
            )).getValue("output")
        }
        val plane = INPAINT_SIDE * INPAINT_SIDE
        require(generated.size == 3 * plane)
        val channels = Array(3) { generated.copyOfRange(it * plane, (it + 1) * plane) }
        val fill = FloatArray(3 * box.width)
        val pixels = IntArray(box.width)
        val boxMask = FloatArray(box.width)
        val row = Box(0, 0, box.width, 1)
        for (y in 0 until box.height) {
            picture.getPixels(pixels, 0, box.width, box.left, box.top + y, box.width, 1)
            for (x in pixels.indices) {
                boxMask[x] = mask.valueAt(box.left + x, box.top + y)
                if (boxMask[x] > 0f) for (c in channels.indices) {
                    fill[c * box.width + x] = samplePlane(channels[c], INPAINT_SIDE, INPAINT_SIDE,
                        (x + .5f) / box.width, (y + .5f) / box.height)
                }
            }
            pasteMasked(pixels, box.width, row, fill, boxMask)
            picture.setPixels(pixels, 0, box.width, box.left, box.top + y, box.width, 1)
        }
    }

    /** Consumes [picture] and returns it at four times its size (after shrinking it to [UPSCALE_MAX_INPUT] pixels when larger). */
    fun upscale(
        context: Context, picture: Bitmap, shouldCancel: () -> Boolean, onProgress: (Float) -> Unit
    ): Bitmap {
        val (width, height) = upscaleInputSize(picture.width, picture.height, UPSCALE_MAX_INPUT)
        val input = scaledPixels(picture, width, height)
        picture.recycle()
        val output = Bitmap.createBitmap(width * 4, height * 4, Bitmap.Config.ARGB_8888)
        try {
            ImageAiModel.REAL_ESRGAN.load(context).use { model ->
                upscaleTiled(width, height, 4, UPSCALE_TILE, UPSCALE_OVERLAP,
                    read = { box ->
                        IntArray(box.width * box.height).also { pixels ->
                            for (y in 0 until box.height) {
                                val start = (box.top + y) * width + box.left
                                input.copyInto(pixels, y * box.width, start, start + box.width)
                            }
                        }
                    },
                    model = { planes, w, h ->
                        model.run(mapOf("image" to (planes to longArrayOf(1, 3, h.toLong(), w.toLong()))))
                            .getValue("output")
                    },
                    write = { x, y, w, h, argb -> output.setPixels(argb, 0, w, x, y, w, h) },
                    shouldCancel = shouldCancel, onProgress = onProgress)
            }
        } catch (e: Throwable) {
            output.recycle()
            throw e
        }
        return output
    }

    private fun scaled(bitmap: Bitmap, width: Int, height: Int): Bitmap =
        if (bitmap.width == width && bitmap.height == height) bitmap
        else Bitmap.createScaledBitmap(bitmap, width, height, true)

    /** The ARGB pixels of [bitmap] at [width] × [height]; a scaled copy is recycled at once, not left to the GC. */
    private fun scaledPixels(bitmap: Bitmap, width: Int, height: Int): IntArray {
        val scaled = scaled(bitmap, width, height)
        try {
            return IntArray(width * height).also { scaled.getPixels(it, 0, width, 0, 0, width, height) }
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }

    private const val SAM_SIDE = 1024
    private val SAM_MEAN = floatArrayOf(123.675f / 255f, 116.28f / 255f, 103.53f / 255f)
    private const val INPAINT_SIDE = 512
    private const val UPSCALE_TILE = 192
    private const val UPSCALE_OVERLAP = 16

    /** 2 MP in, 32 MP out (a 128 MB bitmap): the cap for every device, as × 4 makes 16 times the pixels. */
    const val UPSCALE_MAX_INPUT = 2_000_000L
}

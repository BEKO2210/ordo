/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.coil

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.drawable.toDrawable
import coil.ImageLoader
import coil.decode.DecodeResult
import coil.decode.Decoder
import coil.fetch.SourceResult
import coil.request.Options
import coil.size.Scale
import coil.size.isOriginal
import com.awxkee.jxlcoder.JxlCoder
import com.radzivon.bartoshyk.avif.coder.Coder
import kotlinx.coroutines.runInterruptible
import okio.BufferedSource
import kotlin.math.max

/**
 * Coil 2 decoder for HEIF/AVIF. It yields to Coil's platform decoder whenever BitmapFactory can
 * decode a small sample; the bundled native library is only used for a platform decode gap.
 */
class HeifAvifFallbackDecoder private constructor(
    private val source: SourceResult,
    private val options: Options
) : Decoder {
    override suspend fun decode(): DecodeResult? = runInterruptible {
        val bytes = source.source.source().peek().readByteArray()
        if (platformCanDecode(bytes)) return@runInterruptible null

        val coder = Coder()
        val bitmap = if (options.size.isOriginal) {
            coder.decode(bytes)
        } else {
            coder.decodeSampled(
                bytes,
                options.size.widthPx(options.scale) { 0 },
                options.size.heightPx(options.scale) { 0 },
                scaleMode = options.scale.toAvifScaleMode()
            )
        }
        DecodeResult(bitmap.toDrawable(options.context.resources), !options.size.isOriginal)
    }

    class Factory : Decoder.Factory {
        override fun create(
            result: SourceResult,
            options: Options,
            imageLoader: ImageLoader
        ): Decoder? {
            val header = result.source.source().readFormatHeader()
            return when (probeFallbackImageFormat(header)) {
                FallbackImageFormat.HEIF, FallbackImageFormat.AVIF ->
                    HeifAvifFallbackDecoder(result, options)
                else -> null
            }
        }
    }
}

/** Coil 2 decoder for JPEG XL, with the same platform-first contract as the HEIF/AVIF decoder. */
class JxlFallbackDecoder private constructor(
    private val source: SourceResult,
    private val options: Options
) : Decoder {
    override suspend fun decode(): DecodeResult? = runInterruptible {
        val bytes = source.source.source().peek().readByteArray()
        if (platformCanDecode(bytes)) return@runInterruptible null

        val bitmap = if (options.size.isOriginal) {
            JxlCoder.decode(bytes)
        } else {
            JxlCoder.decodeSampled(
                bytes,
                options.size.widthPx(options.scale) { -1 },
                options.size.heightPx(options.scale) { -1 },
                scaleMode = options.scale.toJxlScaleMode()
            )
        }
        DecodeResult(bitmap.toDrawable(options.context.resources), !options.size.isOriginal)
    }

    class Factory : Decoder.Factory {
        override fun create(
            result: SourceResult,
            options: Options,
            imageLoader: ImageLoader
        ): Decoder? {
            val header = result.source.source().readFormatHeader()
            return if (probeFallbackImageFormat(header) == FallbackImageFormat.JPEG_XL) {
                JxlFallbackDecoder(result, options)
            } else null
        }
    }
}

/** A bounded real decode catches devices that recognize a container but cannot decode its codec. */
private fun platformCanDecode(bytes: ByteArray): Boolean {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sampleSize = 1
        val longEdge = max(bounds.outWidth, bounds.outHeight)
        while (longEdge > 0 && longEdge / sampleSize > PLATFORM_PROBE_EDGE_PX) sampleSize *= 2
        val bitmap = BitmapFactory.decodeByteArray(
            bytes,
            0,
            bytes.size,
            BitmapFactory.Options().apply {
                inSampleSize = if (longEdge > 0) sampleSize else UNKNOWN_PLATFORM_PROBE_SAMPLE_SIZE
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        ) ?: return false
        bitmap.recycle()
        true
    } catch (_: Exception) {
        false
    }
}

private fun Scale.toAvifScaleMode() = when (this) {
    Scale.FILL -> com.radzivon.bartoshyk.avif.coder.ScaleMode.FILL
    Scale.FIT -> com.radzivon.bartoshyk.avif.coder.ScaleMode.FIT
}

private fun Scale.toJxlScaleMode() = when (this) {
    Scale.FILL -> com.awxkee.jxlcoder.ScaleMode.FILL
    Scale.FIT -> com.awxkee.jxlcoder.ScaleMode.FIT
}

private fun BufferedSource.readFormatHeader(): ByteArray {
    val peek = peek()
    peek.request(FORMAT_PROBE_BYTES)
    return peek.readByteArray(minOf(peek.buffer.size, FORMAT_PROBE_BYTES))
}

private const val FORMAT_PROBE_BYTES = 64L
private const val PLATFORM_PROBE_EDGE_PX = 256
private const val UNKNOWN_PLATFORM_PROBE_SAMPLE_SIZE = 64

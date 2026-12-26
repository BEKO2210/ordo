/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.player.output

import android.media.AudioFormat
import android.media.AudioTrack
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Halves the sample rate of a song whose rate the device opens no AudioTrack for: Media3 ends such a song with an error
 * (352.8 and 384 kHz on a Pixel 9, Android 17), Android does not convert it. Every other song passes untouched.
 * A low-pass at a quarter of the rate comes first, else ultrasonic noise would fold into the audible range.
 */
@UnstableApi
class HalveRateProcessor(private val accepts: (Int) -> Boolean = ::deviceAccepts) : BaseAudioProcessor() {
    /** The last [TAPS] samples of each channel, twice in a row, so that a window never wraps. */
    private var history = arrayOf<FloatArray>()
    private var position = 0
    private var isOddFrame = false

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val rate = inputAudioFormat.sampleRate
        return if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT && rate > MAX_COMMON_RATE && !accepts(rate)) {
            AudioProcessor.AudioFormat(rate / 2, inputAudioFormat.channelCount, C.ENCODING_PCM_16BIT)
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun onFlush() {
        history = Array(inputAudioFormat.channelCount) { FloatArray(2 * TAPS) }
        position = 0
        isOddFrame = false
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val channels = history.size
        val frames = inputBuffer.remaining() / (2 * channels)
        val output = replaceOutputBuffer((frames / 2 + 1) * 2 * channels)
        repeat(frames) {
            for (samples in history) {
                val sample = inputBuffer.getShort().toFloat()
                samples[position] = sample
                samples[position + TAPS] = sample
            }
            position = (position + 1) % TAPS
            if (isOddFrame) {
                for (samples in history) {
                    var sum = 0f
                    for (i in 0 until TAPS) sum += samples[position + i] * KERNEL[i]
                    output.putShort(sum.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                }
            }
            isOddFrame = !isOddFrame
        }
        output.flip()
    }

    companion object {
        /** Every device plays up to here, by converting if need be. */
        private const val MAX_COMMON_RATE = 192_000
        private const val TAPS = 63

        /** Windowed sinc (Blackman) with its edge at a quarter of the input rate; the sum is 1. */
        private val KERNEL = FloatArray(TAPS).also { kernel ->
            val middle = TAPS / 2
            for (i in kernel.indices) {
                val x = (i - middle) / 2.0
                val sinc = if (i == middle) 1.0 else sin(PI * x) / (PI * x)
                val turn = 2 * PI * (i + 1) / (TAPS + 1)
                kernel[i] = (sinc * (0.42 - 0.5 * cos(turn) + 0.08 * cos(2 * turn))).toFloat()
            }
            val sum = kernel.sum()
            for (i in kernel.indices) kernel[i] /= sum
        }

        private fun deviceAccepts(sampleRate: Int): Boolean = AudioTrack.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT
        ) > 0
    }
}

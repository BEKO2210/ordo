/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.player.output

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A song at a rate the device refuses is played at half of it, without anything new to hear. */
class HalveRateProcessorTest {
    private fun format(rate: Int, channels: Int = 2, encoding: Int = C.ENCODING_PCM_16BIT) =
        AudioProcessor.AudioFormat(rate, channels, encoding)

    private fun processor(rate: Int, channels: Int = 2) = HalveRateProcessor { it.sampleRate <= 192_000 }.apply {
        assertEquals(format(rate / 2, channels), configure(format(rate, channels)))
        flush()
    }

    /** Half scale on the first channel, silence on the others. */
    private fun tone(rate: Int, hertz: Int, frames: Int, channels: Int = 2): ShortArray =
        ShortArray(frames * channels) { i ->
            if (i % channels == 0) (16_384 * sin(2 * PI * hertz * (i / channels) / rate)).toInt().toShort() else 0
        }

    private fun HalveRateProcessor.run(samples: ShortArray, framesPerBuffer: Int = samples.size, channels: Int = 2): List<Short> =
        samples.asList().chunked(framesPerBuffer * channels).flatMap { part ->
            val input = ByteBuffer.allocateDirect(part.size * 2).order(ByteOrder.nativeOrder())
            part.forEach { input.putShort(it) }
            input.flip()
            queueInput(input)
            assertFalse(input.hasRemaining())
            val output = getOutput()
            List(output.remaining() / 2) { output.getShort() }
        }

    /** The level of [channel] in dB against the half-scale tone that went in, without the start of the filter. */
    private fun level(output: List<Short>, channel: Int = 0, channels: Int = 2): Double {
        val samples = output.filterIndexed { i, _ -> i % channels == channel }.drop(100)
        return 20 * log10(sqrt(samples.sumOf { it.toDouble() * it } / samples.size) / (16_384 / sqrt(2.0)) + 1e-9)
    }

    @Test
    fun onlyARateTheDeviceRefusesIsChanged() {
        for (rate in listOf(44_100, 192_000)) {
            val processor = HalveRateProcessor { false }
            assertEquals("$rate", AudioProcessor.AudioFormat.NOT_SET, processor.configure(format(rate)))
            assertFalse(processor.isActive)
        }
        val accepted = HalveRateProcessor { true }
        accepted.configure(format(384_000))
        assertFalse(accepted.isActive)
        assertEquals(format(176_400), HalveRateProcessor { false }.configure(format(352_800)))
        // Asked for the song's own channels: a device may take a rate in stereo and refuse it in 5.1.
        val onlyStereo = HalveRateProcessor { it.channelCount == 2 }
        assertEquals(AudioProcessor.AudioFormat.NOT_SET, onlyStereo.configure(format(384_000)))
        assertEquals(format(192_000, 6), onlyStereo.configure(format(384_000, 6)))
    }

    @Test
    fun whatCanBeHeardStaysAsLoudAsItWas() {
        for (rate in listOf(352_800, 384_000)) for (hertz in listOf(100, 1_000, 20_000, 40_000)) {
            val output = processor(rate).run(tone(rate, hertz, rate / 10))
            assertEquals(rate / 10 / 2 * 2, output.size)
            assertEquals("$hertz Hz at $rate", 0.0, level(output), 0.1)
            assertTrue("the silent channel stays silent", output.filterIndexed { i, _ -> i % 2 == 1 }.all { it == 0.toShort() })
        }
    }

    /** At half of 384 kHz a tone of 180 kHz would be heard as one of 12 kHz. */
    @Test
    fun ultrasoundDoesNotBecomeAudible() {
        for (hertz in listOf(172_000, 180_000, 191_000)) {
            val level = level(processor(384_000).run(tone(384_000, hertz, 38_400)))
            assertTrue("$hertz Hz: $level dB", level < -70)
        }
    }

    @Test
    fun howTheSongIsCutIntoBuffersMakesNoDifference() {
        val samples = tone(384_000, 1_000, 4_001)
        val whole = processor(384_000).run(samples)
        for (frames in listOf(1, 7, 1_000)) assertEquals("$frames", whole, processor(384_000).run(samples, frames))
    }

    @Test
    fun aSeekStartsFromSilence() {
        val processor = processor(384_000)
        val samples = tone(384_000, 1_000, 1_001)
        val first = processor.run(samples)
        processor.flush()
        assertEquals(first, processor.run(samples))
    }

    @Test
    fun aRecordingInTwoPartsPlaysAsOne() {
        val samples = tone(384_000, 1_000, 4_000)
        val whole = processor(384_000).run(samples)
        val parts = processor(384_000)
        val first = parts.run(samples.copyOfRange(0, 4_002))
        parts.queueEndOfStream()
        parts.flush()
        assertEquals(whole, first + parts.run(samples.copyOfRange(4_002, samples.size)))
    }

    @Test
    fun twoInARowTakeAQuarterOf768() {
        val first = processor(768_000, channels = 6)
        val second = processor(384_000, channels = 6)
        val output = second.run(first.run(tone(768_000, 1_000, 76_800, 6), channels = 6).toShortArray(), channels = 6)
        assertEquals(76_800 / 4 * 6, output.size)
        assertEquals(0.0, level(output, channels = 6), 0.1)
    }
}

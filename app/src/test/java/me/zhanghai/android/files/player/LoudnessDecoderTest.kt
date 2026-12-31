/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.player

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.nio.ByteBuffer
import me.zhanghai.android.files.player.LoudnessAnalysis.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LoudnessDecoderTest {
    @Test
    fun fillsAvailableInputsWithoutWaitingAndReleasesLastFloatPcmBeforeEnding() {
        val extractor = mockk<MediaExtractor>(relaxed = true)
        val codec = mockk<MediaCodec>(relaxed = true)
        val format = MediaFormat.createAudioFormat("audio/mpeg", 44_100, 2)
        val source = LoudnessAnalysis.MediaCodecSource(extractor, codec, format)
        every { extractor.sampleTime } returns 8_000_000L
        every { codec.dequeueInputBuffer(0L) } returnsMany listOf(0, 1, 2)
        every { codec.getInputBuffer(any()) } returns ByteBuffer.allocate(32)
        every { extractor.readSampleData(any(), 0) } returnsMany listOf(32, 32, -1)
        every { codec.outputFormat } returns MediaFormat.createAudioFormat("audio/raw", 44_100, 2).apply {
            setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT)
        }
        var outputs = 0
        every { codec.dequeueOutputBuffer(any(), any()) } answers {
            if (++outputs == 1) MediaCodec.INFO_OUTPUT_FORMAT_CHANGED else {
                firstArg<MediaCodec.BufferInfo>().set(4, 8, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                3
            }
        }
        every { codec.getOutputBuffer(3) } returns ByteBuffer.allocateDirect(12)
        assertTrue(source.seekTo(8_000_000))
        verify(exactly = 0) { codec.flush() }
        assertTrue((source.next() as Step.FormatChanged).format.float)
        verify(exactly = 3) { codec.dequeueInputBuffer(0L) }
        val tail = source.next() as Step.Data
        assertEquals(8, tail.buffer.remaining())
        tail.release()
        verify(exactly = 1) { codec.releaseOutputBuffer(3, false) }
        assertEquals(Step.End, source.next())
        verify(exactly = 2) { codec.dequeueOutputBuffer(any(), any()) }
        every { extractor.sampleTime } returns 28_000_000L
        assertTrue(source.seekTo(28_000_000))
        verify(exactly = 1) { codec.flush() }
        source.close()
    }
}

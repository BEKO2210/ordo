/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.player

import me.zhanghai.android.files.player.LoudnessAnalysis.Format
import me.zhanghai.android.files.player.LoudnessAnalysis.Source
import me.zhanghai.android.files.player.LoudnessAnalysis.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/** Media files are untrusted: the loudness measurement must stop on absurd formats, endless decoders and bad files. */
class LoudnessAnalysisTest {
    private val cache = object : LoudnessAnalysis.Cache {
        val values = HashMap<String, String>()
        override fun get(key: String) = values[key]
        override fun put(key: String, value: String) {
            values[key] = value
        }
    }

    /** A 1 kHz sine at -20 dBFS, [seconds] long, or endless when null; [steps] may prepend other answers. */
    private class FakeSource(
        override val format: Format,
        private val seconds: Double?,
        private val endlessTryAgain: Boolean = false,
        private val later: Format? = null
    ) : Source {
        private var frames = 0L
        var closed = false

        override fun next(): Step {
            if (endlessTryAgain) return Step.TryAgain
            if (later != null && frames == 0L) {
                frames = 1
                return Step.FormatChanged(later)
            }
            if (seconds != null && frames >= seconds * format.sampleRate) return Step.End
            val buffer = ByteBuffer.allocate(1_024 * format.channels * 2).order(ByteOrder.nativeOrder())
            repeat(1_024) {
                val value = (0.1 * sin(2 * PI * 1_000 * frames / format.sampleRate) * 32_767).toInt().toShort()
                repeat(format.channels) { buffer.putShort(value) }
                frames++
            }
            buffer.flip()
            return Step.Data(buffer) {}
        }

        override fun close() {
            closed = true
        }
    }

    private val stereo = Format(2, 48_000, false)

    /** Four minutes at 44.1 kHz. A quiet intro and bridge, two loud sections and a quieter ending. */
    private class Song(val pcmFloat: Boolean, val seekable: Boolean) : Source {
        override val format = Format(2, 44_100, false, 240_000_000)
        var decoded = 0
        val seeks = mutableListOf<Long>()
        private var position = 0
        private var announce = true
        private var outstanding = false
        private val tones = listOf(0.03, 0.13, 0.04, 0.18, 0.055, 0.11).map { amplitude ->
            val samples = format.sampleRate / 10
            ByteBuffer.allocateDirect(samples * 2 * if (pcmFloat) 4 else 2).order(ByteOrder.nativeOrder()).apply {
                repeat(samples) { n ->
                    val x = amplitude * sin(2 * PI * 1000 * n / format.sampleRate)
                    repeat(2) { if (pcmFloat) putFloat(x.toFloat()) else putShort((32767 * x).toInt().toShort()) }
                }
                flip()
            }
        }

        override fun seekTo(timeUs: Long): Boolean {
            check(!outstanding)
            if (!seekable) return false
            seeks += timeUs
            position = (timeUs / 100_000).toInt()
            announce = true
            return true
        }

        override fun next(): Step {
            check(!outstanding)
            if (announce) {
                announce = false
                return Step.FormatChanged(format.copy(float = pcmFloat))
            }
            if (position >= 2400) return Step.End
            val tone = when (position++ / 10) {
                in 0..26 -> 0
                in 27..84 -> 1
                in 85..143 -> 2
                in 144..184 -> 3
                in 185..215 -> 4
                else -> 5
            }
            decoded++
            outstanding = true
            return Step.Data(tones[tone].apply { rewind() }) { outstanding = false }
        }

        override fun close() = check(!outstanding)
    }

    @Test
    fun sampledLoudAndQuietPartsStayWithinOneLuOfTheFullScanWithoutClaimingAPeak() {
        val analysis = LoudnessAnalysis(cache, { null })
        val full = analysis.measure(Song(pcmFloat = false, seekable = false))!!
        assertEquals(0.18f, full.peak!!, 0.001f)
        for (pcmFloat in listOf(false, true)) {
            val song = Song(pcmFloat, seekable = true)
            val estimate = analysis.measure(song)!!
            println("240 s, float=$pcmFloat, full=${full.gainDb}, sampled=${estimate.gainDb}, decoded=${song.decoded / 10} s")
            assertEquals(full.gainDb, estimate.gainDb, 1f)
            assertNull(estimate.peak)
            assertEquals(480, song.decoded)
            assertEquals((0..11).map { 8_000_000L + it * 20_000_000L }, song.seeks)
        }
    }

    @Test
    fun warmupAndShortSectionsNeverFormBlocksAcrossCuts() {
        val meter = LoudnessMeter(48_000, 1)
        val frame = FloatArray(1)
        repeat(3) {
            meter.startSegment(9_600)
            repeat(24_000) { n ->
                frame[0] = if (n % 2 == 0) 0.2f else -0.2f
                meter.add(frame)
            }
        }
        assertNull(meter.integrated())
        repeat(4_800) { meter.add(frame) }
        assertNotNull(meter.integrated())
    }

    @Test
    fun interruptedMeasurementsAreNotCachedEvenWhenTheExceptionClearsTheFlag() {
        val file = File("/music/aborted.aac")
        val analysis = LoudnessAnalysis(cache, { throw InterruptedException() })
        try {
            assertNull(analysis.measure(file))
            assertNull(analysis.cached(file))
        } finally {
            Thread.interrupted()
        }
    }

    @Test
    fun decoderOutputRateDeterminesTheFrameLimitButCannotExtendTheDeclaredDuration() {
        val file = File("/music/heaac.m4a")
        val encoded = Format(2, 24_000, false, 1_000_000)
        val decoded = stereo.copy(durationUs = 99_000_000)
        fun source(seconds: Double) = object : Source by FakeSource(stereo, seconds, later = decoded) {
            override val format = encoded
        }
        val analysis = LoudnessAnalysis(cache, { source(1.0) })
        assertNotNull(analysis.measure(file))
        assertNull(analysis.measure(source(1.2)))
        assertEquals(48_000L * 4 * 60 * 60, LoudnessAnalysis.maxFrames(stereo.copy(durationUs = Long.MAX_VALUE)))
    }

    @Test
    fun temporaryReadErrorLeavesNoCacheEntry() {
        val file = File("/music/not-ready.mp3")
        val analysis = LoudnessAnalysis(cache, { throw java.io.InterruptedIOException() })
        assertNull(analysis.measure(file))
        assertNull(analysis.cached(file))
    }

    @Test
    fun absurdFormatsAreRefused() {
        val analysis = LoudnessAnalysis(cache, { null })
        assertNull(analysis.measure(FakeSource(Format(0, 48_000, false), 1.0)))
        assertNull(analysis.measure(FakeSource(Format(99, 48_000, false), 1.0)))
        assertNull(analysis.measure(FakeSource(Format(2, 1_000_000, false), 1.0)))
        assertNull(analysis.measure(FakeSource(Format(2, 100, false), 1.0)))
        // Plausible at the start, absurd after a format change.
        assertNull(analysis.measure(FakeSource(stereo, 1.0, later = Format(2, 5_000_000, false))))
        assertNotNull(analysis.measure(FakeSource(stereo, 3.0)))
    }

    @Test
    fun aDecoderThatNeverDeliversIsGivenUp() {
        val analysis = LoudnessAnalysis(cache, { null })
        assertNull(analysis.measure(FakeSource(stereo, null, endlessTryAgain = true)))
    }

    @Test
    fun anEndlessStreamStopsAtItsDeclaredLength() {
        val analysis = LoudnessAnalysis(cache, { null })
        // Declares 2 s but never ends: stopped once it passes 2.2 s.
        assertNull(analysis.measure(FakeSource(stereo.copy(durationUs = 2_000_000), null)))
        assertEquals(48_000L * 4 * 60 * 60, LoudnessAnalysis.maxFrames(stereo))
        assertEquals(105_600L, LoudnessAnalysis.maxFrames(stereo.copy(durationUs = 2_000_000)))
    }

    @Test
    fun theWallClockLimitStopsASlowDecoder() {
        var clock = 0L
        val analysis = LoudnessAnalysis(cache, { null }, now = { clock.also { clock += 1_000 } })
        assertNull(analysis.measure(FakeSource(stereo, null)))
        assertTrue("stopped near 30 s", clock in LoudnessAnalysis.MAX_MILLIS..LoudnessAnalysis.MAX_MILLIS + 5_000)
    }

    @Test
    fun aMeasurementStoppedByTheTimeLimitCanBeRetried() {
        var clock = 0L
        var opened = 0
        val analysis = LoudnessAnalysis(cache, {
            opened++
            FakeSource(stereo, if (opened == 1) null else 1.0)
        }, now = { clock.also { if (opened == 1) clock += 1_000 } })
        val file = File("/music/slow.flac")

        assertNull(analysis.measure(file))
        assertNull(analysis.cached(file))
        assertNotNull(analysis.cachedOrMeasure(file))
        assertEquals(2, opened)
    }

    @Test
    fun aStalledDecoderDoesNotPoisonTheCache() {
        val file = File("/music/stalled.mp3")
        val analysis = LoudnessAnalysis(cache, { FakeSource(stereo, null, endlessTryAgain = true) })
        assertNull(analysis.measure(file))
        assertNull(analysis.cached(file))
    }

    @Test
    fun oldFailuresAreRetriedButGoodMeasurementsStayValid() {
        val file = File("/music/timeout.mp3")
        val analysis = LoudnessAnalysis(cache, { FakeSource(stereo, 1.0) })
        cache.values[file.path] = "0|0|2;22.795551;0.03"
        assertEquals(22.795551f, analysis.cachedOrMeasure(file)!!.gainDb, 0f)
        cache.values[file.path] = "0|0|2;x"
        assertNull(analysis.cached(file))
        assertEquals(2f, analysis.cachedOrMeasure(file)!!.gainDb, 0.15f)
    }

    @Test
    fun aMeasurementStoppedAsTooLongIsRememberedAsAFailure() {
        var opened = 0
        val analysis = LoudnessAnalysis(cache, {
            opened++
            FakeSource(stereo.copy(durationUs = 1_000), null)
        })
        val file = File("/music/long.flac")

        assertNull(analysis.measure(file))
        assertEquals(LoudnessAnalysis.Cached.Failed, analysis.cached(file))
        assertNull(analysis.cachedOrMeasure(file))
        assertEquals(1, opened)
    }

    @Test
    fun measurementsFromBeforeTheBs1770VersionAreMeasuredAgain() {
        val file = File("/music/old.flac")
        cache.values[file.path] = "0|0|2.0;0.1"
        var opened = 0
        val analysis = LoudnessAnalysis(cache, {
            opened++
            FakeSource(stereo, 5.0)
        })

        assertNotNull(analysis.cachedOrMeasure(file))
        assertEquals(1, opened)
    }

    @Test
    fun aBadFileIsRememberedAndNeverDecodedAgain() {
        var opened = 0
        val file = File("/nonexistent/song.mp3")
        val analysis = LoudnessAnalysis(cache, {
            opened++
            throw OutOfMemoryError("hostile file")
        })
        assertNull(analysis.measure(file))
        assertEquals(LoudnessAnalysis.Cached.Failed, analysis.cached(file))
        // The service asks the cache first: a failed file is not opened a second time.
        assertEquals(1, opened)
    }

    @Test
    fun aGoodFileIsMeasuredAndCached() {
        val source = FakeSource(stereo, 5.0)
        val analysis = LoudnessAnalysis(cache, { source })
        val file = File("/music/song.flac")
        val info = analysis.measure(file)!!
        // -20 dBFS stereo 1 kHz reads about -20 LUFS: +2 dB to -18 LUFS.
        assertEquals(2f, info.gainDb, 0.15f)
        assertTrue(source.closed)
        val cached = analysis.cached(file) as LoudnessAnalysis.Cached.Measured
        assertEquals(info.gainDb, cached.info.gainDb, 0f)
    }

    @Test
    fun cachedOrMeasureMeasuresOnceThenUsesTheCache() {
        var opened = 0
        val analysis = LoudnessAnalysis(cache, {
            opened++
            FakeSource(stereo, 5.0)
        })
        val file = File("/music/again.flac")
        val first = analysis.cachedOrMeasure(file)!!
        val second = analysis.cachedOrMeasure(file)!!
        assertEquals(first.gainDb, second.gainDb, 0f)
        assertEquals(1, opened)
    }

    @Test
    fun aMeasurementFinishingAfterAMoveCannotRecreateTheOldName() {
        val file = File.createTempFile("measure", ".flac").apply { writeText("data") }
        val analysis = LoudnessAnalysis(cache, {
            assertTrue(file.delete())
            null
        })
        assertNull(analysis.measure(file))
        assertTrue(cache.values.isEmpty())
    }

    @Test
    fun theCacheIsKeyedByPathAndIgnoresAStaleStamp() {
        val file = File("/music/retag.mp3")
        cache.values[file.path] = "1|1|2.0;0.1"
        var opened = 0
        val analysis = LoudnessAnalysis(cache, {
            opened++
            FakeSource(stereo, 5.0)
        })
        assertNotNull(analysis.cachedOrMeasure(file))
        assertEquals(1, opened)
        assertEquals(1, cache.values.size)
        assertTrue(cache.values.containsKey(file.path))
    }

    @Test
    fun cachedOrMeasureSkipsAFailedFile() {
        var opened = 0
        val analysis = LoudnessAnalysis(cache, {
            opened++
            null
        })
        val file = File("/music/bad.mp3")
        assertNull(analysis.cachedOrMeasure(file))
        assertNull(analysis.cachedOrMeasure(file))
        assertEquals(1, opened)
    }
}

/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.player

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Volume levelling for files without ReplayGain or R128 tags: the file is decoded once in the background and measured
 * after ITU-R BS.1770 ([LoudnessMeter]); the result is the gain to the ReplayGain 2.0 reference (-18 LUFS) plus the
 * sample peak (full scans only), cached per path, size and modification time. Only local files: a network file
 * would have to be downloaded a second time.
 *
 * Media files are untrusted input, so the decoding is bounded: the format must be plausible (1-8 channels,
 * 8-384 kHz, 16-bit or float PCM) at the start and after every format change, the decoded length may exceed the
 * declared duration by at most 10 % (never more than 4 h), the run has a time limit (30 s for music), and a decoder that
 * keeps answering "try again" is given up. Interrupts, stalls and timeouts are retried on the next play.
 */
class LoudnessAnalysis internal constructor(
    private val cache: Cache,
    private val openSource: (File) -> Source?,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val maxMillis: Long = MAX_MILLIS
) {
    constructor(context: Context) : this(
        PreferencesCache(context), ::openMediaCodec
    )

    /** With a longer time limit: a two-hour film's sound takes longer to decode than a song (Ordo Video). */
    constructor(context: Context, maxMillis: Long) : this(
        PreferencesCache(context), ::openMediaCodec, maxMillis = maxMillis
    )

    /** Key-value store of results; SharedPreferences in the app, a map in tests. */
    internal interface Cache {
        fun get(key: String): String?
        fun put(key: String, value: String)
    }

    /** A decoder as the measuring loop sees it. */
    internal interface Source : AutoCloseable {
        /** Channels, sample rate, float output and declared duration (µs, 0 = unknown) of the start format. */
        val format: Format
        /** False on a non-seekable source, which can still be read from the beginning. */
        fun seekTo(timeUs: Long): Boolean = false
        fun next(): Step
    }

    internal data class Format(
        val channels: Int, val sampleRate: Int, val float: Boolean, val durationUs: Long = 0,
        val channelMask: Int = 0
    )

    internal sealed class Step {
        object TryAgain : Step()
        object End : Step()
        class FormatChanged(val format: Format) : Step()
        /** Decoded PCM in native order; [release] hands the buffer back to the decoder. */
        class Data(val buffer: ByteBuffer, val release: () -> Unit) : Step()
    }

    sealed class Cached {
        class Measured(val info: ReplayGainInfo) : Cached()
        object Failed : Cached()
    }

    fun cached(file: File): Cached? = cache.get(key(file))?.let { parse(it, file) }

    /** The remembered result, else a fresh measurement; null for a failed or silent file. Slow: not on main. */
    fun cachedOrMeasure(file: File): ReplayGainInfo? = when (val cached = cached(file)) {
        is Cached.Measured -> cached.info
        Cached.Failed -> null
        null -> measure(file)
    }

    /**
     * Decodes and measures [file]; null when it cannot be decoded or holds nothing loud enough. Slow: not on main.
     * With [remember] false nothing is written (Ordo Video's "Don't remember places").
     */
    fun measure(file: File, remember: Boolean = true): ReplayGainInfo? {
        val before = stamp(file)
        val start = now()
        val result = try {
            val source = openSource(file)
            if (source == null) Cached.Failed else source.use { analyse(it, start) }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } catch (e: MediaCodec.CodecException) {
            if (e.isTransient || e.isRecoverable) null else Cached.Failed
        } catch (_: OutOfMemoryError) {
            // Keep the existing guard against repeatedly opening a file that exhausts memory.
            Cached.Failed
        } catch (_: Throwable) {
            // A cancellation or a temporarily unreadable file says nothing about the encoding.
            null
        }
        if (result == null || Thread.currentThread().isInterrupted || now() - start > maxMillis) return null
        val info = (result as? Cached.Measured)?.info
        // The decoder may still hold a file that has since moved, even into the vault.
        if (remember && stamp(file) == before) {
            val payload = if (info == null) FAILED else "$CACHE_VERSION${info.gainDb};${info.peak ?: 0f}"
            cache.put(key(file), "$before|$payload")
        }
        return info
    }

    internal fun measure(source: Source): ReplayGainInfo? = (analyse(source, now()) as? Cached.Measured)?.info

    /** A null result is temporary and must not enter the cache. */
    private fun analyse(source: Source, start: Long): Cached? {
        var format = source.format.takeIf(::plausible) ?: return Cached.Failed
        var frameLimit = maxFrames(format)
        val duration = format.durationUs
        // Centre each excerpt in its share of the track. Only use bounded, known durations for seeks.
        fun position(index: Int) = duration * (2 * index + 1) / (2 * SEGMENTS) - SEGMENT_SECONDS * 500_000L
        val sampled = duration in SAMPLE_FROM_US..(MAX_SECONDS * 1_000_000) && source.seekTo(position(0))
        var meter = LoudnessMeter(format.sampleRate, format.channels, format.channelMask)
        val pcm = PcmReader()
        var frames = 0L
        var idle = 0
        var segment = 0
        var inSegment = 0
        while (true) {
            if (Thread.currentThread().isInterrupted || now() - start > maxMillis) return null
            when (val step = source.next()) {
                Step.End -> if (sampled) return null else break
                Step.TryAgain -> if (++idle > MAX_IDLE) return null
                is Step.FormatChanged -> {
                    val next = step.format.takeIf(::plausible) ?: return Cached.Failed
                    if (next != format) {
                        if (frames != 0L) return null
                        format = next
                        // HE-AAC may decode at twice the rate in the container. Keep its original time bound.
                        frameLimit = maxFrames(next.copy(durationUs = duration))
                        meter = LoudnessMeter(format.sampleRate, format.channels, format.channelMask)
                    }
                    idle = 0
                }
                is Step.Data -> {
                    try {
                        val available = step.buffer.remaining() / (format.channels * if (format.float) 4 else 2)
                        if (available == 0) {
                            if (++idle > MAX_IDLE) return null
                            continue
                        }
                        idle = 0
                        frames += available
                        if (frames > frameLimit) return Cached.Failed
                        if (sampled && inSegment == 0) meter.startSegment(format.sampleRate / 5)
                        val count = if (sampled) minOf(available, SEGMENT_SECONDS * format.sampleRate - inSegment)
                            else available
                        pcm.add(step.buffer, format, count, meter)
                        if (sampled) inSegment += count
                    } finally {
                        step.release()
                    }
                    if (sampled && inSegment == SEGMENT_SECONDS * format.sampleRate) {
                        if (++segment == SEGMENTS) break
                        if (!source.seekTo(position(segment))) return null
                        inSegment = 0
                    }
                }
            }
        }
        // Silent excerpts do not establish that the entire file is silent.
        val lufs = meter.integrated() ?: return if (sampled) null else Cached.Failed
        val peak = meter.peak.takeIf { !sampled && it > 0f }
        return Cached.Measured(ReplayGainInfo((LoudnessMeter.REFERENCE_LUFS - lufs).toFloat(), peak))
    }

    /** One bulk read from the codec's direct buffer per chunk, with fixed-size scratch space. */
    private class PcmReader {
        private val floats = FloatArray(8192)
        private val shorts = ShortArray(floats.size)

        fun add(input: ByteBuffer, format: Format, frames: Int, meter: LoudnessMeter) {
            val channels = format.channels
            val floatInput = if (format.float) input.asFloatBuffer() else null
            val shortInput = if (!format.float) input.asShortBuffer() else null
            var remaining = frames
            while (remaining > 0) {
                val count = minOf(remaining, floats.size / channels)
                val size = count * channels
                if (floatInput != null) floatInput.get(floats, 0, size) else {
                    shortInput!!.get(shorts, 0, size)
                    for (i in 0 until size) floats[i] = shorts[i] / 32_768f
                }
                for (i in 0 until count) meter.add(floats, i * channels)
                remaining -= count
            }
        }
    }

    private fun key(file: File) = file.path

    private fun stamp(file: File) = "${file.length()}|${file.lastModified()}"

    private fun parse(value: String, file: File): Cached? {
        val bar = value.indexOf('|')
        if (bar < 0) return legacyParse(value)
        val rest = value.substring(bar + 1)
        val bar2 = rest.indexOf('|')
        if (bar2 < 0) return legacyParse(value)
        val len = value.substring(0, bar).toLongOrNull() ?: return null
        val mtime = rest.substring(0, bar2).toLongOrNull() ?: return null
        if (len != file.length() || mtime != file.lastModified()) return null
        return legacyParse(rest.substring(bar2 + 1))
    }

    private fun legacyParse(value: String): Cached? {
        if (value == FAILED) return Cached.Failed
        if (!value.startsWith(CACHE_VERSION)) return null
        val payload = value.removePrefix(CACHE_VERSION)
        val parts = payload.split(';')
        val gain = parts.getOrNull(0)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val peak = parts.getOrNull(1)?.toFloatOrNull()?.takeIf { it > 0f }
        return Cached.Measured(ReplayGainInfo(gain, peak))
    }

    private class PreferencesCache(context: Context) : Cache {
        private val preferences = context.getSharedPreferences(CACHE_NAME, Context.MODE_PRIVATE)
        override fun get(key: String): String? = preferences.getString(key, null)
        override fun put(key: String, value: String) {
            val file = File(key)
            if (file.isFile) preferences.edit().putString(key, value).apply()
            if (!file.isFile) preferences.edit().remove(key).apply()
        }
    }

    internal companion object {
        internal const val CACHE_NAME = "audio_loudness"
        private const val CACHE_VERSION = "2;"
        // Old "2;x" included timeouts. Keep successful v2 entries and retry old failures.
        private const val FAILED = "3;x"
        private const val SEGMENTS = 12
        private const val SEGMENT_SECONDS = 4
        private const val SAMPLE_FROM_US = 90_000_000L
        private const val SEEK_SLACK_US = 3_000_000L
        private const val TIMEOUT_US = 10_000L
        internal const val MAX_MILLIS = 30_000L
        /** Consecutive "try again" answers (10 ms each) before a stuck decoder is given up: 5 s. */
        internal const val MAX_IDLE = 500
        private const val MAX_SECONDS = 4 * 60 * 60L

        internal fun plausible(format: Format): Boolean =
            format.channels in 1..8 && format.sampleRate in 8_000..384_000

        /** Declared duration + 10 %, never more than 4 h of audio. */
        internal fun maxFrames(format: Format): Long {
            val cap = MAX_SECONDS * format.sampleRate
            if (format.durationUs <= 0 || format.durationUs >= MAX_SECONDS * 1_000_000) return cap
            return minOf(cap, format.durationUs * format.sampleRate / 1_000_000 * 11 / 10)
        }

        private fun openMediaCodec(file: File): Source? {
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                extractor.setDataSource(file.path)
                val track = (0 until extractor.trackCount).firstOrNull {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                } ?: run {
                    extractor.release()
                    return null
                }
                extractor.selectTrack(track)
                val input = extractor.getTrackFormat(track)
                codec = MediaCodec.createDecoderByType(input.getString(MediaFormat.KEY_MIME)!!)
                codec.configure(input, null, null, 0)
                codec.start()
                return MediaCodecSource(extractor, codec, input)
            } catch (exception: Throwable) {
                runCatching { codec?.release() }
                extractor.release()
                throw exception
            }
        }
    }

    internal class MediaCodecSource(
        private val extractor: MediaExtractor,
        private val codec: MediaCodec,
        input: MediaFormat
    ) : Source {
        override val format = Format(
            input.getInteger(MediaFormat.KEY_CHANNEL_COUNT), input.getInteger(MediaFormat.KEY_SAMPLE_RATE), false,
            if (input.containsKey(MediaFormat.KEY_DURATION)) input.getLong(MediaFormat.KEY_DURATION) else 0,
            if (input.containsKey(MediaFormat.KEY_CHANNEL_MASK)) input.getInteger(MediaFormat.KEY_CHANNEL_MASK) else 0
        )
        private val info = MediaCodec.BufferInfo()
        private var inputDone = false
        private var started = false
        private var ended = false

        override fun seekTo(timeUs: Long): Boolean {
            // Before the first input, flushing could discard the codec-specific configuration.
            if (started) codec.flush()
            extractor.seekTo(timeUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            // An Ogg file only has a page to land on every second or so. Excerpts are at least 7.5 s apart.
            if (extractor.sampleTime !in (timeUs - SEEK_SLACK_US)..(timeUs + SEEK_SLACK_US)) {
                if (!started) extractor.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                return false
            }
            inputDone = false
            ended = false
            return true
        }

        override fun next(): Step {
            if (ended) return Step.End
            // Keep the decoder fed. Bound even an endless producer and only wait on output.
            for (i in 0 until 16) {
                if (inputDone || Thread.currentThread().isInterrupted) break
                val index = codec.dequeueInputBuffer(0)
                if (index < 0) break
                started = true
                val size = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
                if (size < 0) {
                    codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    inputDone = true
                } else {
                    codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                    extractor.advance()
                }
            }
            val index = codec.dequeueOutputBuffer(info, TIMEOUT_US)
            return when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val output = codec.outputFormat
                    val encoding = if (output.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        output.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    } else AudioFormat.ENCODING_PCM_16BIT
                    // Only 16-bit and float PCM are read; anything else counts as implausible (no channels).
                    val supported = encoding == AudioFormat.ENCODING_PCM_16BIT || encoding == AudioFormat.ENCODING_PCM_FLOAT
                    Step.FormatChanged(
                        Format(
                            if (supported) output.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 0,
                            output.getInteger(MediaFormat.KEY_SAMPLE_RATE), encoding == AudioFormat.ENCODING_PCM_FLOAT,
                            format.durationUs,
                            if (output.containsKey(MediaFormat.KEY_CHANNEL_MASK)) {
                                output.getInteger(MediaFormat.KEY_CHANNEL_MASK)
                            } else 0
                        )
                    )
                }
                index >= 0 -> {
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 && info.size == 0) {
                        codec.releaseOutputBuffer(index, false)
                        Step.End
                    } else {
                        val buffer = codec.getOutputBuffer(index)!!.order(ByteOrder.nativeOrder())
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val last = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        if (last) inputDone = true
                        Step.Data(buffer) {
                            codec.releaseOutputBuffer(index, false)
                            if (last) ended = true
                        }
                    }
                }
                else -> Step.TryAgain
            }
        }

        override fun close() {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            runCatching { extractor.release() }
        }
    }
}

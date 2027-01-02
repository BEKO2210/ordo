/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.player

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.audio.AudioSink
import com.google.common.collect.ImmutableList
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Duration
import me.zhanghai.android.files.player.output.HiResAudioSink
import me.zhanghai.android.files.player.output.HiResOutput
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.shadows.ShadowAudioTrack
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VolumeBoostOutputTest {
    private val context = RuntimeEnvironment.getApplication()
    private val manager = context.getSystemService(AudioManager::class.java)
    private val outputs = mutableListOf<VolumeBoostOutput>()
    private val main = shadowOf(Looper.getMainLooper())
    private val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()

    @Before fun setUp() {
        useRobolectricApplication()
        Settings.SPEAKER_BOOST.putValue(180)
    }

    @After fun tearDown() {
        outputs.forEach { it.release() }
        Settings.SPEAKER_BOOST.putValue(100)
    }

    private fun observe(boost: VolumeBoost) {
        outputs += VolumeBoostOutput(manager, Handler(Looper.getMainLooper()), boost) {}
    }

    private fun device(type: Int) = AudioDeviceInfoBuilder.newBuilder().setType(type).build().also {
        // API 24 dereferences the port name that Robolectric leaves null.
        ReflectionHelpers.setField(ReflectionHelpers.getField<Any>(it, "mPort"), "mName", "Output $type")
    }

    private fun routeTo(device: AudioDeviceInfo) {
        shadowOf(manager).setAudioDevicesForAttributes(media, ImmutableList.of(device))
        ShadowAudioTrack.setRoutedDevice(device)
    }

    private fun HiResAudioSink.writePcm() {
        handleBuffer(ByteBuffer.allocateDirect(4096).order(ByteOrder.LITTLE_ENDIAN), 0L, 1)
    }

    private fun withSink(allowsBitPerfect: Boolean = true, test: (HiResAudioSink, VolumeBoost) -> Unit) {
        val chain = KlangProcessors()
        val boost = chain.truePeak.boost
        observe(boost)
        val output = HiResOutput(context, allowsBitPerfect)
        val sink = HiResAudioSink(context, chain.chain, output)
        try {
            val format = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW)
                .setSampleRate(48000).setChannelCount(2).setPcmEncoding(C.ENCODING_PCM_16BIT).build()
            sink.configure(AudioSink.AudioSinkConfig.Builder(format).build())
            sink.play()
            sink.writePcm()
            test(sink, boost)
        } finally {
            sink.release()
            output.release()
        }
    }

    @Test @Config(sdk = [24, 34])
    fun switchingAlreadyConnectedOutputsDropsGainBeforeTheFirstPoll() {
        val speaker = device(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        val phones = device(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        shadowOf(manager).setOutputDevices(listOf(speaker, phones))
        routeTo(speaker)
        withSink { _, boost ->
            main.idle()
            assertEquals(180, boost.state.percent)
            val stream = boost.state.stream
            routeTo(phones)
            main.idle()
            assertEquals(100, boost.state.percent)
            assertTrue(boost.state.stream != stream)
            assertTrue(boost.needsWarning)
            boost.confirm(boost.state)
            boost.follow(true)
            assertTrue(boost.state.following)
            // Both notifications find the original headphones again by the time the handler runs.
            ShadowAudioTrack.setRoutedDevice(null)
            ShadowAudioTrack.setRoutedDevice(phones)
            main.idle()
            assertTrue(boost.hasRoute)
            assertEquals(100, boost.state.percent)
            assertFalse(boost.state.following)
            // A stale speaker prediction must not restore gain on an unrouted track.
            shadowOf(manager).setAudioDevicesForAttributes(media, ImmutableList.of(speaker))
            ShadowAudioTrack.setRoutedDevice(null)
            main.idle()
            boost.step(1)
            boost.confirm(boost.state)
            assertEquals(100, boost.state.percent)
        }
    }

    @Test fun seekingKeepsTheConfirmedLevelAndQueueOnlyOnTheSameHeadphones() {
        val phones = device(AudioDeviceInfo.TYPE_WIRED_HEADSET)
        val other = device(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
        routeTo(phones)
        withSink { sink, boost ->
            main.idle()
            assertTrue(boost.needsWarning)
            boost.confirm(boost.state)
            repeat(4) { boost.step(1) }
            boost.follow(true)
            fun seekTo(output: AudioDeviceInfo) {
                sink.flush()
                ShadowAudioTrack.setRoutedDevice(null)
                sink.writePcm()
                main.idle()
                assertFalse(boost.hasRoute)
                assertEquals(100, boost.state.outputPercent)
                assertEquals(150, boost.state.percent)
                assertTrue(boost.state.following)
                routeTo(output)
                main.idle()
                assertTrue(boost.hasRoute)
            }
            seekTo(phones)
            assertEquals(150, boost.state.outputPercent)
            assertTrue(boost.state.following)
            // The poll may read the new track's route before its first notification arrives.
            sink.flush()
            ShadowAudioTrack.setRoutedDevice(null)
            sink.writePcm()
            main.idle()
            routeTo(phones)
            boost.checkRoute!!()
            main.idle()
            assertEquals(150, boost.state.outputPercent)
            assertTrue(boost.state.following)
            seekTo(other)
            assertEquals(100, boost.state.percent)
            assertFalse(boost.state.following)
            assertTrue(boost.needsWarning)
            boost.step(1)
            assertEquals(100, boost.state.outputPercent)
        }
    }

    @Test fun theFirstTrackFindsTheSpeakerEvenWhenPausedWithoutARoutingCallback() {
        val speaker = device(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)
        shadowOf(manager).setAudioDevicesForAttributes(media, ImmutableList.of(speaker))
        // Music allows bit-perfect playback, video always mixes.
        for (allowsBitPerfect in listOf(true, false)) {
            ShadowAudioTrack.setRoutedDevice(null)
            withSink(allowsBitPerfect) { sink, boost ->
                sink.pause()
                main.idle()
                assertEquals(100, boost.state.outputPercent)
                // The normal setter would also notify every registered listener.
                ReflectionHelpers.setStaticField(ShadowAudioTrack::class.java, "routedDevice", speaker)
                main.idleFor(Duration.ofMillis(500))
                assertEquals(180, boost.state.outputPercent)
            }
        }
    }

    @Test fun loweringTheSpeakerLevelReachesOnlyOtherSpeakerPlayback() {
        fun player() = VolumeBoost().apply {
            observe(this)
            path(VolumeBoost.Path.PCM)
            route(listOf(1), null, speaker = true)
        }
        val music = player()
        val video = player()
        assertEquals(180, video.state.percent)
        music.step(-1)
        assertEquals(170, video.state.percent)
        video.route(listOf(2), "headphones")
        video.confirm(video.state)
        music.resetLevel()
        assertEquals(110, video.state.percent)
    }
}

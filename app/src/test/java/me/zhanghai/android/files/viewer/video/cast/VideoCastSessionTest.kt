/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.video.cast

import android.content.Context
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.slider.Slider
import java.io.RandomAccessFile
import java.net.ServerSocket
import me.zhanghai.android.files.R
import me.zhanghai.android.files.player.cast.CastDevice
import me.zhanghai.android.files.player.cast.CastDeviceAuth
import me.zhanghai.android.files.player.cast.CastManager
import me.zhanghai.android.files.player.cast.CastProtocol
import me.zhanghai.android.files.provider.common.JvmTestFileSystems
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowToast

/**
 * Casting a film when the TV cannot take it: the phone pauses while it tries, then plays on where it was and says why
 * (no screen, a format TVs do not play, a TV that does not answer). Also the TVs marked as changed.
 */
@RunWith(RobolectricTestRunner::class)
class VideoCastSessionTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var root: FrameLayout
    private lateinit var controller: ActivityController<AppCompatActivity>
    private val events = mutableListOf<String>()
    private val phases = mutableListOf<CastManager.Phase>()
    private var media: VideoCastSession.Media? =
        VideoCastSession.Media("file:///sdcard/Movies/Urlaub.mp4", "Urlaub", 42_000, playWhenReady = true)
    private lateinit var session: VideoCastSession

    @Before
    fun setUp() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.Theme_MaterialFiles)
        controller.setup()
        context = controller.get()
        root = FrameLayout(context).apply {
            addView(View(context).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO })
        }
        controller.get().setContentView(root)
        session = VideoCastSession(
            root, ImageButton(context).apply { contentDescription = "rewind" },
            ImageButton(context).apply { contentDescription = "forward" }, { 10_000L },
            object : VideoCastSession.Host {
                override fun castMedia() = media
                override fun onCastStarted() { events += "started" }
                override fun onCastEnded(positionMs: Long?) { events += "ended $positionMs" }
                override fun onCastFailed(play: Boolean) { events += "failed $play" }
            }
        )
        session.addListener { phases += session.phase }
    }

    @After
    fun tearDown() {
        session.release()
        runCatching { controller.pause().stop().destroy() }
    }

    private fun tv(name: String = "Wohnzimmer", port: Int = 8009, hasVideo: Boolean = true) =
        CastDevice("id-1", name, null, "127.0.0.1", port, hasVideo)

    private fun untilIdle() {
        val end = System.currentTimeMillis() + 10_000
        while (session.phase != CastManager.Phase.IDLE) {
            check(System.currentTimeMillis() < end) { "timed out\n${busyWorkers()}" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.yield()
        }
    }

    private fun casting(status: CastProtocol.MediaStatus, volume: Double? = 0.45) {
        session.phase = CastManager.Phase.CASTING
        session.device = tv()
        session.title = "Urlaub"
        session.status = status
        session.statusAtMs = System.currentTimeMillis()
        session.volume = volume
        session.showPanel()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun aTvThatDoesNotAnswerLeavesTheFilmPlayingHere() {
        val port = ServerSocket(0).use { it.localPort }
        session.connect(tv(port = port), confirmed = false)
        assertEquals(CastManager.Phase.CONNECTING, session.phase)
        assertEquals("Wohnzimmer", session.device?.name)
        assertEquals(listOf("started"), events)
        untilIdle()
        assertEquals(listOf("started", "failed true"), events)
        assertEquals(listOf(CastManager.Phase.CONNECTING, CastManager.Phase.IDLE), phases)
        assertNull(session.device)
        assertFalse(session.isCasting)
        assertEquals(
            context.getString(R.string.video_cast_continues_here, context.getString(R.string.cast_error_connect, "Wohnzimmer")),
            ShadowToast.getTextOfLatestToast()
        )
        // Nothing to end now.
        session.disconnect()
        assertEquals(2, phases.size)
    }

    @Test
    fun aFormatTvsDoNotPlayIsNamedBeforeAnythingConnects() {
        media = VideoCastSession.Media("file:///sdcard/Movies/Alt.avi", "Alt", 0, playWhenReady = false)
        session.connect(tv(), confirmed = false)
        untilIdle()
        assertEquals(listOf("started", "failed false"), events)
        assertEquals(
            context.getString(
                R.string.video_cast_continues_here, context.getString(R.string.video_cast_format_unsupported, "AVI")
            ),
            ShadowToast.getTextOfLatestToast()
        )
    }

    /** What is saved as the place to go on from when the player is closed. */
    @Test
    fun thePlaceOfTheTvIsKnownWhileItPlays() {
        session.castMediaId = "a.mp4"
        assertNull(session.positionOf("a.mp4"))
        session.phase = CastManager.Phase.CASTING
        session.status = CastProtocol.MediaStatus(1, "PAUSED", null, 1200.0, 5400.0, 0)
        assertEquals(1_200_000L, session.positionOf("a.mp4"))
        assertNull("another film was chosen on the phone", session.positionOf("b.mp4"))
    }

    @Test
    fun aSpeakerHasNoScreen() {
        session.connect(tv(name = "Küche", hasVideo = false), confirmed = false)
        assertEquals(CastManager.Phase.IDLE, session.phase)
        assertTrue(events.isEmpty())
        assertEquals(context.getString(R.string.video_cast_no_screen, "Küche"), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun withoutAFilmNothingHappens() {
        media = null
        session.connect(tv(), confirmed = false)
        assertEquals(CastManager.Phase.IDLE, session.phase)
        assertTrue(events.isEmpty())
        assertTrue(phases.isEmpty())
        // Volume keys stay with the phone while nothing is cast.
        assertFalse(session.onVolumeKey(up = true))
        session.release()
        assertTrue(events.isEmpty())
    }

    @Test
    fun aKnownNameOnAnotherDeviceIsMarkedAndTheQuestionCanBeDismissed() {
        context.getSharedPreferences("cast_device_pins", Context.MODE_PRIVATE).edit()
            .putString("Wohnzimmer", CastDeviceAuth.record("id-1", "pin")).commit()
        assertFalse(session.isUnfamiliar(CastDevice("id-1", "Wohnzimmer", null, "h", 1, true)))
        assertTrue(session.isUnfamiliar(CastDevice("id-2", "Wohnzimmer", null, "h", 1, true)))
        assertFalse(session.isUnfamiliar(CastDevice("id-3", "Küche", null, "h", 1, true)))
        session.dismissConfirmation()
        assertNull(session.confirmation)
        assertEquals(listOf(CastManager.Phase.IDLE), phases)
        assertEquals(R.string.video_cast_privacy, session.privacyText)
        assertFalse(session.showsEffectsNote)
    }

    @Test
    fun localFilmSourceAndSidecarSubtitlesArePreparedForTheTv() {
        val film = temp.newFile("Urlaub.mp4").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        temp.newFile("Urlaub.de.srt").writeText("1\n00:00:01,000 --> 00:00:02,000\nHallo\n")
        temp.newFile("Anders.en.srt").writeText("not for this film")
        val uri = film.toURI().toString()

        assertEquals("Urlaub.mp4", session.displayName(uri))
        val filmPath = JvmTestFileSystems.path(film)
        val source = session.source(filmPath, "video/mp4")
        assertEquals(4L, source.size)
        assertEquals(listOf(2, 3, 4), source.open(1).use { it.readBytes().map(Byte::toInt) })
        val subtitles = session.subtitles(filmPath.parent, film.name)
        assertEquals(1, subtitles.size)
        assertEquals("de", subtitles.single().first.language)
        assertTrue(session.languageName("de").isNotBlank())
    }

    @Test
    fun whenTheTvStopsCleanlyThePhoneTakesTheFilmBack() {
        casting(CastProtocol.MediaStatus(1, "PLAYING", null, 90.0, 300.0, 0))
        session.onStatus(CastProtocol.MediaStatus(1, "IDLE", "CANCELLED", 120.0, 300.0, 0))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(CastManager.Phase.IDLE, session.phase)
        assertFalse(session.isCasting)
        assertEquals(listOf("ended 120000"), events)
    }

    @Test
    fun whatRanOnTheTvBeforeDoesNotEndTheNewFilm() {
        casting(CastProtocol.MediaStatus(0, "LOADING", null, 42.0, null, 0))
        session.onStatus(CastProtocol.MediaStatus(1, "IDLE", "INTERRUPTED", 0.0, null, 0))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(session.isCasting)
    }

    @Test
    fun subtitleReadsAreCappedAtFourMebibytes() {
        val small = temp.newFile("small.vtt").apply { writeText("WEBVTT\n") }
        val large = temp.newFile("large.vtt")
        RandomAccessFile(large, "rw").use { it.setLength(4L * 1024 * 1024 + 1) }

        assertEquals("WEBVTT\n", session.readCapped(JvmTestFileSystems.path(small))!!.toString(Charsets.UTF_8))
        assertNull(session.readCapped(JvmTestFileSystems.path(large)))
    }
}

/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.video.seek

import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.Bundle
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.ui.PlayerView
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import java.time.Duration
import java.util.Locale
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.viewer.video.VideoPlayerActivity
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.util.ReflectionHelpers

/**
 * Pro seeking on the video player's real screen: pinch to zoom and the two-finger tap that resets it, frame by frame
 * with its bar and Back, the A-B loop's three presses, what a recreate keeps, keys and "Save frame" without a picture.
 */
@RunWith(RobolectricTestRunner::class)
class VideoSeekProTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var controller: ActivityController<VideoPlayerActivity>
    private val activity: VideoPlayerActivity get() = controller.get()
    private lateinit var seekPro: VideoSeekPro
    private lateinit var player: Player
    private var locale: Locale = Locale.getDefault()

    @Before
    fun setUp() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        Locale.setDefault(Locale.US)
        val film = Paths.get(temp.newFile("Urlaub.mp4").path)
        val intent = Intent(RuntimeEnvironment.getApplication(), VideoPlayerActivity::class.java)
        VideoPlayerActivity.putExtras(intent, listOf(film), 0)
        controller = Robolectric.buildActivity(VideoPlayerActivity::class.java, intent).setup()
        waitFor("the player") { playerView().player != null }
        player = playerView().player!!
        seekPro = activity.seekPro!!
        idle()
    }

    @After
    fun tearDown() {
        Locale.setDefault(locale)
        runCatching { controller.pause().stop().destroy() }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out: $what\n${busyWorkers()}" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
        }
    }

    private fun playerView(): PlayerView = activity.findViewById(R.id.playerView)

    private fun root(): ViewGroup = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup

    private fun moreMenu(): Menu = activity.moreMenu

    private fun moreItem(title: Int): MenuItem {
        val menu = moreMenu()
        val text = activity.getString(title)
        return (0 until menu.size()).map(menu::getItem).first { it.title.toString() == text }
    }

    private fun press(title: Int) {
        moreMenu().performIdentifierAction(moreItem(title).itemId, 0)
        idle()
    }

    private fun find(predicate: (View) -> Boolean): View? {
        fun walk(view: View): View? {
            if (predicate(view)) return view
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))?.let { return it }
            return null
        }
        return walk(root())
    }

    private fun button(description: Int): View =
        find { it.contentDescription?.toString() == activity.getString(description) }!!

    private fun frameLabel(): TextView =
        find { it is TextView && it.text.startsWith("Frame ") } as TextView

    private fun savedState(): Bundle = Bundle().also(seekPro::saveState)

    private fun touch(action: Int, time: Long, vararg points: Pair<Float, Float>): MotionEvent {
        val properties = Array(points.size) {
            MotionEvent.PointerProperties().apply { id = it; toolType = MotionEvent.TOOL_TYPE_FINGER }
        }
        val coordinates = Array(points.size) {
            MotionEvent.PointerCoords().apply { x = points[it].first; y = points[it].second; pressure = 1f; size = 1f }
        }
        return MotionEvent.obtain(
            0, time, action, points.size, properties, coordinates, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0
        )
    }

    private val secondDown = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
    private val secondUp = MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)

    @Test
    fun twoFingersSpreadingZoomInAndAQuickTwoFingerTapResets() {
        val y = 200f
        assertFalse(seekPro.onTouch(touch(MotionEvent.ACTION_DOWN, 0, 60f to y)))
        assertTrue(seekPro.onTouch(touch(secondDown, 10, 60f to y, 260f to y)))
        for ((step, spread) in listOf(80f, 160f, 240f).withIndex()) {
            assertTrue(seekPro.onTouch(touch(MotionEvent.ACTION_MOVE, 40L + 30 * step, 60f - spread / 2 to y, 260f + spread / 2 to y)))
        }
        seekPro.onTouch(touch(secondUp, 200, -60f to y, 380f to y))
        seekPro.onTouch(touch(MotionEvent.ACTION_UP, 210, -60f to y))
        idle()
        val zoom = savedState().getFloatArray("seekPro.zoom")!![0]
        assertTrue("zoom $zoom", zoom > 1.5f)
        // The picture view grows by the zoom (layout, not a view scale).
        assertEquals((root().width * zoom).toInt().toFloat(), playerView().layoutParams.width.toFloat(), 1f)
        assertTrue(find { it is TextView && it.text.toString().endsWith("×") }!!.isShown)

        // Down, down, up, up without moving, well within 300 ms: back to the whole picture.
        seekPro.onTouch(touch(MotionEvent.ACTION_DOWN, 1_000, 100f to y))
        seekPro.onTouch(touch(secondDown, 1_010, 100f to y, 220f to y))
        seekPro.onTouch(touch(secondUp, 1_050, 100f to y, 220f to y))
        seekPro.onTouch(touch(MotionEvent.ACTION_UP, 1_060, 100f to y))
        idle()
        assertEquals(1f, savedState().getFloatArray("seekPro.zoom")!![0])
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, playerView().layoutParams.width)
    }

    @Test
    fun aRecreateKeepsTheZoomThePanAndTheLoop() {
        seekPro.restoreState(Bundle().apply {
            putFloatArray("seekPro.zoom", floatArrayOf(2f, 10_000f, -5f))
            putLongArray("seekPro.ab", longArrayOf(1_000, 5_000))
        })
        idle()
        assertEquals(root().width * 2, playerView().layoutParams.width)
        // The pan stops where an edge of the picture would come inside the screen.
        assertEquals(root().width / 2f, playerView().translationX, 1f)
        assertEquals(-5f, playerView().translationY, 0.01f)
        assertArrayEquals(longArrayOf(1_000, 5_000), savedState().getLongArray("seekPro.ab"))
        assertEquals(activity.getString(R.string.video_seek_ab_clear), moreItem(R.string.video_seek_ab_clear).title)

        // A zoom out of range comes back clamped; a broken bundle changes nothing.
        seekPro.restoreState(Bundle().apply { putFloatArray("seekPro.zoom", floatArrayOf(50f, 0f, 0f)) })
        assertEquals(SeekLogic.MAX_ZOOM, savedState().getFloatArray("seekPro.zoom")!![0])
        seekPro.restoreState(Bundle().apply { putFloatArray("seekPro.zoom", floatArrayOf(2f)) })
        assertEquals(SeekLogic.MAX_ZOOM, savedState().getFloatArray("seekPro.zoom")!![0])
        seekPro.resetZoom()
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, playerView().layoutParams.width)
    }

    @Test
    fun theLoopIsSetByTwoPressesAndEndedByTheThird() {
        press(R.string.video_seek_ab_set_a)
        assertArrayEquals(longArrayOf(0, SeekLogic.AbRepeat.UNSET), savedState().getLongArray("seekPro.ab"))
        assertEquals(activity.getString(R.string.video_seek_ab_set_b), moreItem(R.string.video_seek_ab_set_b).title)

        // B right on A: refused, A stays.
        press(R.string.video_seek_ab_set_b)
        assertArrayEquals(longArrayOf(0, SeekLogic.AbRepeat.UNSET), savedState().getLongArray("seekPro.ab"))

        player.seekTo(5_000)
        idle()
        press(R.string.video_seek_ab_set_b)
        assertArrayEquals(longArrayOf(0, 5_000), savedState().getLongArray("seekPro.ab"))
        // Looping: the player went back to A.
        assertEquals(0L, player.currentPosition)

        press(R.string.video_seek_ab_clear)
        assertArrayEquals(longArrayOf(SeekLogic.AbRepeat.UNSET, SeekLogic.AbRepeat.UNSET), savedState().getLongArray("seekPro.ab"))
        assertEquals(activity.getString(R.string.video_seek_ab_set_a), moreItem(R.string.video_seek_ab_set_a).title)
    }

    @Test
    fun frameByFrameStepsPausedAndBackEndsIt() {
        press(R.string.video_seek_frame_mode)
        val ahead = button(R.string.video_seek_frame_ahead)
        assertTrue(ahead.isShown)
        assertFalse(player.playWhenReady)
        assertEquals("Frame 1", frameLabel().text.toString())

        ahead.performClick()
        ahead.performClick()
        idle()
        // 30 fps when the film says nothing: the third frame starts at 66 ms.
        assertEquals("Frame 3", frameLabel().text.toString())
        assertEquals(66L, player.currentPosition)
        button(R.string.video_seek_frame_back).performClick()
        idle()
        assertEquals("Frame 2", frameLabel().text.toString())
        assertEquals(33L, player.currentPosition)

        // Back closes the bar first and keeps the player open.
        activity.onBackPressedDispatcher.onBackPressed()
        idle()
        assertFalse(ahead.isShown)
        assertFalse(activity.isFinishing)

        press(R.string.video_seek_frame_mode)
        button(R.string.video_seek_frame_close).performClick()
        idle()
        assertFalse(ahead.isShown)
    }

    @Test
    fun theFrameKeysStepWithoutTheBarAndTheVolumeKeysReachTheMusicStream() {
        fun key(code: Int) {
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            idle()
        }
        key(KeyEvent.KEYCODE_PERIOD)
        assertEquals(33L, player.currentPosition)
        key(KeyEvent.KEYCODE_COMMA)
        assertEquals(0L, player.currentPosition)

        val audio = activity.getSystemService(AudioManager::class.java)
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, 5, 0)
        key(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(6, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(4, audio.getStreamVolume(AudioManager.STREAM_MUSIC))
    }

    @Test
    fun firstPreviewReservesThePortraitFrameBeforeDecoding() {
        mockkObject(player)
        try {
            every { player.duration } returns 60_000L
            every { player.videoSize } returns VideoSize(1080, 1920)
            seekPro.previewAt(45_000)
            val image = seekPro.previewImage
            assertTrue(image.isShown)
            val width = image.layoutParams.width
            val height = image.layoutParams.height
            assertEquals(height * 9f / 16, width.toFloat(), 1f)
            val x = seekPro.preview.translationX
            seekPro.showFrame(Bitmap.createBitmap(90, 160, Bitmap.Config.ARGB_8888))
            assertEquals(width, image.layoutParams.width)
            assertEquals(height, image.layoutParams.height)
            assertEquals(x, seekPro.preview.translationX, 0f)
            seekPro.hidePreview()
            assertFalse(image.isShown)
        } finally {
            unmockkObject(player)
        }
    }

    @Test
    fun previewFrameUsesItsAspectRatioAndStaysInsideThePlayer() {
        val bitmap = Bitmap.createBitmap(160, 320, Bitmap.Config.ARGB_8888)
        seekPro.showFrame(bitmap)
        val image = seekPro.previewImage
        assertTrue(image.isShown)
        assertEquals(image.layoutParams.width * 2f, image.layoutParams.height.toFloat(), 1f)

        seekPro.place(-1f)
        val preview = seekPro.preview
        assertTrue(preview.translationX >= 0f)
        assertTrue(preview.translationY < 0f)
    }

    @Test
    fun aDrmItemOffersNeitherSavePath() {
        val protected = androidx.media3.common.MediaItem.Builder().setUri("content://movie/123")
            .setDrmConfiguration(androidx.media3.common.MediaItem.DrmConfiguration.Builder(
                androidx.media3.common.C.WIDEVINE_UUID
            ).build()).build()
        mockkObject(player)
        try {
            every { player.currentMediaItem } returns protected
            seekPro.setPip(false)
            assertFalse(moreItem(R.string.video_seek_snapshot).isVisible)
            assertFalse(seekPro.snapshotUi.button.isShown)
        } finally {
            unmockkObject(player)
        }
    }

    @Test
    fun nonSquarePixelsAndRotationDetermineTheSavedShape() {
        val copy = VideoSeekPro.snapshotCopy(720, 1280, 720, 576, 16f / 15, 270, 0, true)
        assertEquals(576 to 768, copy.bitmapWidth to copy.bitmapHeight)
        assertEquals(android.graphics.Rect(0, 160, 720, 1120), copy.srcRect)
        assertEquals("Urlaub_01-02-03.004.jpg", seekPro.snapshotName(3_723_004))
    }

    @Test
    fun saveFrameComesFirstUnderFile() {
        val file = (0 until moreMenu().size()).map(moreMenu()::getItem).first { it.groupId == R.id.groupVideoFile }
        assertEquals(moreItem(R.string.video_seek_snapshot), file)
    }

    @Test
    fun aRotatedHighResolutionFrameKeepsAllItsPixels() {
        val copy = VideoSeekPro.snapshotCopy(1080, 1920, 7680, 4320, 1f, 90, 0, true)
        assertEquals(4320 to 7680, copy.bitmapWidth to copy.bitmapHeight)
    }

    @Test
    fun twoConcurrentExportsReserveDifferentFilesBeforeWriting() {
        val directory = temp.newFolder()
        val first = VideoSeekPro.uniqueJpegFile(directory, "film.jpg")
        val second = VideoSeekPro.uniqueJpegFile(directory, "film.jpg")
        assertTrue(first != second)
    }

    @Test
    fun aSnapshotIsNamedAfterTheFilmAndItsPlace() {
        assertEquals("Urlaub_00-00-00.000.jpg", seekPro.snapshotName())
    }

    @Test
    fun aFrameCopyDeliveredAfterClosingThePlayerIsRecycledWithoutSaving() {
        // Robolectric's surface view has a holder without a surface.
        val surface = mockk<Surface>()
        val holder = mockk<SurfaceHolder>(relaxed = true)
        every { surface.isValid } returns true
        every { holder.surface } returns surface
        val surfaceView = object : SurfaceView(activity) {
            override fun getHolder(): SurfaceHolder = holder
        }
        surfaceView.layout(0, 0, 16, 16)
        ReflectionHelpers.setField(playerView(), "surfaceView", surfaceView)
        val copied = slot<Bitmap>()
        val callback = slot<PixelCopy.OnPixelCopyFinishedListener>()
        mockkObject(player)
        mockkStatic(PixelCopy::class)
        try {
            every { player.videoSize } returns VideoSize(16, 16)
            every { PixelCopy.request(surfaceView, capture(copied), capture(callback), any()) } answers { }
            press(R.string.video_seek_snapshot)
            assertTrue(copied.isCaptured)

            controller.pause().stop().destroy()
            ShadowToast.reset()
            callback.captured.onPixelCopyFinished(PixelCopy.SUCCESS)
            idle()

            assertTrue(copied.captured.isRecycled)
            assertEquals(0, ShadowToast.shownToastCount())
        } finally {
            unmockkStatic(PixelCopy::class)
            unmockkObject(player)
        }
    }

    @Test
    fun saveFrameWithThePipelineCopiesOnlyThePictureNotTheLetterbox() {
        val copy = VideoSeekPro.snapshotCopy(
            surfaceWidth = 1080, surfaceHeight = 2340, codedWidth = 1280, codedHeight = 720,
            pixelAspectRatio = 1f, rotationDegrees = 90, resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT,
            pipelineReportsNoSize = true
        )
        assertEquals(720, copy.bitmapWidth)
        assertEquals(1280, copy.bitmapHeight)
        assertEquals(android.graphics.Rect(0, 210, 1080, 2130), copy.srcRect)
    }

    @Test
    fun aZoomedOrPlainFrameKeepsItsShape() {
        val zoomed = VideoSeekPro.snapshotCopy(
            1080, 2340, 1280, 720, 1f, 0, androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM, true
        )
        assertEquals(1080 to 2340, zoomed.bitmapWidth to zoomed.bitmapHeight)
        // Without the picture pass the player reports the turned size, and nothing is turned again.
        val plain = VideoSeekPro.snapshotCopy(
            1080, 1920, 1080, 1920, 1f, 0, androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT, false
        )
        assertEquals(1080 to 1920, plain.bitmapWidth to plain.bitmapHeight)
        assertEquals(null, plain.srcRect)
    }

    @Test
    fun uniqueJpegNamesSkipExistingFiles() {
        val dir = temp.newFolder()
        val first = java.io.File(dir, "clip_00-00-10.000.jpg")
        first.writeText("old")
        val second = VideoSeekPro.uniqueJpegFile(dir, "clip_00-00-10.000.jpg")
        assertEquals("clip_00-00-10.000 (2).jpg", second.name)
    }
}

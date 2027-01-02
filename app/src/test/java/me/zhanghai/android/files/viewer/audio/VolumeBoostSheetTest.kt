/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.audio

import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.descendants
import androidx.core.view.isVisible
import androidx.core.widget.NestedScrollView
import java.time.Duration
import kotlinx.coroutines.runBlocking
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.VolumeBoostCardBinding
import me.zhanghai.android.files.player.KlangProcessors
import me.zhanghai.android.files.player.VolumeBoost
import me.zhanghai.android.files.player.output.HiResAudioSink
import me.zhanghai.android.files.player.output.HiResOutput
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.saveScreenshot
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.ui.labelFits
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.video.sound.VideoDelayStore
import me.zhanghai.android.files.viewer.video.sound.VideoSoundEngine
import me.zhanghai.android.files.viewer.video.sound.VideoSoundHost
import me.zhanghai.android.files.viewer.video.sound.VideoSoundSheet
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "de-w384dp-h854dp-port-xhdpi")
class VolumeBoostSheetTest {
    class Host : AppCompatActivity(), VideoSoundHost {
        override var videoSound: VideoSoundEngine? = null
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))

    private fun sheets(design: String, mode: String, scale: Float = 1f) {
        useRobolectricApplication()
        val previous = Settings.DESIGN.valueCompat
        Settings.DESIGN.putValue(design)
        RuntimeEnvironment.setFontScale(scale)
        val controller = Robolectric.buildActivity(Host::class.java)
        val host = controller.get()
        host.setTheme(R.style.Theme_MaterialFiles_Material3)
        controller.setup()
        try {
            host.videoSound = VideoSoundEngine(host, runBlocking { VideoDelayStore.load(host) })
            for (video in listOf(false, true)) {
                val sheet = if (video) VideoSoundSheet() else AudioSoundSettingsSheet()
                sheet.showNow(host.supportFragmentManager, "sound")
                val root = sheet.requireView() as NestedScrollView
                val views = VolumeBoostCardBinding.bind(root.findViewById(R.id.boostCard))
                val boost = VolumeBoost(mutableSetOf())
                boost.path(VolumeBoost.Path.PCM)
                boost.route(listOf(1), "test headphones")
                val card = VolumeBoostCard(views, video)
                card.render(boost)
                settle()
                fun tap(view: View) {
                    assertTrue(view.isEnabled && view.isVisible)
                    assertTrue(view.performClick())
                    settle()
                }
                fun showCard() {
                    val bounds = Rect()
                    views.root.getDrawingRect(bounds)
                    root.offsetDescendantRectToMyCoords(views.root, bounds)
                    root.scrollTo(0, bounds.top - root.height / 8)
                    settle()
                }
                fun fullyVisible(view: View) {
                    val rect = Rect()
                    assertTrue(view.getGlobalVisibleRect(rect))
                    assertEquals(view.height, rect.height())
                }
                fun shot(name: String) {
                    showCard()
                    fullyVisible(views.root)
                    for (label in views.root.descendants.filterIsInstance<TextView>().filter { it.isShown }) {
                        if (label.text.isNotEmpty()) assertTrue(label.text.toString(), label.labelFits())
                    }
                    val player = if (video) "video" else "musik"
                    saveScreenshot(host, "$player-$design-$mode-$name", sheet.requireDialog().window)
                }
                assertFalse(views.boostFollowing.isShown)
                // Tap while the plus button is just above the lower edge of the sheet.
                val button = Rect()
                views.boostPlus.getDrawingRect(button)
                root.offsetDescendantRectToMyCoords(views.boostPlus, button)
                root.scrollTo(0, button.bottom - root.height + 16)
                settle()
                fullyVisible(views.boostPlus)
                tap(views.boostPlus)
                assertEquals(100, boost.state.percent)
                fullyVisible(views.boostWarning)
                fullyVisible(views.boostConfirm)
                shot("warnung")
                tap(views.boostCancel)
                assertEquals(100, boost.state.percent)
                tap(views.boostPlus)
                tap(views.boostConfirm)
                assertEquals(110, boost.state.percent)
                assertFalse(views.boostFollowing.isChecked)
                repeat(4) { tap(views.boostPlus) }
                assertEquals("150 %", views.boostValue.text.toString())
                // CompoundButton toggles via its checked listener even when performClick returns false.
                assertTrue(views.boostFollowing.isShown && views.boostFollowing.isEnabled)
                views.boostFollowing.performClick()
                assertTrue(boost.state.following)
                tap(views.boostQueue)
                assertFalse(boost.state.following)
                tap(views.boostQueue)
                assertTrue(boost.state.following)
                shot("150")
                tap(views.boostReset)
                assertEquals(100, boost.state.percent)
                assertFalse(views.boostFollowing.isShown)
                tap(views.boostPlus)
                assertEquals(110, boost.state.percent)
                boost.path(VolumeBoost.Path.CAST)
                card.render(boost)
                assertFalse(views.boostPlus.isShown)
                assertTrue(views.boostHint.text.contains("Cast"))
                sheet.dismissNow()
            }
        } finally {
            host.videoSound?.release()
            controller.pause().stop().destroy()
            Settings.DESIGN.putValue(previous)
            RuntimeEnvironment.setFontScale(1f)
        }
    }

    @Test fun gaplessStreamBoundariesReachTheLimiterBeforeThePlayerCallback() {
        useRobolectricApplication()
        val context = RuntimeEnvironment.getApplication()
        val chain = KlangProcessors()
        val output = HiResOutput(context, allowsBitPerfect = false)
        val sink = HiResAudioSink(context, chain.chain, output)
        val boost = chain.truePeak.boost
        try {
            boost.path(VolumeBoost.Path.PCM)
            boost.route(listOf(1), null)
            sink.setOutputStreamOffsetUs(0)
            boost.step(1)
            sink.setOutputStreamOffsetUs(0)
            assertEquals(110, boost.state.percent)
            sink.setOutputStreamOffsetUs(1_000_000)
            assertEquals(100, boost.state.percent)
            boost.step(1)
            boost.follow(true)
            val before = boost.state.stream
            sink.setOutputStreamOffsetUs(2_000_000)
            assertEquals(110, boost.state.percent)
            assertTrue(before != boost.state.stream)
        } finally {
            sink.release()
            output.release()
        }
    }

    @Test fun classic() = sheets("classic", "hell")
    @Test fun golden() = sheets("golden", "hell")
    @Test @Config(qualifiers = "de-w384dp-h854dp-port-night-xhdpi")
    fun classicDark() = sheets("classic", "dunkel")
    @Test @Config(qualifiers = "de-w384dp-h854dp-port-night-xhdpi")
    fun goldenDark() = sheets("golden", "dunkel")
    @Test @Config(qualifiers = "de-w320dp-h640dp-port-xhdpi")
    fun narrow() = sheets("golden", "schmal", 1.3f)
}

/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.player

import me.zhanghai.android.files.player.VolumeBoost.Path
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeBoostTest {
    private val consent = mutableSetOf<String>()
    private fun player() = VolumeBoost(consent).apply { path(Path.PCM); route(listOf(1), null) }

    @Test fun stepsStopAtBothEndsAndResetAlsoForgetsTheQueueSwitch() {
        val music = player()
        val video = player()
        repeat(13) { music.step(1) }
        assertEquals(200, music.state.percent)
        assertEquals(100, video.state.percent)
        music.step(-1)
        assertEquals(190, music.state.percent)
        music.follow(true)
        music.reset()
        assertFalse(music.state.following)
        music.step(-1)
        music.follow(true)
        assertEquals(100, music.state.percent)
        assertFalse(music.state.following)
    }

    @Test fun onlyAnExplicitChoiceCarriesTheGainToTheNextItem() {
        val music = player()
        music.step(1)
        music.nextItem()
        assertEquals(100, music.state.percent)
        music.step(1)
        music.follow(true)
        val before = music.state
        music.nextItem()
        assertEquals(110, music.state.percent)
        assertTrue(music.state.following)
        assertTrue(before.stream != music.state.stream)
        music.reset()
        music.nextItem()
        assertEquals(100, music.state.percent)
    }

    @Test fun consentBelongsToOneOutputAndProcessAndStaleWarningsCannotRaiseTheLevel() {
        val music = player()
        val video = player()
        music.route(listOf(1), "A")
        assertTrue(music.needsWarning)
        music.awaitRoute()
        music.confirm(music.state)
        music.route(listOf(1), "A")
        assertTrue(music.needsWarning)
        music.step(1)
        val old = music.state
        assertEquals(100, music.state.percent)
        music.route(listOf(2), "B")
        music.confirm(old)
        assertEquals(100, music.state.percent)
        music.confirm(music.state)
        assertEquals(110, music.state.percent)
        music.follow(true)
        music.route(listOf(3), null)
        assertEquals(100, music.state.percent)
        assertFalse(music.state.following)
        video.route(listOf(2), "B")
        assertFalse(video.needsWarning)
        video.step(1)
        assertEquals(110, video.state.percent)
        video.route(listOf(1), "A")
        assertTrue(video.needsWarning)
        val restarted = VolumeBoost(mutableSetOf()).apply { path(Path.PCM); route(listOf(2), "B") }
        assertTrue(restarted.needsWarning)
        assertEquals(100, restarted.state.percent)
    }

    @Test fun addingASecondOutputResetsEvenWhenTheFirstOutputIsUnchanged() {
        val music = player()
        music.route(listOf(1), null)
        music.step(1)
        music.follow(true)
        music.route(listOf(1), null)
        assertEquals(110, music.state.percent)
        music.route(listOf(1, 2), null)
        assertEquals(100, music.state.percent)
        assertFalse(music.state.following)
    }

    @Test fun leavingTheMixerAlwaysCancelsBoostEvenInAnAlbum() {
        val music = player()
        for (path in Path.entries - Path.PCM) {
            music.step(1)
            music.follow(true)
            music.path(path)
            music.step(1)
            assertFalse(music.state.following)
            assertEquals(100, music.state.percent)
            music.path(Path.PCM)
            assertEquals(100, music.state.percent)
        }
    }

    @Test fun castHidesTheLocalControlsUntilHandBackAndNeverRestoresTheLevel() {
        val music = player()
        music.step(1)
        music.follow(true)
        music.cast(true)
        music.path(Path.USB)
        assertEquals(Path.CAST, music.state.path)
        music.path(Path.PCM)
        music.step(1)
        music.cast(false)
        assertEquals(Path.PCM, music.state.path)
        assertEquals(100, music.state.percent)
        assertFalse(music.state.following)
    }

    @Test fun swipingCannotArmBoostOrRearmItAfterReset() {
        val video = player()
        video.swipe(200)
        assertEquals(100, video.state.percent)
        video.step(1)
        video.swipe(170)
        assertEquals(170, video.state.percent)
        video.swipe(100)
        video.swipe(120)
        assertEquals(100, video.state.percent)
    }

    private var stored = 100
    private fun onSpeaker() = VolumeBoost(consent, ::stored).apply { path(Path.PCM); route(listOf(1), null, speaker = true) }

    @Test fun theSpeakerKeepsItsLevelAcrossItemsSessionsAndPlayers() {
        val video = onSpeaker()
        video.step(1)
        video.step(1)
        assertEquals(120, stored)
        video.nextItem()
        assertEquals(120, video.state.percent)
        video.reset()
        assertEquals(120, video.state.percent)
        assertEquals(120, onSpeaker().state.percent)
        video.resetLevel()
        assertEquals(100, onSpeaker().state.percent)
    }

    @Test fun aSwipeMayEnterTheBoostOnTheSpeaker() {
        val video = onSpeaker()
        assertTrue(video.canSwipe)
        video.swipe(150)
        assertEquals(150, video.state.percent)
        assertEquals(150, stored)
    }

    @Test fun theSpeakersLevelNeverReachesHeadphones() {
        stored = 200
        val music = onSpeaker()
        assertEquals(200, music.state.percent)
        music.route(listOf(2), "A")
        assertEquals(100, music.state.percent)
        assertTrue(music.needsWarning)
        assertFalse(music.canSwipe)
        music.swipe(200)
        assertEquals(100, music.state.percent)
        music.confirm(music.state)
        assertEquals(110, music.state.percent)
        assertEquals(200, stored)
        music.route(listOf(1), null, speaker = true)
        assertEquals(200, music.state.percent)
    }

    @Test fun theSpeakersLevelStaysOutOfEveryOtherPathAndReturnsWithTheMixer() {
        stored = 150
        val music = onSpeaker()
        for (path in Path.entries - Path.PCM) {
            music.path(path)
            assertEquals(100, music.state.percent)
            music.path(Path.PCM)
            assertEquals(150, music.state.percent)
        }
        music.cast(true)
        assertEquals(100, music.state.percent)
        music.cast(false)
        assertEquals(150, music.state.percent)
    }
}

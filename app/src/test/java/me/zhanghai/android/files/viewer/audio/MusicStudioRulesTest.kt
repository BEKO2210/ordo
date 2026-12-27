/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicStudioRulesTest {
    private fun song(path: String, album: String?, albumId: Long, added: Long) = MusicSong(
        path = path, title = path, artist = null, album = album, albumId = albumId, durationMs = 1, track = 0,
        mimeType = "audio/mpeg", artUri = null, dateAddedMs = added
    )

    @Test
    fun aSongAlwaysHasTheSameBars() {
        assertArrayEquals(waveHeights("file:///a.mp3", 60), waveHeights("file:///a.mp3", 60), 0f)
        assertFalse(waveHeights("file:///a.mp3", 60).contentEquals(waveHeights("file:///b.mp3", 60)))
        assertTrue(waveHeights("file:///a.mp3", 500).all { it in 0.12f..1f })
        assertEquals(0, waveHeights("a", 0).size)
    }

    @Test
    fun theNewestSongsComeFirstAndEachAlbumOnce() {
        val songs = listOf(
            song("old", "A", 1, 10), song("newest", "B", 2, 90), song("same album", "B", 2, 80),
            // Untagged songs of one folder share MediaStore's album id: they are no album.
            song("loose 1", null, 3, 70), song("loose 2", null, 3, 60)
        )
        assertEquals(listOf("newest", "loose 1", "loose 2", "old"), recentlyAdded(songs).map { it.path })
        assertEquals(listOf("newest", "loose 1"), recentlyAdded(songs, limit = 2).map { it.path })
    }

    @Test
    fun timesShowHoursOnlyWhenThereAreSome() {
        assertEquals("2:00", formatSongTime(120_999))
        assertEquals("1:01:01", formatSongTime(3_661_000))
        assertEquals("0:00", formatSongTime(-5))
    }
}

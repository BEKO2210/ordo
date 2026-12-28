/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.media.MediaMetadataRetriever
import io.mockk.every
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import java.io.File
import java.text.Collator
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowMediaMetadataRetriever
import org.robolectric.shadows.util.DataSource

@RunWith(RobolectricTestRunner::class)
class MusicPlaylistVideosTest {
    @get:Rule val temp = TemporaryFolder()
    @Before fun setUp() = useRobolectricApplication()

    @Test fun onlyExplicitlyListedVideosAreLoadedWithTagsOrFilename() {
        val tagged = temp.newFile("concert.mp4")
        val plain = temp.newFile("Holiday.mp4")
        temp.newFile("Unlisted.mp4")
        ShadowMediaMetadataRetriever.addMetadata(DataSource.toDataSource(tagged.path),
            MediaMetadataRetriever.METADATA_KEY_TITLE, "Concert title")
        val songs = readPlaylistVideos(listOf(tagged.path, plain.path, tagged.path, File(temp.root, "Missing.mp4").path))
        assertEquals(listOf(tagged.path, plain.path), songs.map { it.path })
        assertEquals("Concert title", songs[0].title)
        assertEquals("Holiday", songs[1].title)
        assertTrue(MusicLibrary(songs, false, Collator.getInstance()).songs.isEmpty())
    }

    @Test fun aVideoWithUnreadableTagsStillAppearsInItsPlaylistByFilename() {
        val video = temp.newFile("Unusual.mkv")
        mockkConstructor(MediaMetadataRetriever::class)
        try {
            every { anyConstructed<MediaMetadataRetriever>().setDataSource(video.absolutePath) } throws IllegalArgumentException()
            val songs = readPlaylistVideos(listOf(video.path))
            assertEquals(video.path, songs.single().path)
            assertEquals("Unusual", songs.single().title)
        } finally {
            unmockkConstructor(MediaMetadataRetriever::class)
        }
    }
}

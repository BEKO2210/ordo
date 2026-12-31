/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import java.io.File
import java.io.IOException
import me.zhanghai.android.files.testing.NoJournal
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CountDownLatch

class PlaylistsTest {
    @get:Rule val noJournal = NoJournal()
    @get:Rule
    val folder = TemporaryFolder()

    private val music get() = File(folder.root, "Music")
    private val store get() = PlaylistStore(File(music, "Playlists"))
    private fun song(relative: String) = File(music, relative).path

    @Test
    fun writesRelativePathsAndReadsThemBack() {
        val songs = listOf(song("Rock/Grüße – Zoë.mp3"), song("Jazz/Night.flac"))
        store.write("Mix.m3u8", songs)
        val text = File(store.dir, "Mix.m3u8").readText()
        assertTrue(text.startsWith("#EXTM3U\n"))
        assertTrue("relative: $text", text.contains("../Rock/Grüße – Zoë.mp3\n"))
        assertEquals(songs, store.read("Mix.m3u8"))
    }

    @Test
    fun aFileThatCanBeNoPlaylistIsNotRead() {
        store.dir.mkdirs()
        java.io.RandomAccessFile(File(store.dir, "Huge.m3u8"), "rw").use { it.setLength(3_000_000_000) }
        assertEquals(emptyList<String>(), store.read("Huge.m3u8"))
    }

    @Test
    fun songsWithUnusualNamesComeBack() {
        val songs = listOf(
            song("Rock/ends with a space "), song("Playlists/ begins with one.mp3"), song("Playlists/#1 Hit.mp3"),
            song("Playlists/AC\\DC.mp3"), song("Rock/AC\\DC.mp3"), song("Playlists/#more/a.mp3")
        )
        store.write("Mix.m3u8", songs)
        assertEquals(songs, store.read("Mix.m3u8"))
        File(songs[0]).apply { parentFile!!.mkdirs(); createNewFile() }
        assertTrue(store.toggleFavorite(songs[0]))
        assertFalse(store.toggleFavorite(songs[0]))
    }

    @Test
    fun readsWhatOtherAppsWrite() {
        store.dir.mkdirs()
        File(store.dir, "Other.m3u").writeText(
            "﻿#EXTM3U\r\n#EXTINF:123,Band - Song\r\n/storage/emulated/0/Music/a.mp3\r\n\r\n" +
                "..\\Rock\\b.mp3\r\nfile:///sdcard/c.mp3\r\n./d.mp3\r\n"
        )
        assertEquals(
            listOf("/storage/emulated/0/Music/a.mp3", song("Rock/b.mp3"), "/sdcard/c.mp3", File(store.dir, "d.mp3").path),
            store.read("Other.m3u")
        )
    }

    @Test
    fun addKeepsOrderAndSkipsDoubles() {
        assertEquals(2, store.add("Mix.m3u8", listOf(song("a.mp3"), song("b.mp3"), song("a.mp3"))))
        assertEquals(1, store.add("Mix.m3u8", listOf(song("b.mp3"), song("c.mp3"))))
        assertEquals(listOf(song("a.mp3"), song("b.mp3"), song("c.mp3")), store.read("Mix.m3u8"))
        store.remove("Mix.m3u8", listOf(song("b.mp3")))
        assertEquals(listOf(song("a.mp3"), song("c.mp3")), store.read("Mix.m3u8"))
    }

    @Test
    fun concurrentAddsLoseNoEntries() {
        val start = CountDownLatch(1)
        val threads = (0..1).map { thread ->
            Thread {
                start.await()
                repeat(200) { store.add("Together.m3u8", listOf(song("$thread-$it.mp3"))) }
            }.apply { start() }
        }
        start.countDown()
        threads.forEach { it.join() }
        assertEquals(400, store.read("Together.m3u8").size)
    }

    /** The list changed and the song got another name meanwhile: it still comes back, once, on a line of its own. */
    @Test
    fun aSongTakenOutComesBackIntoAChangedList() {
        store.dir.mkdirs()
        val list = File(store.dir, "Mix.m3u8")
        list.writeText("#EXTM3U\n../a.mp3\n#EXTINF:9,B\n../b.mp3")
        val entries = store.entriesOf("Mix.m3u8", song("b.mp3"))
        store.takeOut("Mix.m3u8", song("b.mp3"))
        assertEquals("#EXTM3U\n../a.mp3\n", list.readText())

        list.writeText("#EXTM3U\n../c.mp3")
        store.putBack("Mix.m3u8", song("b (1).mp3"), entries)
        assertEquals("#EXTM3U\n../c.mp3\n#EXTINF:9,B\n../b (1).mp3\n", list.readText())
        store.putBack("Mix.m3u8", song("b (1).mp3"), entries)
        assertEquals(listOf(song("c.mp3"), song("b (1).mp3")), store.read("Mix.m3u8"))

        list.writeText("#EXTM3U\n../a.mp3\n../c.mp3\n../d.mp3\n")
        store.putBack("Mix.m3u8", song("b.mp3"), entries)
        assertEquals("#EXTM3U\n../a.mp3\n#EXTINF:9,B\n../b.mp3\n../c.mp3\n../d.mp3\n", list.readText())

        store.delete("Mix.m3u8")
        store.putBack("Mix.m3u8", song("b.mp3"), entries)
        assertFalse(list.exists())
    }

    /** Another app saved the list in its own character set meanwhile: no line with "?" in place of the name. */
    @Test
    fun aSongTheListCannotSpellStaysOutOfIt() {
        store.dir.mkdirs()
        val list = File(store.dir, "Mix.m3u")
        list.writeText("#EXTM3U\n../夜.mp3\n../Grün.mp3\n")
        val entries = store.entriesOf("Mix.m3u", song("夜.mp3"))
        val german = "#EXTM3U\n../Grün.mp3\n".toByteArray(charset("windows-1252"))
        list.writeBytes(german)

        assertThrows(IOException::class.java) { store.putBack("Mix.m3u", song("夜.mp3"), entries) }

        assertArrayEquals(german, list.readBytes())
    }

    @Test
    fun aDelayedFavouriteClickCannotAddADeletedSong() {
        val song = folder.newFile("gone.mp3")
        assertTrue(song.delete())
        assertThrows(IOException::class.java) { store.toggleFavorite(song.path) }
        assertFalse(store.isFavorite(song.path))
    }

    @Test
    fun anUndoCreatedDuringCleanupCannotRestoreTheVaultedSong() {
        val gone = song("private.mp3")
        val name = "Mix.m3u8"
        store.write(name, listOf(gone, song("kept.mp3")))
        PlaylistStore.forgetUndo(gone)
        // A user action between the cleanup of the existing undos and that of the playlist.
        val undo = store.removeWithUndo(name, listOf(gone))
        assertTrue(store.removeFromAll(setOf(gone)).isEmpty())
        undo.restore()
        assertEquals(listOf(song("kept.mp3")), store.read(name))
    }

    @Test
    fun favoritesToggleAndComeFirst() {
        music.mkdirs()
        File(song("a.mp3")).createNewFile()
        assertTrue(store.toggleFavorite(song("a.mp3")))
        assertTrue(store.isFavorite(song("a.mp3")))
        store.write("Abend.m3u8", emptyList())
        assertEquals(listOf(PlaylistStore.FAVORITES_FILE, "Abend.m3u8"), store.names())
        assertFalse(store.toggleFavorite(song("a.mp3")))
        assertFalse(store.isFavorite(song("a.mp3")))
    }

    @Test
    fun noTempFileIsLeftBehind() {
        store.write("Mix.m3u8", listOf(song("a.mp3")))
        assertEquals(listOf("Mix.m3u8"), store.dir.list()!!.toList())
    }

    @Test
    fun fileNamesFromTitles() {
        assertEquals("Party 2026.m3u8", PlaylistStore.fileName("  Party 2026 "))
        assertEquals("ab.m3u8", PlaylistStore.fileName("a/b"))
        assertEquals("hidden.m3u8", PlaylistStore.fileName("..hidden"))
        assertNull(PlaylistStore.fileName(" / "))
        // A file name has at most 255 bytes, and half an emoji is no character.
        assertEquals("\uD83C\uDFB5".repeat(50) + ".m3u8", PlaylistStore.fileName("\uD83C\uDFB5".repeat(90)))
        assertEquals("Party", PlaylistStore.title("Party.m3u8"))
    }

    @Test
    fun addAndRemoveLeaveAnotherAppsLinesUntouched() {
        store.dir.mkdirs()
        val original = "#EXTM3U\n#EXTINF:5,Song\n../Rock/a.mp3\n#EXTINF:9,Title\nhttp://host/stream.mp3\n"
        File(store.dir, "Other.m3u").writeText(original)
        store.add("Other.m3u", listOf(song("b.mp3")))
        assertTrue(File(store.dir, "Other.m3u").readText().contains("#EXTINF:9,Title"))
        assertTrue(File(store.dir, "Other.m3u").readText().contains("http://host/stream.mp3"))
        store.remove("Other.m3u", listOf(song("Rock/a.mp3")))
        assertFalse(File(store.dir, "Other.m3u").readText().contains("../Rock/a.mp3"))
        assertTrue(File(store.dir, "Other.m3u").readText().contains("#EXTINF:9,Title"))
    }

    @Test
    fun pathsAreNormalized() {
        assertEquals("/a/c/d", M3u.normalize("/a/b/../c/./d"))
        assertEquals("../Rock/a.mp3", M3u.relative("/m/Rock/a.mp3", "/m/Playlists"))
        assertEquals("a.mp3", M3u.relative("/m/Playlists/a.mp3", "/m/Playlists"))
    }

    @Test
    fun aBatchNeverRewritesALinkOrAPlaylistThatIsItselfBeingRenamed() {
        val old = song("old.mp3")
        val original = "#EXTM3U\n$old\n"
        store.dir.mkdirs()
        val target = File(music, "original.txt").apply { writeText(original) }
        val link = File(store.dir, "link.m3u8")
        java.nio.file.Files.createSymbolicLink(link.toPath(), target.toPath())
        val moved = File(store.dir, "new.m3u8").apply { writeText(original) }
        val before = File(store.dir, "old.m3u8")
        store.follow(mapOf(old to song("new.mp3"), before.path to moved.path))
        assertTrue(java.nio.file.Files.isSymbolicLink(link.toPath()))
        assertEquals(original, target.readText())
        assertEquals(original, moved.readText())
    }

    @Test
    fun folderMovesInListsKeepRelativePathsAndTheBoundaryAfterTheName() {
        val before = "#EXTM3U\r\n../AB/a.mp3\r\n../A/b.mp3\r\nfile://${song("A/c.mp3")}"
        val after = "#EXTM3U\r\n../AB/a.mp3\r\n../Z/b.mp3\r\nfile://${song("Z/c.mp3")}"
        assertEquals(after, M3u.follow(before, store.dir, mapOf(song("A") to song("Z"))))
    }
}

/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import java.io.File
import java.io.IOException
import me.zhanghai.android.files.testing.NoJournal
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PlaylistEditingTest {
    @get:Rule val noJournal = NoJournal()
    @get:Rule val temp = TemporaryFolder()
    private val video get() = PlaylistStore(File(temp.root, "Movies/Playlists"))
    private val music get() = PlaylistStore(File(temp.root, "Music/Playlists"))
    private val paths get() = listOf("/clips/a.mp4", "/clips/b.mp4", "/clips/c.mp4")

    @Test fun videoAndMusicListsNeverMixEvenWithTheSameName() {
        video.add("Mix.m3u8", paths)
        music.add("Mix.m3u8", listOf("/songs/a.mp3"))
        video.removeWithUndo("Mix.m3u8", listOf(paths[1])).restore()
        video.reorder("Mix.m3u8", paths, listOf(2, 0, 1))
        assertEquals(listOf(paths[2], paths[0], paths[1]), video.read("Mix.m3u8"))
        assertEquals(listOf("/songs/a.mp3"), music.read("Mix.m3u8"))
        video.deleteWithUndo("Mix.m3u8").restore()
        assertEquals(listOf("Mix.m3u8"), music.names())
    }

    @Test fun renameKeepsEncodingAndRefusesAnExistingList() {
        video.dir.mkdirs()
        val original = "#EXTM3U\r\n#EXTINF:12,Grüße\r\n/clips/a.mp4\r\n".toByteArray(charset("windows-1252"))
        File(video.dir, "Old.m3u").writeBytes(original)
        val renamed = video.rename("Old.m3u", "New")
        assertEquals("New.m3u", renamed)
        assertArrayEquals(original, File(video.dir, renamed).readBytes())
        assertFalse(File(video.dir, "Old.m3u").exists())
        video.write("Other.m3u", paths)
        assertThrows(IOException::class.java) { video.rename(renamed, "Other") }
        assertEquals(paths, video.read("Other.m3u"))
        assertArrayEquals(original, File(video.dir, renamed).readBytes())
    }

    @Test fun removingSeveralEntriesAndUndoKeepTagsDuplicatesAndLaterAdditions() {
        video.dir.mkdirs()
        val file = File(video.dir, "Mix.m3u8")
        val original = "#EXTM3U\n#EXTINF:12,A\n${paths[0]}\n#EXTINF:9,B\n${paths[1]}\n${paths[0]}\n"
        file.writeText(original)
        val undo = video.removeWithUndo(file.name, paths.take(2))
        assertEquals(emptyList<String>(), video.read(file.name))
        video.add(file.name, listOf(paths[2]))
        undo.restore()
        assertEquals(paths.take(2) + paths[0] + paths[2], video.read(file.name))
        assertTrue(file.readText().contains("#EXTINF:12,A"))
        assertTrue(file.readText().contains("#EXTINF:9,B"))
        val restored = file.readBytes()
        undo.restore()
        assertArrayEquals(restored, file.readBytes())
    }

    @Test fun deletingAndUndoRestoreEveryByteAndNeverOverwriteANewList() {
        video.dir.mkdirs()
        val file = File(video.dir, "Mix.m3u")
        val original = "#EXTM3U\r\n#EXTINF:12,Grüße\r\n${paths[0]}".toByteArray(charset("windows-1252"))
        file.writeBytes(original)
        val undo = video.deleteWithUndo(file.name)
        assertFalse(file.exists())
        undo.restore()
        assertArrayEquals(original, file.readBytes())
        assertThrows(IOException::class.java) { undo.restore() }
        assertArrayEquals(original, file.readBytes())
    }

    @Test fun reorderingKeepsTagsAndDuplicateOccurrences() {
        video.dir.mkdirs()
        val file = File(video.dir, "Mix.m3u8")
        file.writeText("#EXTM3U\n#EXTINF:1,First\n${paths[0]}\n#EXTINF:2,Second\n${paths[1]}\n#EXTINF:3,Encore\n${paths[0]}")
        video.reorder(file.name, listOf(paths[0], paths[1], paths[0]), listOf(2, 0, 1))
        assertEquals("#EXTM3U\n#EXTINF:3,Encore\n${paths[0]}\n#EXTINF:1,First\n${paths[0]}\n#EXTINF:2,Second\n${paths[1]}\n", file.readText())
    }

    @Test fun aStaleReorderCannotLoseAnEntryAddedByAnotherScreen() {
        video.write("Mix.m3u8", paths.take(2))
        PlaylistStore(video.dir).add("Mix.m3u8", listOf(paths[2]))
        assertThrows(IOException::class.java) { video.reorder("Mix.m3u8", paths.take(2), listOf(1, 0)) }
        assertEquals(paths, video.read("Mix.m3u8"))
        assertThrows(IOException::class.java) { video.reorder("Mix.m3u8", paths, listOf(0, 0, 1)) }
        assertEquals(paths, video.read("Mix.m3u8"))
    }

    @Test fun anUnreadableOversizedListCannotBeDeletedForUndo() {
        video.dir.mkdirs()
        val file = File(video.dir, "Huge.m3u8")
        java.io.RandomAccessFile(file, "rw").use { it.setLength(9L * 1024 * 1024) }
        assertThrows(IOException::class.java) { video.deleteWithUndo(file.name) }
        assertTrue(file.isFile)
    }

    @Test fun aFileGoneSinceOpeningThePickerIsNotAddedAgain() {
        val present = temp.newFile("Present.mp4")
        assertThrows(IOException::class.java) {
            video.add("Mix.m3u8", listOf(present.path, paths[0]), requireFiles = true)
        }
        assertFalse(File(video.dir, "Mix.m3u8").exists())
        video.add("Mix.m3u8", listOf(present.path), requireFiles = true)
        assertEquals(listOf(present.path), video.read("Mix.m3u8"))
    }

    @Test fun undoDeletionPreservesEvenMalformedText() {
        video.dir.mkdirs()
        val file = File(video.dir, "Broken.m3u8")
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(), 0xFF.toByte())
        file.writeBytes(bytes)
        video.deleteWithUndo(file.name).restore()
        assertArrayEquals(bytes, file.readBytes())
    }

    @Test fun renamingAMissingListToItselfCannotReportSuccess() {
        assertThrows(IOException::class.java) { video.rename("Missing.m3u8", "Missing") }
    }

    @Test fun vaultRemovalAlsoInvalidatesPendingUndoInBothStores() {
        for (store in listOf(video, music)) {
            store.write("Deleted.m3u8", paths)
            store.write("Removed.m3u8", paths)
        }
        val deleted = listOf(video, music).map { it.deleteWithUndo("Deleted.m3u8") }
        val removed = listOf(video, music).map { it.removeWithUndo("Removed.m3u8", paths.take(1)) }
        PlaylistStore.forgetUndo(paths[0])
        (deleted + removed).forEach { it.restore() }
        for (store in listOf(video, music)) {
            assertEquals(paths.drop(1), store.read("Deleted.m3u8"))
            assertEquals(paths.drop(1), store.read("Removed.m3u8"))
        }
    }
}

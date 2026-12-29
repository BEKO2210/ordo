/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import java.io.File
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import me.zhanghai.android.files.provider.common.PartFileJournal
import me.zhanghai.android.files.provider.common.partFileJournal
import me.zhanghai.android.files.provider.common.replaceJournal
import org.junit.After
import org.junit.Before

/** Every editable format: write, read back, cover round trip, unicode, clearing, and a failed write. */
class SongTagsTest {
    @get:Rule
    val folder = TemporaryFolder()

    // The journal lives in app storage, which a plain JVM test does not have.
    @Before
    fun noJournal() {
        mockkStatic("me.zhanghai.android.files.provider.common.PartFileJournalKt")
        every { partFileJournal } returns null
        every { replaceJournal } returns null
    }

    @After
    fun tearDown() = unmockkAll()

    private val formats = listOf("mp3", "flac", "ogg", "m4a")

    // A real 1×1 PNG: the cover must come back byte for byte.
    private val png = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        0x00, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x01, 0x08, 0x02, 0x00, 0x00, 0x00, 0x90.toByte(), 0x77, 0x53,
        0xDE.toByte(), 0x00, 0x00, 0x00, 0x0C, 0x49, 0x44, 0x41, 0x54, 0x08, 0xD7.toByte(), 0x63, 0xF8.toByte(),
        0xCF.toByte(), 0xC0.toByte(), 0x00, 0x00, 0x03, 0x01, 0x01, 0x00, 0x18, 0xDD.toByte(), 0x8D.toByte(),
        0xB0.toByte(), 0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(), 0x42, 0x60, 0x82.toByte()
    )

    private fun fixture(extension: String): File {
        val file = File(folder.root, "song.$extension")
        javaClass.getResourceAsStream("/tags/song.$extension")!!.use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
        return file
    }

    private val backups get() = File(folder.root, "backups")

    @Test
    fun everyFormatWritesAndReadsBackAllFields() {
        for (extension in formats) {
            val file = fixture(extension)
            val values = mapOf(
                TagField.TITLE to "Nachtfahrt – Grüße an Zoë ♪", TagField.ARTIST to "Ŝtraße Ensemble",
                TagField.ALBUM to "日本の夜", TagField.ALBUM_ARTIST to "Various", TagField.TRACK to "3",
                TagField.TRACK_TOTAL to "12", TagField.DISC to "1", TagField.YEAR to "2026", TagField.GENRE to "Jazz",
                TagField.LYRICS to "Erste Zeile\nZweite Zeile"
            )
            SongTagIo.write(file, TagChanges(values, CoverChange.Set(Cover(png, "image/png"))), backups)
            val read = SongTagIo.read(file)
            for ((field, value) in values) {
                if (field.numeric) {
                    assertEquals("$extension $field", value.toInt(), read[field].toInt())
                } else {
                    assertEquals("$extension $field", value, read[field])
                }
            }
            assertArrayEquals("$extension cover", png, read.cover?.data)
        }
    }

    @Test
    fun unchangedFieldsStayAndClearedFieldsGo() {
        for (extension in formats) {
            val file = fixture(extension)
            assertEquals("Fixture", SongTagIo.read(file)[TagField.TITLE])
            SongTagIo.write(file, TagChanges(mapOf(TagField.ALBUM to "Only this")), backups)
            var read = SongTagIo.read(file)
            assertEquals("$extension keeps the title", "Fixture", read[TagField.TITLE])
            assertEquals("$extension keeps the artist", "Ordo", read[TagField.ARTIST])
            assertEquals("Only this", read[TagField.ALBUM])
            SongTagIo.write(file, TagChanges(mapOf(TagField.ARTIST to "")), backups)
            read = SongTagIo.read(file)
            assertEquals("$extension cleared the artist", "", read[TagField.ARTIST])
            assertEquals("Fixture", read[TagField.TITLE])
        }
    }

    @Test
    fun coverCanBeRemoved() {
        for (extension in formats) {
            val file = fixture(extension)
            SongTagIo.write(file, TagChanges(emptyMap(), CoverChange.Set(Cover(png, "image/png"))), backups)
            SongTagIo.write(file, TagChanges(emptyMap(), CoverChange.Remove), backups)
            assertNull("$extension cover removed", SongTagIo.read(file).cover)
        }
    }

    @Test
    fun aFailedWriteLeavesTheOriginalIntact() {
        for (extension in formats) {
            val file = fixture(extension)
            val before = file.readBytes()
            try {
                SongTagIo.write(file, TagChanges(mapOf(TagField.TITLE to "Never")), backups) {
                    throw IOException("simulated failure before the replace")
                }
                fail("the write must fail")
            } catch (_: IOException) {
            }
            assertArrayEquals("$extension untouched", before, file.readBytes())
            assertTrue("no temp file left", folder.root.list()!!.none { ".ordo-" in it.replace(".ordo-bak", "") })
        }
    }

    /** Between its two renames the song has no name: a process that ends there must not cost it. */
    @Test
    fun theNextStartCanGiveTheSongItsNameBack() {
        val file = fixture("mp3")
        val journalFile = File(folder.root, "replaced-files")
        val journal = PartFileJournal(journalFile)
        var recorded = ""
        every { replaceJournal } returns mockk {
            every { record(any()) } answers {
                assertTrue("recorded before it moves", file.exists())
                recorded = firstArg()
                journal.record(recorded)
            }
            every { forget(any()) } answers { journal.forget(firstArg()) }
        }
        SongTagIo.write(file, TagChanges(mapOf(TagField.TITLE to "Changed")), backups)
        assertEquals("nothing left to do", "", journalFile.readText())

        // The process ended after the first rename.
        val (target, backup) = recorded.split('\u0000')
        assertEquals(file.path, target)
        assertTrue(file.renameTo(File(backup)))
        journalFile.writeText("$recorded\n")
        PartFileJournal(journalFile).putBack({ File(it).exists() }) { from, to -> File(from).renameTo(File(to)) }
        assertEquals("Changed", SongTagIo.read(file)[TagField.TITLE])
    }

    @Test
    fun theReplaceLeavesNoHelperFiles() {
        val file = fixture("mp3")
        val backup = SongTagIo.write(file, TagChanges(mapOf(TagField.TITLE to "Changed")), backups)
        assertEquals("Changed", SongTagIo.read(file)[TagField.TITLE])
        SongTagIo.restore(SongEdit(file, backup))
        assertEquals("Fixture", SongTagIo.read(file)[TagField.TITLE])
        assertEquals(listOf("backups", "song.mp3"), folder.root.list()!!.sorted())
    }

    @Test
    fun writeRefusesAFileChangedSinceOpen() {
        val file = fixture("mp3")
        val stamp = SongFileStamp.capture(file)
        file.appendBytes(byteArrayOf(0))
        val changed = file.readBytes()
        org.junit.Assert.assertThrows(SongChangedException::class.java) {
            SongTagIo.write(file, TagChanges(mapOf(TagField.TITLE to "Blocked")), backups, stamp)
        }
        assertArrayEquals(changed, file.readBytes())
    }

    @Test
    fun undoSkipsAReplacedFile() {
        val file = fixture("mp3")
        val backup = SongTagIo.write(file, TagChanges(mapOf(TagField.TITLE to "Changed")), backups)
        val edit = SongEdit(file, backup)
        val time = java.nio.file.Files.getLastModifiedTime(file.toPath())
        val replacement = file.copyTo(folder.root.resolve("replacement.mp3"))
        replacement.writeBytes(replacement.readBytes().apply { this[lastIndex] = (last() + 1).toByte() })
        java.nio.file.Files.setLastModifiedTime(replacement.toPath(), time)
        assertTrue(replacement.renameTo(file))
        assertFalse(edit.isCurrent)
        org.junit.Assert.assertThrows(SongChangedException::class.java) { SongTagIo.restore(edit) }
        assertEquals("Changed", SongTagIo.read(file)[TagField.TITLE])
    }

    @Test
    fun identicalReplacementAndTimestampChangeAllowUndo() {
        val file = fixture("mp3")
        val original = file.readBytes()
        val backup = SongTagIo.write(file, TagChanges(mapOf(TagField.TITLE to "Changed")), backups)
        val edit = SongEdit(file, backup)
        val replacement = file.copyTo(folder.root.resolve("replacement.mp3"))
        assertTrue(replacement.setLastModified(file.lastModified() - 10_000))
        assertTrue(replacement.renameTo(file))
        assertTrue(edit.isCurrent)
        SongTagIo.restore(edit)
        assertArrayEquals(original, file.readBytes())
    }

    @Test
    fun theSingleSourceCheckStillCatchesAnEditDuringSave() {
        val file = fixture("mp3")
        val stamp = SongFileStamp.capture(file)
        val newer = file.readBytes().apply { this[lastIndex] = (last() + 1).toByte() }
        val time = java.nio.file.Files.getLastModifiedTime(file.toPath())
        org.junit.Assert.assertThrows(SongChangedException::class.java) {
            SongTagIo.write(file, TagChanges(mapOf(TagField.TITLE to "Blocked")), backups, stamp) {
                file.writeBytes(newer)
                java.nio.file.Files.setLastModifiedTime(file.toPath(), time)
            }
        }
        assertArrayEquals(newer, file.readBytes())
    }

    @Test
    fun undoLeavesANewerSameLengthTagEditAlone() {
        val file = fixture("mp3")
        SongTagIo.write(file, TagChanges(mapOf(TagField.TITLE to "Initial")), backups)
        val edit = SongEdit(file, SongTagIo.write(file, TagChanges(mapOf(TagField.TITLE to "Changed")), backups))
        val time = java.nio.file.Files.getLastModifiedTime(file.toPath())
        val length = file.length()
        SongTagIo.write(file, TagChanges(mapOf(TagField.TITLE to "Fixture")), backups)
        java.nio.file.Files.setLastModifiedTime(file.toPath(), time)
        assertEquals(length, file.length())
        org.junit.Assert.assertThrows(SongChangedException::class.java) { SongTagIo.restore(edit) }
        assertEquals("Fixture", SongTagIo.read(file)[TagField.TITLE])
    }

    @Test
    fun sameSizeInPlaceChangeWithRestoredTimePreventsSaveAndUndo() {
        val file = fixture("mp3")
        val backup = SongTagIo.write(file, TagChanges(mapOf(TagField.TITLE to "Changed")), backups)
        val stamp = SongFileStamp.capture(file)
        val edit = SongEdit(file, backup)
        val time = java.nio.file.Files.getLastModifiedTime(file.toPath())
        val newer = file.readBytes().apply { this[lastIndex] = (last() + 1).toByte() }
        file.writeBytes(newer)
        java.nio.file.Files.setLastModifiedTime(file.toPath(), time)
        assertFalse(edit.isCurrent)
        org.junit.Assert.assertThrows(SongChangedException::class.java) { SongTagIo.restore(edit) }
        org.junit.Assert.assertThrows(SongChangedException::class.java) {
            SongTagIo.write(file, TagChanges(mapOf(TagField.TITLE to "Blocked")), backups, stamp)
        }
        assertArrayEquals(newer, file.readBytes())
    }

    @Test
    fun undoRestoresTheOriginalBytes() {
        val file = fixture("mp3")
        val before = file.readBytes()
        val backup = SongTagIo.write(file, TagChanges(mapOf(TagField.TITLE to "Changed")), backups)
        assertFalse(before.contentEquals(file.readBytes()))
        SongTagIo.restore(SongEdit(file, backup))
        assertArrayEquals(before, file.readBytes())
    }

    @Test
    fun batchWritesOnlyChangedFields() {
        val first = mapOf(TagField.TITLE to "One", TagField.ARTIST to "Band", TagField.YEAR to "2001")
        val second = mapOf(TagField.TITLE to "Two", TagField.ARTIST to "Band", TagField.YEAR to "2002")
        val tags = listOf(first, second).map { SongTags(TagField.entries.associateWith { f -> it[f].orEmpty() }, null) }
        val merged = SongTagIo.merge(tags)
        assertNull("titles differ", merged[TagField.TITLE])
        assertEquals("Band", merged[TagField.ARTIST])
        // The user only typed an album artist and left the differing title empty.
        val edited = TagField.entries.associateWith { merged[it].orEmpty() }.toMutableMap()
        edited[TagField.ALBUM_ARTIST] = "Band"
        val changes = SongTagIo.changes(merged, edited, CoverChange.Keep)
        assertEquals(mapOf(TagField.ALBUM_ARTIST to "Band"), changes.fields)
        // Written into two real files, each keeps its own title.
        val a = fixture("mp3")
        val b = File(folder.root, "b.mp3").also { a.copyTo(it) }
        SongTagIo.write(a, TagChanges(mapOf(TagField.TITLE to "One")), backups)
        SongTagIo.write(b, TagChanges(mapOf(TagField.TITLE to "Two")), backups)
        listOf(a, b).forEach { SongTagIo.write(it, changes, backups) }
        assertEquals("One", SongTagIo.read(a)[TagField.TITLE])
        assertEquals("Two", SongTagIo.read(b)[TagField.TITLE])
        assertEquals("Band", SongTagIo.read(b)[TagField.ALBUM_ARTIST])
    }

    @Test
    fun validationCatchesYearAndNumbers() {
        assertTrue(SongTagIo.validate(mapOf(TagField.YEAR to "2026", TagField.TRACK to "3", TagField.TRACK_TOTAL to "9")).isEmpty())
        assertEquals(TagProblem.YEAR, SongTagIo.validate(mapOf(TagField.YEAR to "26"))[TagField.YEAR])
        assertEquals(TagProblem.NUMBER, SongTagIo.validate(mapOf(TagField.DISC to "x"))[TagField.DISC])
        assertEquals(
            TagProblem.TRACK_ABOVE_TOTAL,
            SongTagIo.validate(mapOf(TagField.TRACK to "10", TagField.TRACK_TOTAL to "9"))[TagField.TRACK]
        )
        assertTrue(SongTagIo.validate(mapOf(TagField.YEAR to "", TagField.TRACK to "")).isEmpty())
    }

    @Test
    fun opusAndWavAreNotEditable() {
        assertFalse(SongTagIo.isEditableFormat(File("a.opus")))
        assertFalse(SongTagIo.isEditableFormat(File("a.wav")))
        assertTrue(SongTagIo.isEditableFormat(File("a.FLAC")))
    }

    @Test
    fun editingLyricsLeavesTheSidecarLrcAlone() {
        val file = fixture("mp3")
        val lrc = File(folder.root, "song.lrc").apply { writeText("[00:01.00]Zeile") }
        lrc.setLastModified(1_000_000L)
        SongTagIo.write(file, TagChanges(mapOf(TagField.LYRICS to "Erste Zeile\nZweite Zeile")), backups)
        assertEquals("Erste Zeile\nZweite Zeile", SongTagIo.read(file)[TagField.LYRICS])
        assertEquals("[00:01.00]Zeile", lrc.readText())
        assertEquals(1_000_000L, lrc.lastModified())
    }
}

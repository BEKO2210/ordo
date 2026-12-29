/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider

import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java8.nio.file.DirectoryNotEmptyException
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.FileSystemException
import java8.nio.file.Files
import java8.nio.file.LinkOption
import java8.nio.file.NoSuchFileException
import java8.nio.file.Path
import java8.nio.file.StandardCopyOption
import kotlin.random.Random
import me.zhanghai.android.files.filejob.writeForeignReplacing
import me.zhanghai.android.files.provider.common.CopyOptions
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.JvmTestFileSystems
import me.zhanghai.android.files.provider.common.PartFileJournal
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.newByteChannel
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.provider.common.newOutputStream
import me.zhanghai.android.files.provider.common.partFileJournal
import me.zhanghai.android.files.testing.RealServer
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Copies, renames and saves on OpenSSH, Samba and Apache, with everything between a job and the socket; see
 * [RealServer] for how to run it.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [33])
class RealServerCopyTest(private val kind: String) {
    @get:Rule
    val local = TemporaryFolder()

    private val journalFile by lazy { File(local.root, "part-files") }

    private lateinit var server: RealServer
    private val folder get() = server.folder

    @Before
    fun setUp() {
        useRobolectricApplication()
        server = RealServer(kind)
        mockkStatic("me.zhanghai.android.files.provider.common.PartFileJournalKt")
        every { partFileJournal } returns PartFileJournal(journalFile)
    }

    @After
    fun tearDown() {
        unmockkAll()
        if (::server.isInitialized) server.close()
    }

    private fun path(name: String) = server.path(name)

    private fun localPath(name: String): Path = JvmTestFileSystems.path(File(local.root, name))

    private fun names() = folder.list()!!.sorted()

    private fun options(replace: Boolean = false, listener: ((Long) -> Unit)? = null) =
        CopyOptions(replace, false, false, true, 0, listener).toArray()

    @Test(timeout = 60_000)
    fun aCopyOnTheServerIsWholeAndLeavesNoPartFile() {
        val bytes = Random(1).nextBytes(5_000_000)
        File(folder, "a.bin").writeBytes(bytes)

        path("a.bin").copyTo(path("b.bin"), *options())

        assertArrayEquals(bytes, File(folder, "b.bin").readBytes())
        assertEquals(listOf("a.bin", "b.bin"), names())
        assertEquals("", journalFile.readText())
    }

    @Test(timeout = 60_000)
    fun anEmptyFileIsCopiedOnTheServer() {
        File(folder, "empty").createNewFile()

        path("empty").copyTo(path("copy"), *options())

        assertEquals(0L, File(folder, "copy").length())
        assertEquals(listOf("copy", "empty"), names())
    }

    @Test(timeout = 60_000)
    fun aCopyReplacesOnlyWhenAsked() {
        File(folder, "a.txt").writeText("new")
        File(folder, "b.txt").writeText("the old one")

        assertThrows(FileAlreadyExistsException::class.java) { path("a.txt").copyTo(path("b.txt"), *options()) }
        assertEquals("the old one", File(folder, "b.txt").readText())

        path("a.txt").copyTo(path("b.txt"), *options(replace = true))
        assertEquals("new", File(folder, "b.txt").readText())
        assertEquals(listOf("a.txt", "b.txt"), names())
    }

    @Test(timeout = 120_000)
    fun oddNamesGoUpAndComeBack() {
        val odd = mutableListOf(
            "Grüße aus Köln.txt", "100% #1 & more + [x].txt", "日本語 😀.txt", " leading", "a;b=c,d.txt", "%41.txt",
            "n".repeat(230) + ".txt"
        )
        // No name for a Windows share.
        if (kind != "smb") odd += listOf("what?.txt", "back\\slash.txt", "a:b*c.txt", "\"quoted\"<>|.txt")
        for (name in odd) {
            val bytes = name.toByteArray() + Random(2).nextBytes(100_000)
            File(local.root, "up").writeBytes(bytes)

            localPath("up").copyTo(path(name), *options())
            assertEquals(listOf(name), names())
            assertArrayEquals(name, bytes, File(folder, name).readBytes())
            val listed = Files.newDirectoryStream(path("")).use { stream -> stream.map { it.fileName.toString() } }
            assertEquals(listOf(name), listed)

            path(name).moveTo(localPath("down"))
            assertArrayEquals(name, bytes, File(local.root, "down").readBytes())
            assertEquals(emptyList<String>(), names())
            File(local.root, "down").delete()
        }
    }

    @Test(timeout = 60_000)
    fun aMoveNeverReplacesUnasked() {
        File(folder, "a.txt").writeText("a")
        File(folder, "b.txt").writeText("b")

        assertThrows(FileAlreadyExistsException::class.java) { path("a.txt").moveTo(path("b.txt")) }
        assertEquals("a", File(folder, "a.txt").readText())
        assertEquals("b", File(folder, "b.txt").readText())

        path("a.txt").moveTo(path("b.txt"), StandardCopyOption.REPLACE_EXISTING)
        assertEquals(listOf("b.txt"), names())
        assertEquals("a", File(folder, "b.txt").readText())
    }

    @Test(timeout = 60_000)
    fun aNameChangesInCaseOnly() {
        File(folder, "Foto.jpg").writeText("picture")

        path("Foto.jpg").moveTo(path("foto.jpg"))

        assertEquals(listOf("foto.jpg"), names())
        assertEquals("picture", File(folder, "foto.jpg").readText())
    }

    @Test(timeout = 60_000)
    fun aFolderIsMovedAndDeleted() {
        Files.createDirectory(path("dir"))
        path("dir/a.txt").newOutputStream().use { it.write("a".toByteArray()) }

        path("dir").moveTo(path("other"))
        assertEquals("a", File(folder, "other/a.txt").readText())
        // WebDAV deletes a folder with its content; the jobs and the FTP server look first.
        if (kind != "webdav") {
            assertThrows(IOException::class.java) { Files.delete(path("other")) }
            assertEquals("a", File(folder, "other/a.txt").readText())
        }

        Files.delete(path("other/a.txt"))
        Files.delete(path("other"))
        assertEquals(emptyList<String>(), names())
        assertFalse(Files.exists(path("other"), LinkOption.NOFOLLOW_LINKS))
    }

    /** A server behind a proxy often refuses MOVE only: a copy of the folder itself must not cost its content. */
    @Test(timeout = 60_000)
    fun aFolderTheServerDoesNotMoveKeepsItsContent() {
        assumeTrue(kind == "webdav")
        val source = File(folder, "no-move").apply { mkdir() }
        File(source, "a.txt").writeText("a")

        assertThrows(DirectoryNotEmptyException::class.java) { path("no-move").moveTo(path("other")) }

        assertEquals("a", File(source, "a.txt").readText())
        assertEquals(listOf("no-move"), names())
        // Nor is a full folder replaced.
        val full = File(folder, "full").apply { mkdir() }
        File(full, "b.txt").writeText("b")
        File(folder, "empty").mkdir()
        assertThrows(DirectoryNotEmptyException::class.java) {
            path("empty").moveTo(path("full"), StandardCopyOption.REPLACE_EXISTING)
        }
        assertThrows(DirectoryNotEmptyException::class.java) {
            path("empty").copyTo(path("full"), *options(replace = true))
        }
        assertEquals("b", File(full, "b.txt").readText())
        full.deleteRecursively()
        File(folder, "empty").delete()
        // A file still arrives by copy.
        path("no-move/a.txt").moveTo(path("a.txt"))
        assertEquals("a", File(folder, "a.txt").readText())
        assertEquals(emptyList<String>(), source.list()!!.toList())
        path("no-move").moveTo(path("other"))
        assertEquals(listOf("a.txt", "other"), names())
    }

    /** Some accounts may upload but not rename: the file must arrive all the same, and nothing else with it. */
    @Test(timeout = 60_000)
    fun aFileArrivesWhereRenamingIsForbidden() {
        assumeTrue(kind == "webdav")
        val target = File(folder, "no-move").apply { mkdir() }
        File(folder, "a.txt").writeText("hello")
        path("a.txt").copyTo(path("no-move/a.txt"), *options())
        File(local.root, "b.txt").writeText("from the phone")
        ForeignCopyMove.copy(localPath("b.txt"), path("no-move/b.txt"), *options())
        // Now it is known, the next one goes straight to its name.
        ForeignCopyMove.copy(localPath("b.txt"), path("no-move/c.txt"), *options())
        assertThrows(FileAlreadyExistsException::class.java) {
            ForeignCopyMove.copy(localPath("b.txt"), path("no-move/c.txt"), *options())
        }
        assertThrows(FileAlreadyExistsException::class.java) { path("a.txt").copyTo(path("no-move/c.txt"), *options()) }
        assertEquals("from the phone", File(target, "c.txt").readText())
        assertEquals(listOf("a.txt", "b.txt", "c.txt"), target.list()!!.sorted())
        assertEquals("hello", File(target, "a.txt").readText())
        assertEquals("from the phone", File(target, "b.txt").readText())
    }

    /** The file is still there: it must not count as gone, and the next look must find it without a restart of Ordo. */
    @Test(timeout = 60_000)
    fun aShareTheServerClosedIsOpenedAgain() {
        assumeTrue(kind == "smb")
        File(server.folder, "a.txt").writeText("hello")
        fun read() = path("a.txt").newInputStream().use { String(it.readBytes()) }
        assertEquals("hello", read())
        server.closeShare()
        val first = runCatching { read() }
        assertFalse("${first.exceptionOrNull()}", first.exceptionOrNull() is NoSuchFileException)
        assertEquals("hello", read())
    }

    @Test(timeout = 60_000)
    fun whatIsThereAndWhatIsMissingIsToldApart() {
        Files.createDirectory(path("dir"))
        // SFTP only says "failure".
        val taken = if (kind == "sftp") FileSystemException::class.java else FileAlreadyExistsException::class.java
        assertThrows(taken) { Files.createDirectory(path("dir")) }

        // The folder was deleted meanwhile: nothing to ask about replacing.
        assertThrows(NoSuchFileException::class.java) { Files.createDirectory(path("gone/dir")) }
        assertThrows(NoSuchFileException::class.java) {
            path("gone/a.txt").newOutputStream().use { it.write("a".toByteArray()) }
        }
        assertThrows(NoSuchFileException::class.java) { path("gone/a.txt").newInputStream().use { it.read() } }
        assertThrows(NoSuchFileException::class.java) { Files.delete(path("gone")) }
        assertEquals(listOf("dir"), names())
    }

    @Test(timeout = 60_000)
    fun aFileIsReadFromAnyPlace() {
        val bytes = Random(3).nextBytes(3_000_000)
        File(folder, "film.mp4").writeBytes(bytes)

        path("film.mp4").newByteChannel().use { channel ->
            assertEquals(bytes.size.toLong(), channel.size())
            for (position in listOf(2_900_000, 0, 1_234_567, 1_234_568, bytes.size - 1)) {
                channel.position(position.toLong())
                val buffer = ByteBuffer.allocate(minOf(150_000, bytes.size - position))
                while (buffer.hasRemaining() && channel.read(buffer) != -1) Unit
                assertArrayEquals(bytes.copyOfRange(position, position + buffer.capacity()), buffer.array())
            }
            channel.position(bytes.size.toLong())
            assertEquals(-1, channel.read(ByteBuffer.allocate(10)))
        }
    }

    @Test(timeout = 60_000)
    fun theEditorSavesShorterText() {
        File(folder, "note.txt").writeText("a much longer text than before")

        writeForeignReplacing(path("note.txt"), "short".toByteArray()) { path ->
            path.newOutputStream().use { it.write("short".toByteArray()) }
        }

        assertEquals("short", File(folder, "note.txt").readText())
        assertEquals(listOf("note.txt"), names())
    }

    @Test(timeout = 120_000)
    fun anUploadCutOffHasNotTheFinalNameAndTheNextOneWorks() {
        File(local.root, "up").writeBytes(ByteArray(30_000_000))
        server.cutAfter(5_000_000)

        assertThrows(IOException::class.java) { localPath("up").copyTo(path("a.bin"), *options()) }
        assertFalse(names().toString(), "a.bin" in names())
        // Apache writes under a name of its own first.
        val left = names().filterNot { it.startsWith(".davfs.tmp") }
        assertTrue(left.toString(), left.all { ForeignCopyMove.isPartFileName(it) })

        server.cutAfter(Long.MAX_VALUE)
        localPath("up").copyTo(path("a.bin"), *options())
        assertEquals(30_000_000L, File(folder, "a.bin").length())
    }

    @Test(timeout = 120_000)
    fun aDownloadCutOffKeepsTheServersFile() {
        File(folder, "a.bin").writeBytes(ByteArray(30_000_000))
        path("a.bin").newInputStream().use { it.read() }
        server.cutAfter(5_000_000)

        assertThrows(IOException::class.java) { path("a.bin").moveTo(localPath("down")) }

        assertEquals(30_000_000L, File(folder, "a.bin").length())
        assertFalse(File(local.root, "down").exists())
    }

    /** Small blocks that each wait for an acknowledgement made this take half a minute. */
    @Test(timeout = 60_000)
    fun aTransferIsNotHeldUpByAcknowledgements() {
        File(local.root, "up").writeBytes(ByteArray(20_000_000))
        Files.exists(path("a.bin"))

        val start = System.nanoTime()
        localPath("up").copyTo(path("a.bin"), *options())
        val up = (System.nanoTime() - start) / 1_000_000
        path("a.bin").copyTo(localPath("down"), *options())
        val down = (System.nanoTime() - start) / 1_000_000 - up

        println("$kind: 20 MB up in $up ms, down in $down ms")
        assertEquals(20_000_000L, File(local.root, "down").length())
        assertTrue("up $up ms, down $down ms", up < 8_000 && down < 8_000)
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun kinds() = RealServer.KINDS
    }
}

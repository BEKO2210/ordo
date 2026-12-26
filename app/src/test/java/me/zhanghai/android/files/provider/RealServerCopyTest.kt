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
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.util.Collections
import java.util.Properties
import java.util.UUID
import java8.nio.file.DirectoryNotEmptyException
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.Files
import java8.nio.file.LinkOption
import java8.nio.file.Path
import java8.nio.file.StandardCopyOption
import kotlin.concurrent.thread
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
import me.zhanghai.android.files.provider.sftp.SftpFileSystemProvider
import me.zhanghai.android.files.provider.smb.SmbFileSystemProvider
import me.zhanghai.android.files.provider.webdav.WebDavFileSystemProvider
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
import me.zhanghai.android.files.provider.sftp.client.Authority as SftpAuthority
import me.zhanghai.android.files.provider.sftp.client.Client as SftpClient
import me.zhanghai.android.files.provider.sftp.client.PasswordAuthentication as SftpPassword
import me.zhanghai.android.files.provider.smb.client.Authority as SmbAuthority
import me.zhanghai.android.files.provider.smb.client.Client as SmbClient
import me.zhanghai.android.files.provider.webdav.client.Authority as WebDavAuthority
import me.zhanghai.android.files.provider.webdav.client.Client as WebDavClient
import me.zhanghai.android.files.provider.webdav.client.PasswordAuthentication as WebDavPassword
import me.zhanghai.android.files.provider.webdav.client.Protocol as WebDavProtocol

/**
 * Copies, renames and saves on OpenSSH, Samba and Apache, with everything between a job and the socket. Skipped
 * unless ORDO_TEST_SERVERS names the folder that e2e/servers/run.sh was started with.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@Config(sdk = [33])
class RealServerCopyTest(private val kind: String) {
    @get:Rule
    val local = TemporaryFolder()

    private val journalFile by lazy { File(local.root, "part-files") }

    private lateinit var folder: File
    private lateinit var password: String
    private lateinit var plug: Plug

    @Before
    fun setUp() {
        val servers = System.getenv("ORDO_TEST_SERVERS")
        assumeTrue("no test servers", servers != null)
        val properties = Properties().apply { File(servers, "servers.properties").inputStream().use { load(it) } }
        password = properties.getProperty("password")
        folder = File(servers, "data/${UUID.randomUUID()}").apply { assertTrue(mkdir()) }
        plug = Plug(properties.getProperty(kind).toInt())
        useRobolectricApplication()
        mockkStatic("me.zhanghai.android.files.provider.common.PartFileJournalKt")
        every { partFileJournal } returns PartFileJournal(journalFile)
        SftpClient.authenticator = object : me.zhanghai.android.files.provider.sftp.client.Authenticator {
            override fun getAuthentication(authority: SftpAuthority) = SftpPassword(password)
        }
        SmbClient.authenticator = object : me.zhanghai.android.files.provider.smb.client.Authenticator {
            override fun getPassword(authority: SmbAuthority) = password
        }
        WebDavClient.authenticator = object : me.zhanghai.android.files.provider.webdav.client.Authenticator {
            override fun getAuthentication(authority: WebDavAuthority) = WebDavPassword(password)
        }
    }

    @After
    fun tearDown() {
        unmockkAll()
        if (::plug.isInitialized) plug.close()
        if (::folder.isInitialized) folder.deleteRecursively()
    }

    private fun path(name: String): Path = when (kind) {
        "sftp" -> SftpFileSystemProvider.getOrNewFileSystem(SftpAuthority(HOST, plug.port, "user"))
            .getPath("/srv/data/${folder.name}/$name")
        "smb" -> SmbFileSystemProvider.getOrNewFileSystem(SmbAuthority(HOST, plug.port, "user", null))
            .getPath("/data/${folder.name}/$name")
        else -> WebDavFileSystemProvider
            .getOrNewFileSystem(WebDavAuthority(WebDavProtocol.DAV, HOST, plug.port, "user"))
            .getPath("/${folder.name}/$name")
    }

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

        writeForeignReplacing(path("note.txt")) { path ->
            path.newOutputStream().use { it.write("short".toByteArray()) }
        }

        assertEquals("short", File(folder, "note.txt").readText())
        assertEquals(listOf("note.txt"), names())
    }

    @Test(timeout = 120_000)
    fun anUploadCutOffHasNotTheFinalNameAndTheNextOneWorks() {
        File(local.root, "up").writeBytes(ByteArray(30_000_000))
        plug.cutAfter(5_000_000)

        assertThrows(IOException::class.java) { localPath("up").copyTo(path("a.bin"), *options()) }
        assertFalse(names().toString(), "a.bin" in names())
        assertTrue(names().toString(), names().all { ForeignCopyMove.isPartFileName(it) })

        plug.cutAfter(Long.MAX_VALUE)
        localPath("up").copyTo(path("a.bin"), *options())
        assertEquals(30_000_000L, File(folder, "a.bin").length())
    }

    @Test(timeout = 120_000)
    fun aDownloadCutOffKeepsTheServersFile() {
        File(folder, "a.bin").writeBytes(ByteArray(30_000_000))
        path("a.bin").newInputStream().use { it.read() }
        plug.cutAfter(5_000_000)

        assertThrows(IOException::class.java) { path("a.bin").moveTo(localPath("down")) }

        assertEquals(30_000_000L, File(folder, "a.bin").length())
        assertFalse(File(local.root, "down").exists())
    }

    /** Stands between the client and the server and can be pulled out in the middle of a transfer. */
    private class Plug(private val target: Int) {
        private val server = ServerSocket(0, 50, InetAddress.getByName(HOST))
        private val sockets = Collections.synchronizedList(mutableListOf<Socket>())
        val port = server.localPort

        @Volatile
        private var left = Long.MAX_VALUE

        init {
            thread(isDaemon = true) {
                while (true) {
                    val near = try {
                        server.accept()
                    } catch (e: IOException) {
                        break
                    }
                    val far = Socket(HOST, target)
                    sockets += near
                    sockets += far
                    pump(near, far)
                    pump(far, near)
                }
            }
        }

        /** Lets [bytes] more pass in both directions together, then drops every connection. */
        fun cutAfter(bytes: Long) {
            left = bytes
        }

        private fun pump(from: Socket, to: Socket) = thread(isDaemon = true) {
            val buffer = ByteArray(16 * 1024)
            try {
                while (true) {
                    val size = from.getInputStream().read(buffer)
                    if (size == -1) break
                    if (left != Long.MAX_VALUE) {
                        left -= size
                        if (left < 0) {
                            drop()
                            break
                        }
                    }
                    to.getOutputStream().write(buffer, 0, size)
                }
            } catch (e: IOException) {
                // The other side is gone.
            }
            runCatching { from.close() }
            runCatching { to.close() }
        }

        private fun drop() {
            synchronized(sockets) {
                sockets.forEach { runCatching { it.close() } }
                sockets.clear()
            }
        }

        fun close() {
            server.close()
            drop()
        }
    }

    companion object {
        private const val HOST = "127.0.0.1"

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun kinds() = listOf("sftp", "smb", "webdav")
    }
}

/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.ftp

import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import java.io.File
import java.io.IOException
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.Files
import java8.nio.file.NoSuchFileException
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import kotlin.random.Random
import me.zhanghai.android.files.provider.common.CopyOptions
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.PartFileJournal
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.partFileJournal
import me.zhanghai.android.files.provider.ftp.client.Authenticator
import me.zhanghai.android.files.provider.ftp.client.Authority
import me.zhanghai.android.files.provider.ftp.client.Client
import me.zhanghai.android.files.provider.ftp.client.Mode
import me.zhanghai.android.files.provider.ftp.client.Protocol
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.apache.ftpserver.FtpServer
import org.apache.ftpserver.FtpServerFactory
import org.apache.ftpserver.filesystem.nativefs.NativeFileSystemFactory
import org.apache.ftpserver.listener.ListenerFactory
import org.apache.ftpserver.usermanager.impl.BaseUser
import org.apache.ftpserver.usermanager.impl.WritePermission
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Copies and renames within a real FTP server, with everything between a job and the socket. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FtpServerCopyTest {
    @get:Rule
    val folder = TemporaryFolder()

    @get:Rule
    val appFolder = TemporaryFolder()

    private val journalFile by lazy { File(appFolder.root, "part-files") }

    private lateinit var server: FtpServer
    private lateinit var authority: Authority

    @Before
    fun setUp() {
        useRobolectricApplication()
        mockkStatic("me.zhanghai.android.files.provider.common.PartFileJournalKt")
        every { partFileJournal } returns PartFileJournal(journalFile)
        Client.authenticator = object : Authenticator {
            override fun getPassword(authority: Authority) = "password"
        }
    }

    @After
    fun tearDown() {
        unmockkAll()
        if (!server.isStopped) server.stop()
    }

    private fun start(ignoresCase: Boolean = false) {
        val listener = ListenerFactory().apply {
            port = 0
            serverAddress = "127.0.0.1"
        }.createListener()
        server = FtpServerFactory().apply {
            addListener("default", listener)
            fileSystem = NativeFileSystemFactory().apply { isCaseInsensitive = ignoresCase }
            userManager.save(BaseUser().apply {
                name = "user"
                password = "password"
                homeDirectory = folder.root.path
                authorities = listOf(WritePermission())
            })
        }.createServer().apply { start() }
        authority = Authority(Protocol.FTP, "127.0.0.1", listener.port, "user", Mode.PASSIVE, "UTF-8")
    }

    private fun path(name: String): Path = FtpFileSystemProvider.getOrNewFileSystem(authority).getPath("/$name")

    private fun names() = folder.root.list()!!.sorted()

    @Test(timeout = 60_000)
    fun aCopyOnTheServerIsWholeAndLeavesNoPartFile() {
        start()
        val bytes = Random(1).nextBytes(300_000)
        File(folder.root, "a.bin").writeBytes(bytes)

        val seen = mutableSetOf<String>()
        path("a.bin").copyTo(path("b.bin"), *CopyOptions(false, false, false, true, 0) { seen += names() }.toArray())

        assertEquals("one name in between: $seen", 1, (seen - "a.bin" - "b.bin").size)
        assertArrayEquals(bytes, File(folder.root, "b.bin").readBytes())
        assertEquals(listOf("a.bin", "b.bin"), names())
        assertEquals("", journalFile.readText())
    }

    @Test(timeout = 120_000)
    fun aCopyCutOffByALostConnectionHasNotTheFinalName() {
        start()
        File(folder.root, "a.bin").writeBytes(ByteArray(20_000_000))
        val options = CopyOptions(false, false, false, true, 0) { server.stop() }

        assertThrows(IOException::class.java) { path("a.bin").copyTo(path("b.bin"), *options.toArray()) }

        assertTrue(names().toString(), names().size == 2)
        assertFalse(names().toString(), "b.bin" in names())
        // It could not be deleted without a connection: the next start knows about it.
        val left = names().single { it != "a.bin" }
        assertTrue(ForeignCopyMove.isPartFileName(left))
        assertTrue(journalFile.readText(), left in journalFile.readText())
    }

    @Test(timeout = 60_000)
    fun aLineBreakInAPathIsNoSecondCommand() {
        start()
        val victim = File(folder.root, "victim.txt").apply { writeText("still here") }

        assertThrows(IOException::class.java) { Files.newInputStream(path("x\r\nDELE victim.txt")).use { it.read() } }
        runCatching { Files.exists(path("x\r\nDELE victim.txt")) }

        assertTrue(victim.exists())
    }

    // Ordo's own server answers 501 for a name that is not there.
    @Test(timeout = 60_000)
    fun aFileThatIsNotOnTheServerIsMissingNotAnError() {
        start()

        assertThrows(NoSuchFileException::class.java) {
            Files.readAttributes(path("nothing.jpg"), BasicFileAttributes::class.java)
        }
    }

    @Test(timeout = 60_000)
    fun aNameChangesInCaseOnlyOnAServerThatIgnoresIt() {
        start(ignoresCase = true)
        File(folder.root, "Foto.jpg").writeText("picture")
        assertTrue(Files.exists(path("foto.jpg")))

        path("Foto.jpg").moveTo(path("foto.jpg"))

        assertEquals(listOf("foto.jpg"), names())
        assertEquals("picture", File(folder.root, "foto.jpg").readText())
    }

    @Test(timeout = 60_000)
    fun twoFilesThatDifferInCaseOnlyStayTwoFiles() {
        start()
        File(folder.root, "Foto.jpg").writeText("one")
        File(folder.root, "foto.jpg").writeText("two")

        assertThrows(FileAlreadyExistsException::class.java) { path("Foto.jpg").moveTo(path("foto.jpg")) }

        assertEquals("one", File(folder.root, "Foto.jpg").readText())
        assertEquals("two", File(folder.root, "foto.jpg").readText())
        assertEquals(2, names().size)
    }
}

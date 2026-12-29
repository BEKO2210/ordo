/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.io.File
import java.io.IOException
import java8.nio.file.AtomicMoveNotSupportedException
import java8.nio.file.CopyOption
import java8.nio.file.FileSystem
import java8.nio.file.Files
import java8.nio.file.Path
import java8.nio.file.StandardCopyOption
import java8.nio.file.StandardOpenOption
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.newByteChannel
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.ftp.FtpFileSystem
import me.zhanghai.android.files.provider.ftp.FtpFileSystemProvider
import me.zhanghai.android.files.provider.ftp.client.Authority as FtpAuthority
import me.zhanghai.android.files.provider.ftp.client.Protocol as FtpProtocol
import me.zhanghai.android.files.provider.sftp.SftpFileSystem
import me.zhanghai.android.files.provider.sftp.SftpFileSystemProvider
import me.zhanghai.android.files.provider.sftp.client.Authority as SftpAuthority
import me.zhanghai.android.files.provider.smb.SmbFileSystem
import me.zhanghai.android.files.provider.smb.SmbFileSystemProvider
import me.zhanghai.android.files.provider.smb.client.Authority as SmbAuthority
import me.zhanghai.android.files.provider.webdav.WebDavFileSystem
import me.zhanghai.android.files.provider.webdav.WebDavFileSystemProvider
import me.zhanghai.android.files.provider.webdav.client.Authority as DavAuthority
import me.zhanghai.android.files.provider.webdav.client.Protocol as DavProtocol
import me.zhanghai.android.files.provider.sftp.SftpPath
import me.zhanghai.android.files.provider.sftp.client.Client
import me.zhanghai.android.files.provider.sftp.client.ClientException
import me.zhanghai.android.files.testing.useRobolectricApplication
import net.schmizz.sshj.sftp.FileAttributes
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ServerPictureMoveTest {
    @get:Rule val folder = TemporaryFolder()

    private enum class Upload { NORMAL, FAILED_PICTURE }

    @Test
    fun aMoveCopiesTheRecipeAcrossServersAndShares() = checkMove(Upload.NORMAL)

    @Test
    fun aFailedPictureUploadLeavesBothOriginalsTogether() = checkMove(Upload.FAILED_PICTURE)

    @Test
    fun aLatePartSizeDoesNotFailAnEditedSftpMove() = sftpMove(acrossServers = true)

    @Test
    fun aFailedRenameAcrossMountsFallsBackForBothFiles() = sftpMove(acrossServers = false)

    @Test
    fun aShortSftpEditStaysAtSourceAfterThePictureArrives() = sftpMove(acrossServers = true, short = true)

    private fun sftpMove(acrossServers: Boolean, short: Boolean = false) {
        useRobolectricApplication()
        val from = folder.newFolder("from")
        val to = folder.newFolder("to")
        val disk = NioTestFileSystem()
        fun server(host: String) = SftpFileSystem(SftpFileSystemProvider, SftpAuthority(host, 22, "user"))
        val source = server("one").getPath("/from/p.jpg")
        val target = server(if (acrossServers) "two" else "one").getPath("/to/p.jpg")
        val recipe = "p.jpg" + EditRecipeStore.SUFFIX
        File(from, "p.jpg").writeText("photo")
        File(from, recipe).writeText("edit")
        fun local(path: Client.Path) = File(folder.root, path.remotePath.removePrefix("/"))
        fun failure(code: Response.StatusCode) = ClientException(SFTPException(code, code.name))
        var late = false
        fun stat(path: Client.Path): FileAttributes {
            val file = local(path)
            if (!file.exists()) throw failure(Response.StatusCode.NO_SUCH_FILE)
            val staged = acrossServers && recipe in file.name && ForeignCopyMove.isPartFileName(file.name)
            if (staged) late = true
            val size = when {
                staged -> 0L
                short && file == File(from, recipe) -> 8L
                else -> file.length()
            }
            return FileAttributes.Builder().withType(if (file.isDirectory) FileMode.Type.DIRECTORY else FileMode.Type.REGULAR)
                .withPermissions(0x1a4).withSize(size).build()
        }
        mockkObject(Client)
        try {
            every { Client.scandir(any()) } answers {
                val dir = firstArg<SftpPath>()
                local(dir).list()!!.map { dir.resolve(it) }
            }
            every { Client.lstat(any()) } answers { stat(firstArg()) }
            every { Client.stat(any()) } answers { stat(firstArg()) }
            every { Client.access(any(), any()) } answers { stat(firstArg()); Unit }
            every { Client.setstat(any(), any()) } answers { Unit }
            every { Client.openByteChannel(any(), any(), any()) } answers {
                val path = disk.path(local(firstArg()))
                if (OpenMode.READ in secondArg<Set<OpenMode>>()) path.newByteChannel(StandardOpenOption.READ)
                else path.newByteChannel(StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW)
            }
            every { Client.rename(any(), any()) } answers {
                val old = local(firstArg())
                val new = local(secondArg())
                if (old.parentFile != new.parentFile) throw failure(Response.StatusCode.FAILURE)
                check(!new.exists() && old.renameTo(new))
            }
            every { Client.remove(any()) } answers {
                if (!local(firstArg()).delete()) throw failure(Response.StatusCode.NO_SUCH_FILE)
            }
            val errors = mutableListOf<IOException>()
            ImageFileUnits.reporting({ _, error -> errors.add(error) }) {
                assertThrows(IOException::class.java) { source.moveTo(target, StandardCopyOption.ATOMIC_MOVE) }
                assertEquals("photo", File(from, "p.jpg").readText())
                assertEquals("edit", File(from, recipe).readText())
                if (acrossServers && !short) {
                    source.copyTo(target)
                    assertTrue(late)
                    assertEquals("edit", File(to, recipe).readText())
                    assertEquals("photo", File(to, "p.jpg").readText())
                    assertTrue(File(to, recipe).delete())
                    assertTrue(File(to, "p.jpg").delete())
                    late = false
                }
                source.moveTo(target)
            }
            assertEquals(short, errors.isNotEmpty())
            assertEquals(acrossServers && !short, late)
            assertEquals("photo", File(to, "p.jpg").readText())
            assertEquals("edit", File(if (short) from else to, recipe).readText())
            assertEquals(if (short) listOf(recipe) else emptyList<String>(), from.list()!!.toList())
            assertEquals(if (short) setOf("p.jpg") else setOf("p.jpg", recipe), to.list()!!.toSet())
        } finally { unmockkObject(Client) }
    }

    private fun checkMove(upload: Upload) {
        val sftp = mockk<SftpFileSystemProvider>()
        val ftp = mockk<FtpFileSystemProvider>()
        val dav = mockk<WebDavFileSystemProvider>()
        val smb = mockk<SmbFileSystemProvider>()
        fun servers(host: String): List<FileSystem> = listOf(
            SftpFileSystem(sftp, SftpAuthority(host, 22, "user")),
            FtpFileSystem(ftp, FtpAuthority(FtpProtocol.FTP, host, 21, "user",
                FtpAuthority.DEFAULT_MODE, FtpAuthority.DEFAULT_ENCODING)),
            WebDavFileSystem(dav, DavAuthority(DavProtocol.DAVS, host, 443, "user")),
            SmbFileSystem(smb, SmbAuthority(host, 445, "user", null))
        )
        val sources = servers("one")
        val pairs = sources.zip(servers("two")).map { (a, b) ->
            a.getPath("/share/p.jpg") to b.getPath("/share/p.jpg")
        } + (sources.last().getPath("/a/p.jpg") to sources.last().getPath("/b/p.jpg"))
        for ((source, target) in pairs) {
            val provider = source.fileSystem.provider()
            assertSame(provider, target.fileSystem.provider())
            val from = folder.newFolder()
            val to = folder.newFolder()
            val disk = NioTestFileSystem()
            fun local(path: Path): File {
                val root = if (path == source.parent || path.parent == source.parent) from else to
                return if (path == source.parent || path == target.parent) root else File(root, path.fileName.toString())
            }
            val recipe = "p.jpg" + EditRecipeStore.SUFFIX
            File(from, "p.jpg").writeText("photo")
            File(from, recipe).writeText("edit")
            every { provider.readAttributes(any(), BasicFileAttributes::class.java, *anyVararg()) } answers {
                Files.readAttributes(disk.path(local(firstArg())), BasicFileAttributes::class.java)
            }
            every { provider.move(any(), any(), *anyVararg()) } answers {
                val file = firstArg<Path>()
                if (StandardCopyOption.ATOMIC_MOVE in thirdArg<Array<out CopyOption>>()) {
                    throw AtomicMoveNotSupportedException(file.toString(), target.toString(), null)
                }
                if (file == source) {
                    assertEquals("edit", File(from, recipe).readText())
                    assertTrue(to.list()!!.isEmpty())
                    if (upload == Upload.FAILED_PICTURE) throw IOException("Upload failed")
                } else {
                    assertEquals("photo", File(to, "p.jpg").readText())
                    assertTrue(!File(from, "p.jpg").exists())
                }
                local(file).copyTo(local(secondArg()))
                check(local(file).delete())
            }
            assertThrows(AtomicMoveNotSupportedException::class.java) {
                source.moveTo(target, StandardCopyOption.ATOMIC_MOVE)
            }
            val fail = upload == Upload.FAILED_PICTURE
            if (fail) assertEquals("Upload failed",
                assertThrows(IOException::class.java) { source.moveTo(target) }.message)
            else source.moveTo(target)
            val kept = if (fail) from else to
            assertEquals("photo", File(kept, "p.jpg").readText())
            assertEquals("edit", File(kept, recipe).readText())
            assertTrue((if (fail) to else from).listFiles()!!.isEmpty())
        }
    }
}

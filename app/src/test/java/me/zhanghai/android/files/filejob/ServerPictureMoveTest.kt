/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.io.IOException
import java8.nio.file.AtomicMoveNotSupportedException
import java8.nio.file.CopyOption
import java8.nio.file.FileSystem
import java8.nio.file.Files
import java8.nio.file.Path
import java8.nio.file.StandardCopyOption
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.provider.common.FileInUseException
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

    private enum class Upload { NORMAL, FAILED_PICTURE, SHORT_RECIPE, LATE_SIZE }

    @Test
    fun aMoveCopiesTheRecipeAcrossServersAndShares() = checkMove(Upload.NORMAL)

    @Test
    fun aFailedPictureUploadLeavesBothOriginalsTogether() = checkMove(Upload.FAILED_PICTURE)

    @Test
    fun aShortRecipeKeepsBothOriginals() = checkMove(Upload.SHORT_RECIPE)

    @Test
    fun aLateRecipeSizeIsCheckedByContent() = checkMove(Upload.LATE_SIZE)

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
            var reads = 0
            var late = upload == Upload.LATE_SIZE
            every { provider.readAttributes(any(), BasicFileAttributes::class.java, *anyVararg()) } answers {
                val file = local(firstArg())
                val attributes = Files.readAttributes(disk.path(file), BasicFileAttributes::class.java)
                if (late && file == File(to, recipe)) {
                    late = false
                    object : BasicFileAttributes by attributes { override fun size() = 0L }
                } else attributes
            }
            every { provider.newInputStream(any(), *anyVararg()) } answers {
                ++reads
                local(firstArg()).inputStream()
            }
            every { provider.copy(any(), any(), *anyVararg()) } answers {
                val copy = local(firstArg()).copyTo(local(secondArg()))
                if (upload == Upload.SHORT_RECIPE) copy.writeText("ed")
                Unit
            }
            every { provider.delete(any()) } answers { check(local(firstArg()).delete()) }
            every { provider.move(any(), any(), *anyVararg()) } answers {
                if (firstArg<Path>() != source || StandardCopyOption.ATOMIC_MOVE in thirdArg<Array<out CopyOption>>()) {
                    throw IOException("Cross-server rename")
                }
                assertEquals("edit", File(from, recipe).readText())
                assertEquals("edit", File(to, recipe).readText())
                if (upload == Upload.FAILED_PICTURE) throw IOException("Upload failed")
                local(source).copyTo(local(target))
                check(local(source).delete())
            }
            assertThrows(AtomicMoveNotSupportedException::class.java) {
                source.moveTo(target, StandardCopyOption.ATOMIC_MOVE)
            }
            when (upload) {
                Upload.FAILED_PICTURE -> assertEquals("Upload failed",
                    assertThrows(IOException::class.java) { source.moveTo(target) }.message)
                Upload.SHORT_RECIPE -> assertThrows(FileInUseException::class.java) { source.moveTo(target) }
                else -> source.moveTo(target)
            }
            val fail = upload == Upload.FAILED_PICTURE || upload == Upload.SHORT_RECIPE
            assertEquals(if (upload == Upload.LATE_SIZE || upload == Upload.SHORT_RECIPE) 2 else 0, reads)
            val kept = if (fail) from else to
            assertEquals("photo", File(kept, "p.jpg").readText())
            assertEquals("edit", File(kept, recipe).readText())
            assertTrue((if (fail) to else from).listFiles()!!.isEmpty())
        }
    }
}

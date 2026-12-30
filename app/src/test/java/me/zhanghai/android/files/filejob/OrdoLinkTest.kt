/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.util.zip.ZipFile
import me.zhanghai.android.files.provider.sftp.client.Authority as SftpAuthority
import me.zhanghai.android.files.provider.sftp.client.PasswordAuthentication as SftpPassword
import me.zhanghai.android.files.provider.smb.client.Authority as SmbAuthority
import me.zhanghai.android.files.provider.webdav.client.PasswordAuthentication as WebDavPassword
import me.zhanghai.android.files.storage.SftpServer
import me.zhanghai.android.files.storage.SmbServer
import me.zhanghai.android.libarchive.Archive
import java.io.File
import java.io.RandomAccessFile
import java.net.URI
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.filelist.OrdoLink
import me.zhanghai.android.files.filelist.OrdoLink.Result
import me.zhanghai.android.files.provider.archive.createArchiveRootPath
import me.zhanghai.android.files.provider.content.ContentFileSystemProvider
import me.zhanghai.android.files.provider.document.DocumentFileSystemProvider
import me.zhanghai.android.files.provider.ftp.FtpFileSystemProvider
import me.zhanghai.android.files.provider.ftp.FtpsFileSystemProvider
import me.zhanghai.android.files.provider.linux.SyscallLog
import me.zhanghai.android.files.provider.sftp.SftpFileSystemProvider
import me.zhanghai.android.files.provider.smb.SmbFileSystemProvider
import me.zhanghai.android.files.provider.webdav.WebDavFileSystemProvider
import me.zhanghai.android.files.provider.webdav.WebDavsFileSystemProvider
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.storage.FtpServer
import me.zhanghai.android.files.storage.FtpServerAuthenticator
import me.zhanghai.android.files.storage.WebDavServer
import me.zhanghai.android.files.provider.ftp.client.Authority as FtpAuthority
import me.zhanghai.android.files.provider.ftp.client.Client as FtpClient
import me.zhanghai.android.files.provider.ftp.client.Mode
import me.zhanghai.android.files.provider.ftp.client.Protocol as FtpProtocol
import me.zhanghai.android.files.provider.webdav.client.Authority as WebDavAuthority
import me.zhanghai.android.files.provider.webdav.client.NoneAuthentication
import me.zhanghai.android.files.provider.webdav.client.Protocol as WebDavProtocol
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.util.valueCompat
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Link files (#617) on the real Linux provider: what is read, where they may lead, and how they are written. */
class OrdoLinkTest : KillTestBase() {
    private val oldStorages = lazy { Settings.STORAGES.valueCompat }

    @Before
    fun installProviders() {
        for (provider in listOf(
            ContentFileSystemProvider, DocumentFileSystemProvider, FtpFileSystemProvider, FtpsFileSystemProvider,
            SftpFileSystemProvider, SmbFileSystemProvider, WebDavFileSystemProvider, WebDavsFileSystemProvider
        )) {
            if (FileSystemProvider.installedProviders().none { it.scheme == provider.scheme }) {
                FileSystemProvider.installProvider(provider)
            }
        }
    }

    @After
    fun putStoragesBack() {
        if (oldStorages.isInitialized()) Settings.STORAGES.putValue(oldStorages.value)
    }

    private fun text(name: String, content: String, parent: File = storage) =
        File(parent, name).apply { parentFile!!.mkdirs(); writeText(content) }

    private fun link(name: String, uri: String, parent: File = storage) = text(name, "ordo-link 1\n$uri\n", parent)

    private fun link(name: String, target: File, parent: File = storage) = link(name, "${target.linux.toUri()}", parent)

    private fun parse(content: String) = OrdoLink.parse(content.toByteArray())

    private fun resolve(link: Path) = OrdoLink.resolve(link, application)

    private fun allowed(path: Path) = OrdoLink.isAllowed(path, application)

    private fun assertFound(target: File, result: Result) = assertEquals(target.linux, (result as Result.Found).file.path)

    // What a link file says

    @Test
    fun whatIsWrittenIsReadBack() {
        for (name in listOf("note.txt", "Teil..2.txt", "100% + ü 😀.txt", "a\nb")) {
            val target = File(storage, name).linux
            assertEquals(target, OrdoLink.parse(OrdoLink.format(target)))
        }
        assertEquals("ordo-link 1\nfile:///a/b\n", OrdoLink.format(Paths.get("/a/b")).decodeToString())
    }

    @Test
    fun anythingElseIsNoLink() {
        assertEquals(Paths.get("/ok"), parse("ordo-link 1\nfile:///ok\n"))
        assertEquals(Paths.get("/ok"), parse("ordo-link 1\r\nfile:///ok\r\n"))
        for (content in listOf(
            "", "file:///ok", "ordo-link 2\nfile:///ok\n", "ordo-link 1", "ordo-link 1\n\n", "ordo-link 1\nphotos\n",
            "ordo-link 1\n/ok\n", "ordo-link 1\nfile:///ok\nmore\n", "ordo-link 1\nhttp://x/\n", "ordo-link 1\nhttps://x/\n",
            "ordo-link 1\nintent://pick/#Intent;end\n", "ordo-link 1\njavascript:alert(1)\n", "ordo-link 1\nfile:///a\u0000\n",
            "[InternetShortcut]\nURL=file:///ok\n", "[Desktop Entry]\nExec=ok\n", "L\u0000\u0000\u0000\u0001\u0014\u0002\u0000"
        )) assertNull(content, parse(content))
    }

    @Test
    fun atMostFourKilobytesAreReadFromAFile() {
        val room = OrdoLink.MAX_BYTES - "ordo-link 1\nfile:///".length
        assertEquals("/" + "a".repeat(room), "${OrdoLink.read(text("a", "ordo-link 1\nfile:///" + "a".repeat(room)).linux)}")
        assertNull(OrdoLink.read(text("a", "ordo-link 1\nfile:///" + "a".repeat(room + 1)).linux))
        // Empty space of 3 GB: more than an array holds, so reading it whole would fail.
        val huge = File(storage, "huge.ordolink")
        RandomAccessFile(huge, "rw").use { it.setLength(3L shl 30) }
        assertNull(OrdoLink.read(huge.linux))
    }

    // Where a link may lead

    @Test
    fun privateStorageSystemFoldersAndTheTrashAreRefused() {
        assertTrue(allowed(put(storage, "photo.jpg").linux))
        assertTrue(allowed(put(card, "photo.jpg").linux))
        for (path in listOf(
            "${application.dataDir}/secret", "${application.noBackupFilesDir}/vault", "/proc/self/maps", "/sys/x", "/dev/null",
            "/storage/emulated/0/Android/data/x/f", "/storage/emulated/0/Android/obb/x", "/storage/emulated/0/Android/media/x",
            "/storage/emulated/0/${Trash.DIRECTORY_NAME}/x"
        )) {
            assertFalse(path, allowed(Paths.get(path)))
            assertEquals(path, Result.NotAllowed, resolve(link("a.ordolink", "file://$path").linux))
        }
    }

    @Test
    fun aSymbolicLinkIntoPrivateStorageIsRefused() {
        val secret = File(application.noBackupFilesDir, "secret.txt").apply { writeText("x") }
        val alias = File(storage, "alias.txt")
        Files.createSymbolicLink(alias.toPath(), secret.toPath())
        assertEquals(Result.NotAllowed, resolve(link("a.ordolink", alias).linux))
    }

    @Test
    fun wholeDotPartsAreRefusedAlsoWhenEncoded() {
        put(storage, "a/x")
        val root = storage.path
        for (path in listOf("$root/a/../a/x", "$root/./a/x", "$root/a/%2e%2e/a/x", "$root/%2E/a/x")) {
            assertEquals(path, Result.NotAllowed, resolve(link("a.ordolink", "file://$path").linux))
        }
        assertFound(put(storage, "Teil..2.txt"), resolve(link("a.ordolink", File(storage, "Teil..2.txt")).linux))
    }

    @Test
    fun otherAppsDocumentsAndTheVaultAreRefused() {
        for (uri in listOf(
            "content://${application.packageName}.vault/abc", "content://com.example/1",
            "document://com.android.externalstorage.documents/tree/primary%3A?primary%3Aa"
        )) assertEquals(uri, Result.NotAllowed, resolve(link("a.ordolink", uri).linux))
    }

    /** It was the wrong way round once: only archives in private storage were allowed. */
    @Test
    fun anArchiveIsAllowedWhereItsFileIs() {
        fun inside(zip: File) = zip.linux.createArchiveRootPath().resolve("x.txt")
        assertTrue(allowed(inside(File(storage, "a.zip"))))
        assertFalse(allowed(inside(File(application.noBackupFilesDir, "a.zip"))))
        // An archive in an archive.
        assertTrue(allowed(inside(File(storage, "a.zip")).createArchiveRootPath().resolve("y.txt")))
        assertFalse(allowed(inside(File(application.noBackupFilesDir, "a.zip")).createArchiveRootPath().resolve("y.txt")))
        assertFalse(allowed(server("ftp://u@ftp.example/a.zip").createArchiveRootPath().resolve("x.txt")))
    }

    private fun server(uri: String) = Paths.get(URI.create(uri))

    @Test
    fun onlyTheExactServersTheUserHasSetUpAreAllowed() {
        oldStorages.value
        Settings.STORAGES.putValue(
            listOf(
                WebDavServer(1, "DAV", WebDavAuthority(WebDavProtocol.DAVS, "cloud.example", 443, "alice"), NoneAuthentication, ""),
                FtpServer(2, "FTP", FtpAuthority(FtpProtocol.FTP, "ftp.example", 21, "u", Mode.PASSIVE, "UTF-8"), "", "sub")
            )
        )
        for (uri in listOf("davs://alice@cloud.example/x", "ftp://u@ftp.example/x")) assertTrue(uri, allowed(server(uri)))
        for (uri in listOf(
            "dav://alice@cloud.example/x", "dav://alice@cloud.example:443/x", "davs://alice@cloud.example:444/x",
            "davs://bob@cloud.example/x", "davs://cloud.example/x", "davs://alice@evil.example/x", "ftps://u@ftp.example/x",
            "ftp://u@ftp.example:22/x", "ftp://u@ftp.example/x?mode=active", "smb://u@ftp.example/x", "sftp://u@ftp.example/x"
        )) assertFalse(uri, allowed(server(uri)))
    }

    /** Also when the unknown server's file is a link itself: it was read before anybody asked whether it may be. */
    @Test
    fun nothingIsReadFromAPlaceThatIsNotAllowed() {
        val secret = link("inner.ordolink", put(storage, "x"), application.noBackupFilesDir)
        SyscallLog.calls.clear()
        assertEquals(Result.NotAllowed, resolve(link("a.ordolink", secret).linux))
        assertEquals(emptyList<String>(), SyscallLog.calls.filter { it.startsWith("open ${secret.path}") })
        assertEquals(Result.NotAllowed, resolve(link("b.ordolink", "ftp://u@127.0.0.1:1/inner.ordolink").linux))
    }

    // Where it leads

    @Test
    fun aLinkLeadsToAFileAFolderAndIntoAnotherVolume() {
        for (target in listOf(put(storage, "a.txt"), dir("folder", storage), put(card, "b.txt"))) {
            assertFound(target, resolve(link("a.ordolink", target).linux))
        }
    }

    @Test
    fun aMissingTargetIsNotADamagedLink() {
        assertEquals(Result.Missing, resolve(link("a.ordolink", File(storage, "gone.txt")).linux))
        assertEquals(Result.NotAllowed, resolve(text("b.ordolink", "junk").linux))
    }

    @Test
    fun aServerThatDoesNotAnswerIsNotAMissingTarget() {
        oldStorages.value
        FtpClient.authenticator = FtpServerAuthenticator
        // Port 1 of this machine: refused at once.
        val authority = FtpAuthority(FtpProtocol.FTP, "127.0.0.1", 1, "u", Mode.PASSIVE, "UTF-8")
        Settings.STORAGES.putValue(listOf(FtpServer(2, "FTP", authority, "secret", "")))
        assertEquals(Result.ServerUnreachable, resolve(link("a.ordolink", "ftp://u@127.0.0.1:1/x").linux))
    }

    @Test
    fun atMostEightLinksInARowAndNoLoop() {
        val target = put(storage, "leaf.txt")
        val links = (0..OrdoLink.MAX_LINKS).map { File(storage, "$it.ordolink") }
        link(links.last().name, target)
        links.zipWithNext { link, next -> link(link.name, next) }
        assertFound(target, resolve(links[1].linux))
        assertEquals(Result.NotAllowed, resolve(links[0].linux))
        val loop = File(storage, "loop.ordolink")
        link("loop.ordolink", loop)
        assertEquals(Result.NotAllowed, resolve(loop.linux))
    }

    @Test
    fun aLinkInAnArchiveIsHeldToTheSameRules() {
        val target = put(storage, "real.txt")
        val zip = File(storage, "bundle.zip")
        ZipOutputStream(zip.outputStream()).use {
            for ((name, uri) in listOf("ok" to target.linux.toUri(), "bad" to "file://${application.dataDir}/secret")) {
                it.putNextEntry(ZipEntry("$name.ordolink"))
                it.write("ordo-link 1\n$uri\n".toByteArray())
                it.closeEntry()
            }
        }
        val root = zip.linux.createArchiveRootPath()
        assertFound(target, resolve(root.resolve("ok.ordolink")))
        assertEquals(Result.NotAllowed, resolve(root.resolve("bad.ordolink")))
    }

    // Writing

    @Test
    fun thePasswordOfAServerIsNeverWritten() {
        val servers = listOf(
            FtpServer(1, null, FtpAuthority(FtpProtocol.FTP, "h.example", 21, "u", Mode.PASSIVE, "UTF-8"), "geheim", ""),
            SftpServer(2, null, SftpAuthority("h.example", 22, "u"), SftpPassword("geheim"), ""),
            SmbServer(3, null, SmbAuthority("h.example", 445, "u", "domain"), "geheim", ""),
            WebDavServer(
                4, null, WebDavAuthority(WebDavProtocol.DAVS, "h.example", 443, "u"), WebDavPassword("geheim"), ""
            )
        )
        for (server in servers) {
            val target = server.path!!.resolve("a.txt")
            val content = OrdoLink.format(target)
            assertTrue(content.decodeToString(), "h.example" in content.decodeToString())
            assertFalse(content.decodeToString(), "geheim" in content.decodeToString())
            assertEquals(target, OrdoLink.parse(content))
        }
    }

    /** Another app puts a file of its own in the link's place, at every moment of the job up to the rename. */
    @Test
    fun aFileThatComesWhileANewTargetIsWrittenIsKept() {
        val target = put(storage, "new.txt")
        val link = File(storage, "a.ordolink")
        var step = 0
        var kept = 0
        while (true) {
            link("a.ordolink", File(storage, "gone.txt"))
            var calls = 0
            SyscallLog.calls.clear()
            var changed = false
            var isPublished = false
            SyscallLog.before = {
                // The one call nobody can look past any more: the rename itself.
                if (it.startsWith("rename") && it.endsWith(link.path)) isPublished = true
                if (!isPublished && calls++ == step) {
                    changed = true
                    link.writeText("somebody else's")
                }
            }
            var reason = ""
            val prompts = ScriptedPrompts().apply {
                onError = { _, message -> reason = message; ErrorResult(FileJobErrorAction.NEGATIVE, false) }
            }
            WriteLinkJob(link.linux, target.linux, true).runJobOk(prompts)
            SyscallLog.before = {}
            if (!changed) break
            if (step < 1) assertTrue(reason, string(R.string.file_job_reason_gone) in reason)
            assertEquals("changed before ${SyscallLog.calls[step]}", "somebody else's", link.readText())
            assertEquals(1, prompts.errors.size)
            assertEquals(setOf("new.txt", "a.ordolink"), storage.list()!!.toSet())
            kept++
            step++
        }
        assertTrue("$kept", kept > 5)
        assertFound(target, resolve(link.linux))
    }

    @Test
    fun aNewLinkIsWrittenAndLeavesItsTargetAlone() {
        val target = put(storage, "a.txt")
        val link = File(storage, "a.ordolink")
        WriteLinkJob(link.linux, target.linux, false).runJobOk()
        assertFound(target, resolve(link.linux))
        assertArrayEquals(bytes("a.txt"), target.readBytes())
        assertEquals(setOf("a.txt", "a.ordolink"), storage.list()!!.toSet())
        assertEquals(emptyList<String>(), controller.get().cacheDir.list()!!.filter { it.startsWith("link") })
    }

    @Test
    fun aNameThatIsTakenIsNeverTakenAway() {
        val target = put(storage, "a.txt")
        val link = File(storage, "a.ordolink")
        for (isLate in listOf(false, true)) for (noReplace in listOf(true, false)) {
            link.delete()
            SyscallLog.noReplaceSupported = noReplace
            if (isLate) {
                var taken = false
                SyscallLog.before = {
                    if (!taken && it.startsWith("rename") && it.endsWith(link.path)) {
                        taken = true
                        link.writeText("somebody else's")
                    }
                }
            } else link.writeText("somebody else's")
            val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
            WriteLinkJob(link.linux, target.linux, false).runJobOk(prompts)
            SyscallLog.before = {}
            assertEquals("late $isLate, $noReplace", "somebody else's", link.readText())
            assertEquals(listOf(string(R.string.file_job_create_error_title)), prompts.errors)
            assertEquals(setOf("a.txt", "a.ordolink"), storage.list()!!.toSet())
        }
    }

    @Test
    fun aNewTargetReplacesOnlyALinkThatIsStillOne() {
        val target = put(storage, "new.txt")
        val link = link("a.ordolink", File(storage, "gone.txt"))
        WriteLinkJob(link.linux, target.linux, true).runJobOk()
        assertFound(target, resolve(link.linux))

        link.writeText("now a text of the user")
        var reason = ""
        val prompts = ScriptedPrompts().apply {
            onError = { _, message -> reason = message; ErrorResult(FileJobErrorAction.NEGATIVE, false) }
        }
        WriteLinkJob(link.linux, target.linux, true).runJobOk(prompts)
        assertEquals("now a text of the user", link.readText())
        assertEquals(listOf(string(R.string.file_job_write_error_title)), prompts.errors)
        assertTrue(reason, string(R.string.file_job_reason_gone) in reason)
    }

    @Test
    fun aNewTargetIsNeverWrittenThroughASymbolicLink() {
        val target = put(storage, "new.txt")
        val victim = link("victim.ordolink", File(storage, "gone.txt"))
        val before = victim.readText()
        val alias = File(storage, "alias.ordolink")
        Files.createSymbolicLink(alias.toPath(), victim.toPath())
        assertEquals(Result.NotAllowed, resolve(alias.linux))
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
        WriteLinkJob(alias.linux, target.linux, true).runJobOk(prompts)
        assertEquals(1, prompts.errors.size)
        assertEquals(before, victim.readText())
    }

    @Test
    fun aKillLeavesTheOldLinkOrTheNewOne() {
        val target = put(storage, "new.txt")
        val old = link("a.ordolink", File(storage, "gone.txt")).readBytes()
        val new = OrdoLink.format(target.linux)
        for (powerCut in listOf(false, true)) {
            File(storage, "a.ordolink").writeBytes(old)
            killAtEveryStep(Rules(listOf(target.readBytes()), listOf(old, new), check = { files ->
                "the link is gone".takeIf { File(storage, "a.ordolink").path !in files }
            }), powerCut) { WriteLinkJob(File(storage, "a.ordolink").linux, target.linux, true).runJobOk() }
            File(storage, "b.ordolink").delete()
            killAtEveryStep(Rules(listOf(target.readBytes()), listOf(old, new)), powerCut) {
                WriteLinkJob(File(storage, "b.ordolink").linux, target.linux, false).runJobOk()
            }
        }
    }

    // Everything else sees the link file only

    @Test
    fun jobsTouchTheLinkNotItsTarget() {
        val target = put(storage, "a.txt")
        val there = dir("there", storage)
        val link = link("a.ordolink", target)
        val content = link.readText()
        CopyFileJob(listOf(link.linux), there.linux).runJobOk()
        assertEquals(content, File(there, "a.ordolink").readText())
        File(there, "a.ordolink").delete()
        MoveFileJob(listOf(link.linux), there.linux).runJobOk()
        val moved = File(there, "a.ordolink")
        assertEquals(content, moved.readText())
        assertEquals(listOf("a.ordolink"), there.list()!!.toList())

        val zip = File(card, "a.zip")
        ArchiveFileJob(listOf(there.linux), zip.linux, Archive.FORMAT_ZIP, Archive.FILTER_NONE, null).runJobOk()
        assertEquals(mapOf("there/a.ordolink" to content), filesIn(zip))

        DeleteFileJob(listOf(moved.linux)).runJobOk()
        assertEquals(listOf(moved.path to content), Trash.entries().map { it.originalPath to it.file.readText() })
        val other = link("b.ordolink", target)
        DeleteFileJob(listOf(other.linux), permanently = true).runJobOk()
        assertFalse(other.exists())
        assertArrayEquals(bytes("a.txt"), target.readBytes())
    }

    private fun filesIn(zip: File): Map<String, String> = ZipFile(zip).use { file ->
        file.entries().asSequence().filter { !it.isDirectory }
            .associate { it.name to file.getInputStream(it).use { input -> input.readBytes().decodeToString() } }
    }
}

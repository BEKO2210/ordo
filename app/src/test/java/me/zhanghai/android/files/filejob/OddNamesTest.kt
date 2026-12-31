/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.content.Intent
import android.view.View
import android.widget.ImageView
import coil.Coil
import coil.ImageLoader
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.PrintStream
import java.net.SocketTimeoutException
import java.nio.file.InvalidPathException
import java8.nio.file.Path
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ai.CommandFiles
import me.zhanghai.android.files.ai.CommandPlan
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.coil.initializeCoil
import me.zhanghai.android.files.coil.readRecipeThumbnail
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.editor.image.RotateOperation
import me.zhanghai.android.files.gallery.GalleryFolderIndex
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.InPlaceWriteJournal
import me.zhanghai.android.files.provider.common.InvalidFileNameException
import me.zhanghai.android.files.provider.common.cleanUpLeftOverPartFiles
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.provider.linux.LinuxFileSystemProvider
import me.zhanghai.android.files.provider.linux.SyscallLog
import me.zhanghai.android.files.provider.linux.media.MediaScanner
import me.zhanghai.android.files.provider.linux.nameOfDisk
import me.zhanghai.android.files.settings.FolderColors
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.trash.deleteTree
import me.zhanghai.android.files.vault.Vault
import me.zhanghai.android.files.viewer.image.ImageViewerActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog
import org.robolectric.shadows.ShadowToast

class OddNamesTest : KillTestBase() {
    // ShadowSyscall returns ED A0 BD (an unpaired high surrogate) and E9 (a truncated UTF-8 sequence)
    // from readdir. The private use letters exist only on the host side of that boundary.
    private val surrogate = "secret\uF7ED\uF7A0\uF7BD.jpg"
    private val truncated = "secret\uF7E9.jpg"
    private val recipe = EditRecipe(listOf(RotateOperation(1))).toJson()

    private fun File.raw(): Path {
        val path = LinuxFileSystemProvider.fileSystem.getPath(nameOfDisk(this.path))
        if (name == surrogate) {
            // Model a platform that exposes the lone surrogate as text as well as the original bytes.
            ByteString::class.java.getDeclaredField("stringCache").apply { isAccessible = true }
                .set(path.toByteString(), "$parent/secret\uD83D.jpg")
        }
        return path
    }

    private fun vaultRejectsBeforeCopy(name: String) {
        val ok = file("first.jpg", parent = storage)
        val picture = file(name, "picture", storage)
        val edit = file("$name.ordo-edit.json", recipe, storage)
        val backup = file("$name.ordo-edit.json.bak", "backup", storage)
        val path = picture.raw()
        val message = MoveToVaultJob(listOf(ok.linux, path, edit.raw(), backup.raw())).runJob()
        assertTrue(ok.isFile && picture.isFile && edit.isFile && backup.isFile)
        assertTrue(Vault.store.entries().isEmpty())
        assertEquals("Nothing moved to the vault. A file has a damaged character in its name. Rename it first.", message)
        assertThrows(InvalidFileNameException::class.java) { Trash.moveToTrashEntry(path) }
        assertTrue(Trash.entries().isEmpty())
    }

    @Test fun vaultRejectsSurrogate() = vaultRejectsBeforeCopy(surrogate)
    @Test fun vaultRejectsBadBytes() = vaultRejectsBeforeCopy(truncated)

    private fun deleteByBytes(name: String) {
        val trash = Trash.filesDir(storage.path)
        val orphan = file(name, "orphan", trash)
        val raw = orphan.raw()
        val neighbour = file(raw.fileName.toString(), "other", storage)
        val edit = file(neighbour.name + ".ordo-edit.json", recipe, storage)
        // java.io can only list the lossy spelling. The provider still sees the bytes.
        every { Trash.filesDir(storage.path) } returns object : File(trash.path) {
            override fun listFiles() = arrayOf(File(raw.toString()))
        }
        val selected = Trash.orphans()
        assertEquals(listOf(raw), selected)
        DeleteFileJob(selected, permanently = true).runJobOk()
        assertFalse(orphan.exists())
        val picture = file(name, "picture", storage)
        DeleteFileJob(listOf(picture.raw()), permanently = true).runJobOk()
        assertFalse(picture.exists())
        assertEquals("other", neighbour.readText())
        assertEquals(recipe, edit.readText())
    }

    @Test fun deleteSurrogate() = deleteByBytes(surrogate)
    @Test fun deleteBadBytes() = deleteByBytes(truncated)

    @Test
    fun aDamagedInfoNameNeverHidesAnOrphanWithALiteralReplacementCharacter() {
        val directory = Trash.infoDir(storage.path)
        val info = file("a\uF7E9.info", "bad", directory)
        val orphan = file("a\uFFFD", "real", Trash.filesDir(storage.path))
        // A text-only listing appears to have a record for the orphan. The bytes do not match.
        every { Trash.infoDir(storage.path) } returns object : File(directory.path) {
            override fun listFiles() = arrayOf(File(info.raw().toString()))
        }
        assertEquals(listOf(orphan.linux), Trash.orphans())
    }

    @Test
    fun expiryUsesTheExactBytesOfBothPayloadAndRecord() {
        Settings.TRASH_RETENTION_DAYS.putValue("30")
        val trash = Trash.filesDir(storage.path)
        val then = 1_750_000_000_000L
        val expired = file("$then-$truncated", "old", trash)
        val held = file("$then-$surrogate", "held", trash)
        file(held.name + ".info", "invalid record", Trash.infoDir(storage.path))
        Trash.purgeExpired(then + 31L * 86_400_000)
        assertFalse(expired.exists())
        assertEquals("held", held.readText())
        assertEquals(listOf(held.raw()), Trash.orphans())
    }

    @Test
    fun deletingByBytesNeverTellsMediaStoreToRemoveTheOtherFile() {
        val scanned = mutableListOf<File>()
        mockkObject(MediaScanner)
        try {
            every { MediaScanner.scan(any(), any()) } answers { scanned += firstArg<File>() }
            val raw = file(truncated, "original", storage).raw()
            val other = file(raw.fileName.toString(), "other", storage)
            DeleteFileJob(listOf(raw), permanently = true).runJobOk()
            assertTrue(scanned.isEmpty())
            assertNull(FolderColors.key(raw))
            DeleteFileJob(listOf(other.linux), permanently = true).runJobOk()
            assertEquals(listOf(other), scanned)
        } finally {
            unmockkObject(MediaScanner)
        }
    }

    private fun purgeFolder(name: String) {
        val folder = dir("expired", storage)
        val picture = file(name, "picture", folder)
        val edit = file("$name.ordo-edit.json", recipe, folder)
        val outside = dir("outside", storage)
        val keep = file("keep", "outside", outside)
        java.nio.file.Files.createSymbolicLink(File(folder, "link-$name").toPath(), outside.toPath())
        assertTrue(folder.linux.deleteTree())
        assertFalse(picture.exists() || edit.exists())
        assertFalse(folder.exists())
        assertEquals("outside", keep.readText())
    }

    @Test fun purgeSurrogate() = purgeFolder(surrogate)
    @Test fun purgeBadBytes() = purgeFolder(truncated)

    private fun renameByBytes(name: String) {
        val picture = file(name, "picture", storage)
        val raw = picture.raw()
        val own = file("$name.ordo-edit.json", recipe, storage)
        val backup = file("$name.ordo-edit.json.bak", "backup", storage)
        val other = file(raw.fileName.toString(), "other", storage)
        val foreignEdit = file(other.name + ".ordo-edit.json", "other edit", storage)
        val stale = file("fixed.jpg.ordo-edit.json", "old edit", storage)
        RenameFileJob(raw, "fixed.jpg").runJobOk()
        assertFalse(picture.exists())
        assertEquals("picture", File(storage, "fixed.jpg").readText())
        assertEquals("other", other.readText())
        assertEquals("other edit", foreignEdit.readText())
        // As with every rename, a stranded edit at the new name must not become this picture's edit.
        assertEquals("old edit", File(stale.path + ".bak.1").readText())
        assertEquals(recipe, stale.readText())
        assertEquals("backup", File(stale.path + ".bak").readText())
        assertFalse(own.exists() || backup.exists())
        MoveToVaultJob(listOf(File(storage, "fixed.jpg").linux)).runJobOk()
        assertFalse(stale.exists() || File(stale.path + ".bak").exists())
        assertEquals(recipe, Vault.store.kept(Vault.store.entries().single())["edit"])
        assertEquals("other edit", foreignEdit.readText())
    }

    @Test fun renameSurrogate() = renameByBytes(surrogate)
    @Test fun renameBadBytes() = renameByBytes(truncated)

    @Test
    fun anUnreadableSidecarDoesNotBlockTheRepairAndIsReported() {
        val picture = file(truncated, "picture", storage)
        val edit = file("$truncated.ordo-edit.json", recipe, storage)
        val stat = "lstat ${edit.raw()}"
        SyscallLog.before = { if (it == stat) throw IOException("Cannot inspect edit") }
        val message = try {
            RenameFileJob(picture.raw(), "fixed.jpg").runJob()
        } finally {
            SyscallLog.before = {}
        }
        assertEquals(application.getString(R.string.image_unit_incomplete), message)
        assertEquals("picture", File(storage, "fixed.jpg").readText())
        assertEquals(recipe, edit.readText())
    }

    @Test
    fun aDamagedParentCanAlsoBeRenamed() {
        val folder = dir(surrogate, storage)
        file("p.jpg", "photo", folder)
        val raw = folder.raw()
        InPlaceWriteJournal.withReservation(raw.resolve("p.jpg")) {
            assertThrows(FileInUseException::class.java) { ImageFileUnits.checkFolder(raw) }
            ImageFileUnits.checkFolder(File(raw.toString()).linux)
        }
        RenameFileJob(folder.raw(), "fixed").runJobOk()
        assertEquals("photo", File(storage, "fixed/p.jpg").readText())
    }

    @Test
    fun rawRenameNeverOverwritesAnExistingPictureOrItsRecipe() {
        val raw = file(truncated, "first", storage)
        val own = file("$truncated.ordo-edit.json", recipe, storage)
        val other = file("busy.jpg", "second", storage)
        val edit = file("busy.jpg.ordo-edit.json", "other edit", storage)
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
        RenameFileJob(raw.raw(), other.name).runJob(prompts)
        assertEquals(1, prompts.errors.size)
        assertEquals("first", raw.readText())
        assertEquals(recipe, own.readText())
        assertEquals("second", other.readText())
        assertEquals("other edit", edit.readText())
    }

    private fun privateFailure(name: String) {
        val secret = File(storage, name).raw().toString()
        for (error in listOf(InvalidPathException(secret, "bad"), SocketTimeoutException(secret),
            IOException(secret, IllegalStateException(secret)))) {
            val job = object : FileJob() {
                override val namesVaultFiles = true
                override fun run(): Unit = throw error
            }
            val stderr = ByteArrayOutputStream()
            val old = System.err
            ShadowLog.reset()
            ShadowToast.reset()
            val message = try {
                System.setErr(PrintStream(stderr))
                job.runJob()
            } finally {
                System.setErr(old)
            }
            assertFalse(stderr.toString().contains("secret"))
            assertTrue(ShadowLog.getLogs().none {
                "secret" in it.msg.orEmpty() || "secret" in it.throwable?.stackTraceToString().orEmpty()
            })
            assertEquals(application.getString(error.userMessageRes() ?: R.string.file_job_reason_unknown), message)
        }
    }

    @Test fun vaultFailureHidesSurrogate() = privateFailure(surrogate)
    @Test fun vaultFailureHidesBadBytes() = privateFailure(truncated)

    private fun restoreFailure(name: String, refuseCleanup: Boolean = false) {
        val target = File(storage, "restored.jpg")
        val part = File(storage, ".restored.jpg.ordo-part")
        val entry = Vault.store.add(target.path, "private pixels".byteInputStream())
        var failed = false
        SyscallLog.before = { call ->
            if (call.startsWith("rename $part ->")) {
                assertEquals("private pixels", part.readText())
                failed = true
                throw InvalidPathException(File(storage, name).raw().toString(), "bad")
            }
            if (refuseCleanup && call == "remove $part") throw IllegalStateException("card unavailable")
        }
        RestoreVaultJob(listOf(entry)).runJob()
        SyscallLog.before = {}
        assertTrue(failed)
        assertFalse(target.exists())
        assertEquals(entry.id, Vault.store.entries().single().id)
        val journal = File(application.noBackupFilesDir, "part-files")
        if (refuseCleanup) {
            assertTrue(journal.readText().contains(part.path))
            assertTrue(part.setLastModified(1L))
            val stderr = ByteArrayOutputStream()
            val old = System.err
            SyscallLog.before = { if (it == "remove $part") throw IllegalStateException(part.path) }
            try {
                System.setErr(PrintStream(stderr))
                cleanUpLeftOverPartFiles()
            } finally {
                System.setErr(old)
                SyscallLog.before = {}
            }
            assertFalse(stderr.toString().contains(part.name))
            assertTrue(journal.readText().contains(part.path))
            cleanUpLeftOverPartFiles()
        }
        assertFalse(part.exists())
        assertFalse(journal.readText().contains(part.path))
    }

    @Test fun removePlaintextOnSurrogate() = restoreFailure(surrogate)
    @Test fun removePlaintextOnBadBytes() = restoreFailure(truncated)
    @Test fun failedCleanupKeepsTheRecord() = restoreFailure(truncated, refuseCleanup = true)

    @Test
    fun noPlaintextWithoutACleanupRecord() {
        val target = File(storage, "private.jpg")
        val entry = Vault.store.add(target.path, "private pixels".byteInputStream())
        val blocked = File(application.noBackupFilesDir, "part-files.new")
        assertTrue(blocked.mkdir())
        try {
            val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
            RestoreVaultJob(listOf(entry)).runJobOk(prompts)
            assertEquals(1, prompts.errors.size)
            assertEquals(entry.id, Vault.store.entries().single().id)
            assertTrue(storage.list()!!.isEmpty())
            assertFalse(SyscallLog.calls.any { it.startsWith("open ") && ".ordo-part" in it })
        } finally {
            blocked.delete()
        }
    }

    private fun showOriginal(name: String) {
        val raw = file(name, "original", storage).raw()
        val other = file(raw.fileName.toString(), "other", storage)
        file(other.name + ".ordo-edit.json", recipe, storage)
        assertTrue(readRecipeThumbnail(other.linux)?.isEdited == true)
        assertNull(readRecipeThumbnail(raw))
        assertEquals("original", raw.newInputStream().bufferedReader().use { it.readText() })
    }

    @Test fun viewSurrogate() = showOriginal(surrogate)
    @Test fun viewBadBytes() = showOriginal(truncated)

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun viewerUsesTheOriginalEvenWhenTheDecodedNameHasAnEdit() {
        NightModeHelper.initialize(application)
        initializeCoil()
        Coil.setImageLoader(Coil.imageLoader(application).newBuilder().allowHardware(false).build())
        try {
            for (name in listOf(surrogate, truncated)) {
                val picture = file(name, parent = storage)
                val raw = picture.raw()
                val other = file(raw.fileName.toString(), parent = storage)
                file(other.name + ".ordo-edit.json", recipe, storage)
                val pixels = java.util.Base64.getDecoder().decode(
                    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNkYAAAAAYAAjCB0C8AAAAASUVORK5CYII="
                )
                picture.writeBytes(pixels)
                // Only the raw file is decodable. Reading the neighbour cannot pass this assertion.
                other.writeText("not an image")
                val intent = Intent(application, ImageViewerActivity::class.java)
                ImageViewerActivity.putExtras(intent, listOf(raw), 0)
                val viewer = Robolectric.buildActivity(ImageViewerActivity::class.java, intent).setup()
                try {
                    val screen = viewer.get()
                    idleMainUntil {
                        screen.findViewById<ImageView>(R.id.image)?.let { it.isShown && it.drawable != null } == true
                    }
                    assertFalse(screen.findViewById<View>(R.id.editButton).isShown)
                    assertFalse(screen.findViewById<View>(R.id.editedChip).isShown)
                } finally {
                    viewer.pause().stop().destroy()
                }
            }
        } finally {
            Coil.setImageLoader(ImageLoader(application))
        }
    }

    @Test
    fun replacementCharacterAndEmojiAreRegularNames() {
        val picture = file("real\uFFFD😀.jpg", "photo", storage)
        val edit = file(picture.name + ".ordo-edit.json", recipe, storage)
        assertTrue(readRecipeThumbnail(picture.linux)?.isEdited == true)
        MoveToVaultJob(listOf(picture.linux, edit.linux)).runJobOk()
        assertFalse(edit.exists() || picture.exists())
        RestoreVaultJob(Vault.store.entries()).runJobOk()
        assertEquals("photo", picture.readText())
        assertEquals(recipe, edit.readText())
        val renamed = File(storage, "new\uFFFD.jpg")
        RenameFileJob(picture.linux, renamed.name).runJobOk()
        assertEquals(recipe, File(renamed.path + ".ordo-edit.json").readText())
        DeleteFileJob(listOf(renamed.linux), permanently = true).runJobOk()
        assertTrue(storage.list()!!.isEmpty())
    }

    @Test
    fun textOnlyLookupsNeverProbeAChangedSpelling() {
        for (name in listOf("a\uD83D.jpg", "\uDE00/p.jpg", "a\u0000.jpg")) {
            val picture = object : File(storage, name) { override fun isFile() = true }
            val source = object : File(storage.path) { override fun listFiles() = arrayOf<File>(picture) }
            val edit = File(picture.path + ".ordo-edit.json")
            assertTrue(CommandFiles.collect(CommandPlan("delete", "Download"), source).isEmpty())
            assertTrue(ImageFileUnits.hasEdit(picture))
            assertEquals(listOf(picture, edit), ImageFileUnits.withoutCompanionFiles(listOf(picture, edit)))
            val row = GalleryFolderIndex(true).row(picture.path)
            assertTrue(row.filePath == null && !row.missing && row.recipe == null)
            assertThrows(InvalidFileNameException::class.java) { ImageFileUnits.deleteLocal(picture) }
            assertThrows(InvalidFileNameException::class.java) {
                ImageFileUnits.transferLocal(picture, File(storage, "ok.jpg"), true) { error("must not move") }
            }
            assertThrows(InvalidFileNameException::class.java) {
                Trash.restoreTarget(picture.path) { error("must not probe") }
            }
            assertFalse(Trash.isValidOriginalPath(picture.path, storage.path))
        }
    }
}

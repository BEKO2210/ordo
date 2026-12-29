/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.net.Uri
import android.provider.DocumentsContract
import android.os.Environment
import android.os.Looper
import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import android.system.StructStatVfs
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import java8.nio.file.Paths
import kotlin.random.Random
import me.zhanghai.android.files.R
import me.zhanghai.android.files.backup.BACKUP_VAULT_FOLDER
import me.zhanghai.android.files.backup.BACKUP_VAULT_INDEX
import me.zhanghai.android.files.backup.parseVaultIndex
import me.zhanghai.android.files.backup.BackupStatus
import me.zhanghai.android.files.backup.BackupStatusLiveData
import me.zhanghai.android.files.compat.NioUtilsCompat
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ExposureOperation
import me.zhanghai.android.files.vault.Vault
import me.zhanghai.android.files.vault.clearVault
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * Issue #447: backup restore and vault backup must not lose or overwrite user data.
 * Complements [ArchiveBackupRestoreTest] with explicit safety cases.
 */
@Config(
    shadows = [ShadowZipReadArchive::class, ShadowZipArchiveWriter::class],
    instrumentedPackages = [ARCHIVER_PACKAGE]
)
class BackupRestoreSafetyTest : FileJobTestBase() {
    private lateinit var storage: File

    @Before
    fun setUp() {
        mockkStatic(Paths::class)
        every { Paths.get(any<String>(), *anyVararg<String>()) } answers { fs.getPath(firstArg()) }
        mockkObject(NioUtilsCompat)
        every { NioUtilsCompat.newFileChannel(any(), any(), any()) } answers {
            val fd = secondArg<java.io.FileDescriptor>()
            if (thirdArg<Int>() and OsConstants.O_ACCMODE == OsConstants.O_RDONLY) {
                FileInputStream(fd).channel
            } else {
                FileOutputStream(fd).channel
            }
        }
        mockkStatic(Os::class)
        every { Os.fstat(any()) } answers {
            StructStat(0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 4096, 0)
        }
        every { Os.fstatvfs(any()) } answers {
            StructStatVfs(4096, 4096, 2_000_000, 1_000_000, 1_000_000, 0, 0, 0, 0, 0, 255)
        }
        every { Os.ftruncate(any(), any()) } just Runs
        every { Os.fsync(any()) } just Runs
        every { Os.readlink(any()) } answers { File(folder.root, "backup.zip").path }
        @Suppress("DEPRECATION")
        storage = Environment.getExternalStorageDirectory().apply { mkdirs() }
        BackupStatusLiveData.value = BackupStatus.Idle
        clearVault()
    }

    @After
    fun tearDown() {
        unmockkStatic(Paths::class)
        unmockkStatic(Os::class)
        unmockkObject(NioUtilsCompat)
        ShadowZipReadArchive.clearRestoreReadGates()
        BackupStatusLiveData.value = BackupStatus.Idle
        storage.listFiles()?.forEach { it.deleteRecursively() }
        clearVault()
    }

    private fun status(): BackupStatus {
        shadowOf(Looper.getMainLooper()).idle()
        return BackupStatusLiveData.value!!
    }

    private fun ordoBackupZip(vararg entries: Pair<String, ByteArray?>, comments: Map<String, String> = emptyMap()): Uri {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("$BACKUP_VAULT_FOLDER/").apply { comment = comments["$BACKUP_VAULT_FOLDER/"] })
            zip.closeEntry()
            for ((name, content) in entries) {
                zip.putNextEntry(ZipEntry(name).apply { comment = comments[name] })
                content?.let { zip.write(it) }
                zip.closeEntry()
            }
        }
        return Uri.fromFile(File(folder.root, "backup.zip").apply { writeBytes(bytes.toByteArray()) })
    }

    private fun check(source: Uri, password: String? = null): BackupStatus {
        val job = RestorePreviewJob(source, password)
        BackupStatusLiveData.value = BackupStatus.RestoreChecking(job.id, source)
        job.runJobOk()
        return status()
    }

    private fun restore(
        source: Uri,
        password: String?,
        fileCount: Int,
        size: Long,
        vaultFileCount: Int = 0
    ): BackupStatus {
        val job = RestoreBackupJob(source, password, fileCount, size, vaultFileCount)
        ShadowToast.reset()
        BackupStatusLiveData.value = BackupStatus.RestoreRunning(job.id, 0, null)
        job.runJobOk()
        return status()
    }

    private fun restorePartialFiles(): List<File> =
        storage.walkTopDown().filter { it.isFile && ".part" in it.name && it.name.contains("ordo-restore") }.toList()

    @Test
    fun wrongPasswordOnCheckWritesNothingToSharedStorage() {
        file("Keep/me.bin", byteArrayOf(9, 8, 7), storage)
        val source = ordoBackupZip(
            "Docs/a.txt" to "a".toByteArray(),
            comments = mapOf("Docs/a.txt" to "encrypted")
        )

        val failed = check(source, "wrong") as BackupStatus.RestoreFailed

        assertTrue(failed.passwordRequired)
        assertEquals(string(R.string.restore_error_wrong_password), failed.message)
        assertArrayEquals(byteArrayOf(9, 8, 7), File(storage, "Keep/me.bin").readBytes())
        assertFalse(File(storage, "Docs/a.txt").exists())
    }

    @Test
    fun aFileOfTheSameSizeWithOtherContentIsRestoredBesideTheExistingOne() {
        file("Docs/a.txt", "wert=99".toByteArray(), storage)
        val source = ordoBackupZip("Docs/a.txt" to "wert=10".toByteArray())

        val done = restore(source, null, 1, 7) as BackupStatus.RestoreDone

        assertEquals(listOf(1, 0, 0), listOf(done.restored, done.skipped, done.failed))
        assertEquals("wert=99", File(storage, "Docs/a.txt").readText())
        assertEquals("wert=10", File(storage, "Docs/a (restored).txt").readText())
        assertEquals(emptyList<File>(), restorePartialFiles())
    }

    @Test
    fun restoringTheSameBackupTwiceAddsNoSecondCopy() {
        file("Docs/a.txt", "wert=99".toByteArray(), storage)
        val source = ordoBackupZip("Docs/a.txt" to "wert=10".toByteArray(), "Docs/b.txt" to "b".toByteArray())
        restore(source, null, 2, 8)
        ShadowToast.reset() // "Restore finished" of the first run

        val again = restore(source, null, 2, 8) as BackupStatus.RestoreDone

        assertEquals(listOf(0, 2, 0), listOf(again.restored, again.skipped, again.failed))
        assertEquals(setOf("a.txt", "a (restored).txt", "b.txt"), File(storage, "Docs").list()!!.toSet())
    }

    @Test
    fun wrongPasswordOnRestoreWritesNothingToSharedStorage() {
        file("Keep/me.bin", byteArrayOf(1, 2), storage)
        val content = "hello".toByteArray()
        val source = ordoBackupZip(
            "Docs/a.txt" to content,
            comments = mapOf("Docs/a.txt" to "encrypted")
        )

        val failed = restore(source, "wrong", 1, content.size.toLong()) as BackupStatus.RestoreFailed

        assertTrue(failed.passwordRequired)
        assertEquals(string(R.string.restore_error_wrong_password), failed.message)
        assertArrayEquals(byteArrayOf(1, 2), File(storage, "Keep/me.bin").readBytes())
        assertFalse(File(storage, "Docs/a.txt").exists())
    }

    @Test
    fun truncatedZipFailsWithNoFilesUsingFinalNames() {
        val full = zipBytes("$BACKUP_VAULT_FOLDER/" to null, "DCIM/a.jpg" to "aaa")
        val source = Uri.fromFile(File(folder.root, "cut.zip").apply { writeBytes(full.copyOf(full.size / 2)) })

        val failed = restore(source, null, 1, 3) as BackupStatus.RestoreFailed

        assertEquals(string(R.string.restore_error_corrupt_archive), failed.message)
        assertFalse(File(storage, "DCIM/a.jpg").exists())
        assertTrue(restorePartialFiles().isEmpty())
    }

    @Test
    fun corruptEntryAfterACompleteOneLeavesTheFirstIntactAndNoPartialFinalName() {
        val first = "first".toByteArray()
        val second = "second".toByteArray()
        val source = ordoBackupZip(
            "DCIM/one.jpg" to first,
            "Docs/two.txt" to second,
            comments = mapOf("Docs/two.txt" to "size=99")
        )

        val failed = restore(source, null, 2, (first.size + 99).toLong()) as BackupStatus.RestoreFailed

        assertEquals(string(R.string.restore_error_corrupt_archive), failed.message)
        assertArrayEquals(first, File(storage, "DCIM/one.jpg").readBytes())
        assertFalse(File(storage, "Docs/two.txt").exists())
        assertTrue(restorePartialFiles().isEmpty())
    }

    @Test
    fun zipSlipPathsAreRejectedOnCheckAndRestore() {
        val unsafe = string(R.string.restore_error_unsafe_archive)
        val entries = listOf(
            "../evil.txt",
            "/absolute/evil.txt",
            "C:/Windows/evil.txt",
            "DCIM/../../outside.txt",
            "link",
        )
        for (name in entries.subList(0, 4)) {
            assertEquals(unsafe, (check(ordoBackupZip(name to "x".toByteArray())) as BackupStatus.RestoreFailed).message)
        }
        assertEquals(
            unsafe,
            (check(
                ordoBackupZip("link" to "x".toByteArray(), comments = mapOf("link" to "symlink"))
            ) as BackupStatus.RestoreFailed).message
        )
        assertEquals(
            unsafe,
            (restore(ordoBackupZip("../evil.txt" to "x".toByteArray()), null, 1, 1) as BackupStatus.RestoreFailed).message
        )
        assertFalse(File(storage.parentFile, "evil.txt").exists())
        assertFalse(File(storage, "outside.txt").exists())
    }

    @Test
    fun existingFileStaysByteIdenticalAndConflictUsesRestoredSuffix() {
        val existing = Random(3).nextBytes(12_345)
        // Restore skips same-content files; other content forces the "(restored)" conflict path.
        val fromBackup = Random(4).nextBytes(12_346)
        File(storage, "Photos/pic.bin").apply {
            parentFile!!.mkdirs()
            writeBytes(existing)
        }
        val source = ordoBackupZip("Photos/pic.bin" to fromBackup)

        val done = restore(source, null, 1, fromBackup.size.toLong()) as BackupStatus.RestoreDone

        assertEquals(listOf(1, 0, 0), listOf(done.restored, done.skipped, done.failed))
        assertArrayEquals(existing, File(storage, "Photos/pic.bin").readBytes())
        assertArrayEquals(fromBackup, File(storage, "Photos/pic (restored).bin").readBytes())
    }

    @Test
    fun restoredPictureEditsFollowTheConflictNameAndNeverAttachToTheExistingPicture() {
        val existing = file("Photos/p.jpg", "existing", storage)
        val source = ordoBackupZip(
            "Photos/p.jpg" to "backup".toByteArray(),
            "Photos/p.jpg.ordo-edit.json" to "edit".toByteArray(),
            "Photos/p.jpg.ordo-edit.json.bak" to "older".toByteArray()
        )

        val done = restore(source, null, 3, 15) as BackupStatus.RestoreDone

        assertEquals(listOf(3, 0, 0), listOf(done.restored, done.skipped, done.failed))
        assertEquals("existing", existing.readText())
        assertFalse(File(storage, "Photos/p.jpg.ordo-edit.json").exists())
        assertFalse(File(storage, "Photos/p.jpg.ordo-edit.json.bak").exists())
        assertEquals("backup", File(storage, "Photos/p (restored).jpg").readText())
        assertEquals("edit", File(storage, "Photos/p (restored).jpg.ordo-edit.json").readText())
        assertEquals("older", File(storage, "Photos/p (restored).jpg.ordo-edit.json.bak").readText())
    }

    @Test
    fun anEditReadBeforeItsPictureFollowsItsRestoredNameWithoutAttachingToAnotherPicture() {
        val existing = file("Photos/p.jpg", "existing", storage)
        val source = ordoBackupZip(
            "Photos/p.jpg.ordo-edit.json" to "edit".toByteArray(),
            "Photos/p.jpg" to "backup".toByteArray()
        )

        val done = restore(source, null, 2, 10) as BackupStatus.RestoreDone

        assertEquals(listOf(2, 0, 0), listOf(done.restored, done.skipped, done.failed))
        assertEquals("existing", existing.readText())
        assertFalse(File(storage, "Photos/p.jpg.ordo-edit.json").exists())
        assertEquals("backup", File(storage, "Photos/p (restored).jpg").readText())
        assertEquals("edit", File(storage, "Photos/p (restored).jpg.ordo-edit.json").readText())
        assertTrue(restorePartialFiles().isEmpty())
    }

    @Test
    fun editsBeforeTheirPictureRestoreOnAnEmptyDeviceInAnyOrder() {
        val source = ordoBackupZip(
            "Photos/p.jpg.ordo-edit.json.bak" to "older".toByteArray(),
            "Docs/note.txt" to "note".toByteArray(),
            "Photos/p.jpg.ordo-edit.json" to "edit".toByteArray(),
            "Photos/p.jpg" to "backup".toByteArray()
        )

        val done = restore(source, null, 4, 19) as BackupStatus.RestoreDone

        assertEquals(listOf(4, 0, 0), listOf(done.restored, done.skipped, done.failed))
        assertEquals("edit", File(storage, "Photos/p.jpg.ordo-edit.json").readText())
        assertEquals("older", File(storage, "Photos/p.jpg.ordo-edit.json.bak").readText())
        val again = restore(source, null, 4, 19) as BackupStatus.RestoreDone
        assertEquals(listOf(0, 4, 0), listOf(again.restored, again.skipped, again.failed))
        assertFalse(RuntimeEnvironment.getApplication().cacheDir.listFiles()!!.any { it.name.startsWith(".ordo-part-") })
    }

    @Test
    fun aCorruptDeferredEditLeavesNoRecipeOrTemporaryFile() {
        val source = ordoBackupZip(
            "Photos/p.jpg.ordo-edit.json" to "edit".toByteArray(),
            "Photos/p.jpg" to "picture".toByteArray(),
            comments = mapOf("Photos/p.jpg.ordo-edit.json" to "size=99")
        )

        val failed = restore(source, null, 2, 106) as BackupStatus.RestoreFailed

        assertEquals(string(R.string.restore_error_corrupt_archive), failed.message)
        assertFalse(File(storage, "Photos/p.jpg.ordo-edit.json").exists())
        assertFalse(File(storage, "Photos/p.jpg").exists())
        assertFalse(RuntimeEnvironment.getApplication().cacheDir.listFiles()!!.any { it.name.startsWith(".ordo-part-") })
    }

    @Test
    fun anEditWithoutItsPictureIsKeptWithoutAttachingToAnExistingPicture() {
        val picture = file("Photos/p.jpg", "existing", storage)
        val source = ordoBackupZip("Photos/p.jpg.ordo-edit.json" to "edit".toByteArray())

        val done = restore(source, null, 1, 4) as BackupStatus.RestoreDone

        assertEquals(listOf(1, 0, 0), listOf(done.restored, done.skipped, done.failed))
        assertEquals("existing", picture.readText())
        assertFalse(File(storage, "Photos/p.jpg.ordo-edit.json").exists())
        assertEquals("edit", File(storage, "Photos/p.jpg.ordo-edit (restored).json").readText())
    }

    @Test
    fun anExistingOrphanEditIsSetAsideDuringRestore() {
        val orphan = file("Photos/p.jpg.ordo-edit.json.bak", "other edit", storage)
        val source = ordoBackupZip("Photos/p.jpg" to "picture".toByteArray())

        val done = restore(source, null, 1, 7) as BackupStatus.RestoreDone

        assertEquals(1, done.restored)
        assertEquals("other edit", File(orphan.path + ".1").readText())
        assertFalse(orphan.exists())
        assertEquals("picture", File(storage, "Photos/p.jpg").readText())
        assertFalse(File(storage, "Photos/p (restored).jpg").exists())
    }

    @Test
    fun aLateRecipeInAnOlderBackupFindsTheSamePictureOnBothRestores() {
        val picture = file("Photos/p.jpg", "picture", storage)
        val source = ordoBackupZip(
            "Photos/p.jpg" to picture.readBytes(), "Photos/q.txt" to "q".toByteArray(),
            "Photos/p.jpg.ordo-edit.json" to "edit".toByteArray(),
            "Photos/p.jpg.ordo-edit.json.bak" to "old".toByteArray()
        )
        repeat(2) { pass ->
            val done = restore(source, null, 4, 15) as BackupStatus.RestoreDone
            assertEquals(if (pass == 0) 3 else 0, done.restored)
            assertEquals(if (pass == 0) 1 else 4, done.skipped)
            assertEquals(0, done.failed)
            assertEquals("edit", File(picture.path + EditRecipeStore.SUFFIX).readText())
            assertEquals("old", File(picture.path + EditRecipeStore.SUFFIX + ".bak").readText())
            assertEquals(4, picture.parentFile!!.list()!!.size)
        }
    }

    @Test
    fun matchingPictureBytesNeedOnlyOneReadOfTheBackupEvenWithTwoDifferentEdits() {
        val bytes = Random(417).nextBytes(512 * 1024)
        val picture = file("Photos/twin.jpg", "", storage).apply { writeBytes(bytes) }
        val suffix = EditRecipeStore.SUFFIX
        val old = File(picture.path + suffix).apply { writeText("old") }
        val source = ordoBackupZip(
            "Photos/twin.jpg" to bytes, "Photos/twin.jpg$suffix" to "new".toByteArray(),
            "Photos/twin.jpg$suffix.bak" to "backup".toByteArray(), "Photos/after.txt" to "end".toByteArray()
        )
        repeat(2) { pass ->
            ShadowZipReadArchive.bytesRead = 0L
            val result = restore(source, null, 4, bytes.size + 12L) as BackupStatus.RestoreDone
            assertEquals(File(folder.root, "backup.zip").length(), ShadowZipReadArchive.bytesRead)
            assertEquals(0, result.failed)
            assertEquals(if (pass == 0) 4 else 0, result.restored)
            assertEquals(if (pass == 0) 0 else 4, result.skipped)
            assertEquals("old", old.readText())
            val restored = File(storage, "Photos/twin (restored).jpg")
            assertArrayEquals(bytes, restored.readBytes())
            assertEquals("new", File(restored.path + suffix).readText())
            assertEquals("backup", File(restored.path + suffix + ".bak").readText())
            assertEquals("end", File(storage, "Photos/after.txt").readText())
            assertTrue(restorePartialFiles().isEmpty())
        }
    }

    @Test(timeout = 60_000)
    fun cancelMidRestoreKeepsFinishedFilesAndDropsPartialWrites() {
        val big = ByteArray(400_000) { (it and 0xFF).toByte() }
        val source = ordoBackupZip(
            "DCIM/finished.jpg" to "done".toByteArray(),
            "Docs/late.bin" to big
        )
        val job = RestoreBackupJob(source, null, 2, "done".length + big.size.toLong(), 0)
        BackupStatusLiveData.value = BackupStatus.RestoreRunning(job.id, 0, null)
        val releaseBlocked = CountDownLatch(1)
        ShadowZipReadArchive.blockReadsForEntry = "Docs/late.bin"
        ShadowZipReadArchive.enteredBlockedEntry = CountDownLatch(1)
        ShadowZipReadArchive.releaseBlockedEntry = releaseBlocked
        val doneLatch = CountDownLatch(1)
        val thread = Thread {
            try {
                job.runJobOk()
            } finally {
                doneLatch.countDown()
            }
        }
        thread.start()
        try {
            assertTrue(
                "second entry read should start before cancel",
                ShadowZipReadArchive.enteredBlockedEntry!!.await(5, TimeUnit.SECONDS)
            )
            thread.interrupt()
            assertTrue(doneLatch.await(10, TimeUnit.SECONDS))
        } finally {
            releaseBlocked.countDown()
        }

        val failed = status() as BackupStatus.RestoreFailed
        assertEquals(string(R.string.restore_error_cancelled), failed.message)
        assertEquals("done", File(storage, "DCIM/finished.jpg").readText())
        assertFalse(File(storage, "Docs/late.bin").exists())
        assertTrue(restorePartialFiles().isEmpty())
    }

    @Test
    fun vaultBackupExportThenMoveBackIntoVaultIsByteIdentical() {
        val bytes = Random(5).nextBytes(25_000)
        val original = File(storage, "DCIM/secret.bin")
        original.parentFile!!.mkdirs()
        original.writeBytes(bytes)
        Vault.store.add(original.path, bytes.inputStream())
        original.delete()

        val target = File(folder.root, "vault-export.zip").apply { writeBytes(ByteArray(0)) }
        every { Os.readlink(any()) } returns target.path
        val backupJob = BackupJob(
            listOf(File(storage, "DCIM").path()), includeVault = true, Uri.fromFile(target), "long password"
        )
        BackupStatusLiveData.value = BackupStatus.Running(backupJob.id, -1, null)
        backupJob.runJobOk()
        assertTrue(status() is BackupStatus.Done)

        val exported = ZipFile(target).use { zip ->
            // The entry name is a number; the index leads from the original path back to it.
            val index = zip.getInputStream(zip.getEntry(BACKUP_VAULT_INDEX)).use { it.readBytes().decodeToString() }
            val vaultEntry = parseVaultIndex(index).entries.single { it.value == "DCIM/secret.bin" }.key
            assertEquals("$BACKUP_VAULT_FOLDER/1", vaultEntry)
            zip.getInputStream(zip.getEntry(vaultEntry)).use { it.readBytes() }
        }
        assertArrayEquals(bytes, exported)

        val reimport = File(storage, "Import/secret.bin").apply {
            parentFile!!.mkdirs()
            writeBytes(exported)
        }
        ShadowToast.reset()
        MoveToVaultJob(listOf(reimport.path())).runJobOk()

        // The backup leaves the original vault entry; the re-import adds a second one with the same bytes.
        val entries = Vault.store.entries()
        assertEquals(2, entries.size)
        entries.forEach { assertArrayEquals(bytes, Vault.store.open(it).use { stream -> stream.readBytes() }) }
        assertFalse(reimport.exists())
    }

    @Test
    fun filesThatGrowAfterTheScanAreBackedUpWholeAlongsideOtherPictures() {
        val picture = file("DCIM/a.jpg", "whole picture", storage)
        val note = file("DCIM/note.txt", "short", storage)
        val target = file("growing.zip", "")
        fs.beforeRead = { path ->
            if (path == note.path()) note.appendText(" and longer")
        }
        every { Os.readlink(any()) } returns target.path
        val job = BackupJob(listOf(picture.parentFile!!.path()), false, Uri.fromFile(target), null)
        BackupStatusLiveData.value = BackupStatus.Running(job.id, -1, null)

        job.runJobOk()

        val done = status() as BackupStatus.Done
        assertEquals(2, done.fileCount)
        assertTrue(done.skipped.isEmpty())
        ZipFile(target).use { zip ->
            assertEquals("short and longer", zip.getInputStream(zip.getEntry("DCIM/note.txt")).reader().readText())
            assertEquals("whole picture", zip.getInputStream(zip.getEntry("DCIM/a.jpg")).reader().readText())
        }
        assertEquals("short and longer", note.readText())
    }

    @Test
    fun aBackupIncludesPrivatePictureEditsBesideTheirPicture() {
        val picture = file("DCIM/${"a".repeat(246)}.jpg", "picture", storage)
        val context = RuntimeEnvironment.getApplication()
        val recipes = EditRecipeStore(File(context.noBackupFilesDir, "image-edit-recipes").toPath())
        val sidecar = recipes.save(picture.toPath(), EditRecipe(listOf(ExposureOperation(1f))))
        val target = file("private-edit.zip", "")
        every { Os.readlink(any()) } returns target.path
        val job = BackupJob(listOf(picture.parentFile!!.path()), false, Uri.fromFile(target), null)
        BackupStatusLiveData.value = BackupStatus.Running(job.id, -1, null)

        job.runJobOk()

        val done = status() as BackupStatus.Done
        assertEquals(2, done.fileCount)
        assertTrue(done.skipped.isEmpty())
        assertTrue(java.nio.file.Files.exists(sidecar))
        ZipFile(target).use { zip ->
            assertEquals("picture", zip.getInputStream(zip.getEntry("DCIM/${picture.name}")).reader().readText())
            assertArrayEquals(
                sidecar.toFile().readBytes(),
                zip.getInputStream(zip.getEntry("DCIM/${picture.name}${EditRecipeStore.SUFFIX}")).use { it.readBytes() }
            )
        }
    }

    @Test
    fun backupAndRestoreKeepOpaqueAdjacentAndPrivateEditsByteForByte() {
        for (privately in listOf(false, true)) {
            val picture = file("Photos-$privately/p.jpg", "picture", storage)
            val recipes = EditRecipeStore(File(RuntimeEnvironment.getApplication().noBackupFilesDir, "image-edit-recipes").toPath())
            val sidecar = if (privately) recipes.privateSidecarFor(picture.toPath()) else recipes.sidecarFor(picture.toPath())
            val edit = byteArrayOf(0, -1, 123, 34)
            val older = byteArrayOf(-2, 0, 3)
            sidecar.parent.toFile().mkdirs()
            sidecar.toFile().writeBytes(edit)
            File(sidecar.toString() + ".bak").writeBytes(older)
            val target = file("round-trip-$privately.zip", "")
            every { Os.readlink(any()) } returns target.path
            val job = BackupJob(listOf(picture.parentFile!!.path()), false, Uri.fromFile(target), null)
            BackupStatusLiveData.value = BackupStatus.Running(job.id, -1, null)
            job.runJob()
            val done = status() as BackupStatus.Done
            assertEquals(string(R.string.backup_done_toast), ShadowToast.getTextOfLatestToast())
            assertEquals(3, done.fileCount)
            assertTrue(done.skipped.isEmpty())
            ZipFile(target).use { zip ->
                val prefix = "Photos-$privately/p.jpg"
                assertArrayEquals(edit, zip.getInputStream(zip.getEntry(prefix + EditRecipeStore.SUFFIX)).use { it.readBytes() })
                assertArrayEquals(older, zip.getInputStream(zip.getEntry(prefix + EditRecipeStore.SUFFIX + ".bak")).use { it.readBytes() })
            }
            recipes.filesFor(picture.toPath()).values.forEach { java.nio.file.Files.delete(it) }
            assertTrue(picture.delete())
            val restored = restore(Uri.fromFile(target), null, 3, 14) as BackupStatus.RestoreDone
            assertEquals(string(R.string.restore_done_title), ShadowToast.getTextOfLatestToast())
            ShadowToast.reset()
            assertEquals(listOf(3, 0, 0), listOf(restored.restored, restored.skipped, restored.failed))
            assertEquals("picture", picture.readText())
            val found = recipes.filesFor(picture.toPath())
            assertArrayEquals(edit, found.getValue("").toFile().readBytes())
            assertArrayEquals(older, found.getValue(".bak").toFile().readBytes())
        }
    }

    @Test
    fun identicalPictureBytesWithDifferentPrivateOrAdjacentEditsAreNotDeduplicatedOnRestore() {
        for (privately in listOf(false, true)) {
            val original = file("Edited-$privately/p.jpg", "picture", storage)
            val recipes = EditRecipeStore(File(RuntimeEnvironment.getApplication().noBackupFilesDir, "image-edit-recipes").toPath())
            val old = if (privately) recipes.privateSidecarFor(original.toPath()) else recipes.sidecarFor(original.toPath())
            old.parent.toFile().mkdirs()
            old.toFile().writeText("old edit")
            val source = ordoBackupZip(
                "Edited-$privately/p.jpg" to "picture".toByteArray(),
                "Edited-$privately/p.jpg${EditRecipeStore.SUFFIX}" to "new edit".toByteArray()
            )
            val done = restore(source, null, 2, 15) as BackupStatus.RestoreDone
            assertEquals(listOf(2, 0, 0), listOf(done.restored, done.skipped, done.failed))
            assertEquals("old edit", old.toFile().readText())
            val restored = File(original.parentFile, "p (restored).jpg")
            assertEquals("picture", restored.readText())
            assertEquals("new edit", recipes.filesFor(restored.toPath()).getValue("").toFile().readText())
        }
    }

    @Test
    fun aFileThatGrowsDuringReadingFailsTheBackupInsteadOfPublishingAPrefix() {
        val note = file("DCIM/note.txt", "short", storage)
        var changed = false
        fs.beforeChannelRead = { path ->
            if (path == note.path() && !changed) {
                changed = true
                note.appendText(" and longer")
            }
        }
        val target = file("growing-during-read.zip", "")
        every { Os.readlink(any()) } returns target.path
        val job = BackupJob(listOf(note.parentFile!!.path()), false, Uri.fromFile(target), null)
        BackupStatusLiveData.value = BackupStatus.Running(job.id, -1, null)

        // This fixture represents the picker's document with a host file, as the other backup
        // suites do. Robolectric's DocumentsContract cannot delete that file URI by itself.
        mockkStatic(DocumentsContract::class)
        try {
            every { DocumentsContract.deleteDocument(any(), any()) } answers {
                File(secondArg<Uri>().path!!).delete()
            }
            job.runJobOk()

            assertTrue(status() is BackupStatus.Failed)
            assertFalse(target.exists())
            assertEquals("short and longer", note.readText())
        } finally {
            unmockkStatic(DocumentsContract::class)
        }
    }

    private fun file(relative: String, bytes: ByteArray, root: File) {
        File(root, relative).apply {
            parentFile!!.mkdirs()
            writeBytes(bytes)
        }
    }

    /** A log or a recording: the backup knew its size from the walk through the folders and saved only that much. */
    @Test
    fun aFileThatGrewSinceTheScanIsSavedWhole() {
        val note = file("DCIM/note.txt", "short", storage)
        val target = file("growing.zip", "")
        fs.beforeRead = { path -> if (path == note.path()) note.appendText(" and longer") }
        every { Os.readlink(any()) } returns target.path
        val job = BackupJob(listOf(note.parentFile!!.path()), false, Uri.fromFile(target), null)
        BackupStatusLiveData.value = BackupStatus.Running(job.id, -1, null)

        job.runJobOk()

        assertEquals(1, (status() as BackupStatus.Done).fileCount)
        ZipFile(target).use { zip ->
            assertEquals(note.readText(), zip.getInputStream(zip.getEntry("DCIM/note.txt")).reader().readText())
        }
    }
}

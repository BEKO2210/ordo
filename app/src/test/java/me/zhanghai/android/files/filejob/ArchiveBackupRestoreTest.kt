/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import me.zhanghai.android.files.testing.draws
import me.zhanghai.android.files.testing.legalName
import me.zhanghai.android.files.util.isValidNewFileName
import android.net.Uri
import android.os.Environment
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import android.system.StructStatVfs
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.streamingaead.PredefinedStreamingAeadParameters
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java8.nio.file.Paths
import kotlin.random.Random
import me.zhanghai.android.files.R
import me.zhanghai.android.files.backup.BACKUP_VAULT_FOLDER
import me.zhanghai.android.files.backup.BACKUP_VAULT_INDEX
import me.zhanghai.android.files.backup.BACKUP_VAULT_INDEX_MAX_SIZE
import me.zhanghai.android.files.backup.parseVaultIndex
import me.zhanghai.android.files.backup.vaultIndexText
import me.zhanghai.android.files.backup.BackupStatus
import me.zhanghai.android.files.backup.BackupStatusLiveData
import me.zhanghai.android.files.backup.EXTERNAL_STORAGE_AUTHORITY
import me.zhanghai.android.files.backup.deleteUnfinishedBackup
import me.zhanghai.android.files.compat.NioUtilsCompat
import me.zhanghai.android.files.vault.Vault
import me.zhanghai.android.files.vault.VaultEntry
import me.zhanghai.android.files.vault.VaultStore
import me.zhanghai.android.files.vault.clearVault
import me.zhanghai.android.libarchive.Archive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * Archive, backup and restore with the archive library replaced by java.util.zip (see [ShadowZipReadArchive]):
 * which files go in, which come back out, and what the backup screen is told on the way.
 */
@Config(
    shadows = [ShadowZipReadArchive::class, ShadowZipArchiveWriter::class],
    instrumentedPackages = [ARCHIVER_PACKAGE]
)
class ArchiveBackupRestoreTest : FileJobTestBase() {

    // 8 s on a GitHub runner, and more on a slow one.
    @Test(timeout = 60_000)
    fun generatedBackupsRestoreTheWholeTree() {
        // The backup format records files and their ancestors. Empty folders have no entry.
        draws(12620, count = 16, generate = { List(128) { legalName() }.joinToString("\n").toByteArray() }) { input ->
            val names = input.decodeToString().lines().filter { it.isValidNewFileName }
            if (names.isEmpty()) return@draws
            val docs = File(storage, "Docs")
            try {
                ShadowToast.reset()
                val expected = names.mapIndexed { index, name ->
                    val path = "$index/$name"
                    val data = Random(index).nextBytes(index)
                    File(docs, path).apply { parentFile!!.mkdirs(); writeBytes(data) }
                    path to data.toList()
                }.toMap()
                runBackup(docs)
                val saved = status() as BackupStatus.Done
                check(saved.fileCount == expected.size && saved.skipped.isEmpty())
                check(docs.deleteRecursively())
                val done = restore(Uri.fromFile(target), saved.fileCount, saved.size) as BackupStatus.RestoreDone
                check(done.failed == 0 && done.restored == expected.size)
                val files = docs.walkTopDown().filter { it.isFile }.associate {
                    it.relativeTo(docs).path to it.readBytes().toList()
                }
                check(files == expected)
                check(docs.list()!!.toSet() == names.indices.map { it.toString() }.toSet())
            } finally {
                if (docs.exists()) check(docs.deleteRecursively())
                if (target.exists()) check(target.delete())
            }
        }
    }

    private lateinit var storage: File

    /** What the backup target's file system reports: size of the picked file, and free space. */
    private var targetSize = 0L
    private var freeBlocks = 1_000_000L

    @Before
    fun setUp() {
        mockkStatic(Paths::class)
        every { Paths.get(any<String>(), *anyVararg<String>()) } answers { fs.getPath(firstArg()) }
        // A descriptor from the content resolver becomes a JVM channel; libcore's own needs Android's runtime.
        mockkObject(NioUtilsCompat)
        every { NioUtilsCompat.newFileChannel(any(), any(), any()) } answers {
            val fd = secondArg<FileDescriptor>()
            if (thirdArg<Int>() and OsConstants.O_ACCMODE == OsConstants.O_RDONLY) {
                FileInputStream(fd).channel
            } else {
                FileOutputStream(fd).channel
            }
        }
        mockkStatic(Os::class)
        every { Os.fstat(any()) } answers { StructStat(0, 0, 0, 1, 0, 0, 0, targetSize, 0, 0, 0, 4096, 0) }
        every { Os.fstatvfs(any()) } answers {
            StructStatVfs(4096, 4096, 2_000_000, freeBlocks, freeBlocks, 0, 0, 0, 0, 0, 255)
        }
        every { Os.ftruncate(any(), any()) } just Runs
        every { Os.fsync(any()) } just Runs
        every { Os.readlink(any()) } answers { File(folder.root, "backup.zip").path }
        @Suppress("DEPRECATION")
        storage = Environment.getExternalStorageDirectory().apply { mkdirs() }
        BackupStatusLiveData.value = BackupStatus.Idle
        clearVault()
        leftoversBefore += vaultLeftovers()
    }

    @After
    fun tearDown() {
        unmockkStatic(Paths::class)
        unmockkStatic(Os::class)
        unmockkObject(NioUtilsCompat)
        unmockkObject(Vault)
        ShadowZipReadArchive.clearRestoreReadGates()
        BackupStatusLiveData.value = BackupStatus.Idle
        storage.listFiles()?.forEach { it.deleteRecursively() }
        clearVault()
    }

    private fun status(): BackupStatus {
        shadowOf(Looper.getMainLooper()).idle()
        return BackupStatusLiveData.value!!
    }

    // Archive (compress)

    @Test
    fun archivePutsEachSourceUnderItsOwnName() {
        val album = dir("album")
        file("a.txt", "a", album)
        file("sub/b.txt", "b", album)
        val single = file("c.txt", "c")
        val archive = File(folder.root, "out.zip")

        ArchiveFileJob(
            listOf(album.path(), single.path()), archive.path(), Archive.FORMAT_ZIP, Archive.FILTER_NONE, null
        ).runJobOk()

        assertEquals(
            mapOf("album/" to "/", "album/a.txt" to "a", "album/sub/" to "/", "album/sub/b.txt" to "b", "c.txt" to "c"),
            unzip(archive)
        )
    }

    @Test
    fun archiveNeverOverwritesAnExistingFile() {
        val archive = file("out.zip", "precious")

        assertTrue(
            ArchiveFileJob(
                listOf(file("a.txt").path()), archive.path(), Archive.FORMAT_ZIP, Archive.FILTER_NONE, null
            ).runJob() != null
        )

        assertEquals("precious", archive.readText())
    }

    @Test
    fun archiveOfASourceThatCannotBeReadLeavesNoHalfArchive() {
        val locked = file("a.txt").apply {
            setReadable(false)
            assumeLocked(canRead())
        }
        val archive = File(folder.root, "out.zip")
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

        ArchiveFileJob(
            listOf(locked.path()), archive.path(), Archive.FORMAT_ZIP, Archive.FILTER_NONE, null
        ).runJobOk(prompts)

        assertEquals(listOf(string(R.string.file_job_archive_error_title_format, "a.txt")), prompts.errors)
        assertFalse(archive.exists())
    }

    @Test
    fun archiveLeavesOutWhatCannotBeReadAndKeepsTheRest() {
        val locked = file("locked.txt").apply {
            setReadable(false)
            assumeLocked(canRead())
        }
        val fine = file("fine.txt", "fine")
        val archive = File(folder.root, "out.zip")
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
        val job = ArchiveFileJob(
            listOf(locked.path(), fine.path()), archive.path(), Archive.FORMAT_ZIP, Archive.FILTER_NONE, null
        )

        job.runJobOk(prompts)

        assertEquals(mapOf("fine.txt" to "fine"), unzip(archive))
        assertEquals("1 file packed. 1 skipped.", job.summary())
        // No part file stays next to the archive.
        assertEquals(listOf("fine.txt", "locked.txt", "out.zip"), folder.root.list()!!.sorted())
    }

    // Backup

    private val target: File
        get() = File(folder.root, "backup.zip")

    /** The file the system picker created for the backup: there and empty. */
    private fun pickedTarget(): Uri = Uri.fromFile(target.apply { writeBytes(ByteArray(0)) })

    private fun runBackup(vararg folders: File, includeVault: Boolean = false): BackupJob {
        val job = BackupJob(
            folders.map { it.path() }, includeVault, pickedTarget(), if (includeVault) "long password" else null
        )
        BackupStatusLiveData.value = BackupStatus.Running(job.id, -1, null)
        job.runJobOk()
        return job
    }

    class BackupProvider : android.content.ContentProvider() {
        lateinit var archive: File
        var writeOnly = false
        var synced = false
        var reopened = false
        var onReopen: (File) -> Unit = {}

        override fun onCreate() = true
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            if (mode == "r") {
                if (writeOnly) throw java.io.FileNotFoundException("Upload only")
                if (synced) {
                    reopened = true
                    onReopen(archive)
                }
                if (!archive.isFile) throw java.io.FileNotFoundException(archive.path)
            }
            return ParcelFileDescriptor.open(archive, ParcelFileDescriptor.parseMode(mode))
        }
        override fun getType(uri: Uri) = "application/zip"
        override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
        override fun insert(uri: Uri, values: android.content.ContentValues?) = null
        override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
        override fun update(uri: Uri, values: android.content.ContentValues?, s: String?, a: Array<String>?) = 0
    }

    private fun documentBackup(
        authority: String = EXTERNAL_STORAGE_AUTHORITY,
        reportZero: Boolean = false,
        missingWriterStat: Boolean = false,
        onReopen: (File) -> Unit = {}
    ): BackupStatus {
        val provider = Robolectric.buildContentProvider(BackupProvider::class.java).create(authority).get()
        provider.archive = target.apply { writeBytes(byteArrayOf()) }
        provider.writeOnly = authority != EXTERNAL_STORAGE_AUTHORITY
        provider.onReopen = onReopen
        every { Os.fsync(any()) } answers { provider.synced = true }
        every { Os.fstat(any()) } answers {
            if (missingWriterStat && provider.synced && !provider.reopened) {
                throw android.system.ErrnoException("fstat", OsConstants.ENOSYS)
            }
            // ExternalStorageProvider can write directly and return a FUSE descriptor for reads.
            val dev = if (provider.reopened) 2L else 1L
            StructStat(dev, 1, OsConstants.S_IFREG, 1, 0, 0, 0,
                if (reportZero) 0L else target.length(), 0, 0, 0, 4096, 0)
        }
        val uri = DocumentsContract.buildDocumentUri(authority, "primary:backup.zip")
        file("DCIM/a.jpg", "a", storage)
        val job = BackupJob(listOf(File(storage, "DCIM").path()), false, uri, null)
        BackupStatusLiveData.value = BackupStatus.Running(job.id, -1, null)
        job.runJobOk()
        assertTrue(provider.synced)
        return status()
    }

    @Test
    fun externalDocumentReadThroughAnotherDeviceKeepsTheCompletedBackup() {
        var reopened = false
        val done = documentBackup { reopened = true } as BackupStatus.Done
        assertTrue(reopened)
        assertEquals(1, done.fileCount)
        assertTrue(target.length() > 0)
    }

    @Test
    fun missingExternalDocumentFailsAfterClose() {
        val failed = documentBackup { assertTrue(it.delete()) } as BackupStatus.Failed
        assertEquals(string(R.string.backup_failed_target_gone), failed.message)
    }

    @Test
    fun missingExternalDocumentFailsEvenWhenTheFinalWriterStatIsUnavailable() {
        val failed = documentBackup(missingWriterStat = true) { assertTrue(it.delete()) } as BackupStatus.Failed
        assertEquals(string(R.string.backup_failed_target_gone), failed.message)
    }

    @Test
    fun emptyExternalDocumentFailsAfterClose() {
        val failed = documentBackup { it.writeBytes(byteArrayOf()) } as BackupStatus.Failed
        assertEquals(string(R.string.backup_failed_target_gone), failed.message)
    }

    @Test
    fun shorterExternalDocumentFailsWithoutDeletingItsReplacement() {
        val failed = documentBackup { it.writeText("other") } as BackupStatus.Failed
        assertEquals(string(R.string.backup_failed_target_gone), failed.message)
        assertEquals("other", target.readText())
    }

    @Test
    fun uploadOnlyProviderMayReportZeroUntilPublication() {
        assertTrue(documentBackup("test.upload", reportZero = true) is BackupStatus.Done)
        assertTrue(target.length() > 0)
    }

    @Test
    fun deletingTheOpenZipNeverReportsSuccess() {
        file("DCIM/a.jpg", "a", storage)
        every { Os.fsync(any()) } answers { assertTrue(target.delete()) }
        runBackup(File(storage, "DCIM"))
        assertEquals(string(R.string.backup_failed_target_gone), (status() as BackupStatus.Failed).message)
        assertFalse(target.exists())
    }

    @Test
    fun emptyingTheZipNeverReportsSuccess() {
        file("DCIM/a.jpg", "a", storage)
        every { Os.fsync(any()) } answers { target.writeBytes(byteArrayOf()) }
        runBackup(File(storage, "DCIM"))
        assertEquals(string(R.string.backup_failed_target_gone), (status() as BackupStatus.Failed).message)
    }

    @Test
    fun onlyARegularFileCanProveTheBackupWasLost() {
        fun stat(mode: Int, links: Long, size: Long) =
            StructStat(0, 0, mode, links, 0, 0, 0, size, 0, 0, 0, 4096, 0)
        val opened = stat(OsConstants.S_IFREG, 1, 0)
        assertTrue(backupTargetLost(opened, stat(OsConstants.S_IFREG, 0, 500), local = true))
        assertTrue(backupTargetLost(opened, stat(OsConstants.S_IFREG, 1, 0), local = true))
        assertFalse(backupTargetLost(opened, stat(OsConstants.S_IFREG, 1, 0), local = false))
        assertFalse(backupTargetLost(opened, stat(OsConstants.S_IFREG, 1, 500), local = true))
        assertFalse(backupTargetLost(opened, stat(OsConstants.S_IFIFO, 0, 0), local = true))
        assertFalse(backupTargetLost(opened, null, local = true))
        val anonymous = stat(OsConstants.S_IFREG, 0, 0)
        assertFalse(backupTargetLost(anonymous, stat(OsConstants.S_IFREG, 0, 500), local = false))
        assertFalse(backupTargetLost(null, anonymous, local = false))
    }

    @Test
    fun backupWritesTheMarkerThenEveryFileByItsPathInStorage() {
        file("DCIM/a.jpg", "a", storage)
        file("DCIM/Camera/b.jpg", "b", storage)
        file("Docs/c.txt", "c", storage)

        runBackup(File(storage, "DCIM"), File(storage, "Docs"), File(storage, "DCIM/Camera"))

        val done = status() as BackupStatus.Done
        assertEquals(3, done.fileCount)
        assertEquals(3L, done.size)
        assertEquals(emptyList<String>(), done.skipped)
        assertEquals(
            mapOf("$BACKUP_VAULT_FOLDER/" to "/", "DCIM/a.jpg" to "a", "DCIM/Camera/b.jpg" to "b", "Docs/c.txt" to "c"),
            unzip(target)
        )
        assertEquals(string(R.string.backup_done_toast), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun backupUsesTheOpenedFileSizeWhenItsNameIsReplaced() {
        val original = "the entire original photograph"
        val photo = file("DCIM/a.jpg", original, storage)
        fs.afterOpenRead = { path ->
            if (path == photo.path()) {
                val replacement = File(storage, "replacement").apply { writeText("new") }
                java.nio.file.Files.move(replacement.toPath(), photo.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
        }

        runBackup(File(storage, "DCIM"))

        val done = status() as BackupStatus.Done
        assertEquals(1, done.fileCount)
        assertEquals(original.length.toLong(), done.size)
        assertEquals(original, unzip(target).getValue("DCIM/a.jpg"))
        assertEquals("new", photo.readText())
    }

    @Test
    fun backupRejectsASourceThatShrinksAfterSizing() {
        val photo = file("DCIM/a.jpg", "whole", storage)
        var changed = false
        fs.beforeChannelRead = { path ->
            if (path == photo.path() && !changed) {
                changed = true
                photo.writeText("cut")
            }
        }
        mockkStatic(DocumentsContract::class)
        try {
            every { DocumentsContract.deleteDocument(any(), any()) } answers { File(secondArg<Uri>().path!!).delete() }

            runBackup(File(storage, "DCIM"))

            assertTrue(status() is BackupStatus.Failed)
            assertFalse(target.exists())
            assertEquals("cut", photo.readText())
            assertNull(ShadowToast.getTextOfLatestToast())
        } finally {
            unmockkStatic(DocumentsContract::class)
        }
    }

    @Test
    fun finishedBackupWhoseScreenMovedOnDoesNotReportDone() {
        file("DCIM/a.jpg", "a", storage)
        val job = BackupJob(listOf(File(storage, "DCIM").path()), false, pickedTarget(), null)
        BackupStatusLiveData.value = BackupStatus.Running(job.id + 1, -1, null)

        job.runJobOk()

        assertEquals("a", unzip(target)["DCIM/a.jpg"])
        assertFalse(status() is BackupStatus.Done)
    }

    @Test
    fun backupLeavesOutAppDataAndReportsWhatItCouldNotRead() {
        file("Android/data/app/x.txt", "x", storage)
        file("DCIM/a.jpg", "a", storage)
        file("DCIM/bad\\name.jpg", "b", storage)
        file("DCIM/locked.jpg", "l", storage).apply {
            setReadable(false)
            assumeLocked(canRead())
        }

        runBackup(storage)

        val done = status() as BackupStatus.Done
        assertEquals(1, done.fileCount)
        // Only what is in the ZIP: the locked file is not.
        assertEquals(1L, done.size)
        assertEquals(setOf("DCIM/bad\\name.jpg", "DCIM/locked.jpg"), done.skipped.toSet())
        assertEquals(mapOf("$BACKUP_VAULT_FOLDER/" to "/", "DCIM/a.jpg" to "a"), unzip(target))
    }

    @Test(timeout = 60_000)
    fun finishedBackupIsNotDeletedAtTheNextStart() {
        mockkStatic(DocumentsContract::class)
        try {
            every { DocumentsContract.deleteDocument(any(), any()) } answers { File(secondArg<Uri>().path!!).delete() }
            file("DCIM/a.jpg", "a", storage)

            runBackup(File(storage, "DCIM"))

            assertTrue(status() is BackupStatus.Done)
            // Even a file that no longer looks like a whole ZIP: the backup left no record of it.
            target.writeText("changed later")
            deleteUnfinishedBackup()
            assertEquals("changed later", target.readText())
        } finally {
            unmockkStatic(DocumentsContract::class)
        }
    }

    /** A file cannot be read to its end, and the half ZIP cannot be deleted: a later start does it. */
    @Test(timeout = 60_000)
    fun aHalfBackupThatCannotBeDeletedIsRemembered() {
        mockkStatic(DocumentsContract::class)
        try {
            every { DocumentsContract.deleteDocument(any(), any()) } returns false
            file("DCIM/a.jpg", "a", storage)
            fs.beforeChannelRead = { throw IOException("gone") }

            runBackup(File(storage, "DCIM"))

            assertTrue(status() is BackupStatus.Failed)
            assertTrue("half a ZIP is left", target.exists())

            every { DocumentsContract.deleteDocument(any(), any()) } answers { File(secondArg<Uri>().path!!).delete() }
            deleteUnfinishedBackup()
            assertFalse(target.exists())
        } finally {
            unmockkStatic(DocumentsContract::class)
        }
    }

    /** Else the user would wipe the phone and lose a file nobody told them about. */
    @Test
    fun backupNamesADamagedVaultFileAsSkipped() {
        file("DCIM/a.jpg", "a", storage)
        val damaged = Vault.store.add(File(storage, "DCIM/secret.jpg").path, "s".byteInputStream())
        Vault.store.add(File(storage, "Docs/tax.pdf").path, "t".byteInputStream())
        // The store outlives a test's application, so its folder is asked for here.
        val vault = VaultStore::class.java.getDeclaredField("directory").apply { isAccessible = true }
            .get(Vault.store) as File
        try {
            File(vault, "${damaged.id}.info").writeText("damaged")

            runBackup(File(storage, "DCIM"), includeVault = true)

            val done = status() as BackupStatus.Done
            assertEquals(listOf("$BACKUP_VAULT_FOLDER/${damaged.id}"), done.skipped)
            assertTrue("$BACKUP_VAULT_FOLDER/1" in unzip(target))
            assertFalse("$BACKUP_VAULT_FOLDER/2" in unzip(target))

            // Nothing else to save: the damaged file is named, not "no files in the chosen folders".
            clearVault()
            ShadowToast.reset()
            runBackup(File(storage, "Empty").apply { mkdirs() }, includeVault = true)
            assertTrue(damaged.id in (status() as BackupStatus.Failed).message!!)
        } finally {
            // Not an entry any more, so clearVault() would leave it for the next test.
            Vault.store.delete(damaged)
        }
    }

    @Test
    fun backupNamesVaultFilesByNumberAndKeepsTheirPathsInTheIndex() {
        file("DCIM/a.jpg", "a", storage)
        Vault.store.add(File(storage, "DCIM/secret.jpg").path, "s".byteInputStream())
        Vault.store.add(File(storage, "Docs/tax.pdf").path, "t".byteInputStream())

        runBackup(File(storage, "DCIM"), includeVault = true)

        val entries = unzip(target)
        assertEquals(
            setOf(
                "$BACKUP_VAULT_FOLDER/", "DCIM/a.jpg", BACKUP_VAULT_INDEX, "$BACKUP_VAULT_FOLDER/1",
                "$BACKUP_VAULT_FOLDER/2"
            ),
            entries.keys
        )
        // No entry name gives a vault file away; the index leads each number back to its file.
        assertFalse(entries.keys.any { "secret" in it || "tax" in it })
        assertEquals(
            mapOf("DCIM/secret.jpg" to "s", "Docs/tax.pdf" to "t"),
            parseVaultIndex(entries.getValue(BACKUP_VAULT_INDEX)).entries.associate {
                it.value to entries.getValue(it.key)
            }
        )
        // The index is no file of the user.
        assertEquals(3, (status() as BackupStatus.Done).fileCount)
    }

    /** The edit of a picture lies with it in the vault; a backup without it would lose the user's work. */
    @Test
    fun theEditOfAVaultPictureComesBackFromTheBackupWithItsPicture() {
        val path = File(storage, "DCIM/secret.jpg").path
        val kept = mapOf("edit" to "Grüße", "edit.bak" to "newer")
        // The same path twice, as after moving a second picture of that name; only one of them was edited.
        Vault.store.add(path, "s".byteInputStream(), 2, kept)
        Vault.store.add(path, "other".byteInputStream(), 1)
        runBackup(dir("Empty"), includeVault = true)
        // An older Ordo knows nothing of edits: to it they are files like any other.
        val entries = unzip(target)
        assertEquals(
            listOf("DCIM/secret.jpg", "DCIM/secret.jpg", "DCIM/secret.jpg.ordo-edit.json", "DCIM/secret.jpg.ordo-edit.json.bak"),
            parseVaultIndex(entries.getValue(BACKUP_VAULT_INDEX)).values.sorted()
        )
        clearVault()
        BackupStatusLiveData.value = BackupStatus.Idle
        val source = Uri.fromFile(target)
        assertEquals(4, (check(source) as BackupStatus.RestorePreview).vaultFileCount)

        val done = restore(source, 0, 0, 4, restoreVault = true) as BackupStatus.RestoreDone

        assertEquals(listOf(4, 0, 0, 0, 4), counts(done))
        val restored = Vault.store.entries().associate { entry ->
            Vault.store.open(entry).use { it.readBytes().decodeToString() } to Vault.store.kept(entry)
        }
        assertEquals(mapOf("s" to kept, "other" to emptyMap()), restored)

        // Once more adds nothing.
        val again = restore(source, 0, 0, 4, restoreVault = true) as BackupStatus.RestoreDone
        assertEquals(listOf(0, 4, 0, 0, 0), counts(again))
        assertEquals(2, Vault.store.entries().size)
    }

    /** Neither an edit without its picture nor one of a picture that is there without it may get lost. */
    @Test
    fun anEditThatFindsNoPictureToGoWithStaysAFileOfItsOwn() {
        Vault.store.add(File(storage, "DCIM/a.jpg").path, "a".byteInputStream())
        val source = ordoBackup(
            BACKUP_VAULT_INDEX to vaultIndexText(
                listOf("DCIM/gone.jpg.ordo-edit.json", "DCIM/a.jpg.ordo-edit.json", "DCIM/a.jpg", "DCIM/b.jpg.ordo-edit.json")
            ),
            "$BACKUP_VAULT_FOLDER/1" to "g", "$BACKUP_VAULT_FOLDER/2" to "edit", "$BACKUP_VAULT_FOLDER/3" to "a",
            "$BACKUP_VAULT_FOLDER/4" to "b"
        )

        val done = restore(source, 0, 0, 4, restoreVault = true) as BackupStatus.RestoreDone

        assertEquals(listOf(3, 1, 0, 0, 3), counts(done))
        assertEquals(
            listOf(
                "DCIM/a.jpg" to "a", "DCIM/a.jpg.ordo-edit.json" to "edit", "DCIM/b.jpg.ordo-edit.json" to "b",
                "DCIM/gone.jpg.ordo-edit.json" to "g"
            ),
            vaultFileTexts()
        )
    }

    /** An index the restore does not take for one would turn every vault file's name into a number. */
    @Test(timeout = 60_000)
    fun aVaultTooLargeForItsIndexIsSavedAsFarAsItGoesAndTheRestIsNamedAsSkipped() {
        // Few but very long names: 12 kB each in the index.
        val name = "€".repeat(4_000)
        val count = (BACKUP_VAULT_INDEX_MAX_SIZE / 12_000).toInt() + 5
        val vault = List(count) { VaultEntry("$it", File(storage, "$name/$it.jpg").path, 1, 1) }
        val store = mockk<VaultStore>()
        every { store.entries(any()) } returns vault
        every { store.open(any()) } answers { "s".byteInputStream() }
        every { store.kept(any()) } returns emptyMap()
        mockkObject(Vault)
        every { Vault.store } returns store

        runBackup(dir("Empty"), includeVault = true)

        val done = status() as BackupStatus.Done
        assertTrue("${done.skipped.size}", done.skipped.size in 1..10)
        assertEquals(count - done.skipped.size, done.fileCount)
        assertEquals(vault.takeLast(done.skipped.size).map { it.name }, done.skipped.map { it.substringAfterLast('/') })
        // The restore counts the vault files and nothing else, so it has read the index as one.
        ShadowToast.reset()
        val preview = check(Uri.fromFile(target)) as BackupStatus.RestorePreview
        assertEquals(done.fileCount, preview.vaultFileCount)
        assertEquals(done.fileCount, parseVaultIndex(unzip(target).getValue(BACKUP_VAULT_INDEX)).size)
    }

    @Test
    fun vaultIsNeverBackedUpWithoutAPassword() {
        file("DCIM/a.jpg", "a", storage)
        Vault.store.add(File(storage, "DCIM/secret.jpg").path, "s".byteInputStream())
        val job = BackupJob(listOf(File(storage, "DCIM").path()), true, pickedTarget(), null)
        BackupStatusLiveData.value = BackupStatus.Running(job.id, -1, null)

        job.runJobOk()

        assertTrue(status() is BackupStatus.Failed)
        assertEquals(0L, target.length())
    }

    @Test
    fun checkAndRestoreCountNumberedVaultFilesWithoutTheirIndex() {
        val source = ordoBackup(
            "DCIM/a.jpg" to "aaa", BACKUP_VAULT_INDEX to vaultIndexText(listOf("DCIM/s.jpg", "Docs/t.pdf")),
            "$BACKUP_VAULT_FOLDER/1" to "s", "$BACKUP_VAULT_FOLDER/2" to "t"
        )

        val preview = check(source) as BackupStatus.RestorePreview
        assertEquals(listOf(1, 2), listOf(preview.fileCount, preview.vaultFileCount))
        assertEquals(3L, preview.size)

        val done = restore(source, 1, 3, 2) as BackupStatus.RestoreDone
        assertEquals(listOf(1, 0, 0, 2), listOf(done.restored, done.skipped, done.failed, done.vaultSkipped))
        assertEquals(listOf("DCIM"), storage.list()!!.toList())
    }

    @Test
    fun backupSavedIntoABackedUpFolderLeavesItselfOut() {
        file("DCIM/a.jpg", "a", storage)
        val inside = File(storage, "DCIM/backup.zip").apply { writeBytes(ByteArray(0)) }
        every { Os.readlink(any()) } returns inside.path
        val job = BackupJob(listOf(File(storage, "DCIM").path()), false, Uri.fromFile(inside), null)
        BackupStatusLiveData.value = BackupStatus.Running(job.id, -1, null)

        job.runJobOk()

        assertEquals(mapOf("$BACKUP_VAULT_FOLDER/" to "/", "DCIM/a.jpg" to "a"), unzip(inside))
    }

    @Test
    fun backupThatDoesNotFitFailsBeforeTouchingTheTarget() {
        file("DCIM/a.jpg", "a".repeat(10_000), storage)
        freeBlocks = 1

        runBackup(File(storage, "DCIM"))

        val failed = status() as BackupStatus.Failed
        assertNull(failed.detail)
        assertTrue(failed.message!!.isNotEmpty())
        assertEquals(0L, target.length())
    }

    @Test
    fun pickedFileThatHoldsDataIsNotOverwritten() {
        file("DCIM/a.jpg", "a", storage)
        targetSize = 100

        runBackup(File(storage, "DCIM"))

        assertEquals(string(R.string.backup_failed_name_taken), (status() as BackupStatus.Failed).message)
        assertEquals(0L, target.length())
    }

    // Restore check

    private fun backupFile(bytes: ByteArray): Uri = Uri.fromFile(File(folder.root, "b.zip").apply { writeBytes(bytes) })

    private fun ordoBackup(vararg entries: Pair<String, String?>, comments: Map<String, String> = emptyMap()) =
        backupFile(zipBytes("$BACKUP_VAULT_FOLDER/" to null, *entries, comments = comments))

    private fun check(source: Uri, password: String? = null): BackupStatus {
        val job = RestorePreviewJob(source, password)
        BackupStatusLiveData.value = BackupStatus.RestoreChecking(job.id, source)
        job.runJobOk()
        return status()
    }

    private fun checkFails(source: Uri, password: String? = null): String =
        (check(source, password) as BackupStatus.RestoreFailed).message

    @Test
    fun checkCountsTheFilesAndTheVaultFilesThatStayOut() {
        val source = ordoBackup(
            "DCIM/" to null, "DCIM/a.jpg" to "aaa", "Docs/b.txt" to "bb", "$BACKUP_VAULT_FOLDER/DCIM/s.jpg" to "s"
        )

        val preview = check(source) as BackupStatus.RestorePreview

        assertEquals(listOf(2, 1), listOf(preview.fileCount, preview.vaultFileCount))
        assertEquals(5L, preview.size)
    }

    @Test
    fun olderBackupsNamedTheVaultFolderInTheAppLanguage() {
        val source = backupFile(zipBytes("Tresor/s.jpg" to "s", "DCIM/a.jpg" to "a"))

        val preview = check(source) as BackupStatus.RestorePreview

        assertEquals(listOf(1, 1), listOf(preview.fileCount, preview.vaultFileCount))
    }

    @Test
    fun checkRefusesWhatCannotBeRestoredSafely() {
        val unsafe = string(R.string.restore_error_unsafe_archive)
        assertEquals(unsafe, checkFails(ordoBackup("../escape.txt" to "x")))
        assertEquals(unsafe, checkFails(ordoBackup("Android/data/app/x" to "x")))
        assertEquals(unsafe, checkFails(ordoBackup("link" to "x", comments = mapOf("link" to "symlink"))))
    }

    @Test
    fun checkTellsEmptyAndBrokenBackupsApartAndTakesABackupOfOnlyTheVault() {
        assertEquals(string(R.string.restore_error_empty), checkFails(ordoBackup()))
        val vaultOnly = check(ordoBackup("$BACKUP_VAULT_FOLDER/s.jpg" to "s")) as BackupStatus.RestorePreview
        assertEquals(listOf(0, 1), listOf(vaultOnly.fileCount, vaultOnly.vaultFileCount))
        assertEquals(string(R.string.restore_error_corrupt_archive), checkFails(backupFile("not a zip".toByteArray())))
        assertEquals(
            string(R.string.restore_error_corrupt_archive),
            checkFails(ordoBackup("a.txt" to "a", comments = mapOf("a.txt" to "size=99")))
        )
    }

    @Test
    fun encryptedBackupAsksForThePasswordAndChecksIt() {
        val source = ordoBackup("a.txt" to "a", comments = mapOf("a.txt" to "encrypted"))

        assertTrue(check(source) is BackupStatus.RestoreNeedsPassword)

        val wrong = check(source, "wrong") as BackupStatus.RestoreFailed
        assertTrue(wrong.passwordRequired)
        assertEquals(string(R.string.restore_error_wrong_password), wrong.message)

        assertEquals(1, (check(source, ShadowZipReadArchive.PASSWORD) as BackupStatus.RestorePreview).fileCount)
    }

    // Restore

    private fun restore(
        source: Uri,
        fileCount: Int,
        size: Long,
        vaultFileCount: Int = 0,
        restoreVault: Boolean = false,
        password: String? = null
    ): BackupStatus {
        val job = RestoreBackupJob(source, password, fileCount, size, vaultFileCount, restoreVault)
        // The toast of an earlier job in the same test is not this job's.
        ShadowToast.reset()
        BackupStatusLiveData.value = BackupStatus.RestoreRunning(job.id, 0, null)
        job.runJobOk()
        return status()
    }

    @Test
    fun restoreWritesEveryFileAndLeavesTheVaultFilesOut() {
        val source = ordoBackup("DCIM/a.jpg" to "aaa", "Docs/b.txt" to "bb", "$BACKUP_VAULT_FOLDER/DCIM/s.jpg" to "s")

        val done = restore(source, 2, 5, 1) as BackupStatus.RestoreDone

        assertEquals(listOf(2, 0, 0, 1), listOf(done.restored, done.skipped, done.failed, done.vaultSkipped))
        assertEquals("aaa", File(storage, "DCIM/a.jpg").readText())
        assertEquals("bb", File(storage, "Docs/b.txt").readText())
        assertFalse(File(storage, "DCIM/s.jpg").exists())
        // The vault was not unlocked, so nothing went into it either.
        assertEquals(emptyList<Any>(), vaultFiles())
        assertEquals(string(R.string.restore_done_title), ShadowToast.getTextOfLatestToast())
    }

    // Restore into the vault

    /** Original path under storage and content of every vault file. */
    private fun vaultFiles(): List<Pair<String, List<Byte>>> =
        Vault.store.entries()
            .map { entry ->
                File(entry.originalPath).relativeTo(storage).path to
                    Vault.store.open(entry).use { it.readBytes().toList() }
            }
            .sortedBy { it.first }

    private fun vaultFileTexts(): List<Pair<String, String>> =
        vaultFiles().map { it.first to it.second.toByteArray().decodeToString() }

    private fun plainFiles(): List<String> =
        storage.walkTopDown().filter { it.isFile }.map { it.relativeTo(storage).path }.sorted().toList()

    /**
     * Files in the vault's folder that belong to no vault file: unfinished content or a name without content. The
     * store keeps the folder of the first test that opened it, so the folder is asked of the store.
     */
    private fun vaultLeftovers(): List<String> {
        val folder = VaultStore::class.java.getDeclaredField("directory").apply { isAccessible = true }
            .get(Vault.store) as File
        val owned = Vault.store.entries().flatMap { listOf(it.id, it.id + VaultStore.INFO_SUFFIX) }
        return folder.list().orEmpty().toList() - owned.toSet() - leftoversBefore
    }

    /** What other tests left in that folder. */
    private val leftoversBefore = mutableSetOf<String>()

    private fun counts(done: BackupStatus.RestoreDone) =
        listOf(done.restored, done.skipped, done.failed, done.vaultSkipped, done.vaultRestored)

    /** A backup made by the backup job itself: one normal file and two vault files, which are then gone. */
    private fun backupWithTwoVaultFiles(secret: ByteArray, tax: ByteArray): Uri {
        file("DCIM/a.jpg", "a", storage)
        Vault.store.add(File(storage, "DCIM/secret.jpg").path, secret.inputStream())
        Vault.store.add(File(storage, "Docs/tax.pdf").path, tax.inputStream())
        runBackup(File(storage, "DCIM"), includeVault = true)
        clearVault()
        File(storage, "DCIM/a.jpg").delete()
        BackupStatusLiveData.value = BackupStatus.Idle
        return Uri.fromFile(target)
    }

    @Test
    fun backupWithIndexBringsVaultFilesBackIntoTheVaultByteForByte() {
        // Larger than one read, so more than one piece goes through.
        val secret = Random(3).nextBytes(150_000)
        val tax = Random(4).nextBytes(70_001)
        val source = backupWithTwoVaultFiles(secret, tax)

        val preview = check(source) as BackupStatus.RestorePreview
        assertEquals(listOf(1, 2), listOf(preview.fileCount, preview.vaultFileCount))
        val done = restore(source, 1, 1, 2, restoreVault = true) as BackupStatus.RestoreDone

        assertEquals(listOf(3, 0, 0, 0, 2), counts(done))
        assertEquals(listOf("DCIM/secret.jpg" to secret.toList(), "Docs/tax.pdf" to tax.toList()), vaultFiles())
        // No vault file lies open in shared storage, whole or in part.
        assertEquals(listOf("DCIM/a.jpg"), plainFiles())
        assertEquals(emptyList<String>(), vaultLeftovers())
    }

    @Test
    fun aBackupRestoresTabsInBothPlainAndIndexedVaultPaths() {
        val plain = file("DCIM/day\tone.jpg", "photo", storage)
        val secretPath = "Docs/\tprivate\tname.txt\t"
        Vault.store.add(File(storage, secretPath).path, "secret".byteInputStream())

        runBackup(File(storage, "DCIM"), includeVault = true)

        val backup = status() as BackupStatus.Done
        assertEquals(2, backup.fileCount)
        assertTrue(backup.skipped.isEmpty())
        assertTrue(plain.delete())
        clearVault()
        ShadowToast.reset()
        val source = Uri.fromFile(target)
        val preview = check(source) as BackupStatus.RestorePreview
        assertEquals(1, preview.fileCount)
        assertEquals(1, preview.vaultFileCount)

        val done = restore(source, preview.fileCount, preview.size, preview.vaultFileCount, true)
            as BackupStatus.RestoreDone

        assertEquals(listOf(2, 0, 0, 0, 1), counts(done))
        assertEquals("photo", plain.readText())
        assertEquals(listOf(secretPath to "secret"), vaultFileTexts())
        assertEquals(emptyList<String>(), vaultLeftovers())
    }

    @Test
    fun backupRestoresIntoTheVaultOfASecondDeviceWithItsOwnKey() {
        val secret = Random(5).nextBytes(90_000)
        val tax = Random(6).nextBytes(10)
        val source = backupWithTwoVaultFiles(secret, tax)
        // The second device: an empty vault whose key the first one never had.
        val secondFolder = folder.newFolder("second-vault")
        val secondKey = KeysetHandle.generateNew(PredefinedStreamingAeadParameters.AES256_GCM_HKDF_1MB)
            .getPrimitive(RegistryConfiguration.get(), StreamingAead::class.java)
        val firstStore = Vault.store
        mockkObject(Vault)
        every { Vault.store } returns VaultStore(secondFolder, secondKey)

        val done = restore(source, 1, 1, 2, restoreVault = true) as BackupStatus.RestoreDone

        assertEquals(listOf(3, 0, 0, 0, 2), counts(done))
        assertEquals(listOf("DCIM/secret.jpg" to secret.toList(), "Docs/tax.pdf" to tax.toList()), vaultFiles())
        assertEquals(4, secondFolder.list()!!.size)
        // Nothing went into the first device's vault.
        assertEquals(emptyList<Any>(), firstStore.entries())
    }

    @Test
    fun olderBackupsWithoutIndexRestoreIntoTheVaultFromTheirPathNames() {
        val marked = ordoBackup("DCIM/a.jpg" to "a", "$BACKUP_VAULT_FOLDER/DCIM/s.jpg" to "s")
        assertEquals(listOf(2, 0, 0, 0, 1), counts(restore(marked, 1, 1, 1, true) as BackupStatus.RestoreDone))
        // 0.7.0 and 0.7.1: no marker, and the vault folder in the app's language.
        val legacy = backupFile(zipBytes("Tresor/Docs/t.pdf" to "t", "Vault/u.txt" to "u", "DCIM/b.jpg" to "b"))
        assertEquals(listOf(3, 0, 0, 0, 2), counts(restore(legacy, 1, 1, 2, true) as BackupStatus.RestoreDone))

        assertEquals(listOf("DCIM/s.jpg" to "s", "Docs/t.pdf" to "t", "u.txt" to "u"), vaultFileTexts())
        assertEquals(listOf("DCIM/a.jpg", "DCIM/b.jpg"), plainFiles())
    }

    @Test
    fun aLegacyVaultFileNamedIndexRestoresWithTheOtherFiles() {
        for (contents in listOf("a personal index", "", "1\t", "not an index\n2\tPhotos/a.jpg")) {
            clearVault()
            ShadowToast.reset()
            val source = ordoBackup(
                BACKUP_VAULT_INDEX to contents, "$BACKUP_VAULT_FOLDER/DCIM/s.jpg" to "photo",
                "$BACKUP_VAULT_FOLDER/1" to "numbered personal file"
            )

            val preview = check(source) as BackupStatus.RestorePreview
            assertEquals(3, preview.vaultFileCount)
            val done = restore(source, 0, 0, 3, restoreVault = true) as BackupStatus.RestoreDone

            assertEquals(listOf(3, 0, 0, 0, 3), counts(done))
            assertEquals(listOf("1" to "numbered personal file", "DCIM/s.jpg" to "photo", "index" to contents), vaultFileTexts())
        }
    }

    @Test
    fun backupOfOnlyTheVaultIsRestored() {
        val source = ordoBackup(
            BACKUP_VAULT_INDEX to vaultIndexText(listOf("DCIM/s.jpg")), "$BACKUP_VAULT_FOLDER/1" to "s"
        )

        val done = restore(source, 0, 0, 1, restoreVault = true) as BackupStatus.RestoreDone

        assertEquals(listOf(1, 0, 0, 0, 1), counts(done))
        assertEquals(listOf("DCIM/s.jpg" to "s"), vaultFileTexts())
    }

    @Test
    fun vaultFileAtTheSamePathIsKeptAndTheSameContentIsNotAddedTwice() {
        Vault.store.add(File(storage, "DCIM/s.jpg").path, "mine".byteInputStream())
        Vault.store.add(File(storage, "Docs/t.pdf").path, "t".byteInputStream())
        // Same size as the one in the backup, other content.
        Vault.store.add(File(storage, "Docs/u.pdf").path, "x".byteInputStream())
        val source = ordoBackup(
            BACKUP_VAULT_INDEX to vaultIndexText(listOf("DCIM/s.jpg", "Docs/t.pdf", "Docs/u.pdf")),
            "$BACKUP_VAULT_FOLDER/1" to "s", "$BACKUP_VAULT_FOLDER/2" to "t", "$BACKUP_VAULT_FOLDER/3" to "u"
        )
        val both = listOf(
            "DCIM/s (restored).jpg" to "s", "DCIM/s.jpg" to "mine", "Docs/t.pdf" to "t",
            "Docs/u (restored).pdf" to "u", "Docs/u.pdf" to "x"
        )

        assertEquals(listOf(2, 1, 0, 0, 2), counts(restore(source, 0, 0, 3, true) as BackupStatus.RestoreDone))
        assertEquals(both, vaultFileTexts())

        // A second restore of the same backup finds everything there.
        assertEquals(listOf(0, 3, 0, 0, 0), counts(restore(source, 0, 0, 3, true) as BackupStatus.RestoreDone))
        assertEquals(both, vaultFileTexts())
        assertEquals(emptyList<String>(), vaultLeftovers())
    }

    @Test
    fun damagedVaultEntryStopsTheRestoreAndLeavesNoHalfVaultFile() {
        for (comment in listOf("size=99", "size=2")) {
            val source = ordoBackup(
                BACKUP_VAULT_INDEX to vaultIndexText(listOf("DCIM/ok.jpg", "DCIM/cut.jpg")),
                "$BACKUP_VAULT_FOLDER/1" to "ok", "$BACKUP_VAULT_FOLDER/2" to "damaged",
                comments = mapOf("$BACKUP_VAULT_FOLDER/2" to comment)
            )

            val failed = restore(source, 0, 0, 2, restoreVault = true) as BackupStatus.RestoreFailed

            assertEquals(comment, string(R.string.restore_error_corrupt_archive), failed.message)
            // The file before it is whole and stays; the damaged one left neither content nor a name.
            assertEquals(comment, listOf("DCIM/ok.jpg" to "ok"), vaultFileTexts())
            assertEquals(comment, emptyList<String>(), vaultLeftovers())
            clearVault()
        }
    }

    /** The app's own screen may name them, the notification (lock screen, notification history) may not. */
    @Test
    fun vaultFilesThatAreRestoredAreCountedButNotNamedInTheNotification() {
        val source = ordoBackup(
            BACKUP_VAULT_INDEX to vaultIndexText(listOf("DCIM/secret.jpg", "Docs/other.pdf")),
            "$BACKUP_VAULT_FOLDER/1" to "s", "$BACKUP_VAULT_FOLDER/2" to "t"
        )
        val texts = recordNotificationTexts()

        restore(source, 0, 0, 2, restoreVault = true) as BackupStatus.RestoreDone

        assertTrue("$texts", "1 / 2" in texts)
        assertEquals(emptyList<String>(), texts.filter { "secret" in it || "other" in it })
    }

    @Test
    fun wrongPasswordPutsNothingIntoTheVault() {
        val source = ordoBackup(
            BACKUP_VAULT_INDEX to vaultIndexText(listOf("DCIM/s.jpg")), "$BACKUP_VAULT_FOLDER/1" to "s",
            comments = mapOf(BACKUP_VAULT_INDEX to "encrypted", "$BACKUP_VAULT_FOLDER/1" to "encrypted")
        )

        val failed = restore(source, 0, 0, 1, restoreVault = true, password = "wrong") as BackupStatus.RestoreFailed

        assertTrue(failed.passwordRequired)
        assertEquals(string(R.string.restore_error_wrong_password), failed.message)
        assertEquals(emptyList<Any>(), vaultFiles())
        assertEquals(emptyList<String>(), vaultLeftovers())
    }

    @Test
    fun vaultFileWithAnUnsafePathIsRefusedBeforeAnythingIsRestored() {
        for (path in listOf("../../escape.jpg", "Android/data/app/x")) {
            val source = ordoBackup(
                "DCIM/a.jpg" to "a", BACKUP_VAULT_INDEX to vaultIndexText(listOf(path)), "$BACKUP_VAULT_FOLDER/1" to "s"
            )

            assertEquals(string(R.string.restore_error_unsafe_archive), checkFails(source))
            val failed = restore(source, 1, 1, 1, restoreVault = true) as BackupStatus.RestoreFailed
            assertEquals(string(R.string.restore_error_unsafe_archive), failed.message)
            assertEquals(emptyList<Any>(), vaultFiles())
        assertEquals(emptyList<String>(), vaultLeftovers())
        }
    }

    @Test(timeout = 60_000)
    fun cancelInTheMiddleOfAVaultFileKeepsTheFinishedOnesAndNoHalfOne() {
        val source = ordoBackup(
            BACKUP_VAULT_INDEX to vaultIndexText(listOf("DCIM/first.jpg", "DCIM/second.jpg")),
            "$BACKUP_VAULT_FOLDER/1" to "first", "$BACKUP_VAULT_FOLDER/2" to "second"
        )
        val job = RestoreBackupJob(source, null, 0, 0, 2, true)
        BackupStatusLiveData.value = BackupStatus.RestoreRunning(job.id, 0, null)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        ShadowZipReadArchive.blockReadsForEntry = "$BACKUP_VAULT_FOLDER/2"
        ShadowZipReadArchive.enteredBlockedEntry = entered
        ShadowZipReadArchive.releaseBlockedEntry = release
        val finished = CountDownLatch(1)
        val thread = Thread {
            try {
                job.runJobOk()
            } finally {
                finished.countDown()
            }
        }
        thread.start()
        try {
            // The vault has begun the second file by now: its unfinished content is on disk.
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertEquals(1, vaultLeftovers().count { it.endsWith(VaultStore.TEMP_SUFFIX) })
            thread.interrupt()
            assertTrue(finished.await(10, TimeUnit.SECONDS))
        } finally {
            release.countDown()
        }

        val failed = status() as BackupStatus.RestoreFailed
        assertEquals(string(R.string.restore_error_cancelled), failed.message)
        assertEquals(listOf("DCIM/first.jpg" to "first"), vaultFileTexts())
        assertEquals(emptyList<String>(), vaultLeftovers())
    }

    @Test
    fun restoreSkipsTheSameFileAndKeepsADifferentOneNextToIt() {
        file("DCIM/a.jpg", "aaa", storage)
        file("Docs/b.txt", "mine", storage)

        val done = restore(ordoBackup("DCIM/a.jpg" to "aaa", "Docs/b.txt" to "bb"), 2, 5) as BackupStatus.RestoreDone

        assertEquals(listOf(1, 1, 0), listOf(done.restored, done.skipped, done.failed))
        assertEquals("mine", File(storage, "Docs/b.txt").readText())
        assertEquals("bb", File(storage, "Docs/b (restored).txt").readText())
    }

    @Test
    fun fileThatCannotBeWrittenCountsAsFailedAndTheRestGoesOn() {
        // "Docs" is a file, so nothing can go into the folder of that name.
        file("Docs", "a file", storage)

        val done = restore(ordoBackup("Docs/b.txt" to "bb", "DCIM/a.jpg" to "a"), 2, 3) as BackupStatus.RestoreDone

        assertEquals(listOf(1, 0, 1), listOf(done.restored, done.skipped, done.failed))
        assertEquals("a", File(storage, "DCIM/a.jpg").readText())
        assertEquals(listOf("DCIM", "Docs"), storage.list()!!.sorted())
    }

    @Test
    fun backupThatChangedSinceTheCheckIsNotTrusted() {
        val source = ordoBackup("DCIM/a.jpg" to "aaa", "Docs/b.txt" to "bb")

        val fewer = restore(source, 1, 3) as BackupStatus.RestoreFailed
        assertEquals(string(R.string.restore_error_changed_archive), fewer.message)
        val otherSize = restore(source, 2, 6) as BackupStatus.RestoreFailed
        assertEquals(string(R.string.restore_error_changed_archive), otherSize.message)
    }

    @Test
    fun restoreOfAnUnsafeEntryStopsWithoutWritingIt() {
        val failed = restore(ordoBackup("../escape.txt" to "x"), 1, 1) as BackupStatus.RestoreFailed

        assertEquals(string(R.string.restore_error_unsafe_archive), failed.message)
        assertFalse(File(storage.parentFile, "escape.txt").exists())
    }

    @Test
    fun restoreOfAnEntryShorterThanAnnouncedIsCorrupt() {
        val source = ordoBackup("a.txt" to "a", comments = mapOf("a.txt" to "size=99"))

        val failed = restore(source, 1, 99) as BackupStatus.RestoreFailed

        assertEquals(string(R.string.restore_error_corrupt_archive), failed.message)
        assertFalse(File(storage, "a.txt").exists())
        assertEquals(emptyList<String>(), storage.list()!!.toList())
    }
}

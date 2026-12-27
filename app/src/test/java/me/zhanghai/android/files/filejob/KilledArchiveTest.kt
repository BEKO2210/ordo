/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.net.Uri
import android.system.OsConstants
import java.io.File
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.backup.BACKUP_VAULT_FOLDER
import me.zhanghai.android.files.provider.archive.ArchiveFileSystemProvider
import me.zhanghai.android.files.provider.archive.createArchiveRootPath
import me.zhanghai.android.files.provider.linux.SyscallLog
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import me.zhanghai.android.files.testing.DiskSteps
import me.zhanghai.android.files.vault.Vault
import me.zhanghai.android.libarchive.Archive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Archives and backups, stopped at every step; libarchive itself is java.util.zip here ([ShadowZipReadArchive]). */
class KilledArchiveTest : KillTestBase() {
    private fun text(name: String) = name.repeat(9_000 / name.length)

    private val contents = listOf("a.txt", "deep/b.txt", "deep/c.txt").associateWith { text(it) }

    // Whether the user was asked and left a file out: then it is rightly missing in the archive.
    private var hasAsked = false

    private fun FileJob.go() {
        hasAsked = false
        runJob(ScriptedPrompts().apply {
            answerConflicts(FileJobConflictAction.MERGE_OR_REPLACE, true)
            onError = { _, _ ->
                hasAsked = true
                ErrorResult(FileJobErrorAction.NEGATIVE, false)
            }
        })
    }

    private fun stopAtEveryStep(rules: Rules, action: () -> Unit) {
        val disk = DiskSteps(listOf(storage, card, application.noBackupFilesDir)).take()
        killAtEveryStep(rules, false, action)
        disk.putBack()
        killAtEveryStep(rules, true, action)
        disk.putBack()
        failAtEveryStep(rules, action)
        disk.putBack()
        action()
    }

    @Test
    fun anArchiveIsWholeOrNotThere() {
        contents.forEach { (name, text) -> file("Trip/$name", text, storage) }
        val whole = contents.mapKeys { "Trip/" + it.key }
        stopAtEveryStep(Rules(contents.values.map { it.toByteArray() }, isWhole = { path, bytes ->
            path.endsWith(".zip") && runCatching {
                unzip(File(folder.root, "check.zip").apply { writeBytes(bytes) }).filterValues { it != "/" }
                    .let { it == whole || hasAsked && whole.entries.containsAll(it.entries) }
            }.getOrDefault(false)
        })) {
            ArchiveFileJob(
                listOf(File(storage, "Trip").linux), File(card, "trip.zip").linux, Archive.FORMAT_ZIP, Archive.FILTER_NONE,
                null
            ).go()
        }
        assertEquals(whole, unzip(File(card, "trip.zip")).filterValues { it != "/" })
    }

    @Test
    fun anExtractedFileIsWholeOrNotThere() {
        runCatching { FileSystemProvider.installProvider(ArchiveFileSystemProvider) }
        val archive = File(folder.root, "trip.zip")
        archive.writeBytes(zipBytes(*contents.map { it.key to it.value }.toTypedArray()))
        val old = file("trip/deep/b.txt", "the old b", card).readBytes()
        stopAtEveryStep(Rules(emptyList(), contents.values.map { it.toByteArray() } + old, isSourceKept = true, check = {
            "neither the old nor the new b.txt".takeIf { _ -> File(card, "trip/deep/b.txt").path !in it }
        })) { CopyFileJob(listOf(archive.linux.createArchiveRootPath()), card.linux).go() }
        assertEquals(contents, tree(File(card, "trip")).filterValues { it != "/" })
    }

    /** What is there stays as it is, what comes back is whole, and the backup itself is never touched. */
    @Test
    fun aRestoredFileIsWholeOrNotThere() {
        val kept = file("a.txt", "written since", storage).readBytes()
        val secret = text("secret")
        val backup = File(folder.root, "backup.zip")
        backup.writeBytes(
            zipBytes(
                "$BACKUP_VAULT_FOLDER/" to null, *contents.map { it.key to it.value }.toTypedArray(),
                "$BACKUP_VAULT_FOLDER/DCIM/secret.txt" to secret
            )
        )
        val before = backup.readBytes()
        stopAtEveryStep(Rules(listOf(kept), (contents.values + secret).map { it.toByteArray() })) {
            RestoreBackupJob(
                Uri.fromFile(backup), null, contents.size, contents.values.sumOf { it.length }.toLong(), 1, true
            ).go()
        }
        assertArrayEquals(before, backup.readBytes())
        assertEquals("written since", File(storage, "a.txt").readText())
        assertTrue(contents.values.all { it in tree(storage).values })
        assertEquals(1, Vault.store.entries().size)
    }

    /** The originals are often deleted next. */
    @Test
    fun theNameOfAnArchiveIsOnTheDiskAtTheEnd() {
        contents.forEach { (name, text) -> file("Trip/$name", text, card) }
        assertNamesAreSynced {
            ArchiveFileJob(
                listOf(File(card, "Trip").linux), File(storage, "trip.zip").linux, Archive.FORMAT_ZIP, Archive.FILTER_NONE, null
            ).go()
        }
    }

    /** The backup is often deleted next. */
    @Test
    fun theNamesOfRestoredFilesAreOnTheDiskAtTheEnd() {
        val backup = File(folder.root, "backup.zip")
        backup.writeBytes(zipBytes("$BACKUP_VAULT_FOLDER/" to null, *contents.map { it.key to it.value }.toTypedArray()))
        assertNamesAreSynced {
            RestoreBackupJob(
                Uri.fromFile(backup), null, contents.size, contents.values.sumOf { it.length }.toLong(), 0
            ).go()
        }
        assertTrue(File(storage, "deep/c.txt").isFile)
    }

    /** A folder made for the restore is a new name too, and lost with all in it without a sync of the folder above. */
    @Test
    fun restoredFoldersAreOnTheDiskAtTheEnd() {
        assertEquals(listOf("one/two", "other", "one", ""), foldersSyncedByRestoring("one/two/a.txt", "one/b.txt", "other/c.txt"))
    }

    /** Thousands of folders on a slow card. */
    @Test
    fun aCancelStopsTheSyncOfRestoredFolders() {
        SyscallLog.before = { if (it.startsWith("fsync ${storage.path}")) Thread.currentThread().interrupt() }
        assertEquals(1, foldersSyncedByRestoring("one/a.txt", "two/b.txt", "three/c.txt").size)
    }

    /** Not every driver for cards says EINVAL when it cannot sync a folder: what was restored is no failure then. */
    @Test
    fun aCardThatCannotSyncAFolderFailsNothing() {
        for (errno in listOf(OsConstants.EINVAL, OsConstants.ENOTSUP, OsConstants.ENOSYS)) {
            tree(storage).keys.forEach { File(storage, it).deleteRecursively() }
            SyscallLog.before = { if (it.startsWith("fsync ${storage.path}")) throw SyscallException("fsync", errno) }
            assertEquals("errno $errno", 3, foldersSyncedByRestoring("one/a.txt", "two/b.txt").size)
        }
        assertEquals(3, setOf(OsConstants.EINVAL, OsConstants.ENOTSUP, OsConstants.ENOSYS).size)
    }

    private fun foldersSyncedByRestoring(vararg names: String): List<String> {
        val texts = names.associateWith { text(it) }
        val backup = File(folder.root, "backup.zip")
        backup.writeBytes(zipBytes("$BACKUP_VAULT_FOLDER/" to null, *texts.map { it.key to it.value }.toTypedArray()))
        SyscallLog.calls.clear()
        RestoreBackupJob(Uri.fromFile(backup), null, texts.size, texts.values.sumOf { it.length }.toLong(), 0).go()
        texts.forEach { (name, text) -> assertEquals(text, File(storage, name).readText()) }
        return SyscallLog.calls.filter { it.startsWith("fsync ${storage.path}") }
            .map { it.removePrefix("fsync ${storage.path}").removePrefix("/") }
    }

    /** Shorter than announced: a damaged archive must not become a file that looks whole, nor replace one. */
    @Test
    fun aDamagedEntryIsNotExtracted() {
        runCatching { FileSystemProvider.installProvider(ArchiveFileSystemProvider) }
        val archive = File(folder.root, "trip.zip")
        archive.writeBytes(
            zipBytes("a.txt" to "whole", "b.txt" to "cut", "c.txt" to "cut", comments = mapOf("b.txt" to "size=9", "c.txt" to "size=9"))
        )
        file("trip/b.txt", "the old b", card)
        CopyFileJob(listOf(archive.linux.createArchiveRootPath()), card.linux).go()
        assertTrue(hasAsked)
        assertEquals(mapOf("a.txt" to "whole", "b.txt" to "the old b"), tree(File(card, "trip")))
    }

    /** Whichever byte is wrong: nothing half comes out, and the vault keeps what it has. */
    @Test
    fun aDamagedVaultFileIsNotRestored() {
        val picture = put(storage, "a.jpg")
        MoveToVaultJob(listOf(picture.linux)).runJobOk()
        val entry = Vault.store.entries().single()
        val content = File(File(application.noBackupFilesDir, "vault"), entry.id)
        val whole = content.readBytes()
        for (damaged in listOf(whole.copyOf(whole.size / 2), whole.copyOf(whole.size - 1), byteArrayOf()) +
            listOf(1, 50, whole.size / 2, whole.size - 1).map { at -> whole.copyOf().also { it[at] = (it[at] + 1).toByte() } }) {
            content.writeBytes(damaged)
            RestoreVaultJob(listOf(entry)).go()
            assertTrue(hasAsked)
            assertEquals(emptyList<String>(), storage.list()!!.toList())
            assertArrayEquals(damaged, content.readBytes())
        }
        content.writeBytes(whole)
        RestoreVaultJob(listOf(entry)).go()
        assertArrayEquals(bytes("a.jpg"), picture.readBytes())
    }
}

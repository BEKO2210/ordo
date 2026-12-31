/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.system.OsConstants
import java.io.File
import java.io.IOException
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.cleanUpLeftOverPartFiles
import me.zhanghai.android.files.provider.common.partFileJournal
import me.zhanghai.android.files.provider.common.toJournalString
import me.zhanghai.android.files.provider.linux.SyscallLog
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import me.zhanghai.android.files.testing.DiskSteps
import me.zhanghai.android.files.vault.Vault
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultRestoreSafetyTest : KillTestBase() {
    private val journal get() = File(application.noBackupFilesDir, "part-files")
    private val staging get() = File(journal.path + ".new")

    @Test
    fun theFileAndDirectoryOfTheJournalAreSyncedBeforeOpeningPlaintext() {
        val target = File(storage, "private.txt")
        val entry = Vault.store.add(target.path, "private".byteInputStream())
        val part = ForeignCopyMove.partFile(target.linux)
        val events = mutableListOf<String>()
        SyscallLog.before = { call ->
            if (call == "fsync " + journal.parent && journal.isFile && part.toString() in journal.readText()) {
                events += "directory"
            }
            if (call == "open exclusively $part") events += "open"
        }
        DiskSteps.watch({ call ->
            if (call.method == "io.FileDescriptor.sync" && staging.isFile && part.toString() in staging.readText()) {
                events += "file"
            }
            if (call.renameTarget == journal && part.toString() in staging.readText()) events += "rename"
        }) { RestoreVaultJob(listOf(entry)).runJobOk() }
        assertEquals(listOf("file", "rename", "directory", "open"), events)
        assertEquals("private", target.readText())
    }

    @Test
    fun anOrdinaryCopyCannotReplaceTheSyncedJournalWithAnUnsyncedOne() {
        val part = ForeignCopyMove.partFile(File(storage, "private.txt").linux)
        val parts = checkNotNull(partFileJournal)
        val record = parts.recordVaultPart(part)
        val other = File(storage, ".other.ordo-part")
        val events = mutableListOf<String>()
        SyscallLog.before = { call ->
            if (call == "fsync " + journal.parent && record in journal.readLines()) events += "directory"
        }
        DiskSteps.watch({ call ->
            if (call.method == "io.FileDescriptor.sync" && staging.isFile && record in staging.readLines()) {
                events += "file"
            }
        }) {
            parts.record(other.path)
            parts.forget(other.path)
        }
        assertEquals(listOf("file", "directory", "file", "directory"), events)
        parts.forget(record)
    }

    @Test
    fun neitherKindOfPendingRecordCanDeleteTheOtherKindsLiveCopy() {
        val part = ForeignCopyMove.partFile(File(storage, "private.txt").linux)
        val parts = checkNotNull(partFileJournal)
        for (vaultLive in listOf(false, true)) {
            val vault = parts.recordVaultPart(part)
            parts.record(part.toJournalString())
            val (pending, live) = if (vaultLive) part.toJournalString() to vault else vault to part.toJournalString()
            parts.release(pending)
            part.toFile().writeText("in use")
            assertTrue(part.toFile().setLastModified(1))
            cleanUpLeftOverPartFiles()
            assertEquals("in use", part.toFile().readText())
            parts.release(live)
            cleanUpLeftOverPartFiles()
            assertFalse(part.toFile().exists())
            assertTrue(journal.readLines().isEmpty())
        }
    }

    @Test
    fun aFailedDirectorySyncAfterRenameKeepsTheCleanupRecordAndVaultCopy() {
        val target = File(storage, "private.txt")
        val entry = Vault.store.add(target.path, "private".byteInputStream())
        val part = ForeignCopyMove.partFile(target.linux)
        SyscallLog.before = { call ->
            if (call == "fsync " + target.parent && target.exists()) {
                throw SyscallException("fsync", OsConstants.EIO)
            }
        }
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
        RestoreVaultJob(listOf(entry)).runJobOk(prompts)
        SyscallLog.before = {}
        assertEquals(1, prompts.errors.size)
        assertEquals(entry.id, Vault.store.entries().single().id)
        assertTrue(part.toJournalString() in journal.readText())
        cleanUpLeftOverPartFiles()
        assertTrue(journal.readLines().isEmpty())
        assertEquals("private", target.readText())
    }

    @Test
    fun neitherAFailedFileSyncNorAnUnsupportedDirectorySyncAllowsPlaintext() {
        val target = File(storage, "private.txt")
        val entry = Vault.store.add(target.path, "private".byteInputStream())
        for (failFile in listOf(true, false)) {
            var refused = false
            SyscallLog.before = { call ->
                if (!failFile && call == "fsync " + journal.parent && journal.isFile &&
                    ".ordo-part" in journal.readText()) {
                    refused = true
                    throw SyscallException("fsync", OsConstants.EINVAL)
                }
            }
            val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
            DiskSteps.watch({ call ->
                if (failFile && call.method == "io.FileDescriptor.sync" && staging.isFile) {
                    refused = true
                    call.fail(IOException("sync"))
                }
            }) { RestoreVaultJob(listOf(entry)).runJobOk(prompts) }
            assertTrue(refused)
            assertEquals(1, prompts.errors.size)
            assertFalse(SyscallLog.calls.any { it.startsWith("open ") && ".ordo-part" in it })
            assertTrue(!journal.exists() || journal.readLines().isEmpty())
            assertTrue(storage.list()!!.isEmpty())
            assertEquals(entry.id, Vault.store.entries().single().id)
        }
    }

    @Test
    fun aFutureOriginalDateCannotProtectAbandonedPlaintextOrEndangerALiveCopy() {
        val target = File(storage, "future.txt")
        val nextStart = System.currentTimeMillis() + 60_000
        val future = nextStart + 86_400_000
        val entry = Vault.store.add(target.path, "private".byteInputStream(), kept = mapOf("modified" to "$future"))
        val part = ForeignCopyMove.partFile(target.linux).toFile()
        fun clean() = partFileJournal!!.cleanUp(nextStart, { File(it).name }, { File(it).exists() },
            { File(it).lastModified() }, { assertTrue(File(it).delete()) })
        var interrupted = false
        SyscallLog.before = { call ->
            if (call == "rename $part -> $target") {
                clean()
                assertEquals("private", part.readText())
                interrupted = true
                throw IOException("rename failed")
            }
            if (call == "remove $part") throw IOException("storage unavailable")
        }
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
        RestoreVaultJob(listOf(entry)).runJobOk(prompts)
        SyscallLog.before = {}
        assertTrue(interrupted)
        assertEquals("private", part.readText())
        assertEquals(entry.id, Vault.store.entries().single().id)
        startAgain()
        clean()
        assertFalse(part.exists())
        assertTrue(journal.readLines().isEmpty())
        RestoreVaultJob(listOf(entry)).runJobOk()
        assertEquals(future, target.lastModified())
        assertEquals("private", target.readText())
    }

    @Test
    fun aPrivateRecipeAtTheOriginalDateCannotAttachToARestoredPicture() {
        val picture = File(storage, "photo.jpg").apply { writeText("picture") }
        assertTrue(picture.setLastModified(1_600_000_000_000))
        val kept = mapOf("modified" to picture.lastModified().toString())
        val sidecar = ImageFileUnits.store.privateSidecarFor(picture.toPath()).toFile()
        sidecar.parentFile!!.mkdirs()
        sidecar.writeText("some other recipe")
        try {
            val entry = Vault.store.add(picture.path, "picture".byteInputStream(), kept = kept)
            assertTrue(picture.delete())
            RestoreVaultJob(listOf(entry)).runJobOk()
            assertFalse(picture.exists())
            assertEquals("picture", File(storage, "photo (1).jpg").readText())
            assertEquals("some other recipe", sidecar.readText())
        } finally {
            sidecar.delete()
        }
    }

    @Test
    fun aRecipeNeverStartsWithoutItsOwnDurableRecord() {
        val picture = File(storage, "photo.jpg")
        val entry = Vault.store.add(picture.path, "picture".byteInputStream(), kept = mapOf("edit" to "recipe"))
        var refused = false
        SyscallLog.before = { call ->
            if (call == "fsync " + journal.parent && journal.isFile && ".tmp" in journal.readText()) {
                refused = true
                throw SyscallException("fsync", OsConstants.EIO)
            }
        }
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
        RestoreVaultJob(listOf(entry)).runJobOk(prompts)
        assertTrue(refused)
        assertEquals(1, prompts.errors.size)
        assertEquals(entry.id, Vault.store.entries().single().id)
        assertEquals(listOf(picture), storage.listFiles()!!.toList())
    }

    @Test
    fun aRecipeCanBeRecoveredAfterACrashEvenWithSpecialFolderNames() {
        for (name in listOf("line\nbreak", "line\rbreak", "real\uFFFD")) {
            val directory = dir(name, storage)
            val picture = File(directory, "private.jpg")
            val edit = File(picture.path + EditRecipeStore.SUFFIX)
            val entry = Vault.store.add(picture.path, "picture".byteInputStream(), kept = mapOf("edit" to "recipe"))
            var snapshot: Pair<File, String>? = null
            DiskSteps.watch({ call ->
                if (call.renameTarget == edit) {
                    val part = directory.listFiles()!!.single { ForeignCopyMove.isPartFileName(it.name) }
                    assertEquals("recipe", part.readText())
                    snapshot = part to journal.readText()
                }
            }) { RestoreVaultJob(listOf(entry)).runJobOk() }
            val (part, record) = checkNotNull(snapshot)
            assertEquals(1, record.lines().count { part.linux.toJournalString() in it })
            assertTrue(journal.readLines().isEmpty())
            // Replay the disk state just before publication. Keep the final file as a bystander.
            journal.writeText(record)
            part.writeText("recipe")
            assertTrue(part.setLastModified(1))
            startAgain()
            cleanUpLeftOverPartFiles()
            assertFalse(part.exists())
            assertEquals("recipe", edit.readText())
            assertTrue(journal.readLines().isEmpty())
        }
    }
}

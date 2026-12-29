/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import io.mockk.verify
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java8.nio.file.Paths
import kotlin.random.Random
import me.zhanghai.android.files.R
import me.zhanghai.android.files.provider.common.PartFileJournal
import me.zhanghai.android.files.provider.common.partFileJournal
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.trash.TrashEntry
import me.zhanghai.android.files.vault.Vault
import me.zhanghai.android.files.vault.VaultSession
import me.zhanghai.android.files.vault.clearVault
import me.zhanghai.android.files.vault.vaultDirectory
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Putting files back from the trash and the vault, and deleting into the trash. Those jobs name the original
 * location with Paths.get(), the device's Linux file system; here that is the test file system on the same folders.
 */
class RestoreFileJobTest : FileJobTestBase() {
    @Before
    fun useTestFileSystemForPathsGet() {
        mockkStatic(Paths::class)
        every { Paths.get(any<String>(), *anyVararg<String>()) } answers { fs.getPath(firstArg()) }
        clearVault()
        VaultSession.unlock {}
    }

    @After
    fun restorePathsGet() {
        VaultSession.lock()
        unmockkStatic(Paths::class)
        unmockkObject(Trash)
        clearVault()
    }

    private fun trashed(name: String, content: String): TrashEntry =
        TrashEntry("1-$name", folder.root.path, File(folder.root, "docs/$name").path, 1).also {
            it.file.parentFile!!.mkdirs()
            it.infoFile.parentFile!!.mkdirs()
            it.file.writeText(content)
            it.infoFile.writeText("info")
        }

    /** The notification is on the lock screen and stays in the notification history: it counts, but names nothing. */
    @Test
    fun disablingTrashAfterConfirmationCannotTurnAMoveIntoDeletion() {
        mockkObject(Trash)
        every { Trash.isEnabled } returns false
        every { Trash.moveToTrashEntry(any()) } answers {
            TrashEntry("test", folder.root.path, firstArg<java8.nio.file.Path>().toString(), 1)
        }
        val doc = file("docs/a.txt").path()
        val other = file("docs/b.txt")
        DeleteFileJob(listOf(doc, other.path()), confirmedTrash = setOf(doc)).runJobOk()
        verify { Trash.moveToTrashEntry(doc) }
        assertFalse(other.exists())
    }

    @Test
    fun onlyTheCurrentWindowCanSubmitARestoreButAnAcceptedJobSurvivesRelocking() {
        val entry = Vault.store.add(File(folder.root, "docs/a.txt").path, "vault".byteInputStream())
        val session = VaultSession.current()!!
        val queued = RestoreVaultJob.accept(listOf(entry), session)!!
        VaultSession.lock()
        VaultSession.unlock {}
        org.junit.Assert.assertNull(RestoreVaultJob.accept(listOf(entry), session))
        assertTrue(docs().isEmpty())
        assertEquals(listOf(entry.id), Vault.store.entries().map { it.id })
        queued.runJobOk()
        assertEquals(mapOf("a.txt" to "vault"), docs())
        assertTrue(Vault.store.entries().isEmpty())
    }

    @Test
    fun lockingMidCopyStillPublishesTheWholeRestoreBeforeRemovingTheVaultCopy() {
        val target = File(folder.root, "docs/large.bin")
        val bytes = Random(31).nextBytes(1024 * 1024)
        val entry = Vault.store.add(target.path, bytes.inputStream())
        val next = Vault.store.add(File(folder.root, "docs/next").path, "next".byteInputStream())
        var locked = false
        var published = false
        fs.afterChannelWrite = { part ->
            if (!locked) {
                assertTrue(File(part.toString()).length() in 1L until bytes.size.toLong())
                assertFalse(target.exists())
                VaultSession.lock()
                locked = true
            }
        }
        fs.afterMove = { path ->
            if (path == target.path()) {
                assertArrayEquals(bytes, target.readBytes())
                assertTrue(Vault.store.entries().any { it.id == entry.id })
                published = true
            }
        }
        RestoreVaultJob.accept(listOf(entry, next), VaultSession.current()!!)!!.runJobOk()
        assertTrue(locked && published)
        assertArrayEquals(bytes, target.readBytes())
        assertEquals("next", File(next.originalPath).readText())
        assertTrue(Vault.store.entries().isEmpty())
    }

    @Test
    fun anExplicitInterruptStillCancelsAnAcceptedRestore() {
        val target = File(folder.root, "docs/large.bin")
        val entry = Vault.store.add(target.path, ByteArray(256 * 1024).inputStream())
        fs.afterChannelWrite = { Thread.currentThread().interrupt() }
        RestoreVaultJob.accept(listOf(entry), VaultSession.current()!!)!!.runJobOk()
        assertTrue(docs().isEmpty())
        assertEquals(listOf(entry.id), Vault.store.entries().map { it.id })
    }

    @Test
    fun theNamesOfVaultFilesStayOutOfTheProgressNotification() {
        val files = listOf("secret-a.txt", "secret-b.txt").map { file("docs/$it") }
        val texts = recordNotificationTexts()

        MoveToVaultJob(files.map { it.path() }).runJobOk()

        assertTrue("$texts", texts.containsAll(listOf("1 / 2", "2 / 2")))
        assertEquals(emptyList<String>(), texts.filter { "secret" in it })

        val restoreTexts = texts.size
        val entries = Vault.store.entries()
        assertEquals(2, entries.size)
        RestoreVaultJob(entries).runJobOk()

        assertTrue("$texts", texts.drop(restoreTexts).containsAll(listOf("1 / 2", "2 / 2")))
        assertEquals(emptyList<String>(), texts.filter { "secret" in it })
        assertEquals(setOf("secret-a.txt", "secret-b.txt"), docs().keys)
    }

    private fun docs(): Map<String, String> = tree(dir("docs"))

    @Test
    fun deletingOnlyATrashRecordKeepsItAndReportsTheSkip() {
        val entry = trashed("photo.jpg", "only copy")
        val record = entry.infoFile.path()
        val payload = entry.file
        mockkObject(Trash)
        every { Trash.payloadOf(record) } returns payload
        val job = DeleteFileJob(listOf(record), permanently = true)

        job.runJobOk()

        assertEquals("only copy", entry.file.readText())
        assertTrue(entry.infoFile.isFile)
        assertEquals("1 skipped.", job.summary())
        val notice = org.robolectric.Shadows.shadowOf(controller.get()
            .getSystemService(android.app.NotificationManager::class.java)).getNotification(job.id.inv())
        assertEquals("1 skipped.", notice?.extras?.getCharSequence(android.app.Notification.EXTRA_TITLE)?.toString())
    }

    @Test
    fun aDeleteQuestionClaimsOnlyItsEntryAndReleasesItOnSkipOrCancel() {
        mockkObject(Trash)
        me.zhanghai.android.files.settings.Settings.TRASH_RETENTION_DAYS.putValue("30")
        for (answer in listOf(FileJobErrorAction.NEGATIVE, FileJobErrorAction.NEUTRAL, FileJobErrorAction.CANCELED)) {
            val entry = trashed("held-$answer.jpg", "only copy")
            val other = trashed("other-$answer.jpg", "other copy")
            val deleted = trashed("deleted-$answer.jpg", "delete this copy")
            val expired = trashed("expired-$answer.jpg", "expired copy")
            every { Trash.payloadOf(any()) } answers {
                val path = firstArg<java8.nio.file.Path>().toString()
                listOf(entry, other, deleted, expired).firstOrNull {
                    path == it.file.path || path == it.infoFile.path
                }?.file
            }
            every { Trash.scan() } returns me.zhanghai.android.files.trash.TrashScan(
                listOf(entry, expired).map { TrashEntry(it.id, it.root, it.originalPath, 1_704_067_200_000L) }, emptyList()
            )
            fs.beforeDelete = { if (it == entry.file.path()) throw IOException("cannot delete") }
            val prompts = ScriptedPrompts().apply {
                onError = { _, _ ->
                    assertFalse("A question must not hold the trash monitor", Thread.holdsLock(Trash.entryLock))
                    val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
                    try {
                        worker.submit {
                            RestoreTrashJob(listOf(other)).runJobOk()
                            DeleteFileJob(listOf(deleted.file.path(), deleted.infoFile.path()), true).runJobOk()
                            val skip = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
                            RestoreTrashJob(listOf(entry)).runJobOk(skip)
                            assertEquals(1, skip.errors.size)
                            val competing = DeleteFileJob(listOf(entry.file.path(), entry.infoFile.path()), true)
                            competing.runJobOk()
                            assertEquals("2 skipped.", competing.summary())
                            Trash.purgeExpired(Long.MAX_VALUE / 2)
                        }.get(20, java.util.concurrent.TimeUnit.SECONDS)
                    } catch (e: Exception) {
                        throw AssertionError("Another entry must finish while the question waits", e)
                    } finally {
                        worker.shutdownNow()
                    }
                    assertEquals("other copy", File(other.originalPath).readText())
                    assertFalse(deleted.file.exists())
                    assertFalse(deleted.infoFile.exists())
                    assertFalse(expired.file.exists())
                    assertEquals("only copy", entry.file.readText())
                    assertTrue(entry.infoFile.exists())
                    ErrorResult(answer, false)
                }
            }

            DeleteFileJob(listOf(entry.file.path()), permanently = true).runJobOk(prompts)
            assertEquals(1, prompts.errors.size)

            fs.beforeDelete = {}
            RestoreTrashJob(listOf(entry)).runJobOk()
            assertEquals("only copy", File(entry.originalPath).readText())
            assertFalse(entry.infoFile.exists())
        }
    }

    @Test
    fun aTrashRecordGoneSinceTheScanIsNoError() {
        val entry = trashed("photo.jpg", "restored meanwhile")
        val payload = entry.file
        val info = entry.infoFile
        mockkObject(Trash)
        every { Trash.payloadOf(any()) } answers {
            // Another job finishes with this entry right now.
            payload.delete()
            info.delete()
            payload
        }

        DeleteFileJob(listOf(info.path()), permanently = true).runJobOk()
    }

    @Test
    fun restoreFromTrashPutsTheFileBackAndForgetsIt() {
        val entry = trashed("a.txt", "data")

        RestoreTrashJob(listOf(entry)).runJobOk()

        assertEquals(mapOf("a.txt" to "data"), docs())
        assertFalse(entry.file.exists())
        assertFalse(entry.infoFile.exists())
    }

    @Test(timeout = 60_000)
    fun restoringAClaimedEntryReportsAnErrorWhileManualDeletionContinues() {
        val entry = trashed("album", "").apply {
            file.delete()
            file.mkdirs()
        }
        file("a.jpg", "first", entry.file)
        file("b.jpg", "second", entry.file)
        val payload = entry.file
        val payloadPath = payload.path()
        val recordPath = entry.infoFile.path()
        mockkObject(Trash)
        every { Trash.payloadOf(payloadPath) } returns payload
        every { Trash.payloadOf(recordPath) } returns payload
        val firstDeleted = CountDownLatch(1)
        val continueDeleting = CountDownLatch(1)
        val restorationFinished = CountDownLatch(1)
        val failure = AtomicReference<Throwable>()
        fs.afterDelete = { path ->
            if (path.parent == entry.file.path() && firstDeleted.count > 0) {
                firstDeleted.countDown()
                check(continueDeleting.await(30, TimeUnit.SECONDS))
            }
        }
        val deletion = Thread {
            try {
                DeleteFileJob(listOf(entry.file.path(), entry.infoFile.path()), true).runJobOk()
            } catch (e: Throwable) {
                failure.set(e)
            }
        }
        val restore = RestoreTrashJob(listOf(entry))
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
        val restoration = Thread {
            try {
                restore.runJobOk(prompts)
            } catch (e: Throwable) {
                failure.set(e)
            } finally {
                restorationFinished.countDown()
            }
        }
        deletion.start()
        try {
            assertTrue(firstDeleted.await(10, TimeUnit.SECONDS))
            restoration.start()
            assertTrue(restorationFinished.await(20, TimeUnit.SECONDS))
            failure.get()?.let { throw it }
            assertTrue(restore.restoredPaths.isEmpty())
            assertEquals(listOf(string(R.string.file_job_restore_trash_error_title)), prompts.errors)
            assertFalse(File(entry.originalPath).exists())
            assertTrue(entry.file.exists())
            assertTrue(entry.infoFile.exists())
        } finally {
            continueDeleting.countDown()
            deletion.join(10_000)
            restoration.join(10_000)
        }
        failure.get()?.let { throw it }
        assertFalse(deletion.isAlive)
        assertFalse(restoration.isAlive)
        assertTrue(restore.restoredPaths.isEmpty())
        assertEquals(1, prompts.errors.size)
        assertFalse(File(entry.originalPath).exists())
        assertFalse(entry.file.exists())
        assertFalse(entry.infoFile.exists())
    }

    @Test
    fun skippingATrashPayloadKeepsItsRestoreRecord() {
        val entry = trashed("a.txt", "only copy")
        val payload = entry.file
        val payloadPath = payload.path()
        val recordPath = entry.infoFile.path()
        mockkObject(Trash)
        every { Trash.payloadOf(payloadPath) } returns payload
        every { Trash.payloadOf(recordPath) } returns payload
        fs.beforeDelete = { path ->
            if (path == entry.file.path()) throw IOException("Cannot delete payload")
        }
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

        DeleteFileJob(listOf(entry.file.path(), entry.infoFile.path()), true).runJobOk(prompts)

        assertEquals(1, prompts.errors.size)
        assertEquals("only copy", entry.file.readText())
        assertEquals("info", entry.infoFile.readText())
        fs.beforeDelete = {}
        val restore = RestoreTrashJob(listOf(entry))
        restore.runJobOk()
        assertEquals(listOf(Paths.get(entry.originalPath)), restore.restoredPaths)
        assertEquals("only copy", File(entry.originalPath).readText())
    }

    @Test
    fun restoreFromTrashNeverOverwritesAFileWithTheSameName() {
        val entry = trashed("a.txt", "trashed")
        file("docs/a.txt", "newer")

        RestoreTrashJob(listOf(entry)).runJob()
        android.os.Looper.getMainLooper().let { org.robolectric.Shadows.shadowOf(it).idle() }

        assertEquals(mapOf("a.txt" to "newer", "a (1).txt" to "trashed"), docs())
        // The renamed result is announced, so the file does not seem lost.
        assertEquals(
            "“a.txt” already exists here. Restored as “a (1).txt”.",
            org.robolectric.shadows.ShadowToast.getTextOfLatestToast()
        )
    }

    @Test
    fun severalRenamedFilesAreAnnouncedInOneToast() {
        // Android keeps at most five queued toasts: one per file lost the rest (#411).
        val entries = listOf("a.txt", "b.txt", "c.txt").map { name ->
            file("docs/$name", "newer")
            trashed(name, "trashed")
        }

        RestoreTrashJob(entries).runJob()
        android.os.Looper.getMainLooper().let { org.robolectric.Shadows.shadowOf(it).idle() }

        assertEquals(1, org.robolectric.shadows.ShadowToast.shownToastCount())
        assertEquals(
            "3 files were restored under new names because their names were already taken.",
            org.robolectric.shadows.ShadowToast.getTextOfLatestToast()
        )
    }

    @Test
    fun restoreFromTrashThatFailsIsSkippedOrCancelled() {
        val gone = trashed("gone.txt", "x").apply { file.delete() }
        val second = trashed("b.txt", "b")
        val skip = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

        RestoreTrashJob(listOf(gone, second)).runJobOk(skip)

        assertEquals(listOf(string(R.string.file_job_restore_trash_error_title)), skip.errors)
        assertEquals(mapOf("b.txt" to "b"), docs())
        assertTrue(gone.infoFile.exists())

        val third = trashed("c.txt", "c")
        val cancel = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEUTRAL) }
        RestoreTrashJob(listOf(gone, third)).runJobOk(cancel)

        assertEquals(mapOf("b.txt" to "b"), docs())
        assertTrue(third.file.exists())
    }

    @Test
    fun restoreFromTrashReportsARestoreError() {
        val gone = trashed("gone.txt", "x").apply { file.delete() }
        val prompts = ScriptedPrompts()
        var message = ""
        prompts.onError = { _, text ->
            message = text
            ErrorResult(FileJobErrorAction.NEGATIVE, false)
        }

        RestoreTrashJob(listOf(gone)).runJobOk(prompts)

        assertEquals(listOf(string(R.string.file_job_restore_trash_error_title)), prompts.errors)
        assertTrue(message, message.startsWith("There was an error restoring “gone.txt”."))
        assertFalse(message, message.contains("deleting"))
    }

    @Test
    fun restoreFromVaultWritesTheFileAndThenDropsTheVaultCopy() {
        val bytes = Random(11).nextBytes(90_000)
        val entry = Vault.store.add(File(folder.root, "docs/secret.bin").path, bytes.inputStream())

        // "docs" is gone as well and is created again.
        RestoreVaultJob(listOf(entry)).runJobOk()

        assertArrayEquals(bytes, File(folder.root, "docs/secret.bin").readBytes())
        assertEquals(setOf("secret.bin"), docs().keys)
        assertEquals(emptyList<Any>(), Vault.store.entries())
    }

    /** Else a power loss right after could take the new name, with the vault copy gone already. */
    @Test
    fun theRestoredNameIsOnDiskBeforeTheVaultCopyGoes() {
        val file = File(folder.root, "docs/secret.bin")
        val entry = Vault.store.add(file.path, "a".byteInputStream())
        var entriesAtSync = -1
        mockkObject(LinuxCopyMove)
        try {
            every { LinuxCopyMove.syncDirectoryOf(file.path) } answers {
                assertTrue(file.exists())
                entriesAtSync = Vault.store.entries().size
            }
            RestoreVaultJob(listOf(entry)).runJobOk()
        } finally {
            unmockkObject(LinuxCopyMove)
        }
        assertEquals(1, entriesAtSync)
        assertEquals(emptyList<Any>(), Vault.store.entries())
    }

    @Test
    fun aRetryAfterTheCopyDoesNotRestoreASecondOne() {
        val file = File(folder.root, "docs/secret.bin")
        val entry = Vault.store.add(file.path, "a".byteInputStream())
        var calls = 0
        mockkObject(LinuxCopyMove)
        try {
            every { LinuxCopyMove.syncDirectoryOf(file.path) } answers { if (calls++ == 0) throw IOException("sync") }
            RestoreVaultJob(listOf(entry)).runJobOk(ScriptedPrompts().apply { answerErrors(FileJobErrorAction.POSITIVE) })
        } finally {
            unmockkObject(LinuxCopyMove)
        }
        assertEquals(2, calls)
        assertEquals(setOf("secret.bin"), docs().keys)
        assertEquals(emptyList<Any>(), Vault.store.entries())
    }

    /** The vault copy is all that is left of it by then. */
    @Test
    fun aRetryRestoresAgainWhenTheRestoredFileIsReplacedOrGone() {
        val file = File(folder.root, "docs/secret.bin")
        val whatHappens = listOf<Pair<() -> Unit, Map<String, String>>>(
            // The same length, a few seconds later.
            { file.writeText("public"); file.setLastModified(file.lastModified() + 5_000); Unit } to mapOf("secret.bin" to "public", "secret (1).bin" to "secret"),
            { file.delete(); Unit } to mapOf("secret.bin" to "secret")
        )
        for ((change, expected) in whatHappens) {
            file.parentFile!!.deleteRecursively()
            val entry = Vault.store.add(file.path, "secret".byteInputStream())
            var calls = 0
            mockkObject(LinuxCopyMove)
            try {
                every { LinuxCopyMove.syncDirectoryOf(any<String>()) } answers {
                    if (calls++ == 0) {
                        change()
                        throw IOException("sync")
                    }
                }
                RestoreVaultJob(listOf(entry))
                    .runJobOk(ScriptedPrompts().apply { answerErrors(FileJobErrorAction.POSITIVE) })
            } finally {
                unmockkObject(LinuxCopyMove)
            }
            assertEquals(expected, docs())
        }
    }

    /** The name of the file it is written to first is longer, and a file name has at most 255 bytes. */
    @Test
    fun aFileWithAVeryLongNameComesBackFromTheVault() {
        val file = File(folder.root, "docs/${"a".repeat(251)}.txt")
        val entry = Vault.store.add(file.path, "a".byteInputStream())

        RestoreVaultJob(listOf(entry)).runJobOk()

        assertEquals("a", file.readText())
        assertEquals(emptyList<Any>(), Vault.store.entries())
    }

    @Test
    fun restoreFromVaultRecreatesSeveralMissingFolders() {
        val entry = Vault.store.add(File(folder.root, "docs/trip/day 1/a.txt").path, "a".byteInputStream())

        RestoreVaultJob(listOf(entry)).runJobOk()

        assertEquals("a", File(folder.root, "docs/trip/day 1/a.txt").readText())
    }

    @Test
    fun restoreFromTrashRecreatesSeveralMissingFolders() {
        val entry = TrashEntry("1-a", folder.root.path, File(folder.root, "docs/trip/day 1/a.txt").path, 1).also {
            it.file.parentFile!!.mkdirs()
            it.infoFile.parentFile!!.mkdirs()
            it.file.writeText("a")
            it.infoFile.writeText("info")
        }

        RestoreTrashJob(listOf(entry)).runJobOk()

        assertEquals("a", File(folder.root, "docs/trip/day 1/a.txt").readText())
    }

    @Test
    fun restoreFromVaultNeverOverwritesAFileWithTheSameName() {
        val entry = Vault.store.add(File(folder.root, "docs/a.txt").path, "vault".byteInputStream())
        file("docs/a.txt", "newer")

        RestoreVaultJob(listOf(entry)).runJobOk()

        assertEquals(mapOf("a.txt" to "newer", "a (1).txt" to "vault"), docs())
    }

    @Test(timeout = 60_000)
    fun restoreFromVaultNeverTouchesAFileUnderThePartName() {
        val entry = Vault.store.add(File(folder.root, "docs/a.txt").path, "vault".byteInputStream())
        val other = file("docs/.a.txt.ordo-part", "other")
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

        RestoreVaultJob(listOf(entry)).runJobOk(prompts)

        assertEquals(1, prompts.errors.size)
        assertEquals("other", other.readText())
        assertEquals(listOf(entry.id), Vault.store.entries().map { it.id })
        assertFalse(File(folder.root, "docs/a.txt").exists())
    }

    @Test(timeout = 60_000)
    fun restoreFromVaultNeverWritesThroughASymlinkUnderThePartName() {
        val entry = Vault.store.add(File(folder.root, "docs/a.txt").path, "vault".byteInputStream())
        val victim = file("victim.txt", "victim")
        dir("docs")
        java.nio.file.Files.createSymbolicLink(File(folder.root, "docs/.a.txt.ordo-part").toPath(), victim.toPath())
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

        RestoreVaultJob(listOf(entry)).runJobOk(prompts)

        assertEquals(1, prompts.errors.size)
        assertEquals("victim", victim.readText())
        assertEquals(listOf(entry.id), Vault.store.entries().map { it.id })
    }

    @Test
    fun restoreFromVaultThatCannotWriteKeepsTheVaultCopy() {
        val entry = Vault.store.add(File(folder.root, "docs/a.txt").path, "vault".byteInputStream())
        dir("docs").apply {
            setWritable(false)
            assumeLocked(canWrite())
        }
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

        RestoreVaultJob(listOf(entry)).runJobOk(prompts)

        assertEquals(1, prompts.errors.size)
        assertEquals(listOf(entry.id), Vault.store.entries().map { it.id })
        assertEquals(emptyMap<String, String>(), docs())
    }

    /** Else the job ends as if the file had left the vault, and it is still in there. */
    @Test
    fun restoreFromVaultThatCannotDropTheVaultCopySaysSo() {
        val entry = Vault.store.add(File(folder.root, "docs/a.txt").path, "vault".byteInputStream())
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
        vaultDirectory().setWritable(false)
        try {
            assumeLocked(vaultDirectory().canWrite())
            RestoreVaultJob(listOf(entry)).runJobOk(prompts)
        } finally {
            vaultDirectory().setWritable(true)
        }

        assertEquals(1, prompts.errors.size)
        assertEquals(mapOf("a.txt" to "vault"), docs())
        assertEquals(listOf(entry.id), Vault.store.entries().map { it.id })
    }

    @Test
    fun decryptedDataThatCannotBeDeletedKeepsItsRecordForTheNextStart() {
        val journalFile = File(folder.root, "part-files")
        mockkStatic(PART_FILE_JOURNAL)
        every { partFileJournal } returns PartFileJournal(journalFile)
        val entry = Vault.store.add(File(folder.root, "docs/a.txt").path, "vault".byteInputStream())
        val docs = dir("docs")
        val store = spyk(Vault.store)
        mockkObject(Vault)
        every { Vault.store } returns store
        // The storage turns read-only while the decrypted copy is being written.
        every { store.open(any()) } returns object : java.io.InputStream() {
            override fun read(): Int {
                docs.setWritable(false)
                throw IOException("Input/output error")
            }
        }
        try {
            RestoreVaultJob(listOf(entry)).runJobOk(ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) })
            assumeLocked(docs.canWrite())

            assertEquals(listOf(".a.txt.ordo-part"), docs.list()!!.toList())
            assertTrue(journalFile.readText(), journalFile.readText().contains(".a.txt.ordo-part"))
        } finally {
            docs.setWritable(true)
            unmockkObject(Vault)
            unmockkStatic(PART_FILE_JOURNAL)
        }
    }

    private fun trashThatFails() {
        mockkObject(Trash)
        every { Trash.isEnabled } returns true
        every { Trash.canTrash(any()) } returns true
        every { Trash.moveToTrashEntry(any()) } throws IOException("Trash is full")
    }

    @Test
    fun deleteMovesToTheTrashInsteadOfDeleting() {
        mockkObject(Trash)
        every { Trash.isEnabled } returns true
        every { Trash.canTrash(any()) } returns true
        every { Trash.moveToTrashEntry(any()) } answers {
            TrashEntry("test", folder.root.path, firstArg<java8.nio.file.Path>().toString(), 1)
        }
        val doc = file("docs/a.txt")

        DeleteFileJob(listOf(doc.path())).runJobOk()

        verify { Trash.moveToTrashEntry(doc.path()) }
        assertTrue(doc.exists())
    }

    @Test
    fun fileThatCannotReachTheTrashIsKeptWhenSkipped() {
        trashThatFails()
        val doc = file("docs/a.txt")
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.POSITIVE) }

        DeleteFileJob(listOf(doc.path())).runJobOk(prompts)

        assertEquals(listOf(string(R.string.file_job_trash_error_title)), prompts.errors)
        assertTrue(doc.exists())
    }

    @Test
    fun fileThatCannotReachTheTrashIsDeletedOnlyWhenTheUserSaysSo() {
        trashThatFails()
        val doc = file("docs/a.txt")
        val other = file("docs/b.txt")
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEUTRAL) }

        DeleteFileJob(listOf(doc.path(), other.path())).runJobOk(prompts)

        // "Delete permanently" is asked for every file, never applied to all.
        assertEquals(2, prompts.errors.size)
        assertEquals(emptyMap<String, String>(), docs())
    }

    @Test
    fun trashErrorsSkippedForAllOrCancelledKeepEverything() {
        trashThatFails()
        val doc = file("docs/a.txt")
        val other = file("docs/b.txt")
        val skipAll = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.POSITIVE, all = true) }

        DeleteFileJob(listOf(doc.path(), other.path())).runJobOk(skipAll)
        assertEquals(1, skipAll.errors.size)

        val cancel = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
        DeleteFileJob(listOf(doc.path(), other.path())).runJobOk(cancel)
        assertEquals(1, cancel.errors.size)

        val dismissed = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.CANCELED) }
        DeleteFileJob(listOf(doc.path(), other.path())).runJobOk(dismissed)
        assertEquals(2, dismissed.errors.size)

        assertEquals(mapOf("a.txt" to "docs/a.txt", "b.txt" to "docs/b.txt"), docs())
    }
}

private const val PART_FILE_JOURNAL = "me.zhanghai.android.files.provider.common.PartFileJournalKt"

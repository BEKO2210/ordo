/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.os.Looper
import io.mockk.every
import io.mockk.mockkObject
import java.io.File
import java.io.InterruptedIOException
import java.security.MessageDigest
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java8.nio.file.AccessDeniedException
import me.zhanghai.android.files.R
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.InPlaceWriteJournal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** The text editor's save asks before it replaces a file another app changed after it was read. */
class WriteChangedFileJobTest : FileJobTestBase() {
    private fun onOtherThread(action: () -> Unit) {
        val done = FutureTask(action)
        Thread(done).start()
        done.get(20, TimeUnit.SECONDS)
    }

    /** "Save as": only what the user saw under the name is replaced without another question. */
    @Test
    fun saveAsAsksAboutAnythingButWhatWasChosen() {
        val path = file("a.txt", "alt").path()
        val time = 1_700_000_000_000L
        fun put(text: String) = file("a.txt", text).setLastModified(time)
        put("alt")
        val seen = path.writeStamp()
        val none = WriteVersion(null, null, missing = true)
        val chosen = WriteVersion.of(path, seen!!)
        // None was there; the one that was seen; the same with another text of the same length and time; one that was not the one in the list; gone;
        // one too large to be told from another.
        val large = "x".repeat((1 shl 20) + 1)
        put(large)
        val chosenLarge = WriteVersion.of(path, path.writeStamp()!!)
        val cases = listOf<Triple<WriteVersion, String?, Boolean>>(
            Triple(none, "alt", true), Triple(chosen, "alt", false), Triple(chosen, "neu", true),
            Triple(WriteVersion.of(path, java8.nio.file.attribute.FileTime.fromMillis(1) to 3), "alt", true), Triple(none, null, false),
            Triple(chosenLarge, large, true)
        )
        for ((i, case) in cases.withIndex()) {
            val (chosen, now, asks) = case
            if (now == null) assertTrue(File(folder.root, "a.txt").delete()) else put(now)
            val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
            WriteFileJob(path, "meins".toByteArray(), null, chosen = chosen).runJobOk(prompts)
            assertEquals("$i", if (asks) 1 else 0, prompts.errors.size)
            assertEquals("$i", if (asks) now else "meins", File(folder.root, "a.txt").readText())
        }
    }

    @Test(timeout = 60_000)
    fun secondSaveChecksTheVersionAfterTheFirstFinishes() {
        val target = file("note.txt", "alt")
        val path = target.path()
        val alias = path.resolveSibling("./note.txt")
        val time = 1_700_000_000_000L
        val digest = MessageDigest.getInstance("SHA-256").digest(target.readBytes())
        // A second spelling of the name, and a writer outside Ordo that even preserves the stamp.
        for (writer in listOf(path, alias, null)) {
            target.writeText("alt")
            assertTrue(target.setLastModified(time))
            val stamp = checkNotNull(path.writeStamp())
            val results = mutableListOf<Boolean>()
            val a = writer?.let { WriteFileJob(it, "AAA".toByteArray(), { results += it }, null, stamp, digest) }
            val b = WriteFileJob(path, "BBB".toByteArray(), { results += it }, null, stamp, digest)
            val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
            var first = true
            // Stop B at the reservation boundary. Before the fix its stamp and digest had
            // already passed here. A finishes completely before B is allowed to reserve.
            mockkObject(InPlaceWriteJournal.Companion) {
                every { InPlaceWriteJournal.withReservation<Unit>(path, any()) } answers {
                    if (first) {
                        first = false
                        assertTrue(prompts.errors.isEmpty())
                        onOtherThread {
                            if (a != null) a.runJobOk() else {
                                target.writeText("AAA")
                                assertTrue(target.setLastModified(time))
                            }
                        }
                        assertEquals("AAA", target.readText())
                    }
                    callOriginal()
                }
                b.runJobOk(prompts)
            }
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(mapOf("note.txt" to "AAA"), tree(folder.root))
            assertEquals(if (a == null) listOf(false) else listOf(true, false), results)
            assertEquals(listOf(string(R.string.file_job_write_changed_title)), prompts.errors)
        }
    }

    @Test(timeout = 60_000)
    fun confirmationAppliesOnlyToTheVersionThatPromptedIt() {
        val target = file("note.txt", "alt")
        val path = target.path()
        val time = 1_700_000_000_000L
        assertTrue(target.setLastModified(time))
        val stamp = checkNotNull(path.writeStamp())
        val digest = MessageDigest.getInstance("SHA-256").digest(target.readBytes())
        target.writeText("AAA")
        assertTrue(target.setLastModified(time))
        val prompts = ScriptedPrompts().apply {
            onError = { title, _ ->
                assertEquals(string(R.string.file_job_write_changed_title), title)
                onOtherThread { InPlaceWriteJournal.withReservation(path) { } }
                if (errors.size == 1) {
                    target.writeText("CCC")
                    assertTrue(target.setLastModified(time))
                    ErrorResult(FileJobErrorAction.POSITIVE, false)
                } else ErrorResult(FileJobErrorAction.CANCELED, false)
            }
        }
        WriteFileJob(path, "BBB".toByteArray(), null, null, stamp, digest).runJobOk(prompts)
        assertEquals(2, prompts.errors.size)
        assertEquals(mapOf("note.txt" to "CCC"), tree(folder.root))
    }

    @Test(timeout = 60_000)
    fun sameStampExternalEditBeforeReplacementOrInPlaceFallbackSurvives() {
        for (inPlace in listOf(false, true)) {
            val target = file("note.txt", "alt")
            val path = target.path()
            val time = 1_700_000_000_000L
            assertTrue(target.setLastModified(time))
            val stamp = checkNotNull(path.writeStamp())
            val digest = MessageDigest.getInstance("SHA-256").digest(target.readBytes())
            fs.beforeCreate = {
                target.writeText("ext")
                assertTrue(target.setLastModified(time))
                if (inPlace) throw AccessDeniedException(it.toString())
            }
            val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
            WriteFileJob(path, "BBB".toByteArray(), null, null, stamp, digest).runJobOk(prompts)
            assertEquals(listOf(string(R.string.file_job_write_changed_title)), prompts.errors)
            assertEquals(mapOf("note.txt" to "ext"), tree(folder.root))
            onOtherThread { InPlaceWriteJournal.requireAvailable(path) }
        }
    }

    @Test(timeout = 60_000)
    fun fullDiskAfterConfirmationKeepsTheConfirmedFileAndReleasesItsName() {
        val target = file("note.txt", "AAA")
        val path = target.path()
        val digest = MessageDigest.getInstance("SHA-256").digest("alt".toByteArray())
        fs.wrapOutput = { _, output -> FailingAfter(output, 1, "ENOSPC") }
        val prompts = ScriptedPrompts().apply {
            onError = { title, _ ->
                onOtherThread { InPlaceWriteJournal.requireAvailable(path) }
                ErrorResult(if (title == string(R.string.file_job_write_changed_title))
                    FileJobErrorAction.POSITIVE else FileJobErrorAction.NEGATIVE, false)
            }
        }
        WriteFileJob(path, "BBB".toByteArray(), null, null, null, digest).runJobOk(prompts)
        assertEquals(2, prompts.errors.size)
        assertEquals(mapOf("note.txt" to "AAA"), tree(folder.root))
        onOtherThread { InPlaceWriteJournal.withReservation(path) { } }
    }

    @Test(timeout = 60_000)
    fun bothSpellingsAreReservedDuringTheReadAndReleasedOnInterrupt() {
        val target = file("note.txt", "alt")
        val path = target.path()
        val alias = dir("sub").path().resolve("../note.txt")
        val digest = MessageDigest.getInstance("SHA-256").digest(target.readBytes())
        var checked = false
        fs.beforeRead = {
            onOtherThread {
                assertThrows(FileInUseException::class.java) {
                    InPlaceWriteJournal.withReservation(alias) { }
                }
            }
            checked = true
            throw InterruptedIOException()
        }
        var result: Boolean? = null
        WriteFileJob(path, "BBB".toByteArray(), { result = it }, null, path.writeStamp(), digest).runJobOk()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(checked)
        assertEquals(false, result)
        onOtherThread { InPlaceWriteJournal.withReservation(path) { } }
        assertEquals(mapOf("sub" to "/", "note.txt" to "alt"), tree(folder.root))
    }

    @Test
    fun aSecondSaveAcceptsLateMetadataOnlyForThePreviousContent() {
        val target = file("cloud.txt", "original")
        val first = "first".toByteArray()
        WriteFileJob(target.path(), first, null).runJobOk()
        val digest = MessageDigest.getInstance("SHA-256").digest(first)
        for (changed in listOf(false, true)) {
            val stamp = target.path().writeStamp()
            fs.beforeCreate = {
                val time = target.lastModified()
                if (changed) target.writeText("other")
                assertTrue(target.setLastModified(time + 60_000))
            }
            val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
            WriteFileJob(target.path(), "second".toByteArray(), null, null, stamp, digest).runJobOk(prompts)
            assertEquals(if (changed) 1 else 0, prompts.errors.size)
            assertEquals(if (changed) "other" else "second", target.readText())
            fs.beforeCreate = {}
            target.writeBytes(first)
        }
    }

    @Test(timeout = 60_000)
    fun unchangedFileIsWrittenWithoutAQuestion() {
        val target = file("a.txt", "old")
        val stamp = target.path().writeStamp()

        val prompts = WriteFileJob(target.path(), "new".toByteArray(), null, null, stamp).runJobOk()

        assertEquals("new", target.readText())
        assertTrue(prompts.errors.isEmpty())
    }

    @Test(timeout = 60_000)
    fun changedFileIsKeptWhenTheUserCancels() {
        val target = file("a.txt", "old")
        val stamp = target.path().writeStamp()
        target.writeText("other app")
        target.setLastModified(target.lastModified() + 5_000)
        var result: Boolean? = null
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

        WriteFileJob(target.path(), "new".toByteArray(), { result = it }, null, stamp).runJobOk(prompts)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(string(R.string.file_job_write_changed_title)), prompts.errors)
        assertEquals("other app", target.readText())
        assertEquals(false, result)
    }

    @Test(timeout = 60_000)
    fun changedFileIsReplacedWhenTheUserConfirms() {
        val target = file("a.txt", "old")
        val stamp = target.path().writeStamp()
        target.writeText("other app")
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.POSITIVE) }

        WriteFileJob(target.path(), "new".toByteArray(), null, null, stamp).runJobOk(prompts)

        assertEquals(1, prompts.errors.size)
        assertEquals("new", target.readText())
    }

    @Test(timeout = 60_000)
    fun sameSizeEditIsCaughtByLoadedDigest() {
        val target = file("a.txt", "old")
        assertTrue(target.setLastModified(1_700_000_000_000L))
        val digest = MessageDigest.getInstance("SHA-256").digest("old".toByteArray())
        val stamp = checkNotNull(target.path().writeStamp())
        target.writeText("ext")
        java.nio.file.Files.setLastModifiedTime(target.toPath(),
            java.nio.file.attribute.FileTime.fromMillis(stamp.first.toMillis()))
        assertEquals(stamp, target.path().writeStamp())
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

        WriteFileJob(target.path(), "new".toByteArray(), null, null, stamp, digest).runJobOk(prompts)

        assertEquals(1, prompts.errors.size)
        assertEquals("ext", target.readText())
    }

    @Test(timeout = 60_000)
    fun noStampStillChecksContentAndConfirmationIsAskedOnlyOnce() {
        val target = file("a.txt", "other")
        val digest = MessageDigest.getInstance("SHA-256").digest("old".toByteArray())
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
        WriteFileJob(target.path(), "new".toByteArray(), null, null, null, digest).runJobOk(prompts)
        assertEquals(1, prompts.errors.size)
        assertEquals("other", target.readText())
        val stamp = checkNotNull(target.path().writeStamp())
        target.writeText("other app")
        val accept = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.POSITIVE) }
        WriteFileJob(target.path(), "new".toByteArray(), null, null, stamp, digest).runJobOk(accept)
        assertEquals(1, accept.errors.size)
        assertEquals("new", target.readText())
    }

    @Test(timeout = 60_000)
    fun removedFileCountsAsChanged() {
        val target = file("a.txt", "old")
        val stamp = target.path().writeStamp()
        target.delete()
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

        WriteFileJob(target.path(), "new".toByteArray(), null, null, stamp).runJobOk(prompts)

        assertEquals(1, prompts.errors.size)
        assertTrue(!target.exists())
    }
}

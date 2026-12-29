/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.os.Looper
import java.security.MessageDigest
import me.zhanghai.android.files.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** The text editor's save asks before it replaces a file another app changed after it was read. */
class WriteChangedFileJobTest : FileJobTestBase() {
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

/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.os.Looper
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import java.io.IOException
import java.security.MessageDigest
import me.zhanghai.android.files.R
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.linux.SyscallLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

class WriteDirectorySyncTest : KillTestBase() {
    @Test(timeout = 60_000)
    fun localSaveDetectsSameStampEditWhileWritingTheTemporaryFile() {
        val target = file("note.txt", "alt", card)
        val time = 1_700_000_000_000L
        assertTrue(target.setLastModified(time))
        val stamp = checkNotNull(target.linux.writeStamp())
        val digest = MessageDigest.getInstance("SHA-256").digest(target.readBytes())
        SyscallLog.before = {
            if (it.startsWith("open exclusively ") && ".ordo-part" in it) {
                target.writeText("ext")
                assertTrue(target.setLastModified(time))
            }
        }
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
        WriteFileJob(target.linux, "BBB".toByteArray(), null, null, stamp, digest).runJobOk(prompts)
        assertEquals(listOf(string(R.string.file_job_write_changed_title)), prompts.errors)
        assertEquals(mapOf("note.txt" to "ext"), tree(card))
    }

    @Test
    fun savingDoesNotReportSuccessWhenThePublishedNameCannotBeSynced() {
        val target = file("a.txt", "old")
        var successful: Boolean? = null
        mockkObject(LinuxCopyMove)
        try {
            every { LinuxCopyMove.syncDirectoryOf(target.path) } answers {
                assertEquals("new", target.readText())
                throw IOException("Directory sync failed")
            }
            val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

            WriteFileJob(target.linux, "new".toByteArray(), { successful = it }).runJobOk(prompts)
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals(false, successful)
            assertEquals(1, prompts.errors.size)
            assertEquals("new", target.readText())
            verify(exactly = 1) { LinuxCopyMove.syncDirectoryOf(target.path) }
        } finally {
            unmockkObject(LinuxCopyMove)
        }
    }
}

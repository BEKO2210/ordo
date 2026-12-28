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
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.Shadows.shadowOf

class WriteDirectorySyncTest : KillTestBase() {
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

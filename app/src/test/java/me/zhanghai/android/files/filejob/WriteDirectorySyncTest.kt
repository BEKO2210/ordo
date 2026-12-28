/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.os.Looper
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import java.io.IOException
import java8.nio.file.Path
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.linux.isLinuxPath
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.Shadows.shadowOf

class WriteDirectorySyncTest : FileJobTestBase() {
    @Test
    fun savingDoesNotReportSuccessWhenThePublishedNameCannotBeSynced() {
        val target = file("a.txt", "old")
        var successful: Boolean? = null
        mockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
        mockkObject(LinuxCopyMove)
        try {
            every { any<Path>().isLinuxPath } returns true
            every { LinuxCopyMove.syncDirectoryOf(target.path) } answers {
                assertEquals("new", target.readText())
                throw IOException("Directory sync failed")
            }
            val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

            WriteFileJob(target.path(), "new".toByteArray(), { successful = it }).runJobOk(prompts)
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals(false, successful)
            assertEquals(1, prompts.errors.size)
            assertEquals("new", target.readText())
        } finally {
            unmockkObject(LinuxCopyMove)
            unmockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
        }
    }
}

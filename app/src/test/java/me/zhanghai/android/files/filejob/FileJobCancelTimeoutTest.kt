/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import me.zhanghai.android.files.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.shadows.ShadowToast

/** A network timeout must not look like a cancel; a plain interrupt must stay silent. */
class FileJobCancelTimeoutTest : FileJobTestBase() {
    @Test
    fun socketTimeoutIsNotAJobCancel() {
        assertFalse(SocketTimeoutException("stalled").isJobCancel())
        assertFalse(InterruptedIOException().apply { initCause(SocketTimeoutException()) }.isJobCancel())
        assertTrue(InterruptedIOException().isJobCancel())
        assertTrue(InterruptedIOException().apply { initCause(InterruptedException()) }.isJobCancel())
    }

    @Test
    fun aSocketTimeoutDuringCopyReachesTheRetryDialog() {
        val source = file("src/a.txt", "a")
        val target = dir("target")
        fs.beforeRead = { throw SocketTimeoutException("stalled") }
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }

        CopyFileJob(listOf(source.path()), target.path()).runJobOk(prompts)

        assertEquals(1, prompts.errors.size)
        assertTrue(prompts.errors.single(), "a.txt" in prompts.errors.single())
        assertEquals(emptyMap<String, String>(), tree(target))
    }

    @Test
    fun aSocketTimeoutAtTheTopShowsAnErrorToast() {
        val job = object : FileJob() {
            override fun run() {
                throw SocketTimeoutException("stalled")
            }
        }

        job.runOn(controller.get())

        assertEquals(string(R.string.file_job_reason_connection), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun aPlainInterruptAtTheTopShowsNoToast() {
        ShadowToast.reset()
        val job = object : FileJob() {
            override fun run() {
                throw InterruptedIOException()
            }
        }

        job.runOn(controller.get())

        assertNull(ShadowToast.getTextOfLatestToast())
    }
}

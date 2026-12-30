/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.crash

import android.app.ApplicationExitInfo.REASON_ANR
import android.app.ApplicationExitInfo.REASON_CRASH
import android.app.ApplicationExitInfo.REASON_CRASH_NATIVE
import android.app.ApplicationExitInfo.REASON_LOW_MEMORY
import android.app.ApplicationExitInfo.REASON_MEMORY_LIMITER
import android.app.ApplicationExitInfo.REASON_OTHER
import android.app.ApplicationExitInfo.REASON_USER_REQUESTED
import me.zhanghai.android.files.crash.CrashReports.ExitInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReportsTest {
    @Test
    fun reportNamesVersionDeviceAndTimeInUtc() {
        val report = CrashReports.format(
            0, "Crash in thread \"main\"", "java.lang.IllegalStateException\n\tat a.b(C.kt:1)", "1.1.6 (51)",
            "16 (API 36)", "samsung SM-A155F"
        )
        assertEquals(
            "Ordo 1.1.6 (51)\nAndroid 16 (API 36)\nDevice: samsung SM-A155F\nTime: 1970-01-01 00:00:00 UTC\n" +
                "Crash in thread \"main\"\n\njava.lang.IllegalStateException\n\tat a.b(C.kt:1)",
            report
        )
    }

    @Test
    fun longDetailsAreCut() {
        val report = CrashReports.format(0, "ANR", "x".repeat(CrashReports.MAX_TEXT + 10), "1", "2", "3")
        assertEquals(CrashReports.MAX_TEXT, report.count { it == 'x' })
    }

    @Test
    fun onlyTheNewestFiveReportsStay() {
        val names = listOf("300.txt", "100.txt", "700.txt", "200.txt", "600.txt", "500.txt", "400.txt", "junk")
        assertEquals(listOf("200.txt", "100.txt", "junk"), CrashReports.stale(names))
        assertTrue(CrashReports.stale(names.take(5)).isEmpty())
    }

    @Test
    fun onlyNewFaultsSinceTheLastSeenExitCount() {
        val exits = listOf(
            ExitInfo(500, REASON_ANR, "Input dispatching timed out"),
            ExitInfo(400, REASON_CRASH_NATIVE, null),
            ExitInfo(300, REASON_USER_REQUESTED, null),
            ExitInfo(200, REASON_ANR, "old")
        )
        assertEquals(listOf(400L, 500L), CrashReports.newExits(exits, 200, emptyList()).map { it.timestamp })
        assertTrue(CrashReports.newExits(exits, 500, emptyList()).isEmpty())
    }

    @Test
    fun aJavaCrashTheHandlerAlreadyWroteIsLeftOut() {
        val exits = listOf(ExitInfo(10_500, REASON_CRASH, "crash"), ExitInfo(90_000, REASON_CRASH, "crash"))
        assertEquals(listOf(90_000L), CrashReports.newExits(exits, 0, listOf(10_000)).map { it.timestamp })
    }

    @Test
    fun lowMemoryGoesAlongOnlyAsANote() {
        val lowMemory = ExitInfo(100, REASON_LOW_MEMORY, null)
        assertTrue(CrashReports.newExits(listOf(lowMemory), 0, emptyList()).isEmpty())
        val withAnr = CrashReports.newExits(listOf(ExitInfo(200, REASON_ANR, null), lowMemory), 0, emptyList())
        assertEquals(listOf(100L, 200L), withAnr.map { it.timestamp })
        assertEquals("1970-01-01 00:00:00 UTC Low memory", CrashReports.exitLine(lowMemory.copy(timestamp = 0)))
        assertEquals(
            "1970-01-01 00:00:00 UTC ANR: Input dispatching timed out",
            CrashReports.exitLine(ExitInfo(0, REASON_ANR, "Input dispatching timed out"))
        )
    }

    @Test
    fun theMemoryLimitKillIsReportedOnEveryAndroid17() {
        val exits = listOf(
            ExitInfo(300, REASON_MEMORY_LIMITER, null),
            ExitInfo(200, REASON_OTHER, "MemoryLimiter:AnonSwap 2048MB"),
            ExitInfo(100, REASON_OTHER, "something else")
        )
        val new = CrashReports.newExits(exits, 0, emptyList())
        assertEquals(listOf(200L, 300L), new.map { it.timestamp })
        assertEquals(
            "1970-01-01 00:00:00 UTC Memory limit: MemoryLimiter:AnonSwap 2048MB",
            CrashReports.exitLine(exits[1].copy(timestamp = 0))
        )
        assertEquals("1970-01-01 00:00:00 UTC Memory limit", CrashReports.exitLine(exits[0].copy(timestamp = 0)))
    }

    @Test
    fun aHelperProcessThatEndedIsNoCrashOfOrdo() {
        val name = "com.beko2210.ordo"
        assertTrue(CrashReports.isOrdoItself(name, name))
        assertFalse(CrashReports.isOrdoItself("$name:pdf:me.zhanghai.android.files.viewer.pdf.PdfService", name))
        assertFalse(CrashReports.isOrdoItself("com.google.android.webview:sandboxed_process1", name))
        assertFalse(CrashReports.isOrdoItself(null, name))
    }
}

/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.crash

import android.app.ApplicationExitInfo
import java.io.File
import java.io.IOException
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class CrashPrivacyTest {
    @Test
    fun reportsOmitPrivateTextAndStopAfterOptOut() {
        useRobolectricApplication()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Settings.OFFER_CRASH_REPORTS.putValue(true)
        val directory = File(application.filesDir, "crash").apply { mkdirs() }
        File(directory, "123.txt").writeText("old private path")
        try {
            var forwarded = 0
            Thread.setDefaultUncaughtExceptionHandler { _, _ -> forwarded++ }
            CrashReports.install(application)
            fun crash() = Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(
                Thread("private thread"), IOException("/private/a.txt", SecurityException("smb://private"))
            )
            crash()
            val report = CrashReports.pendingReport(application)!!
            assertFalse(report.contains("private"))
            assertTrue(report.contains("java.io.IOException"))
            assertTrue(report.contains("java.lang.SecurityException"))
            CrashReports.markHandled(application)
            me.zhanghai.android.files.testing.idleMainUntil { directory.listFiles().isNullOrEmpty() }
            Settings.OFFER_CRASH_REPORTS.putValue(false)
            crash()
            assertTrue(directory.listFiles().isNullOrEmpty())
            assertEquals(2, forwarded)
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(previous)
            Settings.OFFER_CRASH_REPORTS.putValue(true)
        }
    }

    @Test
    fun androidExitReportsKeepFramesButNotFreeText() {
        val exit = CrashReports.ExitInfo(1, ApplicationExitInfo.REASON_ANR, "private.txt")
        assertFalse(CrashReports.exitLine(exit).contains("private"))
        val trace = "private.txt\n  at org.example.App.run(App.kt:42)\n  at private.txt (/storage/private.txt)"
        assertEquals("at org.example.App.run(App.kt:42)", CrashReports.safeFrames(trace))
    }
}

/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.terminal

import android.app.PendingIntent
import android.content.ComponentName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TerminalTest {
    @Test(timeout = 60_000)
    fun termuxIntentStartsLoginInFolder() {
        val context = RuntimeEnvironment.getApplication<android.app.Application>()
        val intent = termuxIntent("/storage/emulated/0/Projects", context, 42)

        assertEquals(
            ComponentName("com.termux", "com.termux.app.RunCommandService"), intent.component
        )
        assertEquals("com.termux.RUN_COMMAND", intent.action)
        assertEquals(
            "/data/data/com.termux/files/usr/bin/login",
            intent.getStringExtra("com.termux.RUN_COMMAND_PATH")
        )
        assertEquals(
            "/storage/emulated/0/Projects",
            intent.getStringExtra("com.termux.RUN_COMMAND_WORKDIR")
        )
        assertFalse(intent.getBooleanExtra("com.termux.RUN_COMMAND_BACKGROUND", true))
        assertEquals("0", intent.getStringExtra("com.termux.RUN_COMMAND_SESSION_ACTION"))
        assertNotNull(
            intent.getParcelableExtra<PendingIntent>("com.termux.RUN_COMMAND_PENDING_INTENT")
        )
    }

    @Test(timeout = 60_000)
    fun termuxProblemMapsExternalAppsError() {
        val message = "(2) Error: RunCommandService requires  allow-external-apps  property " +
            "to be set to  true  in  ~/.termux/termux.properties  file."

        assertEquals(TermuxProblem.EXTERNAL_APPS_DISABLED, termuxProblem(message))
    }

    @Test(timeout = 60_000)
    fun termuxProblemMapsStorageError() {
        val message = "(401) FileUtils Error: The working directory file at path " +
            "\"/storage/emulated/0/Download\" is not readable. Permission Denied."

        assertEquals(TermuxProblem.NO_STORAGE_ACCESS, termuxProblem(message))
    }

    @Test(timeout = 60_000)
    fun termuxProblemMapsUnknownError() {
        assertEquals(TermuxProblem.OTHER, termuxProblem("Something unexpected happened"))
    }

    @Test(timeout = 60_000)
    fun installedDefaultOpensDirectly() {
        assertEquals(
            TerminalOpenDecision.Open(TerminalApp.TERMUX),
            terminalOpenDecision(
                TerminalApp.TERMUX, listOf(TerminalApp.TERMUX, TerminalApp.TERM_HERE)
            )
        )
    }

    @Test(timeout = 60_000)
    fun askAlwaysShowsChooserEvenForOneApp() {
        assertEquals(
            TerminalOpenDecision.Choose(listOf(TerminalApp.TERMUX)),
            terminalOpenDecision(TerminalApp.ASK, listOf(TerminalApp.TERMUX))
        )
    }

    @Test(timeout = 60_000)
    fun missingConfiguredTermuxShowsNotInstalled() {
        assertSame(
            TerminalOpenDecision.TermuxNotInstalled,
            terminalOpenDecision(TerminalApp.TERMUX, listOf(TerminalApp.TERM_HERE))
        )
    }

    @Test(timeout = 60_000)
    fun noInstalledAppUsesLegacyTermHereFallback() {
        assertSame(
            TerminalOpenDecision.FallbackToTermHere,
            terminalOpenDecision(TerminalApp.ASK, emptyList())
        )
    }

    @Test(timeout = 60_000)
    fun folderWithHashOrQuestionMarkKeepsItsWholePath() {
        val uri = termHereUri("/storage/emulated/0/C# notes?/100% fertig")
        assertEquals("/storage/emulated/0/C# notes?/100% fertig", uri.path)
        assertNull(uri.scheme)
        assertNull(uri.fragment)
        assertNull(uri.query)
    }
}

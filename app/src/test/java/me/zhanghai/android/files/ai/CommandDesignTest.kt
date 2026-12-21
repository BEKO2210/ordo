/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.ai

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager
import kotlinx.coroutines.runBlocking
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Which design the next command gets: Guarded for everyone, and in debug builds the DebugAiActivity overrides. */
@RunWith(RobolectricTestRunner::class)
class CommandDesignTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val sha = "a91389c7e51f3c57938dbead18c59388ae785b08cd051319e57d6a0a232d7bc0"

    @Before
    fun setUp() {
        useRobolectricApplication()
    }

    private fun current() = runBlocking { CommandDesign.current(context) }

    @Test
    fun guardedIsTheDefault_andAnOldPreviewValueIsIgnored() {
        assertSame(CommandDesign.Guarded, current())
        // the removed "Try new commands (preview)" switch, still stored after an update
        PreferenceManager.getDefaultSharedPreferences(context).edit()
            .putBoolean("key_ai_preview", false).commit()
        assertSame(CommandDesign.Guarded, current())
        CommandDesign.setDesign(context, "today")
        assertSame(CommandDesign.Today, current())
        CommandDesign.setDesign(context, "")
    }

    @Test
    fun debugOverridesAreStoredAndCleared() {
        CommandDesign.setDesign(context, "tuned")
        assertSame(CommandDesign.Tuned, current())
        CommandDesign.setDesign(context, "")
        CommandDesign.setShowEnabled(context, true)
        assertSame(CommandDesign.KR, current())
        CommandDesign.setShowEnabled(context, false)
        assertSame(CommandDesign.Guarded, current())
    }

    @Test
    fun aDebugAdapterIsAddedToTheDesignAndAMalformedOneIgnored() {
        CommandDesign.setDesign(context, "guarded")
        CommandDesign.setAdapter(context, "run2.gguf,1234,$sha")
        val design = current()
        assertTrue(design is CommandDesign.WithAdapter)
        assertEquals(CommandModel.Part("run2.gguf", 1234, sha, ""), design.adapter)
        assertSame(CommandDesign.Guarded.system, design.system)
        CommandDesign.setAdapter(context, "run2.gguf,not a size,$sha")
        assertSame(CommandDesign.Guarded, current())
        CommandDesign.setAdapter(context, "")
        assertSame(CommandDesign.Guarded, current())
    }

    @Test
    fun aReleaseBuildNeverOpensTheDebugPreferences() {
        val open: () -> SharedPreferences = { throw AssertionError("opened the debug preferences") }
        assertSame(CommandDesign.Guarded, runBlocking { CommandDesign.current(debug = false, open = open) })
    }

    @Test
    fun theOlderDesignsLeaveTheirWorkToTheRules() {
        val plan = CommandPlan("move", "Download", "Documents")
        assertEquals(plan, CommandDesign.Today.fix("Verschiebe alles", plan, emptyList()))
        assertEquals(plan, CommandDesign.Guarded.fix("Verschiebe alles", plan, emptyList()))
        assertEquals(plan, CommandDesign.Tuned.fix("Verschiebe alles", plan, emptyList()))
        assertEquals(null, CommandDesign.Guarded.route("Was kann ich löschen?"))
        assertTrue(CommandDesign.KR.route("Was kann ich löschen?") is CommandRules.Route.Screen)
    }
}

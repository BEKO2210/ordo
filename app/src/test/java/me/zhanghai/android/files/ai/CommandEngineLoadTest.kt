/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.ai

import android.content.Context
import kotlinx.coroutines.runBlocking
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.util.valueCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.IOException

/** A model that does not load (no llama.cpp on the JVM, as on a phone it cannot run on) fails loudly, never half. */
@RunWith(RobolectricTestRunner::class)
class CommandEngineLoadTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val sha = "a91389c7e51f3c57938dbead18c59388ae785b08cd051319e57d6a0a232d7bc0"
    private val adapter = CommandModel.Part("run2.gguf", 4, sha, "")

    @Before
    fun setUp() {
        useRobolectricApplication()
        // Settings' live data must first load on the main thread, as AppInitializers does in the app; the engine reads it
        // on its own thread.
        Settings.AI_SPEED.valueCompat
    }

    private fun assertFails(block: suspend () -> Unit) {
        try {
            runBlocking { block() }
            fail("no IOException")
        } catch (e: IOException) {
            // expected
        }
    }

    @Test
    fun aFailedLoadIsAnErrorAndNothingStaysLoaded() {
        assertFails { CommandEngine.warmUp(context, CommandDesign.Today) }
        assertFails { CommandEngine.answer(context, "Verschiebe die PDFs", CommandDesign.Today) }
        assertFails { CommandEngine.plan(context, "Verschiebe die PDFs", CommandDesign.Today) }
        assertFalse(CommandEngine.isLoaded)
        CommandEngine.cancel()
        runBlocking { CommandEngine.release() }
        assertFalse(CommandEngine.isLoaded)
    }

    @Test
    fun anAdapterThatDoesNotLoadIsRejectedAndTheModelKept() {
        val model = CommandModel.file(context).apply { parentFile!!.mkdirs(); writeText("model") }
        CommandModel.file(context, adapter).writeText("lora")
        assertFails { CommandEngine.warmUp(context, CommandDesign.WithAdapter(CommandDesign.Today, adapter)) }
        assertFalse(CommandModel.file(context, adapter).exists())
        assertEquals(CommandModel.State.Failed(noSpace = false), CommandModel.partState(context, adapter))
        assertTrue(model.exists())
    }
}

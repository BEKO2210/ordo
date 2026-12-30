/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.ai

import android.app.ActivityManager
import android.content.ComponentCallbacks2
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
import org.robolectric.Shadows.shadowOf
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
        free(8_000_000_000L)
    }

    private fun free(bytes: Long, low: Boolean = false) = shadowOf(context.getSystemService(ActivityManager::class.java))
        .setMemoryInfo(ActivityManager.MemoryInfo().apply { availMem = bytes; threshold = 300_000_000L; lowMemory = low })

    /** What does not fit now is not loaded at all, and the model and its adapter stay for the next try. */
    @Test
    fun withoutEnoughFreeMemoryNothingIsLoaded() {
        val small = CommandModel.file(context, adapter).apply { parentFile!!.mkdirs(); writeText("lora") }
        val design = CommandDesign.WithAdapter(CommandDesign.Guarded, adapter)
        for ((bytes, low) in listOf(design.workBytes + 299_999_999L to false, 8_000_000_000L to true)) {
            free(bytes, low)
            val e = runCatching { runBlocking { CommandEngine.warmUp(context, design) } }.exceptionOrNull()
            assertTrue("$e", e is NotEnoughMemory)
            assertEquals(bytes, (e as NotEnoughMemory).freeBytes)
            assertTrue(small.exists())
        }
        // the smaller model still fits where the large one does not
        free(design.workBytes)
        assertFalse(runCatching { runBlocking { CommandEngine.warmUp(context, CommandDesign.Small) } }.exceptionOrNull() is NotEnoughMemory)
    }

    @Test
    fun theModelGoesWhenAndroidNeedsTheMemory() {
        for (small in listOf(true, false)) {
            assertTrue(CommandEngine.unloadsAt(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL, small))
            assertTrue(CommandEngine.unloadsAt(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND, small))
            assertTrue(CommandEngine.unloadsAt(ComponentCallbacks2.TRIM_MEMORY_COMPLETE, small))
            assertFalse(CommandEngine.unloadsAt(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, small))
        }
        assertTrue(CommandEngine.unloadsAt(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, small = true))
        assertFalse(CommandEngine.unloadsAt(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, small = false))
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

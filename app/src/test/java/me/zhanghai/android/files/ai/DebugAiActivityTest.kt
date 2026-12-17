/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.ai

import android.content.Context
import android.content.Intent
import android.os.Looper
import kotlinx.coroutines.runBlocking
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowLog
import java.io.File
import java.time.Duration

/** The debug entry the e2e scripts drive over adb: design switches, an injected model answer, the golden runs. */
@RunWith(RobolectricTestRunner::class)
class DebugAiActivityTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val controllers = mutableListOf<ActivityController<DebugAiActivity>>()

    @Before
    fun setUp() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
    }

    @After
    fun tearDown() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
    }

    private fun launch(vararg extras: Pair<String, String>, show: Boolean? = null): DebugAiActivity {
        val intent = Intent(context, DebugAiActivity::class.java)
        extras.forEach { (key, value) -> intent.putExtra(key, value) }
        show?.let { intent.putExtra("show_design", it) }
        return Robolectric.buildActivity(DebugAiActivity::class.java, intent).also { controllers += it }.setup().get()
    }

    private fun golden(tag: String): String {
        val end = System.currentTimeMillis() + 60_000
        while (true) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            ShadowLog.getLogsForTag("OrdoGolden").firstOrNull { it.msg.startsWith(tag) }?.let { return it.msg }
            check(System.currentTimeMillis() < end) { "no golden result" }
            Thread.sleep(20)
        }
    }

    @Test
    fun switchesAreStoredAndTheScreenCloses() {
        assertTrue(launch("design" to "tuned").isFinishing)
        assertSame(CommandDesign.Tuned, runBlocking { CommandDesign.current(context) })
        assertTrue(launch("design" to "").isFinishing)
        assertTrue(launch(show = true).isFinishing)
        assertSame(CommandDesign.KR, runBlocking { CommandDesign.current(context) })
        val sha = "a91389c7e51f3c57938dbead18c59388ae785b08cd051319e57d6a0a232d7bc0"
        assertTrue(launch("adapter" to "run2.gguf,1234,$sha").isFinishing)
        assertEquals("run2.gguf", runBlocking { CommandDesign.current(context) }.adapter?.fileName)
    }

    @Test
    fun anInjectedAnswerOpensTheSheetAndBackLeavesTheEmptyScreen() {
        val activity = launch("text" to "Verschiebe die Fotos", "answer" to "kein json")
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(activity.supportFragmentManager.findFragmentByTag(CommandSheetFragment.TAG) is CommandSheetFragment)
        controllers.last().pause().stop().restart()
        assertTrue(activity.isFinishing)
    }

    @Test
    fun theRulesGoldenRunsOnTheDevice() {
        javaClass.getResourceAsStream("/ai/rules-golden.json")!!.use { input ->
            File(context.getExternalFilesDir(null), "rules.json").outputStream().use { input.copyTo(it) }
        }
        assertTrue(launch("golden" to "rules.json").isFinishing)
        val result = golden("")
        val (equal, total) = Regex("^(\\d+)/(\\d+) equal").find(result)!!.destructured
        assertEquals(result, total, equal)
    }

    @Test
    fun aMissingNetGoldenIsReportedNotCrashed() {
        val activity = launch("golden_guarded" to "missing.json.gz")
        assertTrue(golden("guarded").startsWith("guarded failed:"))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(activity.isFinishing)
    }
}

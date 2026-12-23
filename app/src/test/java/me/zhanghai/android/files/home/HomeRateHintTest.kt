/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.os.Looper
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.time.Duration
import me.zhanghai.android.files.R
import me.zhanghai.android.files.about.RateOrdo
import me.zhanghai.android.files.about.makeRateHintDue
import me.zhanghai.android.files.testing.resetSnackbarManager
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowEnvironment

/** The rating hint on the home screen: for ten seconds when it is due, and then never again. */
@RunWith(RobolectricTestRunner::class)
class HomeRateHintTest {
    private val controllers = mutableListOf<ActivityController<AppCompatActivity>>()

    @Before
    fun setUp() {
        useRobolectricApplication()
        resetSnackbarManager()
        // Environment.isExternalStorageManager() asks about the first external folder, Robolectric has none.
        ShadowEnvironment.addExternalDir("emulated")
        resetHomeSettings()
    }

    @After
    fun tearDown() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        resetSnackbarManager()
        resetHomeSettings()
    }

    private fun launch(): AppCompatActivity {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).also { controllers += it }
        controller.get().setTheme(R.style.Theme_MaterialFiles_Material3)
        controller.setup()
        controller.get().supportFragmentManager.beginTransaction().add(android.R.id.content, HomeFragment()).commitNow()
        return controller.get()
    }

    private fun idle(millis: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out: $what" }
            idle(20)
            Thread.sleep(5)
        }
    }

    private fun AppCompatActivity.hint(): String? =
        findViewById<TextView>(com.google.android.material.R.id.snackbar_text)?.takeIf { it.isShown }?.text?.toString()

    @Test
    fun aDueHintShowsForTenSecondsAndNeverAgain() {
        makeRateHintDue()
        val activity = launch()
        waitFor("the hint") { activity.hint() != null }
        assertEquals(activity.getString(R.string.rate_hint_text), activity.hint())
        waitFor("the mark") { !RateOrdo.isDueNow(RuntimeEnvironment.getApplication()) }
        idle(9_000)
        assertEquals(activity.getString(R.string.rate_hint_text), activity.hint())
        idle(2_000)
        assertNull(activity.hint())

        val again = launch()
        idle(1_000)
        Thread.sleep(200)
        idle(1_000)
        assertNull(again.hint())
    }

    @Test
    fun nothingShowsBeforeItIsDue() {
        val activity = launch()
        idle(1_000)
        Thread.sleep(200)
        idle(1_000)
        assertNull(activity.hint())
    }
}

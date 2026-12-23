/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.Lifecycle
import java.time.Duration
import me.zhanghai.android.files.R
import me.zhanghai.android.files.about.RateOrdo
import me.zhanghai.android.files.about.makeRateHintDue
import me.zhanghai.android.files.testing.resetSnackbarManager
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowEnvironment

/**
 * The rating hint on the home screen: for ten seconds when it is due, and never again once it was seen. A hint the
 * user cannot have seen (screen left, a dialog over it) stays due.
 */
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

    private val isDue: Boolean
        get() = RateOrdo.isDueNow(RuntimeEnvironment.getApplication())

    private fun AppCompatActivity.home(): HomeFragment =
        supportFragmentManager.findFragmentById(android.R.id.content) as HomeFragment

    /** Idles in small steps, so that what a worker thread hands back in between is run as well. */
    private fun pass(millis: Long) = repeat((millis / 100).toInt()) {
        idle(100)
        Thread.sleep(2)
    }

    @Test
    fun aDueHintShowsForTenSecondsAndNeverAgain() {
        makeRateHintDue()
        val activity = launch()
        waitFor("the hint") { activity.hint() != null }
        assertEquals(activity.getString(R.string.rate_hint_text), activity.hint())
        // On screen is not yet seen: the hint is spent after three seconds of standing there.
        idle(2_000)
        assertTrue(isDue)
        waitFor("the mark") { !isDue }
        idle(5_000)
        assertEquals(activity.getString(R.string.rate_hint_text), activity.hint())
        idle(4_000)
        assertNull(activity.hint())

        val again = launch()
        pass(2_000)
        assertNull(again.hint())
    }

    @Test
    fun aScreenLeftBeforeTheHintCouldShowKeepsItDue() {
        makeRateHintDue()
        // Nothing has run the main thread since the screen asked: the answer about the preferences is still waiting.
        val activity = launch()
        val home = activity.home()
        Thread.sleep(200)
        activity.supportFragmentManager.beginTransaction().setMaxLifecycle(home, Lifecycle.State.STARTED).commitNow()
        pass(5_000)
        assertNull(activity.hint())
        assertTrue(isDue)

        // Back in front, it shows.
        activity.supportFragmentManager.beginTransaction().setMaxLifecycle(home, Lifecycle.State.RESUMED).commitNow()
        waitFor("the hint") { activity.hint() != null }
    }

    @Test
    fun aDialogRightAfterTheHintKeepsItDue() {
        makeRateHintDue()
        val activity = launch()
        waitFor("the hint") { activity.hint() != null }
        idle(1_000)
        DialogFragment().show(activity.home().childFragmentManager, null)
        pass(5_000)
        assertTrue(isDue)
    }

    @Test
    fun aScreenLeftRightAfterTheHintKeepsItDue() {
        makeRateHintDue()
        val activity = launch()
        waitFor("the hint") { activity.hint() != null }
        idle(1_000)
        controllers.last().pause().stop()
        pass(5_000)
        assertTrue(isDue)
    }

    @Test
    fun aScreenClosedRightAfterTheHintLetsTheNextScreenShowIt() {
        makeRateHintDue()
        val activity = launch()
        waitFor("the hint") { activity.hint() != null }
        idle(1_000)
        controllers.last().pause().stop().destroy()
        assertTrue(isDue)

        val next = launch()
        waitFor("the hint on the next screen") { next.hint() != null }
    }

    @Test
    fun tappingTheActionAtOnceSpendsTheHint() {
        makeRateHintDue()
        val activity = launch()
        waitFor("the hint") { activity.hint() != null }
        activity.findViewById<View>(com.google.android.material.R.id.snackbar_action).performClick()
        waitFor("the mark") { !isDue }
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

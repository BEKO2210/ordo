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
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import me.zhanghai.android.files.R
import me.zhanghai.android.files.about.RateOrdo
import me.zhanghai.android.files.about.makeRateHintDue
import me.zhanghai.android.files.testing.resetSnackbarManager
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 *
 * No worker thread and no wall clock: the answer about the preferences comes when the test says so, and time is the
 * main looper's. By default it comes at once, inside onResume; a loaded machine produces that order, a fast one
 * hardly ever, and it once lost the hint.
 */
@RunWith(RobolectricTestRunner::class)
class HomeRateHintTest {
    private val controllers = mutableListOf<ActivityController<AppCompatActivity>>()

    /** Keeps the read of the preferences back until [release]. */
    private class Held : CoroutineDispatcher() {
        private val blocks = ArrayDeque<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            blocks += block
        }

        fun release() {
            while (blocks.isNotEmpty()) blocks.removeFirst().run()
        }
    }

    @Before
    fun setUp() {
        useRobolectricApplication()
        resetSnackbarManager()
        // Environment.isExternalStorageManager() asks about the first external folder, Robolectric has none.
        ShadowEnvironment.addExternalDir("emulated")
        resetHomeSettings()
        RateOrdo.io = Dispatchers.Unconfined
    }

    @After
    fun tearDown() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        RateOrdo.io = Dispatchers.IO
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

    private fun AppCompatActivity.hint(): String? =
        findViewById<TextView>(com.google.android.material.R.id.snackbar_text)?.takeIf { it.isShown }?.text?.toString()

    /** The screen with the hint on it, half a second after it was asked for. */
    private fun launchWithHint(): AppCompatActivity {
        makeRateHintDue()
        val activity = launch()
        idle(500)
        assertEquals(activity.getString(R.string.rate_hint_text), activity.hint())
        return activity
    }

    private val isDue: Boolean
        get() = RateOrdo.isDueNow(RuntimeEnvironment.getApplication())

    private fun AppCompatActivity.home(): HomeFragment =
        supportFragmentManager.findFragmentById(android.R.id.content) as HomeFragment

    @Test
    fun aDueHintShowsForTenSecondsAndNeverAgain() {
        val activity = launchWithHint()
        // On screen is not yet seen: the hint is spent after three seconds of standing there.
        idle(2_000)
        assertTrue(isDue)
        idle(1_000)
        assertFalse(isDue)
        idle(5_000)
        assertEquals(activity.getString(R.string.rate_hint_text), activity.hint())
        idle(3_000)
        assertNull(activity.hint())

        val again = launch()
        idle(2_000)
        assertNull(again.hint())
    }

    @Test
    fun theHintAlsoShowsWhenTheAnswerComesLater() {
        val held = Held().also { RateOrdo.io = it }
        makeRateHintDue()
        val activity = launch()
        idle(500)
        assertNull(activity.hint())

        held.release()
        idle(500)
        assertEquals(activity.getString(R.string.rate_hint_text), activity.hint())
    }

    @Test
    fun aScreenLeftBeforeTheHintCouldShowKeepsItDue() {
        val held = Held().also { RateOrdo.io = it }
        makeRateHintDue()
        val activity = launch()
        val home = activity.home()
        activity.supportFragmentManager.beginTransaction().setMaxLifecycle(home, Lifecycle.State.STARTED).commitNow()
        held.release()
        idle(5_000)
        assertNull(activity.hint())
        assertTrue(isDue)

        // Back in front, it shows.
        activity.supportFragmentManager.beginTransaction().setMaxLifecycle(home, Lifecycle.State.RESUMED).commitNow()
        held.release()
        idle(500)
        assertEquals(activity.getString(R.string.rate_hint_text), activity.hint())
    }

    @Test
    fun aDialogRightAfterTheHintKeepsItDue() {
        val activity = launchWithHint()
        idle(500)
        DialogFragment().show(activity.home().childFragmentManager, null)
        idle(5_000)
        assertTrue(isDue)
    }

    @Test
    fun aScreenLeftRightAfterTheHintKeepsItDue() {
        launchWithHint()
        idle(500)
        controllers.last().pause().stop()
        idle(5_000)
        assertTrue(isDue)
    }

    @Test
    fun aScreenClosedRightAfterTheHintLetsTheNextScreenShowIt() {
        launchWithHint()
        idle(500)
        controllers.last().pause().stop().destroy()
        assertTrue(isDue)

        val next = launch()
        idle(1_000)
        assertEquals(next.getString(R.string.rate_hint_text), next.hint())
    }

    @Test
    fun tappingTheActionAtOnceSpendsTheHint() {
        val activity = launchWithHint()
        activity.findViewById<View>(com.google.android.material.R.id.snackbar_action).performClick()
        assertFalse(isDue)
    }

    @Test
    fun nothingShowsBeforeItIsDue() {
        val activity = launch()
        idle(2_000)
        assertNull(activity.hint())
    }
}

/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.view.View
import kotlinx.coroutines.runBlocking
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowEnvironment

/** Only "Skip" and the last page end the introduction for good; Back leaves Ordo and it comes again. */
@RunWith(RobolectricTestRunner::class)
class OnboardingActivityTest {
    private val controller by lazy { Robolectric.buildActivity(OnboardingActivity::class.java) }
    private val activity get() = controller.get()

    @Before
    fun setUp() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        // Environment.isExternalStorageManager() asks about the first external folder, Robolectric has none.
        ShadowEnvironment.addExternalDir("emulated")
        controller.get().setTheme(R.style.Theme_MaterialFiles)
        controller.setup()
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
    }

    private fun isDone() = runBlocking { OnboardingActivity.isDone(activity) }

    @Test
    fun backOnTheFirstPageLeavesWithoutFinishingTheIntroduction() {
        activity.onBackPressedDispatcher.onBackPressed()
        assertTrue(activity.isFinishing)
        assertFalse(isDone())
    }

    @Test
    fun backOnALaterPageGoesToTheOneBefore() {
        activity.findViewById<View>(R.id.nextButton).performClick()
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.pageSafety).visibility)
        activity.onBackPressedDispatcher.onBackPressed()
        assertFalse(activity.isFinishing)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.pageWelcome).visibility)
    }

    @Test
    fun skipFinishesTheIntroduction() {
        activity.findViewById<View>(R.id.skipButton).performClick()
        assertTrue(activity.isFinishing)
        assertTrue(isDone())
    }
}

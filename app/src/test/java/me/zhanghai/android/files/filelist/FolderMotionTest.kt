/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.animation.ValueAnimator
import android.app.Activity
import android.os.Looper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.time.Duration
import java8.nio.file.Paths
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class FolderMotionTest {
    private lateinit var list: RecyclerView
    private lateinit var motion: FolderMotion
    private val outer by lazy { Paths.get("/storage/emulated/0") }
    private val inner by lazy { Paths.get("/storage/emulated/0/Download") }

    @Before
    fun setUp() {
        useRobolectricApplication()
        Settings.FILE_LIST_ANIMATION.putValue(true)
        // Whatever the test class before this one left behind.
        Settings.MOTION.putValue("full")
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        // A window takes over Robolectric's animation scale, 0, which also is the end of all motion in Ordo.
        ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 1f)
        list = RecyclerView(activity).apply { layoutManager = LinearLayoutManager(activity) }
        activity.setContentView(list)
        motion = FolderMotion(list)
        motion.onListShown(outer)
    }

    @After
    fun tearDown() = Settings.MOTION.putValue("full")

    private fun atRest() = list.scaleX == 1f && list.scaleY == 1f && list.alpha == 1f

    @Test
    fun aFolderGrowsOnTheWayInAndSettlesOnTheWayBack() {
        assertTrue("the first list is simply there", atRest())
        motion.onListShown(inner)
        assertTrue(list.scaleX < 1f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        assertEquals(1f, list.scaleX, 0f)
        assertTrue(atRest())
        motion.onListShown(inner)
        assertTrue("a reload moves nothing", atRest())
        motion.onListShown(outer)
        assertTrue(list.scaleX > 1f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        assertTrue(atRest())
    }

    @Test
    fun withoutMotionTheListOnlyChanges() {
        Settings.MOTION.putValue("off")
        motion.onListShown(inner)
        assertTrue(atRest())
    }
}

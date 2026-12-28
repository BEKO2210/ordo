/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video.library

import android.app.AppOpsManager
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import java.text.Collator
import java.time.Duration
import java.util.Locale
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.EdgeFadeHorizontalScrollView
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.video.VideoItem
import me.zhanghai.android.files.viewer.video.VideoLauncherActivity
import me.zhanghai.android.files.viewer.video.VideoLibrary
import me.zhanghai.android.files.viewer.video.fadeEnds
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowEnvironment

/**
 * The new design's library bar: folder chips fade at the screen edge, pin under the title after a scroll, and
 * leave room for a large font or a missing row.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "de-w412dp-h915dp-night-xxhdpi")
class VideoLibraryLookTest {
    private val controllers = mutableListOf<ActivityController<VideoLauncherActivity>>()
    private lateinit var oldDesign: String

    @Before
    fun setUp() {
        useRobolectricApplication()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        oldDesign = Settings.DESIGN.valueCompat
        Settings.DESIGN.putValue("golden")
        ShadowEnvironment.addExternalDir("emulated")
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context.getSystemService(AppOpsManager::class.java)).setMode(
            "android:manage_external_storage", context.applicationInfo.uid, context.packageName, AppOpsManager.MODE_ALLOWED
        )
    }

    @After
    fun tearDown() {
        controllers.forEach { runCatching { it.pause().stop().destroy() } }
        Settings.DESIGN.putValue(oldDesign)
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out: $what\n${busyWorkers()}" }
            shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
        }
    }

    private fun film(name: String, folder: String) =
        VideoItem("/storage/emulated/0/$folder/$name.mp4", name, 60_000, 100, System.currentTimeMillis())

    private fun library(): VideoLauncherActivity {
        val controller = Robolectric.buildActivity(VideoLauncherActivity::class.java).setup()
        controllers += controller
        val activity = controller.get()
        waitFor("the library") { activity.library != null }
        val films = listOf(
            film("Tears", "Movies"), film("Sintel", "Download"), film("Bunny", "DCIM"),
            film("Spring", "WhatsApp"), film("Clip", "Camera")
        )
        val collator = Collator.getInstance(Locale.GERMAN)
        activity.library = VideoLibrary(films, true, collator)
        activity.shelves = VideoShelves(films, collator)
        activity.continueCards = listOf(ContinueCard(films[0], 10_000, null, 1))
        films.mapTo(activity.withoutPicture) { VideoShelves.watchedKey(it) }
        activity.render()
        settleLayout(activity)
        return activity
    }

    @Test
    fun folderFadeSitsAtTheScreenEdge() {
        val scroller = EdgeFadeHorizontalScrollView(RuntimeEnvironment.getApplication()).apply {
            setPadding(40, 0, 40, 0)
            clipToPadding = false
            addView(TextView(context).apply { text = "Alle"; setPadding(0, 0, 2000, 0) })
            fadeEnds()
            measure(
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(80, View.MeasureSpec.EXACTLY)
            )
            layout(0, 0, 400, 80)
            scrollTo(80, 0)
        }
        // Padding stays on the scroller; the fade is offset to the view's own left/right edges.
        assertEquals(40, scroller.paddingLeft)
        assertEquals(40, scroller.paddingRight)
        assertEquals(-40, scroller.leftPaddingOffsetForTest())
        assertEquals(40, scroller.rightPaddingOffsetForTest())
        assertTrue(scroller.isHorizontalFadingEdgeEnabled)

        val plain = HorizontalScrollView(RuntimeEnvironment.getApplication()).apply {
            setPaddingRelative(40, 0, 40, 0)
            clipToPadding = false
            addView(LinearLayout(context).apply { addView(TextView(context).apply { text = "Chip" }) })
            fadeEnds()
        }
        // Without EdgeFadeHorizontalScrollView the helper moves the side padding onto the child.
        assertEquals(0, plain.paddingStart)
        assertEquals(0, plain.paddingEnd)
        assertEquals(40, plain.getChildAt(0).paddingStart)
        assertEquals(40, plain.getChildAt(0).paddingEnd)
    }

    @Test
    fun folderChipsStayPinnedUnderTheTitleAfterAScroll() {
        val activity = library()
        val toolbar = activity.findViewById<View>(R.id.toolbar)
        val folders = activity.findViewById<View>(R.id.folderScroller)
        assertTrue(folders.isVisible)
        assertFalse(activity.findViewById<RecyclerView>(R.id.recyclerView).tree().any { it === folders })
        assertTrue(folders.parent is LinearLayout)
        assertEquals(toolbar, (folders.parent as ViewGroup).getChildAt(0))

        val list = activity.findViewById<RecyclerView>(R.id.recyclerView)
        list.scrollBy(0, 2_000)
        settleLayout(activity)

        assertEquals(toolbar.bottom, folders.top)
        assertTrue(folders.isVisible)
        val header = folders.parent as View
        assertTrue(header === toolbar.parent)
        // The soft edge starts where the bar (title + chips) ends.
        val edge = (0 until (list.parent as ViewGroup).childCount)
            .map { (list.parent as ViewGroup).getChildAt(it) }
            .first { it !== list && it !== header && it.id != R.id.emptyGroup }
        assertEquals(header.bottom.toFloat(), edge.translationY, 1f)
    }

    @Test
    @Config(qualifiers = "de-w412dp-h400dp-night-xxhdpi")
    fun onAShortWindowTheChipsScrollWithThePage() {
        val activity = library()
        val folders = activity.findViewById<View>(R.id.folderScroller)
        assertTrue(folders.isVisible)
        assertTrue(activity.findViewById<RecyclerView>(R.id.recyclerView).tree().any { it === folders })
    }

    private fun View.tree(): Sequence<View> = sequence {
        yield(this@tree)
        if (this@tree is ViewGroup) for (i in 0 until childCount) yieldAll(getChildAt(i).tree())
    }

    /** Exposes the protected padding offsets used by the framework's fading edge. */
    private fun EdgeFadeHorizontalScrollView.leftPaddingOffsetForTest(): Int =
        View::class.java.getDeclaredMethod("getLeftPaddingOffset").apply { isAccessible = true }.invoke(this) as Int

    private fun EdgeFadeHorizontalScrollView.rightPaddingOffsetForTest(): Int =
        View::class.java.getDeclaredMethod("getRightPaddingOffset").apply { isAccessible = true }.invoke(this) as Int
}

/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.graphics.Bitmap
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import androidx.core.view.children
import androidx.lifecycle.ViewModelProvider
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.resetSnackbarManager
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController

/** Choosing a Look far to the right, or its picture arriving, must not send the row back to its start or swap the tile under a finger. */
@RunWith(RobolectricTestRunner::class)
class LookRowKeepsItsPlaceTest {
    @get:Rule
    val temp = TemporaryFolder()

    private var controller: ActivityController<ImageEditorActivity>? = null

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        Settings.DESIGN.putValue("classic")
        Settings.MOTION.putValue("full")
        resetSnackbarManager()
    }

    @Test
    fun theRowStaysWhenALookIsChosen() {
        val activity = openLooks("classic")
        val scroll = activity.findViewById<HorizontalScrollView>(R.id.looksScroll)
        val row = scroll.getChildAt(0) as ViewGroup
        // The last tile imports a LUT; the one before it is the last built-in Look.
        val tile = row.children.toList().dropLast(1).last()
        scroll.scrollTo(200, 0)
        val scrolledTo = scroll.scrollX
        assertTrue("the row scrolls", scrolledTo > 0)

        tile.performClick()
        repeat(20) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(50) }

        layOut(activity)
        val scrollAfter = activity.findViewById<HorizontalScrollView>(R.id.looksScroll)
        val rowAfter = scrollAfter.getChildAt(0) as ViewGroup
        assertEquals("the row stays where it was", scrolledTo, scrollAfter.scrollX)
        assertSame("the tile stays the same view", tile, rowAfter.children.single { it.tag == tile.tag })
        assertTrue(tile.isSelected)
    }

    @Test
    fun inTheNewDesignTheRowStaysWhereItWasSwipedToAndAChosenLookInSight() {
        val activity = openLooks("golden")
        val model = ViewModelProvider(activity.supportFragmentManager.fragments.single())[ImageEditorViewModel::class.java]
        // All tiles are there before the picture is loaded.
        repeat(200) { if (model.uiState.value.looks.none { it.bitmap != null }) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(50) } }
        shadowOf(Looper.getMainLooper()).idle()
        layOut(activity)
        val scroll = activity.findViewById<HorizontalScrollView>(R.id.looksScroll)
        val row = scroll.getChildAt(0) as ViewGroup
        // The last two tiles save and import; the one before them is the last built-in Look.
        val tile = row.children.toList().dropLast(2).last()
        scroll.scrollTo(200, 0)
        val scrolledTo = scroll.scrollX
        assertTrue("the row scrolls", scrolledTo > 0)

        // Without a finger there is a focus, and the row would scroll to its tile.
        assertTrue(activity.findViewById<View>(R.id.studioClose).requestFocus())
        // A change makes all pictures anew; "None" stays chosen, out of sight.
        model.set(ExposureOperation(.5f))
        repeat(20) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(50) }
        layOut(activity)
        assertSame(scroll, activity.findViewById(R.id.looksScroll))
        assertEquals("arriving pictures leave the row where it is", scrolledTo, scroll.scrollX)

        tile.performClick()
        repeat(20) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(50) }
        layOut(activity)
        assertSame(scroll, activity.findViewById(R.id.looksScroll))
        assertSame("the tile stays the same view", tile, row.children.single { it.tag == tile.tag })
        assertTrue(tile.isSelected)
        assertTrue("the chosen look is in sight", tile.left >= scroll.scrollX && tile.right <= scroll.scrollX + scroll.width)

        scroll.scrollTo(0, 0)
        activity.findViewById<View>(R.id.minus).performClick()
        repeat(20) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(50) }
        layOut(activity)
        assertEquals("setting the strength leaves the row where it is", 0, scroll.scrollX)
    }

    // Nothing draws here, so the window is laid out by hand.
    private fun layOut(activity: ImageEditorActivity) = activity.window.decorView.run {
        measure(View.MeasureSpec.makeMeasureSpec(412, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY))
        layout(0, 0, 412, 900)
    }

    private fun openLooks(design: String): ImageEditorActivity {
        useRobolectricApplication()
        resetSnackbarManager()
        Settings.DESIGN.putValue(design)
        // A glide only moves on while frames are drawn, which a test does not do.
        Settings.MOTION.putValue("off")
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        val file = temp.newFile("look.png")
        file.outputStream().use {
            Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val intent = ImageEditorActivity.createIntent(RuntimeEnvironment.getApplication(), Paths.get(file.path))
        val activity = Robolectric.buildActivity(ImageEditorActivity::class.java, intent)
            .also { controller = it }.setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        activity.findViewById<ViewGroup>(R.id.toolRow).children.single { it.tag.toString() == "LOOKS" }
            .performClick()
        shadowOf(Looper.getMainLooper()).idle()
        fun tiles() = (activity.findViewById<HorizontalScrollView>(R.id.looksScroll).getChildAt(0) as ViewGroup).childCount
        // The picture and the built-in Looks load on another thread; None, Save and Import are there at once.
        repeat(200) { if (tiles() <= 3) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(50) } }
        assertTrue("the Looks come although the tool was opened before the picture was loaded", tiles() > 3)
        layOut(activity)
        return activity
    }
}

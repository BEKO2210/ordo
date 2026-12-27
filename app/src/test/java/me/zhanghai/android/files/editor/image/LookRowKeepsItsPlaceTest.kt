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
import java8.nio.file.Paths
import me.zhanghai.android.files.R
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
        resetSnackbarManager()
    }

    @Test
    fun theRowStaysWhenALookIsChosen() {
        useRobolectricApplication()
        resetSnackbarManager()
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
        // Nothing draws here, so the window is laid out by hand.
        fun layOut() = activity.window.decorView.run {
            measure(View.MeasureSpec.makeMeasureSpec(412, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY))
            layout(0, 0, 412, 900)
        }
        fun tiles() = (activity.findViewById<HorizontalScrollView>(R.id.looksScroll).getChildAt(0) as ViewGroup).childCount
        // The picture and the built-in Looks load on another thread; None, Save and Import are there at once.
        repeat(200) { if (tiles() <= 3) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(50) } }
        assertTrue("the Looks come although the tool was opened before the picture was loaded", tiles() > 3)
        layOut()
        val scroll = activity.findViewById<HorizontalScrollView>(R.id.looksScroll)
        val row = scroll.getChildAt(0) as ViewGroup
        // The last tile imports a LUT; the one before it is the last built-in Look.
        val tile = row.children.toList().dropLast(1).last()
        scroll.scrollTo(200, 0)
        val scrolledTo = scroll.scrollX
        assertTrue("the row scrolls", scrolledTo > 0)

        tile.performClick()
        repeat(20) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(50) }

        layOut()
        val scrollAfter = activity.findViewById<HorizontalScrollView>(R.id.looksScroll)
        val rowAfter = scrollAfter.getChildAt(0) as ViewGroup
        assertEquals("the row stays where it was", scrolledTo, scrollAfter.scrollX)
        assertSame("the tile stays the same view", tile, rowAfter.children.single { it.tag == tile.tag })
        assertTrue(tile.isSelected)
    }
}

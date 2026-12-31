/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.image

import android.graphics.Bitmap
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import coil.Coil
import coil.ImageLoader
import java.io.File
import java.time.Duration
import me.zhanghai.android.files.R
import me.zhanghai.android.files.coil.initializeCoil
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.assertActions
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.testing.openMore
import me.zhanghai.android.files.testing.saveScreenshot
import me.zhanghai.android.files.testing.screenshotPhotos
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.showSystemBars
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Everything the viewer does, once more in the new design, and what only that has. */
class ImageViewerNewDesignTest : ImageViewerScreenTest() {
    @Before
    fun useNewDesign() = Settings.DESIGN.putValue("golden")

    @After
    fun useClassicDesign() = Settings.DESIGN.putValue("classic")

    private fun photos(count: Int): Array<File> = Array(count) { index ->
        val file = File(temp.root, "IMG_${1200 + index}.jpg")
        val photo = screenshotPhotos.getOrNull(index)
        if (photo != null) {
            photo.copyTo(file, overwrite = true)
        } else {
            file.outputStream().use {
                Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it)
            }
        }
        file
    }

    private fun withRealPictures(test: () -> Unit) {
        val application = RuntimeEnvironment.getApplication()
        initializeCoil()
        Coil.setImageLoader(Coil.imageLoader(application).newBuilder().allowHardware(false).build())
        try {
            test()
        } finally {
            Coil.setImageLoader(ImageLoader(application))
        }
    }

    private fun settle(activity: ImageViewerActivity) {
        repeat(8) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150))
            Thread.sleep(if (screenshotPhotos.isEmpty()) 5 else 200)
        }
        settleLayout(activity)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun moreForLocalPictures() = withRealPictures {
        for (mode in listOf("night", "notnight")) {
            RuntimeEnvironment.setQualifiers("de-w360dp-h780dp-port-$mode-xhdpi")
            val activity = launchPictures(*photos(8), position = 3)
            showSystemBars(activity)
            settle(activity)
            // Test paths are JVM paths. Present the same file as editable for this menu only.
            io.mockk.mockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
            try {
                io.mockk.every { any<java8.nio.file.Path>().isLinuxPath } returns true
                val sheet = activity.toolbar().openMore()
                settle(activity)
                saveScreenshot(activity, "bilder-betrachter-$mode", sheet.window)
                sheet.assertActions(R.id.action_edit_image, R.id.action_details, R.id.action_delete,
                    R.id.action_share, R.id.action_show_in_folder)
                sheet.dismiss()
            } finally {
                io.mockk.unmockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
            }
            activity.finish()
        }
    }

    private fun checkScreen(name: String) = withRealPictures {
        val activity = launchPictures(*photos(9), position = 3)
        // The test's file system is not the phone's own, which the editor asks for.
        activity.findViewById<View>(R.id.editButton).isVisible = true
        showSystemBars(activity)
        settle(activity)
        assertEquals("", layoutProblems(activity.findViewById<ViewGroup>(R.id.bottomBar)).joinToString("\n"))
        val bar = activity.findViewById<View>(R.id.bottomBar)
        assertTrue("${bar.left} to ${bar.right}", bar.left >= 0 && bar.right <= activity.window.decorView.width)
        // The day instead of the name, which TalkBack and the device tests find on the picture.
        waitFor("the day") { activity.toolbar().title.toString() != activity.title.toString() }
        assertEquals("4/9", activity.toolbar().subtitle.toString())
        assertEquals("IMG_1203.jpg", activity.pager()!!.contentDescription.toString())
        settle(activity)
        saveScreenshot(activity, "viewer-$name")
        val dialog = activity.openDetails()
        waitFor("the rows") { dialog.findViewById<ViewGroup>(R.id.rows).childCount > 0 }
        settle(activity)
        saveScreenshot(activity, "viewer-$name-details", dialog.window!!)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "de-w412dp-h915dp-night-420dpi")
    fun theScreenInTheDark() = checkScreen("dark")

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "de-w412dp-h915dp-420dpi")
    fun theScreenInTheLightModeIsDarkToo() = checkScreen("light")

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "de-w360dp-h740dp-xhdpi")
    fun theScreenWithLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        checkScreen("font200")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "de-w915dp-h412dp-land-420dpi")
    fun theScreenInLandscapeLeavesTheHeightToThePicture() = withRealPictures {
        val activity = launchPictures(*photos(4), position = 1)
        activity.findViewById<View>(R.id.editButton).isVisible = true
        showSystemBars(activity)
        settle(activity)
        // Shown late, only by this test: what changed inside the last layout pass is measured by the next one.
        activity.findViewById<View>(R.id.editButton).requestLayout()
        settle(activity)
        assertEquals("", layoutProblems(activity.findViewById<ViewGroup>(R.id.bottomBar)).joinToString("\n"))
        assertFalse(activity.findViewById<View>(R.id.filmStrip).isShown)
        saveScreenshot(activity, "viewer-landscape")
    }

    @Test
    @Config(qualifiers = "w412dp-h915dp")
    fun theFilmStripFollowsThePagerAndLeadsToAPicture() {
        val activity = launchPictures(*photos(6), position = 2)
        settle(activity)
        val strip = activity.findViewById<RecyclerView>(R.id.filmStrip)
        assertTrue(strip.isShown)
        fun tile(position: Int) = strip.findViewHolderForAdapterPosition(position)!!.itemView
        assertTrue(tile(2).isSelected)
        assertEquals("IMG_1203.jpg, 4/6", tile(3).contentDescription.toString())
        tile(3).performClick()
        waitFor("the next picture") { activity.title.toString() == "IMG_1203.jpg" }
        settle(activity)
        assertTrue(tile(3).isSelected)
        assertFalse(tile(2).isSelected)
    }

    @Test
    fun theDetailsButtonOpensTheSheetWithASignForEveryRow() {
        val activity = launchPictures(*photos(1))
        assertFalse(activity.findViewById<View>(R.id.filmStrip).isShown)
        activity.findViewById<View>(R.id.infoButton).performClick()
        val dialog = activity.openDetails()
        val rows = dialog.findViewById<ViewGroup>(R.id.rows)
        waitFor("the rows") { rows.childCount > 2 }
        for (index in 0 until rows.childCount) {
            val row = rows.getChildAt(index)
            assertTrue(row.findViewById<TextView>(R.id.value).text.isNotEmpty())
            assertTrue(row.findViewById<android.widget.ImageView>(R.id.sign).drawable != null)
        }
    }
}

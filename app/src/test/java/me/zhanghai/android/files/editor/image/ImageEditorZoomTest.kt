/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.graphics.Bitmap
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.core.view.children
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.ZOOMED_PHONE
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.testing.resetSnackbarManager
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The image editor on an older user's phone: display zoom at its maximum (320 dp wide), a large font, German. Every
 * tool's panel and the top bar keep their buttons and texts whole, inside the screen and off each other.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = ZOOMED_PHONE)
class ImageEditorZoomTest {
    @get:Rule
    val temp = TemporaryFolder()

    private var controller: ActivityController<ImageEditorActivity>? = null

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
        resetSnackbarManager()
    }

    private fun launch(fontScale: Float): ImageEditorActivity {
        RuntimeEnvironment.setFontScale(fontScale)
        useRobolectricApplication()
        resetSnackbarManager()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        val file = temp.newFile("zoom.png")
        file.outputStream().use {
            Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val intent = ImageEditorActivity.createIntent(RuntimeEnvironment.getApplication(), Paths.get(file.path))
        val activity = Robolectric.buildActivity(ImageEditorActivity::class.java, intent)
            .also { controller = it }.setup().get()
        assertFalse(activity.isFinishing)
        settleLayout(activity)
        return activity
    }

    /** Every tool's panel, one after the other. */
    private fun panelProblems(activity: ImageEditorActivity): List<String> {
        val controls = activity.findViewById<ViewGroup>(R.id.controls)
        val tools = activity.findViewById<ViewGroup>(R.id.toolRow).children.toList()
        assertTrue(tools.size >= 12)
        return tools.flatMap { tool ->
            tool.performClick()
            settleLayout(activity)
            layoutProblems(controls).map { "${(tool as TextView).text}: $it" }
        }
    }

    /** Back, the icon actions, the whole word "Speichern" and the ⋮ menu, side by side inside the bar. */
    private fun toolbarProblems(activity: ImageEditorActivity): List<String> {
        val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
        val problems = mutableListOf<String>()
        val save = toolbar.findViewById<TextView>(R.id.action_save)
        val layout = save.layout
        if (layout.lineCount != 1 || layout.getEllipsisCount(0) > 0 ||
            layout.getLineWidth(0) > save.width - save.totalPaddingLeft - save.totalPaddingRight + 1) {
            problems += "Save is cut: ${layout.lineCount} lines, ${layout.getLineWidth(0)} px text in ${save.width} px"
        }
        val menuView = toolbar.children.single { it is androidx.appcompat.widget.ActionMenuView } as ViewGroup
        // The ⋮ button is the one action view that is not a menu item's.
        if (menuView.children.none { it.id == View.NO_ID }) problems += "no overflow button"
        val parts = (toolbar.children.filter { it !== menuView } + menuView.children).filter { it.isShown }.toList()
        val rects = parts.map { part ->
            Rect(0, 0, part.width, part.height).also { toolbar.offsetDescendantRectToMyCoords(part, it) }
        }
        parts.forEachIndexed { index, part ->
            val rect = rects[index]
            val narrow = part.width < 36 * part.resources.displayMetrics.density
            if (narrow || rect.left < 0 || rect.right > toolbar.width) {
                problems += "${part.javaClass.simpleName} ${part.contentDescription} $rect does not fit the bar"
            }
            for (other in index + 1 until parts.size) {
                if (Rect.intersects(rect, rects[other])) {
                    problems += "${part.contentDescription} $rect overlaps ${parts[other].contentDescription}"
                }
            }
        }
        return problems
    }

    @Test
    fun everyPanelAndTheBarAreWholeAtLargeFont() {
        val activity = launch(1.3f)
        assertEquals("", (toolbarProblems(activity) + panelProblems(activity)).joinToString("\n"))
        // Undo stays in the bar; what does not fit beside "Speichern" waits in the ⋮ menu.
        val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
        assertNotNull(toolbar.findViewById<View>(R.id.action_undo))
        assertNull(toolbar.findViewById<View>(R.id.action_compare))
        assertNotNull(toolbar.menu.findItem(R.id.action_compare))
    }

    @Test
    fun everyPanelAndTheBarAreWholeAtLargestFont() {
        val activity = launch(2f)
        assertEquals("", (toolbarProblems(activity) + panelProblems(activity)).joinToString("\n"))
    }

    @Test
    @Config(qualifiers = "de-w411dp-h891dp-xxhdpi")
    fun anOrdinaryPhoneKeepsAllFourIconActions() = assertAllFourIconActions()

    /**
     * The Galaxy S21's width: the bar uses the empty title space, so nothing is squeezed whether "Compare" fits beside
     * Save (on the device it does) or waits in the menu (Robolectric's fonts are a little wider).
     */
    @Test
    @Config(qualifiers = "de-w384dp-h854dp-xxhdpi")
    fun aGalaxyS21BarIsWhole() {
        assertEquals("", toolbarProblems(launch(1f)).joinToString("\n"))
    }

    private fun assertAllFourIconActions() {
        val activity = launch(1f)
        assertEquals("", toolbarProblems(activity).joinToString("\n"))
        val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
        for (id in listOf(R.id.action_compare, R.id.action_undo, R.id.action_redo, R.id.action_export)) {
            assertNotNull(
                "${activity.resources.getResourceEntryName(id)} left the bar; Save is " +
                    "${toolbar.findViewById<View>(R.id.action_save).width} px of ${toolbar.width}",
                toolbar.findViewById<View>(id)
            )
        }
    }

    @Test
    fun iconActionsGiveWayToSave() {
        // 320 dp at density 2: Back 72 dp, "Speichern" about 113 dp, the ⋮ 48 dp leave room for one icon.
        assertEquals(1, editorToolbarIconCount(640, 226, 96, 144))
        assertEquals(4, editorToolbarIconCount(2000, 226, 96, 144))
        assertEquals(0, editorToolbarIconCount(300, 226, 96, 144))
    }
}

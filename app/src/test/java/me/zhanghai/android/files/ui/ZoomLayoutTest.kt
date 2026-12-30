/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.view.children
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.ImageViewerFragmentBinding
import me.zhanghai.android.files.home.StorageAdapter
import me.zhanghai.android.files.home.StorageSummary
import me.zhanghai.android.files.testing.ZOOMED_PHONE
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * An older user's phone: display zoom at its maximum (320 dp wide), a large font, German. The image viewer's bar and
 * the home screen's storage card keep every button whole and inside its row.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = ZOOMED_PHONE)
class ZoomLayoutTest {
    private var controller: ActivityController<AppCompatActivity>? = null

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
    }

    private fun activity(fontScale: Float): AppCompatActivity {
        RuntimeEnvironment.setFontScale(fontScale)
        useRobolectricApplication()
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).also { controller = it }
        controller.get().setTheme(R.style.Theme_MaterialFiles)
        // The accent an AppActivity adds (CustomThemeHelper); the storage card's buttons take their colours from it.
        controller.get().theme.applyStyle(R.style.ThemeOverlay_Ordo_Accent_Amber, true)
        return controller.setup().get()
    }

    @Test
    fun aBareIconIsCentredAndItsLabelGetsItsOriginalPaddingBack() {
        val activity = activity(1.3f)
        val button = ImageViewerFragmentBinding.inflate(activity.layoutInflater).shareButton
        button.setPaddingRelative(8, 6, 8, 4)
        val action = IconLabelButton(button)
        action.showLabel(false)
        assertEquals(5, button.paddingTop)
        assertEquals(5, button.paddingBottom)
        action.showLabel(true)
        assertEquals(6, button.paddingTop)
        assertEquals(4, button.paddingBottom)
    }

    /** The viewer's layout with the bar fitted as ImageViewerFragment does it; all three buttons shown. */
    private fun viewerBar(fontScale: Float): ImageViewerFragmentBinding {
        val activity = activity(fontScale)
        val binding = ImageViewerFragmentBinding.inflate(activity.layoutInflater)
        activity.setContentView(binding.root)
        val share = IconLabelButton(binding.shareButton)
        val delete = IconLabelButton(binding.deleteButton)
        val steps = listOf(listOf(share, delete), listOf(share, delete, IconLabelButton(binding.editButton)))
        settleLayout(activity)
        val margin = activity.resources.getDimensionPixelSize(R.dimen.image_viewer_bar_margin)
        fitIconLabels(binding.bottomBar, binding.root.width - 2 * margin, steps)
        settleLayout(activity)
        return binding
    }

    private fun assertOneCompactRow(binding: ImageViewerFragmentBinding) {
        assertEquals("", layoutProblems(binding.root).joinToString("\n"))
        val density = binding.root.resources.displayMetrics.density
        val buttons = listOf(binding.shareButton, binding.editButton, binding.deleteButton)
        for (button in buttons) {
            assertTrue("${button.contentDescription} is hidden", button.isShown)
            assertTrue("${button.contentDescription} is ${button.width} px wide", button.width >= 48 * density)
            assertTrue("no description", !button.contentDescription.isNullOrEmpty())
        }
        // The row's own padding (6 dp above and below) and nothing else: no second line, no empty half.
        val tallest = buttons.maxOf { it.height }
        assertTrue(
            "bar ${binding.bottomBar.height} px, buttons $tallest px",
            binding.bottomBar.height <= tallest + 13 * density
        )
        assertTrue(binding.bottomBar.left >= 0 && binding.bottomBar.right <= binding.root.width)
    }

    @Test
    fun viewerBarIsOneRowWithEveryButtonAtLargeFont() {
        assertOneCompactRow(viewerBar(1.3f))
    }

    @Test
    fun viewerBarIsOneRowWithEveryButtonAtLargestFont() {
        val binding = viewerBar(2f)
        assertOneCompactRow(binding)
        // Nothing fits beside two more buttons at this size: icons only, each still named.
        assertEquals("", binding.shareButton.text.toString())
        assertEquals("Teilen", binding.shareButton.contentDescription.toString())
    }

    @Test
    @Config(qualifiers = "de-w480dp-h900dp-xhdpi")
    fun viewerBarKeepsItsLabelsWhereTheyFit() {
        val binding = viewerBar(1f)
        assertOneCompactRow(binding)
        assertEquals(
            listOf("Teilen", "Bearbeiten", "Löschen"),
            listOf(binding.shareButton, binding.editButton, binding.deleteButton).map { it.text.toString() }
        )
    }

    /** The storage card in a list, as on the home screen (which adds its own side padding). */
    private fun storageCard(fontScale: Float): ViewGroup {
        val activity = activity(fontScale)
        val padding = (16 * activity.resources.displayMetrics.density).toInt()
        val list = RecyclerView(activity).apply {
            setPadding(padding, 0, padding, 0)
            layoutManager = LinearLayoutManager(activity)
            adapter = StorageAdapter({}, {}).apply {
                val root = Paths.get("/storage/emulated/0")
                items = listOf(StorageSummary("Interner Speicher", root, 56L shl 30, 113L shl 30, R.drawable.device_icon_white_24dp))
            }
        }
        activity.setContentView(list)
        settleLayout(activity)
        return list.getChildAt(0) as ViewGroup
    }

    private fun assertStorageButtonsWhole(card: ViewGroup) {
        assertEquals("", layoutProblems(card).joinToString("\n"))
        assertEquals("Öffnen", card.findViewById<android.widget.TextView>(R.id.openButton).text.toString())
        assertEquals("Analysieren", card.findViewById<android.widget.TextView>(R.id.analyzeButton).text.toString())
    }

    @Test
    fun storageButtonsStayWholeAtLargeFont() {
        assertStorageButtonsWhole(storageCard(1.3f))
    }

    @Test
    fun storageButtonsStackAtLargestFont() {
        // The buttons only: at this size the card's two-line texts above them are a matter of their own.
        val row = storageCard(2f).findViewById<LinearLayout>(R.id.actionsRow)
        assertEquals("", layoutProblems(row).joinToString("\n"))
        assertEquals(LinearLayout.VERTICAL, row.orientation)
    }

    @Test
    @Config(qualifiers = "de-w480dp-h900dp-xhdpi")
    fun storageButtonsStaySideBySideWhereTheyFit() {
        val card = storageCard(1f)
        assertStorageButtonsWhole(card)
        assertEquals(LinearLayout.HORIZONTAL, card.findViewById<LinearLayout>(R.id.actionsRow).orientation)
    }

    /** Title and line below it; at a fixed height the lower one was cut off, and gone with the largest font. */
    private fun assertBothTitleLinesFit(layoutRes: Int, fontScale: Float) {
        val activity = activity(fontScale)
        activity.theme.applyStyle(R.style.ThemeOverlay_Ordo_NewDesign, true)
        activity.setContentView(layoutRes)
        val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
        toolbar.title = "Bilder"
        toolbar.subtitle = "195 MB"
        settleLayout(activity)
        val lines = toolbar.children.filterIsInstance<TextView>().toList()
        assertEquals(2, lines.size)
        for (line in lines) {
            assertTrue("font $fontScale: ${line.height} px for a line of ${line.layout.height}", line.height >= line.layout.height)
            assertTrue("font $fontScale", line.bottom <= toolbar.height)
        }
    }

    @Test
    fun bothTitleLinesFitInTheAnalysis() = assertBothTitleLinesFit(R.layout.analysis_fragment, 2f)

    @Test
    fun bothTitleLinesFitInThePictureViewer() = assertBothTitleLinesFit(R.layout.image_viewer_fragment, 2f)

    @Test
    fun bothTitleLinesFitInThePdfViewer() = assertBothTitleLinesFit(R.layout.pdf_viewer_activity, 2f)
}

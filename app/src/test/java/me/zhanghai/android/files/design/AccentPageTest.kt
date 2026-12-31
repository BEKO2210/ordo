/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.abs
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FolderColor
import me.zhanghai.android.files.file.bindFolderIcon
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.testing.saveScreenshot
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.settings.SwatchRowsLayout
import me.zhanghai.android.files.settings.bindFolderColorSwatches
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The two rows of colours on Settings › Appearance, in both designs. */
class AccentPageTest : NewDesignScreens() {
    @Before
    fun setUpAccent() {
        Settings.WALLPAPER_COLORS.putValue(false)
        Settings.ACCENT.putValue("aurora")
    }

    @After
    fun tearDownAccent() {
        Settings.ACCENT.putValue("aurora")
        Settings.FOLDER_COLOR.putValue("theme")
        Settings.BLACK_NIGHT_MODE.putValue(false)
    }

    private fun open(section: String = SettingsActivity.SECTION_APPEARANCE): SettingsActivity =
        launch<SettingsActivity>(SettingsActivity.createIntent(section)).also { settle(it) }

    /** The row with [title], scrolled to the top. */
    private fun row(activity: Activity, title: Int): ViewGroup {
        val list = activity.findViewById<RecyclerView>(androidx.preference.R.id.recycler_view)
        fun find() = (0 until list.childCount).map(list::getChildAt).firstOrNull { row ->
            row.findViewById<android.widget.TextView>(android.R.id.title)?.text == activity.getString(title) &&
                row.findViewById<View>(R.id.swatches) != null
        }
        repeat(20) {
            if (find() != null) return@repeat
            list.scrollBy(0, list.height / 3)
            settle(activity)
        }
        list.scrollBy(0, find()!!.top - list.paddingTop)
        settle(activity)
        return find() as ViewGroup
    }

    private fun swatches(row: View): List<View> =
        row.findViewById<ViewGroup>(R.id.swatches).let { group -> (0 until group.childCount).map(group::getChildAt) }

    private fun checkPreview(row: ViewGroup, name: String) {
        val preview = row.findViewById<View>(R.id.accent_preview)
        val density = row.resources.displayMetrics.density
        assertEquals("$name: visible", View.VISIBLE, preview.visibility)
        assertEquals("$name: width", 110 * density, preview.width.toFloat(), 1f)
        assertEquals("$name: height", 68 * density, preview.height.toFloat(), 1f)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, preview.importantForAccessibility)
        val bounds = Rect(0, 0, preview.width, preview.height)
        row.offsetDescendantRectToMyCoords(preview, bounds)
        assertTrue("$name: preview inside row", Rect(0, 0, row.width, row.height).contains(bounds))
        val dots = row.findViewById<View>(R.id.swatches)
        val dotBounds = Rect(0, 0, dots.width, dots.height)
        row.offsetDescendantRectToMyCoords(dots, dotBounds)
        val title = row.findViewById<View>(android.R.id.title)
        val titleBounds = Rect(0, 0, title.width, title.height)
        row.offsetDescendantRectToMyCoords(title, titleBounds)
        if (row.resources.configuration.fontScale <= 1.3f) {
            assertTrue("$name: beside the title", bounds.left >= titleBounds.right)
            assertEquals("$name: on the right edge", row.width - row.paddingRight, bounds.right)
        } else {
            assertEquals("$name: text edge", titleBounds.left.toFloat(), bounds.left.toFloat(), 1.5f)
            assertTrue("$name: below the title", bounds.top >= titleBounds.bottom)
        }
        assertTrue("$name: above the dots", bounds.bottom <= dotBounds.top)
        assertEquals("$name: labels fit", emptyList<String>(), layoutProblems(row))
    }

    private fun fills(row: ViewGroup, end: Int, name: String): List<Int> {
        val density = row.resources.displayMetrics.density
        val circle = 40 * density
        val lines = swatches(row).map { cell ->
            Rect(0, 0, cell.width, cell.height).also { row.offsetDescendantRectToMyCoords(cell, it) }
        }.groupBy { it.top }.values.toList()
        for (cells in lines) {
            val centres = cells.map { it.exactCenterX() }
            assertEquals("$name: starts at the edge", row.paddingLeft + circle / 2, centres.first(), 1.5f)
            assertEquals("$name: ends at the edge", end - circle / 2, centres.last(), 1.5f)
            val steps = centres.zipWithNext { a, b -> b - a }
            assertTrue("$name: even $steps", steps.all { abs(it - steps.first()) <= 1.5f })
            assertTrue("$name: room for a finger $steps", steps.all { it >= 50 * density - 1 } && cells.all { it.height() >= 48 * density })
        }
        return lines.map { it.size }
    }

    @Test
    fun themeFolderDotMatchesTheDrawnFolderForEveryAccent() {
        val values = RuntimeEnvironment.getApplication().resources.getStringArray(R.array.pref_entry_values_accent)
        for (mode in listOf("night", "notnight")) for (design in listOf("golden", "classic")) for (value in values) {
            RuntimeEnvironment.setQualifiers("de-w412dp-h915dp-port-$mode-420dpi")
            Settings.DESIGN.putValue(design)
            Settings.ACCENT.putValue(value)
            val activity = open()
            val row = SwatchRowsLayout(activity)
            fun folder(seed: Int?) = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).also {
                val drawable = if (design == "golden") {
                    FolderDrawable(activity, FolderLook.of(activity, seed), null)
                } else {
                    // Across Robolectric qualifier changes getDrawable can reuse the previous mode's vector.
                    // Resolve the real folder XML against this activity's theme on every pass.
                    activity.resources.getXml(R.drawable.file_directory_icon).use { xml ->
                        Drawable.createFromXml(activity.resources, xml, activity.theme)
                    }
                }
                drawable.setBounds(0, 0, 100, 100)
                drawable.draw(Canvas(it))
            }
            val actual = folder(null)
            for (perFolder in listOf(false, true)) {
                bindFolderColorSwatches(row, FolderColor.BLUE, perFolder) {}
                val dot = (row.getChildAt(0) as ViewGroup).getChildAt(0)
                dot.layout(0, 0, 100, 100)
                val picture = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                dot.draw(Canvas(picture))
                val pixel = picture.getPixel(50, 50)
                val label = "$mode $design $value perFolder=$perFolder"
                // The new folder shades its base colour. The same seed must reproduce every pixel.
                if (design == "golden") assertTrue(label, actual.sameAs(folder(pixel)))
                else assertEquals(label, actual.getPixel(25, 24), pixel)
            }
            closeAll()
        }
    }

    @Test
    fun theColoursFillTheWidthOnEveryScreen() {
        val screens = mapOf(
            "360" to "w360dp-h740dp-port-notnight-xhdpi", "360-dark" to "w360dp-h740dp-port-night-xhdpi",
            "412" to "w412dp-h915dp-port-notnight-420dpi", "412-dark" to "w412dp-h915dp-port-night-420dpi",
            "600" to "sw600dp-w600dp-h960dp-port-notnight-xhdpi", "600-dark" to "sw600dp-w600dp-h960dp-port-night-xhdpi",
            "tablet" to "sw800dp-w1280dp-h800dp-land-night-hdpi", "tablet-up" to "sw800dp-w800dp-h1280dp-port-notnight-hdpi"
        )
        for (design in listOf("golden", "classic")) for ((screen, qualifiers) in screens) for (font in listOf(1f, 1.3f, 2f)) {
            Settings.DESIGN.putValue(design)
            RuntimeEnvironment.setQualifiers("de-$qualifiers")
            RuntimeEnvironment.setFontScale(font)
            System.gc()
            val name = "accents-$design-$screen-$font"
            val activity = open()
            val accent = row(activity, R.string.settings_accent_title)
            saveScreenshot(activity, name)
            checkPreview(accent, name)
            assertTrue(name, fills(accent, accent.width - accent.paddingRight, name) in listOf(listOf(6, 6), listOf(12)))
            val folder = row(activity, R.string.settings_folder_color_title)
            saveScreenshot(activity, "$name-folder")
            checkPreview(folder, "$name-folder")
            val group = folder.findViewById<ViewGroup>(R.id.swatches)
            val cell = group.getChildAt(0)
            val pitch = (50 * folder.resources.displayMetrics.density + 0.5f).toInt()
            val expected = if (group.width >= cell.width + 9 * pitch) listOf(10) else listOf(5, 5)
            assertEquals(name, expected, fills(folder, folder.width - folder.paddingRight, name))
            val columns = swatches(folder).groupBy { it.top }.values.map { line ->
                line.map { it.left + it.width / 2f }
            }
            columns.drop(1).forEach { assertEquals("$name: folder dots stand exactly below each other", columns.first(), it) }
            closeAll()
        }
    }

    /** The narrowest phone needs more lines; the app palettes have one choice more. Never a line with a single colour. */
    @Test
    @Config(qualifiers = "de-w320dp-h640dp-port-notnight-xhdpi")
    fun aNarrowPhoneGetsMoreLines() {
        val accent = row(open(), R.string.settings_accent_title)
        assertEquals(listOf(4, 4, 4), fills(accent, accent.width - accent.paddingRight, "320"))
        closeAll()
        for (section in listOf(
            SettingsActivity.SECTION_MUSIC, SettingsActivity.SECTION_VIDEO, SettingsActivity.SECTION_PICTURES,
            SettingsActivity.SECTION_PDF, SettingsActivity.SECTION_TEXT
        )) {
            val palette = row(open(section), R.string.settings_app_accent_title)
            assertEquals(listOf(5, 4, 4), fills(palette, palette.width - palette.paddingRight, "320 $section"))
            closeAll()
        }
    }

    /** What a dot shows is what the app then wears: list, names and overlays are written down in different places. */
    @Test
    @Config(qualifiers = "de-w412dp-h915dp-port-notnight-420dpi")
    fun everyDotHasTheColourItsAccentGivesTheApp() {
        val values = RuntimeEnvironment.getApplication().resources.getStringArray(R.array.pref_entry_values_accent)
        assertEquals(12, values.size)
        for (design in listOf("golden", "classic")) for ((index, value) in values.withIndex()) {
            Settings.DESIGN.putValue(design)
            Settings.ACCENT.putValue(value)
            val activity = open()
            val row = row(activity, R.string.settings_accent_title)
            val primary = activity.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
            val name = if (value == "aurora" && design == "golden") "folder" else value
            val id = activity.resources.getIdentifier("accent_${name}_primary", "color", activity.packageName)
            assertEquals("$design $value", ContextCompat.getColor(activity, id), primary)
            val dot = swatches(row)[index]
            val picture = Bitmap.createBitmap(dot.width, dot.height, Bitmap.Config.ARGB_8888)
            dot.draw(Canvas(picture))
            // Above the tick.
            val pixel = picture.getPixel(dot.width / 2, dot.height / 2 - (12 * activity.resources.displayMetrics.density).toInt())
            assertEquals("$design $value", Integer.toHexString(primary), Integer.toHexString(pixel))
            closeAll()
        }
    }

    /** Red as the accent leaves another red to errors and deleting, also on the dark screens of the viewers in the day. */
    @Test
    @Config(qualifiers = "de-w412dp-h915dp-port-notnight-420dpi")
    fun errorsKeepApartFromTheRedAccent() {
        fun error(night: Boolean, accent: String): Int {
            RuntimeEnvironment.setQualifiers(if (night) "+night" else "+notnight")
            Settings.ACCENT.putValue(accent)
            return open().getColorByAttr(androidx.appcompat.R.attr.colorError).also { closeAll() }
        }
        assertEquals(0xFF7F1D1D.toInt(), error(night = false, "red"))
        assertEquals(0xFFFFB4AB.toInt(), error(night = true, "red"))
        assertEquals(0xFFDC2626.toInt(), error(night = false, "pink"))
        assertEquals(0xFFF87171.toInt(), error(night = true, "pink"))
        RuntimeEnvironment.setQualifiers("+notnight")
        Settings.ACCENT.putValue("red")
        val viewer = org.robolectric.Robolectric.buildActivity(
            me.zhanghai.android.files.viewer.image.ImageViewerActivity::class.java
        ).also { controllers += it }.get()
        (viewer as AppCompatActivity).setTheme(R.style.Theme_MaterialFiles_Immersive)
        me.zhanghai.android.files.theme.custom.CustomThemeHelper.apply(viewer)
        assertEquals(0xFFFFB4AB.toInt(), viewer.getColorByAttr(androidx.appcompat.R.attr.colorError))
    }

    @Test
    fun redInUse() {
        for (design in listOf("golden", "classic")) for (look in listOf(Look.LIGHT, Look.DARK)) for (accent in listOf("red", "lime")) {
            Settings.DESIGN.putValue(design)
            Settings.ACCENT.putValue(accent)
            onEach(look) {
                val activity = launch<SettingsActivity>()
                settle(activity)
                saveScreenshot(activity, "accents-use-$design-$accent-${look.name.lowercase()}")
                val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.trash_empty_action)
                    .setMessage(activity.resources.getQuantityString(R.plurals.trash_delete_message_format, 4, 4))
                    .setPositiveButton(R.string.trash_delete_permanently_action, null)
                    .setNegativeButton(android.R.string.cancel, null).show().apply { markDeletion() }
                shoot(activity, "accents-delete-$design-$accent", look, dialog.window, sound = false)
            }
        }
    }
}

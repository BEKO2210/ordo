/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.view.View
import android.view.ViewGroup
import androidx.appcompat.widget.ActionMenuView
import androidx.appcompat.widget.SearchView
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.testing.assertActions
import me.zhanghai.android.files.testing.openMore
import me.zhanghai.android.files.trash.TrashActivity
import me.zhanghai.android.files.util.getColorByAttr
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The settings in the new design, on every kind of screen. */
class SettingsLookTest : NewDesignScreens() {
    private fun SettingsActivity.list(): RecyclerView = findViewById(androidx.preference.R.id.recycler_view)

    @Test
    fun settingsMoreKeepsTheHomeAction() = onEach(Look.PHONE_360) {
        val activity = launch<SettingsActivity>()
        settle(activity)
        val bar = activity.findViewById<Toolbar>(R.id.toolbar)
        assertTrue(bar.menu.findItem(R.id.action_search).isVisible)
        assertTrue(!bar.menu.findItem(R.id.action_home).isVisible)
        val dialog = bar.openMore()
        dialog.assertActions(R.id.action_home)
        dialog.dismiss()
    }

    @Test
    fun overview() = onEach { look ->
        val activity = launch<SettingsActivity>()
        shoot(activity, "settings", look)
        activity.list().scrollBy(0, 5000)
        shoot(activity, "settings-end", look, sound = false)
    }

    /** The kit's "more" button is 40 dp wide (a11y-scan on the A15, 29.12.2026). */
    @Test
    fun theButtonsOfTheTitleBarAreLargeEnoughToHit() = onEach(Look.DARK, Look.TABLET) {
        for (activity in listOf(launch<SettingsActivity>(), launch<TrashActivity>())) {
            settle(activity)
            val density = activity.resources.displayMetrics.density
            val bar = activity.findViewById<ViewGroup>(R.id.toolbar)
            val buttons = bar.children.flatMap { (it as? ActionMenuView)?.children ?: sequenceOf(it) }
                .filter { it.isClickable && it.isVisible }.toList()
            assertTrue("${buttons.size} buttons", buttons.size >= 2)
            for (button in buttons) assertTrue(
                "$button ${button.width / density} x ${button.height / density}",
                button.width >= 48 * density - 1 && button.height >= 48 * density - 1
            )
        }
    }

    /** On a tablet the three sections stand beside each other, each with its card, and their headings on one line. */
    @Test
    fun theSectionsStandBesideEachOther() = onEach(Look.TABLET) {
        val activity = launch<SettingsActivity>()
        settle(activity)
        val list = activity.list()
        // Without what an animation still takes away.
        val rows = list.layoutManager!!.run { (0 until childCount).map { getChildAt(it)!! } }
        val headings = rows.filter { it.findViewById<View>(android.R.id.icon) == null }
        assertEquals(3, headings.size)
        assertEquals(3, headings.map { it.left }.distinct().size)
        assertEquals(1, headings.map { it.top + it.paddingTop }.distinct().size)
        // No row stands on another one.
        for (row in rows) for (other in rows) {
            if (row !== other && (row.left + row.right) / 2 in other.left..other.right) assertTrue(
                "${row.top} to ${row.bottom}, ${other.top} to ${other.bottom}", row.bottom <= other.top || other.bottom <= row.top
            )
        }
    }

    @Test
    fun everyRowOfCardsIsFull() {
        for (columns in 1..3) for (count in 1..13) {
            val spans = (0 until count).map { pageCardSpan(it, count, columns) }
            var filled = 0
            for (span in spans) {
                filled += span
                assertTrue("$count in $columns: $spans", filled <= PAGE_UNITS)
                if (filled == PAGE_UNITS) filled = 0
            }
            assertEquals("$count in $columns: $spans", 0, filled)
        }
    }

    @Test
    fun search() = onEach(Look.DARK, Look.LIGHT, Look.LARGE) { look ->
        for ((name, words) in listOf("search" to "Farbe", "search-empty" to "Xylofon")) {
            val activity = launch<SettingsActivity>()
            val item = activity.findViewById<Toolbar>(R.id.toolbar).menu.findItem(R.id.action_search)
            item.expandActionView()
            (item.actionView as SearchView).setQuery(words, false)
            shoot(activity, "settings-$name", look)
        }
    }

    @Test
    fun pages() = onEach(Look.DARK, Look.LIGHT, Look.TABLET) { look ->
        for (section in SettingsActivity.ALL_SECTIONS) {
            val activity = launch<SettingsActivity>(SettingsActivity.createIntent(section))
            shoot(activity, "settings-$section", look)
            if (section == SettingsActivity.SECTION_TEXT) {
                activity.list().scrollBy(0, 5000)
                shoot(activity, "settings-text-colours", look, sound = false)
            }
        }
    }

    /** The classic design has none of it: no cards, its own rows, its own title bar. */
    @Test
    fun theClassicSettingsStayAsTheyWere() {
        Settings.DESIGN.putValue("classic")
        onEach(Look.LIGHT, Look.DARK, Look.TABLET) { look ->
            val activity = launch<SettingsActivity>()
            settle(activity)
            val list = activity.list()
            assertTrue((0 until list.itemDecorationCount).none { list.getItemDecorationAt(it) is CardGroups })
            assertEquals(LinearLayoutManager::class, list.layoutManager!!::class)
            assertNull(activity.findViewById(R.id.pageBottomFade))
            assertEquals(ContextCompat.getColor(activity, R.color.ordo_surface), activity.getColorByAttr(android.R.attr.colorBackground))
            assertEquals(ContextCompat.getColor(activity, R.color.home_card), activity.getColorByAttr(R.attr.ordoCardColor))
            assertNull(activity.findViewById<Toolbar>(R.id.toolbar).background as? GlassDrawable)
            shoot(activity, "settings-classic", look, sound = false)
        }
    }
}

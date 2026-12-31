/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import android.view.LayoutInflater
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.appcompat.view.ContextThemeWrapper
import androidx.preference.PreferenceViewHolder
import com.google.android.material.card.MaterialCardView
import me.zhanghai.android.files.R
import me.zhanghai.android.files.launcher.BuiltInApp
import me.zhanghai.android.files.launcher.IconStyle
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class LauncherIconsPreferenceFragmentTest {
    @Before
    fun setUp() = useRobolectricApplication()

    @Test
    fun colourRowsAndStaticStylePreferenceAreSearchableOnce() {
        val context = RuntimeEnvironment.getApplication()
        val nodes = LauncherIconsPreferenceFragment.searchNodes(context)
        val colors = nodes.first()

        assertFalse(nodes.any { it.key == "launcher_icon_style" })
        val entries = SettingsSearch.index(context, SettingsActivity.SECTION_LAUNCHER_ICONS)
        assertEquals(1, entries.count { it.key == "launcher_icon_style" })
        assertEquals("launcher_icon_style", SettingsSearch.search(entries, "Inlay").single().key)
        assertTrue(colors.isGroup)
        assertEquals(context.getString(R.string.launcher_colors_title), colors.title)
        assertEquals(
            listOf(
                context.getString(R.string.app_name)
            ) + BuiltInApp.available.map { context.getString(it.labelRes) },
            colors.children.map { it.title }
        )
        assertEquals(
            listOf(
                "launcher_color_home"
            ) + BuiltInApp.available.map { "launcher_color_${it.aliasPrefix!!.substringAfterLast('.').lowercase()}" },
            colors.children.map { it.key }
        )
    }

    @Test
    fun noUnavailableAppIsAnnounced() {
        val context = RuntimeEnvironment.getApplication()
        assertFalse(LauncherIconsPreferenceFragment.searchNodes(context).any { it.key == "launcher_soon" })
    }

    @Test
    fun styleCardsShowFiveIconsAndChangeOnlyAfterAnAcceptedChoice() {
        val context = RuntimeEnvironment.getApplication()
        val themedContext = ContextThemeWrapper(context, R.style.Theme_MaterialFiles)
        var accept = false
        val preference = IconStylePreference(context).apply {
            title = context.getString(R.string.launcher_icon_style_title)
            show(IconStyle.FOLD)
            setOnChoose { accept }
        }
        val root = LayoutInflater.from(themedContext).inflate(
            R.layout.icon_style_preference, FrameLayout(themedContext), false
        )
        preference.onBindViewHolder(PreferenceViewHolder.createInstanceForTests(root))
        val row = root.findViewById<LinearLayout>(R.id.icon_style_cards)
        val cards = (0 until row.childCount).map { row.getChildAt(it) as MaterialCardView }

        assertEquals(IconStyle.entries.size, cards.size)
        assertEquals(1, cards.count { it.isChecked })
        for (card in cards) {
            val content = card.getChildAt(0) as LinearLayout
            assertEquals(BuiltInApp.available.size, (content.getChildAt(1) as LinearLayout).childCount)
        }

        cards[0].performClick()
        assertTrue(cards[2].isChecked)
        accept = true
        cards[0].performClick()
        assertTrue(cards[0].isChecked)
        assertFalse(cards[2].isChecked)
    }
}

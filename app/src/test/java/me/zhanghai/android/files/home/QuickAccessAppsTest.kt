/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.home

import android.content.Context
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.children
import androidx.recyclerview.widget.RecyclerView
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.design.Look
import me.zhanghai.android.files.design.NewDesignScreens
import me.zhanghai.android.files.launcher.BuiltInApp
import me.zhanghai.android.files.navigation.BookmarkDirectory
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.saveScreenshot
import me.zhanghai.android.files.ui.WordBreaks
import me.zhanghai.android.files.util.valueCompat
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowDialog

class QuickAccessAppsTest : NewDesignScreens() {
    private val context get() = RuntimeEnvironment.getApplication()
    private val key = "key_home_quick_access_order"

    @After
    fun reset() {
        defaultSharedPreferences.edit().remove(key).remove("launcher_icon_style").commit()
        Settings.BOOKMARK_DIRECTORIES.putValue(emptyList())
        resetHomeSettings()
    }

    @Test
    fun restoringChoiceKeepsFolderIdentityAndIgnoresMissingAndRepeatedEntries() {
        val folder = BookmarkDirectory("Notes", Paths.get("/Notes"))
        Settings.BOOKMARK_DIRECTORIES.putValue(listOf(folder))
        val repository = HomeRepository(context)
        val music = context.getString(BuiltInApp.MUSIC.labelRes)
        val pdf = context.getString(BuiltInApp.PDF.labelRes)
        fun names() = repository.loadQuickAccess().filterNot { it.hideIfEmpty }.map { it.name }
        assertEquals(listOf("Notes"), names())
        val saved = "MUSIC,${folder.id},unknown,PDF,MUSIC"
        defaultSharedPreferences.edit().putString(key, saved).commit()
        assertEquals(listOf(music, "Notes", pdf), names())
        Settings.BOOKMARK_DIRECTORIES.putValue(listOf(folder.copy(customName = "Projekte")))
        assertEquals(listOf(music, "Projekte", pdf), names())
        val undo = QuickAccessRemoval.remove(repository.loadQuickAccess().single { it.name == music })
        assertEquals(listOf("Projekte", pdf), names())
        QuickAccessRemoval.undo(undo)
        assertEquals(listOf(music, "Projekte", pdf), names())
        assertEquals("Projekte", Settings.BOOKMARK_DIRECTORIES.valueCompat.single().name)
    }

    @Test
    fun allAppsHaveWholeLabelsAndTheirOwnUntintedSign() {
        context.getSharedPreferences("onboarding", Context.MODE_PRIVATE).edit().putBoolean("done", true).commit()
        val folder = BookmarkDirectory("Projekte", Paths.get("/Projekte"))
        Settings.BOOKMARK_DIRECTORIES.putValue(listOf(folder))
        val apps = BuiltInApp.available
        val order = apps.map { it.name }.toMutableList().apply { add(2, folder.id.toString()) }
        defaultSharedPreferences.edit().putString(key, order.joinToString(",")).commit()
        for (design in listOf("classic", "golden")) {
            Settings.DESIGN.putValue(design)
            onEach(Look.LIGHT, Look.DARK, Look.TABLET, Look.TABLET_UP, Look.PHONE_320, Look.LARGE) { look ->
                val style = when (look) {
                    Look.DARK, Look.TABLET_UP -> "FOLD"
                    Look.TABLET, Look.PHONE_320 -> "INLAY"
                    else -> "PULSE"
                }
                defaultSharedPreferences.edit().putString("launcher_icon_style", style).commit()
                val activity = launch<HomeActivity>()
                idleMainUntil { (activity.findViewById<RecyclerView>(R.id.quickAccessList)?.childCount ?: 0) >= 6 }
                val list = activity.findViewById<RecyclerView>(R.id.quickAccessList)
                activity.findViewById<RecyclerView>(R.id.categoryList).run { layoutAnimation = null; clearAnimation() }
                settle(activity)
                activity.findViewById<View>(R.id.scrollView).scrollBy(0, 10000)
                settle(activity)
                saveScreenshot(activity, "A-$design-$look")
                for (app in apps) {
                    val tile = list.children.single { it.findViewById<TextView>(R.id.nameText).text == activity.getString(app.labelRes) }
                    val icon = tile.findViewById<ImageView>(R.id.iconImage)
                    assertNotNull(icon.drawable)
                    if (look == Look.LARGE) assertTrue(tile.width < list.width / 2)
                    assertNull(icon.imageTintList)
                    val text = tile.findViewById<TextView>(R.id.nameText)
                    val layout = text.layout
                    assertTrue(layout.lineCount > 0 && layout.height <= text.height)
                    assertTrue((0 until layout.lineCount).all { layout.getEllipsisCount(it) == 0 })
                    assertTrue("$look $design $app", WordBreaks.midWord(layout.text, IntArray(layout.lineCount) { layout.getLineEnd(it) }).isEmpty())
                }
                activity.findViewById<View>(R.id.quickAccessTitle).performClick()
                settle(activity)
                saveScreenshot(activity, "A-$design-$look-Auswahl", ShadowDialog.getLatestDialog().window)
            }
        }
    }
}

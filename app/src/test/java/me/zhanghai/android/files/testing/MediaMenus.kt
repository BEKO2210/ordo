/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.testing

import android.app.Dialog
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.widget.ActionMenuView
import androidx.appcompat.widget.Toolbar
import androidx.core.view.children
import androidx.core.view.descendants
import com.google.android.material.card.MaterialCardView
import me.zhanghai.android.files.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.robolectric.shadows.ShadowDialog

/** Frozen ids from gallery(_design), image_viewer(_details), music_library, audio_player and video_library before More.
 * Check the actual clickable views, including the classic rows, rather than a second list of new actions. */
private val previousActions = setOf(
    R.id.action_select_pictures, R.id.action_show_as_list, R.id.action_settings, R.id.action_home,
    R.id.action_edit_image, R.id.action_copy_image_settings, R.id.action_paste_image_settings,
    R.id.action_details, R.id.action_show_in_folder, R.id.action_share, R.id.action_delete,
    R.id.actionEditAll, R.id.actionNewPlaylist, R.id.actionRenamePlaylist, R.id.actionDeletePlaylist,
    R.id.actionReorderPlaylist, R.id.actionShowAsList, R.id.actionSettings, R.id.actionPlayAsMusic,
    R.id.actionAddToMusicPlaylist, R.id.actionUnwatchedOnly,
    R.id.actionQueue, R.id.actionLyrics, R.id.actionEditTags, R.id.actionShowInFolder, R.id.actionDelete
)

fun Toolbar.openMore(): Dialog {
    val search = menu.findItem(R.id.actionSearch) ?: menu.findItem(R.id.action_search)
    if (search != null) assertTrue(search.isVisible)
    assertTrue(menu.findItem(R.id.library_more).isVisible)
    assertTrue(menu.performIdentifierAction(R.id.library_more, 0))
    return ShadowDialog.getLatestDialog().also { assertTrue(it.isShowing) }
}

fun Dialog.assertActions(vararg expected: Int) {
    val root = window!!.decorView as ViewGroup
    val offered = root.descendants.filter { it.id in previousActions && it.isEnabled && it.isClickable && it.visibility == View.VISIBLE }
        .map { it.id }.toList()
    fun names(ids: List<Int>) = ids.map(root.resources::getResourceEntryName).sorted()
    assertEquals(names(expected.toList()), names(offered))
}

fun Dialog.tapAction(id: Int) {
    assertTrue(findViewById<View>(id).performClick())
}

/** All five 360 dp libraries, including the two document apps that set the dimensions. */
fun Dialog.assertLibrary(app: Int) {
    val root = window!!.decorView as ViewGroup
    val density = root.resources.displayMetrics.density
    val title = root.findViewById<TextView>(R.id.sheetTitle)
    assertEquals(22f, title.textSize / density, .5f)
    val cards = root.descendants.filterIsInstance<MaterialCardView>().toList()
    val groups = listOf(R.string.pdf_tool_library, R.string.settings_section_appearance, app)
    assertEquals(groups.map { root.context.getString(it) }, cards.map { card ->
        card.descendants.filterIsInstance<TextView>().first().text.toString()
    })
    fun bounds(view: View) = Rect().also { view.getGlobalVisibleRect(it) }
    val first = bounds(cards.first())
    assertEquals(21f, (first.left - bounds(root).left) / density, .5f)
    assertEquals(first.left, bounds(title).left)
    cards.zipWithNext().forEach { (above, below) ->
        assertEquals(14f, (bounds(below).top - bounds(above).bottom) / density, .5f)
    }
    for (card in cards) {
        assertEquals(21f, card.radius / density, .5f)
        assertEquals(first.width(), bounds(card).width())
        assertEquals(card.height, bounds(card).height())
    }
    assertTrue(bounds(root).bottom - bounds(cards.last()).bottom >= 21 * density - 1)
    val labels = root.descendants.filterIsInstance<TextView>().filter { it.isShown }.map { it.text.toString() }.toList()
    val order = listOf(R.string.pdf_tool_colour, R.string.pdf_tool_icon, R.string.settings_title, R.string.text_open_ordo)
        .map { labels.indexOf(root.context.getString(it)) }
    assertTrue("$labels", order.first() >= 0 && order.zipWithNext().all { (a, b) -> a < b })
}

/** The title shares this line with navigation, Search and More at 360 dp and 1.3 font scale. */
fun Toolbar.checkLibraryTitle(fullName: Int) {
    val label = children.filterIsInstance<TextView>().first { it.text == title }
    val buttons = children.filterIsInstance<ActionMenuView>().single()
    val room = buttons.left - label.left - titleMarginEnd
    val long = context.getString(fullName)
    val width = android.text.Layout.getDesiredWidth(long, label.paint)
    val density = resources.displayMetrics.density
    println("$long at ${resources.configuration.fontScale}: ${width / density} dp, room ${room / density} dp")
    assertTrue("$title cropped", label.layout.getEllipsisCount(0) == 0)
    assertTrue("Use the full name when it fits", width > room || title == long)
}

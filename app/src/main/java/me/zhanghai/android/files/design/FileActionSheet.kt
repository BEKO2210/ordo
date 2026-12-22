/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.content.Context
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.view.children
import androidx.core.view.doOnLayout
import androidx.core.view.forEach
import androidx.core.view.isVisible
import com.google.android.material.bottomsheet.BottomSheetDialog
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.layoutInflater

/**
 * What can be done with one file, as a sheet from below: the file on top, the four most frequent actions under the
 * thumb, the rest as a list. Built from the very menu the classic design shows as a popup, so no action can be missing.
 */
object FileActionSheet {
    private val PRIMARY = listOf(R.id.action_share, R.id.action_copy, R.id.action_cut, R.id.action_delete)

    @DrawableRes
    private fun iconOf(id: Int): Int = when (id) {
        R.id.action_share -> R.drawable.share_icon_control_normal_24dp
        R.id.action_copy -> R.drawable.copy_icon_control_normal_24dp
        R.id.action_cut -> R.drawable.move_icon_control_normal_24dp
        R.id.action_delete -> R.drawable.delete_icon_control_normal_24dp
        R.id.action_open_with -> R.drawable.action_open_with_icon_24dp
        R.id.action_copy_to -> R.drawable.action_copy_to_icon_24dp
        R.id.action_move_to -> R.drawable.action_move_to_icon_24dp
        R.id.action_rename -> R.drawable.action_rename_icon_24dp
        R.id.action_extract -> R.drawable.extract_icon_control_normal_24dp
        R.id.action_archive -> R.drawable.archive_icon_white_24dp
        R.id.action_copy_path -> R.drawable.settings_link_icon_white_24dp
        R.id.action_add_bookmark -> R.drawable.settings_bookmark_icon_white_24dp
        R.id.action_create_shortcut -> R.drawable.action_shortcut_icon_24dp
        R.id.action_folder_color -> R.drawable.palette_icon_white_24dp
        else -> R.drawable.information_icon_white_24dp
    }

    /** Side by side while every label fits on its line; on a narrow phone or with large text two by two. */
    private fun wrapIfCut(primary: LinearLayout) {
        val titles = primary.children.map { it.findViewById<TextView>(R.id.actionTitle) }.toList()
        if (titles.size < 4 || titles.all { it.paint.measureText(it.text.toString()) <= it.width }) return
        val buttons = primary.children.toList()
        primary.post {
            primary.removeAllViews()
            primary.orientation = LinearLayout.VERTICAL
            for (pair in buttons.chunked(2)) {
                val row = LinearLayout(primary.context)
                row.isBaselineAligned = false
                row.dividerDrawable = primary.dividerDrawable
                row.showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
                pair.forEach { row.addView(it) }
                primary.addView(row)
            }
        }
    }

    /** [bindPreview] draws the file into the picture on top; [menu] says what is offered; [onAction] gets its id. */
    fun show(
        context: Context, name: CharSequence, description: CharSequence, menu: Menu, bindPreview: (ImageView) -> Unit,
        onAction: (Int) -> Unit
    ): BottomSheetDialog {
        val dialog = BottomSheetDialog(context)
        val inflater = dialog.context.layoutInflater
        val view = inflater.inflate(R.layout.file_action_sheet, null)
        view.findViewById<TextView>(R.id.sheetName).text = name
        view.findViewById<TextView>(R.id.sheetDescription).text = description
        bindPreview(view.findViewById(R.id.sheetPreview))
        val primary = view.findViewById<LinearLayout>(R.id.sheetPrimary)
        val list = view.findViewById<LinearLayout>(R.id.sheetList)
        fun add(parent: LinearLayout, layout: Int, item: MenuItem) {
            val row = inflater.inflate(layout, parent, false)
            val icon = row.findViewById<ImageView>(R.id.actionIcon)
            icon.setImageResource(iconOf(item.itemId))
            val title = row.findViewById<TextView>(R.id.actionTitle)
            title.text = item.title
            if (item.itemId == R.id.action_delete) {
                val color = context.getColorByAttr(androidx.appcompat.R.attr.colorError)
                icon.setColorFilter(color)
                title.setTextColor(color)
            }
            row.isEnabled = item.isEnabled
            val id = item.itemId
            row.setOnClickListener {
                // First closed: the action may open a dialog or another screen.
                dialog.dismiss()
                onAction(id)
            }
            parent.addView(row)
        }
        for (id in PRIMARY) {
            menu.findItem(id)?.takeIf { it.isVisible }?.let { add(primary, R.layout.file_action_sheet_primary, it) }
        }
        primary.doOnLayout { wrapIfCut(primary) }
        menu.forEach { if (it.isVisible && it.itemId !in PRIMARY) add(list, R.layout.file_action_sheet_item, it) }
        primary.isVisible = primary.childCount > 0
        dialog.showSheet(context, view)
        return dialog
    }
}

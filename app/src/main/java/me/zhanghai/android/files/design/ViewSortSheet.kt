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
import android.widget.RadioButton
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.materialswitch.MaterialSwitch
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.FileItemSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.layoutInflater

/**
 * How a folder is shown and sorted, as a sheet that stays open while trying things out. It is a face of the file list's
 * own "View and sort" menu: what is chosen comes from there, and a tap goes to [onAction] like one in the menu.
 */
object ViewSortSheet {
    private val SIZES = mapOf(
        R.id.action_size_small to FileItemSize.SMALL,
        R.id.action_size_medium to FileItemSize.MEDIUM,
        R.id.action_size_large to FileItemSize.LARGE
    )

    fun show(context: Context, menu: Menu, onAction: (MenuItem) -> Unit): BottomSheetDialog {
        val dialog = BottomSheetDialog(context)
        val inflater = dialog.context.layoutInflater
        val sheet = inflater.inflate(R.layout.view_sort_sheet, null)
        val updates = mutableListOf<() -> Unit>()
        // Ordo Text has a list only. The empty choice groups measure zero.
        if (menu.findItem(R.id.action_view_list) == null) {
            sheet.findViewById<View>(R.id.sheetViewTitle).visibility = View.GONE
            sheet.findViewById<View>(R.id.sheetSizeGap).visibility = View.GONE
        }

        fun choice(parent: Int, layout: Int, id: Int, bind: (ImageView, Boolean) -> Unit) {
            val item = menu.findItem(id) ?: return
            val group = sheet.findViewById<LinearLayout>(parent)
            val view = inflater.inflate(layout, group, false)
            view.id = id
            view.findViewById<TextView>(R.id.choiceTitle).text = item.title
            view.contentDescription = item.title
            view.speakAsRadioButton()
            view.setOnClickListener {
                onAction(item)
                updates.forEach { it() }
            }
            val image = view.findViewById<ImageView>(R.id.choiceImage)
            updates += {
                view.isSelected = item.isChecked
                bind(image, item.isChecked)
            }
            group.addView(view)
        }

        fun picture(parent: Int, id: Int, isGrid: () -> Boolean, size: () -> FileItemSize) =
            choice(parent, R.layout.view_sort_sheet_picture, id) { image, chosen ->
                val color = context.getColorByAttr(
                    if (chosen) androidx.appcompat.R.attr.colorPrimary
                    else com.google.android.material.R.attr.colorOnSurfaceVariant
                )
                image.setImageDrawable(ViewPictureDrawable(isGrid(), size(), color))
            }

        fun order(parent: Int, id: Int, @DrawableRes icon: Int) =
            choice(parent, R.layout.view_sort_sheet_order, id) { image, _ -> image.setImageResource(icon) }

        val size = { SIZES.entries.firstOrNull { menu.findItem(it.key).isChecked }?.value ?: FileItemSize.MEDIUM }
        picture(R.id.sheetView, R.id.action_view_list, { false }, size)
        picture(R.id.sheetView, R.id.action_view_grid, { true }, size)
        for ((id, itemSize) in SIZES) {
            picture(R.id.sheetSize, id, { menu.findItem(R.id.action_view_grid).isChecked }, { itemSize })
        }
        order(R.id.sheetSortFirst, R.id.action_sort_by_name, R.drawable.design_by_name_icon_24dp)
        order(R.id.sheetSortFirst, R.id.action_sort_by_last_modified, R.drawable.design_by_date_icon_24dp)
        order(R.id.sheetSortSecond, R.id.action_sort_by_type, R.drawable.design_by_type_icon_24dp)
        order(R.id.sheetSortSecond, R.id.action_sort_by_size, R.drawable.design_by_size_icon_24dp)
        val switches = sheet.findViewById<LinearLayout>(R.id.sheetSwitches)
        for (id in listOf(
            R.id.action_sort_order_ascending, R.id.action_sort_directories_first, R.id.action_view_sort_path_specific
        )) {
            val item = menu.findItem(id) ?: continue
            val switch = inflater.inflate(R.layout.view_sort_sheet_switch, switches, false) as MaterialSwitch
            switch.id = id
            switch.text = item.title
            switch.setOnClickListener {
                onAction(item)
                updates.forEach { it() }
            }
            updates += { switch.isChecked = item.isChecked }
            switches.addView(switch)
        }
        updates.forEach { it() }
        dialog.showSheet(context, sheet)
        return dialog
    }

    private fun View.speakAsRadioButton() {
        ViewCompat.setAccessibilityDelegate(this, object : AccessibilityDelegateCompat() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfoCompat) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = RadioButton::class.java.name
                info.isCheckable = true
                info.isChecked = host.isSelected
                // Checked says it already.
                info.isSelected = false
            }
        })
    }
}

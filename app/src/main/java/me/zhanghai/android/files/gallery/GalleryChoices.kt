/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.gallery

import android.content.Context
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.ViewCompat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.LibrarySheet
import me.zhanghai.android.files.settings.ChoicePictogramDrawable
import me.zhanghai.android.files.settings.VisualListPreference
import me.zhanghai.android.files.settings.VisualListPreference.Style
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/** The same images, order and stored values as the gallery settings, including “As you left it”. */
internal fun LibrarySheet.Group.galleryChoices(
    context: Context, initial: String, size: String, start: (String) -> Unit, resize: (String) -> Unit
) {
    fun choice(title: Int, style: Style, values: Int, labels: Int, selected: String, change: (String) -> Unit) {
        add(TextView(context, null, 0, R.style.Widget_Ordo_Klang_Text).apply {
            setText(title)
            textSize = 14f
            val space = context.dpToDimensionPixelSize(8)
            setPaddingRelative(space, space, space, 0)
            ViewCompat.setAccessibilityHeading(this, true)
        })
        val options = context.resources.getStringArray(values).toList()
        val names = context.resources.obtainTypedArray(labels)
        val titles = try {
            options.indices.map { names.getResourceId(it, 0) }
        } finally {
            names.recycle()
        }
        pictures(options, selected, { titles[options.indexOf(it)] }, {
            val kind = VisualListPreference.kindFor(style, it, false)
            ImageView(context).apply {
                setImageDrawable(ChoicePictogramDrawable(context, kind))
                importantForAccessibility = ImageView.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        }, height = 37, description = title, change = change)
    }
    choice(R.string.settings_pictures_start, Style.GALLERY_START, R.array.pref_entry_values_gallery_start,
        R.array.settings_pictures_start_entries, initial, start)
    choice(R.string.settings_pictures_size, Style.GALLERY_SIZE, R.array.pref_entry_values_gallery_picture_size,
        R.array.settings_pictures_size_entries, size, resize)
}

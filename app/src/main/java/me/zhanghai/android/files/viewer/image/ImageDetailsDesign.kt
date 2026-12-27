/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.ImageView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.google.android.material.shape.MaterialShapeDrawable
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.dpToDimensionPixelSize

private const val SHEET = 0xFF1A1B1E.toInt()
private const val RAISED = 0xFF26282C.toInt()

/** The details sheet in the new design: one neutral step above the black the picture lies on. */
internal fun View.asDetailsSheet() {
    // The colour is changed, the sheet's own shape stays; what shows below it while its height glides reads the fill.
    (background as? MaterialShapeDrawable)?.fillColor = ColorStateList.valueOf(SHEET)
    backgroundTintList = ColorStateList.valueOf(SHEET)
}

/** The sign of a detail on a small disc. */
internal fun ImageView.showDetailSign(@StringRes label: Int) {
    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(RAISED) }
    val padding = context.dpToDimensionPixelSize(8)
    setPadding(padding, padding, padding, padding)
    setImageResource(signOf(label))
    imageTintList = ColorStateList.valueOf(Color.WHITE)
}

@DrawableRes
private fun signOf(@StringRes label: Int): Int = when (label) {
    R.string.file_properties_basic_name -> R.drawable.edit_line_icon_24dp
    R.string.file_properties_media_date_time, R.string.file_properties_basic_last_modification_time ->
        R.drawable.design_by_date_icon_24dp
    R.string.file_properties_basic_size -> R.drawable.design_by_size_icon_24dp
    R.string.file_properties_media_dimensions -> R.drawable.video_aspect_ratio_icon_24dp
    R.string.file_properties_basic_type -> R.drawable.image_icon_white_24dp
    R.string.file_properties_basic_parent_directory -> R.drawable.directory_line_icon_24dp
    R.string.file_properties_image_equipment -> R.drawable.camera_icon_white_24dp
    R.string.image_viewer_details_lens -> R.drawable.image_editor_radial_icon_24dp
    R.string.image_viewer_details_exposure -> R.drawable.settings_video_brightness_icon_white_24dp
    R.string.file_properties_media_coordinates -> R.drawable.ic_place_24dp
    else -> R.drawable.information_line_icon_24dp
}

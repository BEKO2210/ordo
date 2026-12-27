/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import android.content.res.ColorStateList
import android.view.View
import android.widget.ImageView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import com.google.android.material.shape.MaterialShapeDrawable
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.OrbDrawable
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.design.alwaysNight
import me.zhanghai.android.files.util.dpToDimension

/** The details sheet in the new design: a dark pane with a bright rim, over the picture's own colours. */
internal fun View.asDetailsGlass(sheet: View) {
    // Tinted, not replaced: the sheet's own shape stays, and with it the colour below it while its height glides.
    (sheet.background as? MaterialShapeDrawable)?.fillColor = ColorStateList.valueOf(0xF2101524.toInt())
    background = object : android.graphics.drawable.InsetDrawable(
        GlassDrawable(context.alwaysNight(), context.dpToDimension(28)),
        // The rim at the bottom lies below the edge of the screen.
        0, 0, 0, -context.dpToDimension(34).toInt()
    ) {
        // Not as padding: an inset drawable would push the content down by it.
        override fun getPadding(padding: android.graphics.Rect): Boolean = false
    }
}

/** What a detail is about, as a colour and a sign. */
internal fun ImageView.showDetailOrb(@StringRes label: Int) {
    val (tone, icon) = detailSign(label)
    setImageDrawable(OrbDrawable(context, tone.tone(), ContextCompat.getDrawable(context, icon)))
}

private fun detailSign(@StringRes label: Int): Pair<StudioTone, Int> = when (label) {
    R.string.file_properties_basic_name -> sign(StudioTone.VIOLET, R.drawable.action_rename_icon_24dp)
    R.string.file_properties_media_date_time, R.string.file_properties_basic_last_modification_time ->
        sign(StudioTone.GOLD, R.drawable.design_by_date_icon_24dp)
    R.string.file_properties_basic_size -> sign(StudioTone.BLUE, R.drawable.design_by_size_icon_24dp)
    R.string.file_properties_media_dimensions -> sign(StudioTone.CYAN, R.drawable.video_aspect_ratio_icon_24dp)
    R.string.file_properties_basic_type -> sign(StudioTone.VIOLET, R.drawable.image_icon_white_24dp)
    R.string.file_properties_basic_parent_directory -> sign(StudioTone.GREEN, R.drawable.directory_icon_white_24dp)
    R.string.file_properties_image_equipment -> sign(StudioTone.PINK, R.drawable.camera_icon_white_24dp)
    R.string.image_viewer_details_lens -> sign(StudioTone.PINK, R.drawable.image_editor_radial_icon_24dp)
    R.string.image_viewer_details_exposure -> sign(StudioTone.ORANGE, R.drawable.settings_video_brightness_icon_white_24dp)
    R.string.file_properties_media_coordinates -> sign(StudioTone.RED, R.drawable.ic_place_24dp)
    else -> sign(StudioTone.BLUE, R.drawable.information_icon_white_24dp)
}

private fun sign(tone: StudioTone, @DrawableRes icon: Int) = tone to icon

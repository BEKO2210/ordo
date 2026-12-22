/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.core.graphics.ColorUtils
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.MimeTypeIcon

/** The colour a file without a picture wears in the new design, the same as its category on the home screen. */
@get:ColorRes
val MimeTypeIcon.tileColorRes: Int
    get() = when (this) {
        MimeTypeIcon.IMAGE -> R.color.tile_image
        MimeTypeIcon.VIDEO -> R.color.tile_video
        MimeTypeIcon.AUDIO -> R.color.tile_audio
        MimeTypeIcon.ARCHIVE -> R.color.tile_archive
        MimeTypeIcon.APK -> R.color.tile_app
        MimeTypeIcon.DOCUMENT, MimeTypeIcon.EBOOK, MimeTypeIcon.PDF, MimeTypeIcon.PRESENTATION,
        MimeTypeIcon.SPREADSHEET, MimeTypeIcon.TEXT, MimeTypeIcon.WORD, MimeTypeIcon.EXCEL,
        MimeTypeIcon.POWERPOINT -> R.color.tile_document
        else -> R.color.tile_other
    }

/** White or near black, whichever is easier to see on [tile]. */
@ColorInt
fun onTile(@ColorInt tile: Int): Int =
    if (ColorUtils.calculateContrast(Color.WHITE, tile) >= 4.5) Color.WHITE else 0xFF0B1218.toInt()

/** The tile's own colour as a tint that fades with a disabled row. */
fun tileTint(@ColorInt tile: Int): ColorStateList = ColorStateList(
    arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
    intArrayOf(ColorUtils.setAlphaComponent(tile, 0x61), tile)
)

/** Makes this view a square tile with its icon in the middle; its colours come from bindFolderIcon. */
fun ImageView.setUpKindTile(sizePx: Int, iconPx: Int, radiusPx: Float) {
    background = GradientDrawable().apply {
        setColor(Color.WHITE)
        cornerRadius = radiusPx
    }
    val inset = (sizePx - iconPx) / 2
    setPadding(inset, inset, inset, inset)
    scaleType = ImageView.ScaleType.FIT_CENTER
}

fun View.clipToRoundRect(radiusPx: Float) {
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }
    clipToOutline = true
}

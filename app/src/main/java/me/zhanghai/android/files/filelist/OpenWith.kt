/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.isImage
import me.zhanghai.android.files.file.isVideo
import me.zhanghai.android.files.player.isPlayableAudio
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.text.isTextEditorType

/**
 * Ordo opens pictures, music, videos, PDFs and text files in its own viewers. For each of these kinds the user can
 * hand a tap to other apps instead (Settings > Files, #497): Android then opens the app chosen there, or asks.
 */
object OpenWith {
    /** A kind as the setting stores it, with its sign; the names are `settings_open_in_other_apps_entries`. */
    class Kind(val key: String, @DrawableRes val iconRes: Int, @ColorRes val colorRes: Int)

    val KINDS = listOf(
        Kind("IMAGES", R.drawable.image_icon_white_24dp, R.color.home_images),
        Kind("AUDIO", R.drawable.audio_icon_white_24dp, R.color.home_audio),
        Kind("VIDEO", R.drawable.video_icon_white_24dp, R.color.home_videos),
        Kind("PDF", R.drawable.settings_pdf_icon_white_24dp, R.color.home_documents),
        Kind("TEXT", R.drawable.text_file_icon_white_24dp, R.color.home_downloads)
    )

    /** The kind of a type Ordo has a viewer for, as stored in the setting, or null. */
    fun kindOf(mimeType: MimeType): String? = when {
        mimeType.isImage -> "IMAGES"
        mimeType.isPlayableAudio -> "AUDIO"
        mimeType.isVideo -> "VIDEO"
        mimeType == MimeType.PDF -> "PDF"
        mimeType.isTextEditorType() -> "TEXT"
        else -> null
    }

    fun isHandedToOtherApps(mimeType: MimeType, otherApps: Set<String>): Boolean = kindOf(mimeType) in otherApps
}

internal val MimeType.isHandedToOtherApps: Boolean
    get() = OpenWith.isHandedToOtherApps(this, Settings.OPEN_IN_OTHER_APPS.valueCompat)

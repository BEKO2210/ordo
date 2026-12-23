/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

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

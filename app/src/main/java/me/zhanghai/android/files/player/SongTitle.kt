/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.player

import androidx.media3.common.MediaMetadata

/**
 * A title tag without the blanks around it, or null when nothing of it can be seen: taggers leave spaces, zero bytes or a
 * byte order mark where a title should be.
 */
internal fun visibleTitle(tag: CharSequence?): String? = tag?.trim { it.isInvisible() }?.toString()?.ifEmpty { null }

/** The title of the song at [path]; without one to see in its [tag], the file's name. */
internal fun songTitle(tag: CharSequence?, path: String): String {
    val fileName = path.substringAfterLast('/')
    return visibleTitle(tag) ?: visibleTitle(fileName.substringBeforeLast('.')) ?: fileName
}

/** What a player shows as the title: the tag, else the display title ([AudioPlaybackService.mediaItem]: the file's name). */
internal val MediaMetadata.shownTitle: String?
    get() = visibleTitle(title) ?: visibleTitle(displayTitle)

private fun Char.isInvisible(): Boolean =
    isWhitespace() || category == CharCategory.CONTROL || category == CharCategory.FORMAT || this == '⠀' || this == 'ㅤ'

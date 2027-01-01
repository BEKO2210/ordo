/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.player

import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.annotation.WorkerThread
import java8.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.filelist.name
import me.zhanghai.android.files.provider.linux.isLinuxPath

internal val Path.isLocalWebm: Boolean
    get() = isLinuxPath && name.endsWith(".webm", ignoreCase = true)

internal suspend fun Path.isAudioOnlyWebm(): Boolean = listOf(this).areAudioOnlyWebms()

/** Only on open. A single ordinary video in a selection saves probing the other files. */
internal suspend fun List<Path>.areAudioOnlyWebms(): Boolean =
    isNotEmpty() && all { it.isLocalWebm } && withContext(Dispatchers.IO) {
        all {
            ensureActive()
            it.hasOnlyAudioTracks()
        }
    }

@WorkerThread
internal fun Path.hasOnlyAudioTracks(): Boolean = try {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(toString())
        val count = extractor.trackCount
        count > 0 && (0 until count).all {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        }
    } finally {
        extractor.release()
    }
} catch (_: Exception) {
    false
}

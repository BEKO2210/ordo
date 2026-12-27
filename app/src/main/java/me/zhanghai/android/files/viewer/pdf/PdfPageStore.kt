/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.pdf

import android.content.Context
import androidx.core.content.edit
import me.zhanghai.android.files.player.pathUriExists
import me.zhanghai.android.files.viewer.video.VideoResumeStore

/**
 * The page (from 0) each PDF was left at, by the URI of its path; the first page is no entry. Unlike a film
 * ([VideoResumeStore]) a PDF keeps its place when it was changed meanwhile, say by a comment in another app. At most
 * [VideoResumeStore.MAX_ENTRIES], the oldest go first. Only Ordo's own paths ([pathUriExists]), never `content://` items
 * of another app.
 */
internal class PdfPageStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun read(pathUri: String): Int? =
        VideoResumeStore.decode(preferences.getString(pathUri, null))?.first?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()

    /** Looks for the file, so not on the main thread. */
    fun save(pathUri: String, page: Int, nowMs: Long = System.currentTimeMillis()) {
        if (page == 0) {
            forget(pathUri)
        } else if (pathUriExists(pathUri)) {
            preferences.edit {
                VideoResumeStore.keysToEvict(
                    (preferences.all - pathUri)
                        .mapValues { VideoResumeStore.decode(it.value as? String)?.second ?: 0L },
                    VideoResumeStore.MAX_ENTRIES - 1
                ).forEach(::remove)
                putString(pathUri, VideoResumeStore.encode(page.toLong(), nowMs))
            }
        }
        // Looked for again: a file that went into the vault meanwhile must not be named here (VaultTraces).
        forgetIfGone(pathUri)
    }

    fun forgetIfGone(pathUri: String) {
        if (!pathUriExists(pathUri)) forget(pathUri)
    }

    fun forget(pathUri: String) = preferences.edit { remove(pathUri) }

    companion object {
        const val PREFERENCES_NAME = "pdf_pages"
    }
}

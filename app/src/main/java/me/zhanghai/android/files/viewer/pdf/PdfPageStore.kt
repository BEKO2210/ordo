/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.pdf

import android.content.Context
import androidx.core.content.edit
import me.zhanghai.android.files.player.pathUriExists
import me.zhanghai.android.files.viewer.video.VideoResumeStore
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * The page (from 0) each PDF was left at, by the URI of its path; the first page is no entry. Unlike a film
 * ([VideoResumeStore]) a PDF keeps its place when it was changed meanwhile, say by a comment in another app. At most
 * [VideoResumeStore.MAX_ENTRIES], the oldest go first. Only Ordo's own paths ([pathUriExists]), never `content://` items
 * of another app.
 *
 * Saves and reads share one worker so stops run in the order they were queued and a read waits for a save already on
 * its way. The caller stays free: [scheduleSave] only enqueues.
 */
internal class PdfPageStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun read(pathUri: String): Int? = onStoreThread { readUnlocked(pathUri) }

    /** Looks for the file, so not on the main thread. */
    fun save(pathUri: String, page: Int, nowMs: Long = System.currentTimeMillis()) {
        onStoreThread { saveUnlocked(pathUri, page, nowMs) }
    }

    /** Queues a save on the store thread; call from onStop so several stops keep their order without blocking. */
    fun scheduleSave(pathUri: String, page: Int, nowMs: Long = System.currentTimeMillis()) {
        executor.execute { saveUnlocked(pathUri, page, nowMs) }
    }

    fun forgetIfGone(pathUri: String) {
        onStoreThread {
            if (!pathUriExists(pathUri)) preferences.edit { remove(pathUri) }
        }
    }

    fun forget(pathUri: String) = forget(setOf(pathUri))

    fun forget(pathUris: Set<String>) = onStoreThread {
        preferences.edit { pathUris.forEach { remove(it) } }
    }

    private fun readUnlocked(pathUri: String): Int? =
        VideoResumeStore.decode(preferences.getString(pathUri, null))?.first?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt()

    private fun saveUnlocked(pathUri: String, page: Int, nowMs: Long) {
        if (page == 0) {
            preferences.edit { remove(pathUri) }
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
        if (!pathUriExists(pathUri)) preferences.edit { remove(pathUri) }
    }

    private fun <T> onStoreThread(block: () -> T): T {
        if (Thread.currentThread() === workerThread) return block()
        return executor.submit(Callable { block() }).get()
    }

    companion object {
        const val PREFERENCES_NAME = "pdf_pages"

        @Volatile
        private var workerThread: Thread? = null

        private val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "pdf-pages").also {
                it.isDaemon = true
                workerThread = it
            }
        }

        /** Waits until every queued save has finished; for tests that then read the preferences. */
        fun drain() {
            executor.submit<Unit> { }.get()
        }
    }
}

/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer

import android.content.Context
import androidx.core.content.edit
import java.io.File
import java.net.URI
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java8.nio.file.Paths
import me.zhanghai.android.files.player.pathUriExists
import me.zhanghai.android.files.viewer.video.VideoResumeStore

/**
 * Where each document was left, by the URI of its path: the page of a PDF, the line of a text, counted from 0. Unlike a film
 * ([VideoResumeStore]) a document keeps its place when it was changed meanwhile, say by a comment in another app. At most
 * [VideoResumeStore.MAX_ENTRIES], the oldest go first. Only Ordo's own paths ([pathUriExists]), never `content://` items
 * of another app. What is kept here goes when the file goes or moves into the vault (VaultTraces).
 *
 * Saves and reads share one worker so stops run in the order they were queued and a read waits for a save already on
 * its way. The caller stays free: [scheduleSave] only enqueues.
 *
 * @param keepsStart whether a document at its very start is worth an entry too, because the entries are shown as a list.
 */
internal open class FilePlaceStore(context: Context, name: String, private val keepsStart: Boolean) {
    private val preferences = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    fun read(pathUri: String): Int? = onStoreThread { readUnlocked(pathUri) }

    /** Every place with the time it was left at, the latest first. */
    fun readAll(): List<Entry> = onStoreThread {
        preferences.all.mapNotNull { (pathUri, value) ->
            VideoResumeStore.decode(value as? String)?.let { (place, time) -> Entry(pathUri, place.toInt(), time) }
        }.sortedByDescending { it.savedAtMs }
    }

    class Entry(val pathUri: String, val place: Int, val savedAtMs: Long)

    /** The same for an entry that is there; none is made. */
    fun scheduleMove(pathUri: String, place: Int, nowMs: Long = System.currentTimeMillis()) {
        executor.execute { if (pathUri in preferences) saveUnlocked(pathUri, place, nowMs) }
    }

    /** Takes the entries of a file or folder that was moved along, or away with it when it has no place here any more. */
    fun scheduleRename(renamed: (path: String) -> Renamed) = executor.execute {
        for ((uri, value) in preferences.all) {
            val path = runCatching { File(URI(uri)).path }.getOrNull() ?: continue
            when (val to = renamed(path)) {
                Renamed.Same -> {}
                Renamed.Gone -> preferences.edit { remove(uri) }
                is Renamed.To -> preferences.edit {
                    remove(uri)
                    putString(Paths.get(to.path).toUri().toString(), value as? String)
                }
            }
        }
    }

    fun clear() = onStoreThread { preferences.edit { clear() } }

    /** Looks for the file, so not on the main thread. */
    fun save(pathUri: String, place: Int, nowMs: Long = System.currentTimeMillis()) {
        onStoreThread { saveUnlocked(pathUri, place, nowMs) }
    }

    /** Queues a save on the store thread; call from onStop so several stops keep their order without blocking. */
    fun scheduleSave(pathUri: String, place: Int, nowMs: Long = System.currentTimeMillis()) {
        executor.execute { saveUnlocked(pathUri, place, nowMs) }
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

    private fun saveUnlocked(pathUri: String, place: Int, nowMs: Long) {
        if (place == 0 && !keepsStart) {
            preferences.edit { remove(pathUri) }
        } else if (pathUriExists(pathUri)) {
            preferences.edit {
                VideoResumeStore.keysToEvict(
                    (preferences.all - pathUri)
                        .mapValues { VideoResumeStore.decode(it.value as? String)?.second ?: 0L },
                    VideoResumeStore.MAX_ENTRIES - 1
                ).forEach(::remove)
                putString(pathUri, VideoResumeStore.encode(place.toLong(), nowMs))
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
        @Volatile
        private var workerThread: Thread? = null

        private val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "file-places").also {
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

/** Where a remembered file is after something was moved or deleted. */
internal sealed interface Renamed {
    data object Same : Renamed
    data object Gone : Renamed
    data class To(val path: String) : Renamed

    companion object {
        /** For [path], after [source] went to [target], or away if that is null. */
        fun of(path: String, source: String, target: String?): Renamed = when {
            path != source && !path.startsWith("$source/") -> Same
            target == null -> Gone
            else -> To(target + path.removePrefix(source))
        }
    }
}

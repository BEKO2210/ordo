/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer

import android.content.Context
import androidx.core.content.edit
import java.util.concurrent.Callable
import java.util.concurrent.Executors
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

    /** Takes the entries of a file or folder that was moved along, or away with it when it has no place here any more. */
    fun scheduleRename(renamed: (pathUri: String) -> Renamed) = executor.execute {
        val entries = preferences.all
        val changed = entries.keys.mapNotNull { uri ->
            val to = renamed(uri)
            if (to == Renamed.Same) null else uri to to
        }
        // Remove all sources before writing any destination, in one edit even for a cycle.
        if (changed.isNotEmpty()) preferences.edit {
            for ((uri, _) in changed) remove(uri)
            for ((uri, to) in changed) if (to is Renamed.To) putString(to.name, entries[uri] as? String)
        }
    }

    /** Only enqueues, too: whoever asks next hears of it. */
    fun clear() = executor.execute { preferences.edit { clear() } }

    /** Looks for the file, so not on the main thread. */
    fun save(pathUri: String, place: Int, nowMs: Long = System.currentTimeMillis()) {
        onStoreThread { saveUnlocked(pathUri, place, nowMs) }
    }

    /** Queues a save on the store thread; call from onStop so several stops keep their order without blocking. */
    fun scheduleSave(pathUri: String, place: Int, nowMs: Long = System.currentTimeMillis()) {
        scheduleSave(pathUri, nowMs) { place }
    }

    /** The same with a [place] that is counted on the store thread; without [isNew] only an entry that is there is changed. */
    fun scheduleSave(pathUri: String, nowMs: Long = System.currentTimeMillis(), isNew: Boolean = true, place: () -> Int) {
        executor.execute { if (isNew || pathUri in preferences) saveUnlocked(pathUri, place(), nowMs) }
    }

    /** Explicit pins have no reading position and must never evict one another. One write for a whole selection. */
    fun pinAll(uris: Collection<String>) = onStoreThread {
        val value = VideoResumeStore.encode(0, System.currentTimeMillis())
        preferences.edit { uris.forEach { putString(it, value) } }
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
            val others = (preferences.all - pathUri).mapValues { VideoResumeStore.decode(it.value as? String) ?: (0L to 0L) }
            preferences.edit {
                // The clock was set back: what was left before stays before, in its order.
                others.filterValues { (_, time) -> time >= nowMs }.entries.sortedByDescending { it.value.second }.forEachIndexed { i, (key, value) ->
                    putString(key, VideoResumeStore.encode(value.first, nowMs - 1 - i))
                }
                VideoResumeStore.keysToEvict(others.mapValues { it.value.second }, VideoResumeStore.MAX_ENTRIES - 1).forEach(::remove)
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

        /** Coordinate related writes with moves and the vault's synchronous removal. */
        fun enqueue(action: () -> Unit) = executor.execute(action)

        /** Wait for previous moves and saves before taking a vault snapshot or inspecting the stores. */
        fun drain() {
            if (Thread.currentThread() !== workerThread) executor.submit<Unit> { }.get()
        }
    }
}

/** What a remembered file is called after something was moved or deleted, all by the URIs of their paths. */
internal sealed interface Renamed {
    data object Same : Renamed
    data object Gone : Renamed
    data class To(val name: String) : Renamed

    companion object {
        /** For [name], after [source] went to [target], or away if that is null. */
        fun of(name: String, source: String, target: String?): Renamed = when {
            !name.startsWith(source) || name.length > source.length && name[source.length] != '/' -> Same
            target == null -> Gone
            else -> To(target + name.substring(source.length))
        }
    }
}

/** A single lookup in the original names. A → B, B → C must leave the first item at B.
 * URI segments are separated by literal slashes, including for descendants of renamed folders. */
internal class PathChanges(val paths: Map<String, String?>) : (String) -> Renamed {
    val single = paths.keys.singleOrNull()

    /** A destination used to belong to a different file. In a swap both names are sources first. */
    fun replacingTargets(): PathChanges = PathChanges(paths.values.filterNotNull().associateWith { null } + paths)

    fun after(name: String): String? = when (val next = invoke(name)) {
        Renamed.Same -> name
        Renamed.Gone -> null
        is Renamed.To -> next.name
    }

    override fun invoke(name: String): Renamed {
        if (single != null) return Renamed.of(name, single, paths.getValue(single))
        var source = name
        while (source.isNotEmpty()) {
            val to = paths[source]
            if (to != null) return Renamed.To(to + name.substring(source.length))
            if (source in paths) return Renamed.Gone
            source = source.substringBeforeLast('/', "")
        }
        return Renamed.Same
    }
}

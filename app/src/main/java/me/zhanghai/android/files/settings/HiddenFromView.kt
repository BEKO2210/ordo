/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.settings

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.MutableLiveData
import java8.nio.file.Path
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.compat.PreferenceManagerCompat
import org.json.JSONArray
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

/**
 * Per-storage paths hidden only in Ordo's file list. The files on disk stay untouched. A new file at the same path
 * outside Ordo stays hidden until the user unhides that path entry.
 */
object HiddenFromView {
    private const val KEY = "key_hidden_from_view"
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val initialLoad = CountDownLatch(1)
    val changes = MutableLiveData(0L)
    @Volatile private var snapshot: Set<String> = emptySet()
    private val map = HiddenFromViewMap()
    private val preferences by lazy {
        application.getSharedPreferences(
            "${PreferenceManagerCompat.getDefaultSharedPreferencesName(application)}_path",
            PreferenceManagerCompat.defaultSharedPreferencesMode
        )
    }

    init {
        worker.execute {
            try {
                val entries = JSONArray(preferences.getString(KEY, "[]"))
                for (index in 0 until entries.length()) {
                    entries.optString(index).takeIf { it.isNotEmpty() }?.let(map::add)
                }
            } catch (_: org.json.JSONException) {
                // Optional clutter list; a damaged store must not break browsing.
            } finally {
                publish()
                initialLoad.countDown()
            }
        }
    }

    fun key(path: Path?): String? = FolderColors.key(path)

    /** Blocks the file-list load thread until preferences are read once; never blocks the main thread. */
    fun awaitLoadedOnWorkerThread() {
        check(Looper.getMainLooper() != Looper.myLooper()) { "Must not block the UI thread" }
        initialLoad.await()
    }

    fun contains(path: Path): Boolean {
        if (Looper.getMainLooper() != Looper.myLooper()) {
            initialLoad.await()
        }
        return key(path)?.let(snapshot::contains) == true
    }

    /** Hides all of [paths], or none of them when the list has no room for all. */
    fun add(paths: Collection<Path>, onComplete: (hidden: Boolean) -> Unit = {}) {
        worker.execute {
            val hidden = map.addAll(paths.mapNotNull(::key).distinct())
            if (hidden) {
                preferences.edit().putString(KEY, JSONArray(map.snapshot().toList()).toString()).apply()
                publish()
            }
            main.post { onComplete(hidden) }
        }
    }

    fun remove(paths: Collection<Path>) = update { paths.mapNotNull(::key).forEach(map::remove) }

    fun move(source: Path, target: Path, descendants: Boolean = true) {
        val from = key(source) ?: return
        val to = key(target)
        update { moveKey(from, to, descendants) }
    }

    /** Publish only after every name is final. No intermediate names in preferences. */
    internal fun moveAll(steps: List<Pair<Path, Path>>) = update {
        for ((source, target) in steps) moveKey(key(source) ?: continue, key(target), true)
    }

    private fun moveKey(from: String, to: String?, descendants: Boolean) {
        if (to != null) map.move(from, to, descendants) else map.delete(from)
    }

    fun finishDirectoryMove(source: Path, target: Path, targetCreated: Boolean) {
        val from = key(source) ?: return
        val to = key(target)
        update {
            if (targetCreated && to != null) map.finishDirectoryMove(from, to, true) else map.delete(from)
        }
    }

    fun delete(path: Path) {
        val key = key(path) ?: return
        update { map.delete(key) }
    }

    private fun update(action: () -> Unit) {
        worker.execute {
            action()
            val next = map.snapshot()
            if (next == snapshot) return@execute
            preferences.edit().putString(KEY, JSONArray(next.toList()).toString()).apply()
            publish()
        }
    }

    private fun publish() {
        snapshot = map.snapshot()
        if (initialLoad.count == 0L) me.zhanghai.android.files.viewer.pdf.PdfPreviews.clear()
        main.post { changes.value = (changes.value ?: 0) + 1 }
    }
}

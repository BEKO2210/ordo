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

    fun add(paths: Collection<Path>, onComplete: (rejected: List<Path>) -> Unit = {}) {
        worker.execute {
            var changed = false
            val rejected = mutableListOf<Path>()
            for (path in paths) {
                val storageKey = key(path) ?: continue
                if (map.add(storageKey)) {
                    changed = true
                } else {
                    rejected.add(path)
                }
            }
            if (changed) {
                preferences.edit().putString(KEY, JSONArray(map.snapshot().toList()).toString()).apply()
                publish()
            }
            main.post { onComplete(rejected) }
        }
    }

    fun remove(paths: Collection<Path>) = update { paths.mapNotNull(::key).forEach(map::remove) }

    fun move(source: Path, target: Path, descendants: Boolean = true) {
        val from = key(source) ?: return
        val to = key(target)
        update { if (to != null) map.move(from, to, descendants) else map.delete(from) }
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
        main.post { changes.value = (changes.value ?: 0) + 1 }
    }
}

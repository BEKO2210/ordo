/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.settings

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.MutableLiveData
import java8.nio.file.Path
import me.zhanghai.android.files.storage.VolumeAccess
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.compat.PreferenceManagerCompat
import me.zhanghai.android.files.provider.common.exactName
import me.zhanghai.android.files.provider.linux.isLinuxPath
import org.json.JSONArray
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Same private preferences file as PathSettings; all reads and writes stay on the worker. */
object FolderColors {
    private const val KEY = "key_folder_colors"
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private val main = Handler(Looper.getMainLooper())
    val changes = MutableLiveData(0L)
    @Volatile private var snapshot: Map<String, String> = emptyMap()
    private val colors = FolderColorMap()
    private val activeOperations = AtomicInteger()
    private val pendingPrunes = mutableSetOf<String>()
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
                    val entry = entries.optJSONArray(index) ?: continue
                    colors.set(entry.optString(0), entry.optString(1))
                }
            } catch (_: org.json.JSONException) {
                // A damaged optional appearance setting must not prevent browsing files.
            }
            publish()
        }
    }

    fun key(path: Path?): String? = path?.let(VolumeAccess::directPath)?.takeIf {
        it.isLinuxPath && exactName(it)
    }?.normalize()?.toString()?.let {
        // Android's public aliases, without realpath() or any disk access while binding a row.
        FolderColorMap.normalizePath(it, android.os.Environment.getExternalStorageDirectory().path)
    }
    fun get(path: Path?): String? = key(path)?.let { snapshot[it] }

    fun set(paths: List<Path>, color: String?) {
        update {
            paths.mapNotNull(::key).forEach { colors.set(it, color) }
        }
    }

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
        if (to != null) colors.move(from, to, descendants) else colors.delete(from)
    }

    /** [targetCreated] is false when the target directory already existed and the move merged into it. */
    fun finishDirectoryMove(source: Path, target: Path, targetCreated: Boolean) {
        val from = key(source) ?: return
        val to = key(target)
        update {
            if (targetCreated && to != null) colors.finishDirectoryMove(from, to, true) else colors.delete(from)
        }
    }

    fun delete(path: Path) {
        val key = key(path) ?: return
        update { colors.delete(key) }
    }

    /** Keep pruning away from files between their successful move and the queued map update. */
    fun <T> duringFileOperation(action: () -> T): T {
        activeOperations.incrementAndGet()
        try {
            return action()
        } finally {
            worker.execute { activeOperations.decrementAndGet() }
        }
    }

    /**
     * Bounded by 500 entries, never a tree scan. Coalesce repeated listings of the same parent.
     * [childNames] must come from the provider listing: unprivileged [File.list] can be empty for
     * folders Ordo still shows (Android/data with root or all-files access).
     */
    fun prune(parent: Path, childNames: Collection<String>) {
        val key = key(parent) ?: return
        val names = childNames.toList()
        worker.execute {
            if (pendingPrunes.size >= 500 && key !in pendingPrunes) return@execute
            // Most folders hold no coloured one: nothing to keep in memory for them.
            if (colors.snapshot().keys.none { it.substringBeforeLast('/') == key }) return@execute
            pendingChildNames[key] = names
            if (pendingPrunes.add(key)) schedulePrune(key)
        }
    }

    private val pendingChildNames = mutableMapOf<String, List<String>>()

    private fun schedulePrune(key: String) {
        worker.schedule({ runScheduledPrune(key) }, 30, TimeUnit.SECONDS)
    }

    private fun runScheduledPrune(key: String) {
        // The map update for a rename is queued behind this worker, so the counter is still raised after list().
        if (activeOperations.get() != 0) {
            schedulePrune(key)
            return
        }
        val mounted = storageMounted(key)
        val children = pendingChildNames[key]?.toTypedArray()
        when (pruneWake(activeOperations.get(), if (mounted) children else null, storageMounted(key))) {
            // Keep the pending key: dropping it here would lose the parent until the next listing.
            PruneWake.Defer -> schedulePrune(key)
            PruneWake.Skip -> {
                pendingPrunes.remove(key)
                pendingChildNames.remove(key)
            }
            PruneWake.Apply -> {
                if (children == null) {
                    pendingPrunes.remove(key)
                    pendingChildNames.remove(key)
                    return
                }
                val present = children.toHashSet()
                pendingPrunes.remove(key)
                pendingChildNames.remove(key)
                updateNow { colors.prune(key) { it.substringAfterLast('/') in present || File(it).exists() } }
            }
        }
    }

    private fun storageMounted(path: String): Boolean =
        android.os.Environment.getExternalStorageState(File(path)) == android.os.Environment.MEDIA_MOUNTED

    private fun update(action: () -> Unit) { worker.execute { updateNow(action) } }
    private fun updateNow(action: () -> Unit) {
        action()
        val next = colors.snapshot()
        if (next.entries.toList() == snapshot.entries.toList()) return
        val entries = JSONArray()
        next.forEach { (path, color) -> entries.put(JSONArray().put(path).put(color)) }
        preferences.edit().putString(KEY, entries.toString()).apply()
        publish()
    }

    private fun publish() {
        snapshot = colors.snapshot()
        main.post { changes.value = (changes.value ?: 0) + 1 }
    }
}

/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.analysis

import android.os.Environment
import java.io.File
import java.io.IOException

/** Frozen at preview time. A folder search at execution time could silently choose a different keeper. */
internal class DuplicateSelection(val root: String, groups: List<DuplicateGroup>, paths: Set<String>) {
    private val selected = paths.toSet()
    private val affected = groups.filter { group -> group.files.any { it.path in selected } }
    val outgoing = affected.flatMap { it.files }.filter { it.path in selected }

    fun keptFor(paths: Set<String>) = affected.filter { group -> group.files.any { it.path in paths } }
        .flatMap { it.files }.filterNot { it.path in selected }

    val kept = keptFor(selected)

    /**
     * Serialize even opposite selections from two windows or a command and the analysis. Hash every member
     * before the first mutation, including unchanged timestamps (coarse clocks and in-place rewrites).
     * Recheck the keeper and target immediately before each operation. Never fall back to path equality.
     */
    fun run(change: (ScannedFile, ScannedFile, () -> Boolean) -> Boolean): Set<String> = synchronized(lock) {
        val done = mutableSetOf<String>()
        if (outgoing.map { it.path }.toSet() != selected) return@synchronized done
        for (group in affected) {
            val remove = group.files.filter { it.path in selected }
            val keeper = group.keeper(selected) ?: continue
            if (group.keys.values.toSet().size != group.files.size) continue
            val checked = mutableMapOf<String, Long>()
            fun valid(file: ScannedFile): Boolean {
                val key = group.keys[file.path] ?: return false
                val disk = File(file.path)
                return try {
                    if (!inside(root, disk) || StorageAnalysis.identity(disk, false) != key ||
                        disk.length() != file.size || file.size != keeper.size) return false
                    val time = disk.lastModified()
                    if (checked[file.path] != time) {
                        val digest = StorageAnalysis.fullDigest(file) ?: return false
                        if (digest != group.digest || disk.lastModified() != time || disk.length() != file.size ||
                            StorageAnalysis.identity(disk, false) != key) return false
                        checked[file.path] = time
                    }
                    true
                } catch (_: IOException) {
                    false
                } catch (_: SecurityException) {
                    false
                }
            }
            if (!group.files.all(::valid)) continue
            // Hashing later members may have taken minutes. Check the earlier ones again before starting.
            if (group.files.any { !valid(it) }) continue
            for (file in remove) {
                fun stillSafe() = !Thread.currentThread().isInterrupted && valid(keeper) && valid(file)
                if (!stillSafe()) break
                // The trash record may have taken a long time to sync. Even a rewrite with a
                // preserved timestamp must be caught at the final check inside the worker.
                fun finalCheck(): Boolean {
                    checked.remove(file.path)
                    checked.remove(keeper.path)
                    return valid(file) && valid(keeper) && stillSafe()
                }
                if (change(file, keeper, ::finalCheck)) done += file.path
            }
        }
        done
    }

    /** Outside the trash, Undo can recreate the bytes only from the verified, still present copy. */
    fun canRecreate(file: ScannedFile, keeper: ScannedFile): Boolean {
        val group = affected.firstOrNull { file in it.files && keeper in it.files } ?: return false
        val source = File(keeper.path)
        val target = File(file.path)
        return inside(root, source) && inside(root, target) && !target.exists() && source.length() == file.size &&
            StorageAnalysis.identity(source, false) == group.keys.getValue(keeper.path) &&
            group.digest != null && StorageAnalysis.fullDigest(keeper) == group.digest
    }

    companion object {
        @Suppress("DEPRECATION")
        fun inside(root: String, file: File): Boolean = try {
            file.path.startsWith("$root/") && file.canonicalPath == file.path &&
                (!file.path.startsWith(EMULATED) || currentVolume(root, Environment.getExternalStorageDirectory().path))
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }

        private val lock = Any()
        private const val EMULATED = "/storage/emulated/"
        internal fun currentVolume(root: String, primary: String) = root == primary
    }
}

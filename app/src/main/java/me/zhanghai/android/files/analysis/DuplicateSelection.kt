/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.analysis

import android.os.Environment
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.locks.ReentrantLock

/** Frozen at preview time. A folder search at execution time could silently choose a different keeper. */
internal class DuplicateSelection(val root: String, groups: List<DuplicateGroup>, paths: Set<String>) {
    private val selected = paths.toSet()
    private val affected = groups.filter { group -> group.files.any { it.path in selected } }
    val outgoing = affected.flatMap { it.files }.filter { it.path in selected }

    val kept = affected.flatMap { it.files }.filterNot { it.path in selected }
    private val verified = mutableMapOf<DuplicateGroup, ScannedFile>()

    fun keptFor(paths: Set<String>) = affected.filter { group -> group.files.any { it.path in paths } }
        .flatMap { group -> verified[group]?.let { listOf(it) } ?: group.files.filterNot { it.path in selected } }

    private data class Stamp(val key: Any, val modified: Long)

    private fun stamp(file: ScannedFile): Stamp? {
        val disk = File(file.path)
        return try {
            if (!inside(root, disk) || disk.length() != file.size) return null
            Stamp(StorageAnalysis.identity(disk, false) ?: return null, disk.lastModified())
        } catch (_: SecurityException) {
            null
        }
    }

    // Removable volumes can assign a different inode after the scan. Compare live keys with
    // each other and across this read. Only the digest and size must match the scan.
    private fun verify(file: ScannedFile, digest: String, onBytes: (Long) -> Unit): Stamp? {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
        val before = stamp(file) ?: return null
        val hash = StorageAnalysis.fullDigest(file, onBytes)
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
        return before.takeIf { hash == digest && stamp(file) == it }
    }

    /** Serialize opposite selections, even across windows. Never search outside the preview. */
    fun run(
        onBytes: (Long) -> Unit = {},
        change: (ScannedFile, ScannedFile, () -> Boolean) -> Boolean
    ): Set<String> {
        val done = mutableSetOf<String>()
        if (outgoing.map { it.path }.toSet() != selected) return done
        try {
            lock.lockInterruptibly()
        } catch (e: InterruptedException) {
            throw InterruptedIOException().apply { initCause(e) }
        }
        try {
            groups@ for (group in affected) {
                val digest = group.digest ?: continue
                val remove = group.files.filter { it.path in selected }
                val targets = mutableMapOf<ScannedFile, Stamp>()
                val keys = hashSetOf<Any>()
                // All selected files must pass before the first change. A missing spare
                // outside the selection cannot invalidate an independent, verified keeper.
                for (file in remove) {
                    if (file.size != remove.first().size) continue@groups
                    val current = verify(file, digest, onBytes) ?: continue@groups
                    if (!keys.add(current.key)) continue@groups
                    targets[file] = current
                }
                val keeper = group.files.firstOrNull { file ->
                    if (file.path in selected || file.size != remove.first().size) return@firstOrNull false
                    val current = verify(file, digest, onBytes) ?: return@firstOrNull false
                    current.key !in keys
                } ?: continue
                if (targets.any { (file, before) -> stamp(file) != before }) continue
                verified[group] = keeper
                var started = false
                for (file in remove) {
                    if (stamp(keeper) == null || stamp(file) == null) break
                    // Called under the name lock after preparing the trash entry. Re-read
                    // even on coarse clocks and after a rewrite preserving the timestamp.
                    var unsafe = false
                    fun finalCheck(): Boolean {
                        unsafe = true
                        val target = verify(file, digest, onBytes) ?: return false
                        val other = verify(keeper, digest, onBytes) ?: return false
                        if (!started && targets.any { (candidate, before) ->
                                candidate !== file && stamp(candidate) != before
                            }) return false
                        unsafe = other.key == target.key || stamp(file) != target || stamp(keeper) != other
                        return !unsafe
                    }
                    if (change(file, keeper, ::finalCheck)) {
                        done += file.path
                        started = true
                    }
                    if (unsafe) break
                }
            }
        } finally {
            lock.unlock()
        }
        return done
    }

    /** Undo verifies both the source and the finished temporary copy against the original digest. */
    fun canRecreate(
        file: ScannedFile, keeper: ScannedFile, onBytes: (Long) -> Unit = {}
    ): Boolean {
        val digest = affected.firstOrNull { file in it.files && keeper in it.files }?.digest ?: return false
        val target = File(file.path)
        return inside(root, target) && !target.exists() && verify(keeper, digest, onBytes) != null
    }

    fun matchesCopy(file: ScannedFile, part: File, onBytes: (Long) -> Unit): Boolean {
        val digest = affected.firstOrNull { file in it.files }?.digest ?: return false
        return verify(ScannedFile(part.path, file.size, 0), digest, onBytes) != null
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

        private val lock = ReentrantLock()
        private const val EMULATED = "/storage/emulated/"
        internal fun currentVolume(root: String, primary: String) = root == primary
    }
}

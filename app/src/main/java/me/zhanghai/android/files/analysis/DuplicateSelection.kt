/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.analysis

import android.os.Environment
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.locks.ReentrantLock
import me.zhanghai.android.files.editor.image.ImageFileUnits

/** Frozen at preview time. A folder search at execution time could silently choose a different keeper. */
internal class DuplicateSelection(
    val root: String, groups: List<DuplicateGroup>, paths: Set<String>,
    private val reliable: (File) -> Boolean = { DuplicateStamp.reliable(it) }
) {
    private val selected = paths.toSet()
    val affected = groups.filter { group -> group.files.any { it.path in selected } }
    val outgoing = affected.flatMap { it.files }.filter { it.path in selected }

    val kept = affected.flatMap { it.files }.filterNot { it.path in selected }
    private val verified = mutableMapOf<DuplicateGroup, ScannedFile>()

    // Only the staging callback can prove both files immediately before a permanent deletion on FAT.
    private fun unavailableIn(group: DuplicateGroup, permanent: Set<String>): List<ScannedFile> {
        val targets = group.files.filter { it.path in selected && it.path in permanent }
        if (targets.isEmpty()) return targets
        if (group.files.none { it.path !in selected && reliable(File(it.path)) }) return targets
        return targets.filterNot { reliable(File(it.path)) }
    }

    fun keptFor(paths: Set<String>) = affected.filter { group -> group.files.any { it.path in paths } }
        .flatMap { group -> verified[group]?.let { listOf(it) } ?: group.files.filterNot { it.path in selected } }

    private fun stamp(file: ScannedFile): DuplicateStamp? {
        val disk = File(file.path)
        if (file.isEditFile || !inside(root, disk)) return null
        return DuplicateStamp.read(disk)?.takeIf { it.size == file.size && it.key.second != 0L }
    }

    // Even identical edits invalidate a preview of two unedited pictures. No need to hash them.
    private fun unchangedEdits(target: ScannedFile, keeper: ScannedFile) =
        !ImageFileUnits.hasEdit(File(target.path)) && !ImageFileUnits.hasEdit(File(keeper.path))

    /** Prepare any full reads before taking the name lock. Consume the stamps only inside it. */
    class Check(val prepare: () -> (() -> Boolean)) : () -> Boolean {
        override fun invoke() = prepare()()

        fun observing(result: (Boolean) -> Unit) = Check {
            val check = prepare()
            val observed = { check().also(result) }
            observed
        }
    }

    internal class Read(val file: ScannedFile, val digest: String, val stamp: DuplicateStamp, val reliable: Boolean)

    private fun verify(file: ScannedFile, digest: String, onBytes: (Long) -> Unit): Read? {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
        var before = stamp(file) ?: return null
        // Shared storage can update ctime again after close. Only a whole, stable
        // read counts. Carry the last stamp forward so replacements between reads fail too.
        repeat(1 + MAX_CTIME_RETRIES) {
            val hash = StorageAnalysis.fullDigest(file, onBytes)
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            if (hash != digest) return null
            val after = stamp(file) ?: return null
            if (before == after) {
                return Read(file, digest, after, after.changed > 0 && reliable(File(file.path)))
            }
            if (before.copy(changed = after.changed) != after) return null
            before = after
        }
        return null
    }

    /** A changed or coarse stamp requires a fresh digest before the final comparison. */
    private fun recheck(read: Read, onBytes: (Long) -> Unit): Read? {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
        val current = stamp(read.file) ?: return null
        return if (read.reliable && current == read.stamp) read else verify(read.file, read.digest, onBytes)
    }

    /** Serialize opposite selections, even across windows. Never search outside the preview. */
    fun run(
        onBytes: (Long) -> Unit = {},
        permanent: Set<String> = emptySet(),
        stage: ((ScannedFile, ScannedFile, Check, String) -> Boolean)? = null,
        change: (ScannedFile, ScannedFile, Check) -> Boolean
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
                if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                val digest = group.digest ?: continue
                val remove = group.files.filter { it.path in selected }
                val unavailable = if (stage == null && permanent.isNotEmpty()) unavailableIn(group, permanent)
                    else emptyList()
                if (remove.all { it in unavailable }) continue
                // For a single pair the job can do its only full reads after staging (or
                // during trash preparation). Larger groups need proof before the first change.
                val defer = stage != null && group.files.size == 2 && group.files.any { !reliable(File(it.path)) }
                fun initialRead(file: ScannedFile) = if (defer) stamp(file)?.let { Read(file, digest, it, false) }
                    else verify(file, digest, onBytes)
                val targets = mutableMapOf<ScannedFile, Read>()
                val keys = hashSetOf<Any>()
                // All selected files must pass before the first change. A missing spare
                // outside the selection cannot invalidate an independent, verified keeper.
                for (file in remove) {
                    if (file.size != remove.first().size) continue@groups
                    val current = initialRead(file) ?: continue@groups
                    if (!keys.add(current.stamp.key)) continue@groups
                    targets[file] = current
                }
                var other = group.files.firstNotNullOfOrNull { file ->
                    if (file.path in selected || file.size != remove.first().size) return@firstNotNullOfOrNull null
                    initialRead(file)?.takeIf {
                        it.stamp.key !in keys && unchangedEdits(remove.first(), file)
                    }
                } ?: continue
                val keeper = other.file
                verified[group] = keeper
                var started = false
                for (file in remove) {
                    if (file in unavailable) continue
                    if (stamp(keeper) == null || stamp(file) == null) break
                    val initial = targets.getValue(file)
                    val setAside = stage != null && file.path in permanent && (!initial.reliable || !other.reliable)
                    var unsafe = false
                    fun prepare(): () -> Boolean {
                        unsafe = true
                        val target = if (setAside) initial else recheck(initial, onBytes) ?: return { false }
                        if (!setAside) other = recheck(other, onBytes) ?: return { false }
                        return fun(): Boolean {
                            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                            if (!unchangedEdits(file, keeper)) return false
                            // Check edits before the final stamps, including later targets.
                            if (!started && targets.keys.any { it != file && ImageFileUnits.hasEdit(File(it.path)) }) return false
                            if (!started && targets.any { (candidate, read) ->
                                    candidate != file && (read.stamp.key == target.stamp.key ||
                                        read.stamp.key == other.stamp.key || stamp(candidate) != read.stamp)
                                }) return false
                            unsafe = other.stamp.key == target.stamp.key || stamp(file) != target.stamp ||
                                stamp(keeper) != other.stamp
                            return !unsafe && (setAside || file.path !in permanent || target.reliable && other.reliable)
                        }
                    }
                    val check = Check(::prepare)
                    val changed = if (setAside) checkNotNull(stage)(file, keeper, check, digest)
                        else change(file, keeper, check)
                    if (changed) {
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

    /** Both names must still hold the scanned bytes. Read the file about to be unlinked last. */
    fun checkAside(file: ScannedFile, aside: File, keeper: ScannedFile, digest: String,
                   onBytes: (Long) -> Unit): () -> Boolean {
        val copy = ScannedFile(aside.path, file.size, 0)
        val kept = verify(keeper, digest, onBytes) ?: return { false }
        val checked = verify(copy, digest, onBytes) ?: return { false }
        return {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            kept.stamp.key != checked.stamp.key && unchangedEdits(file, keeper) &&
                stamp(keeper) == kept.stamp && stamp(copy) == checked.stamp
        }
    }

    /** Undo verifies both the source and the finished temporary copy against the original digest. */
    fun readKeeper(file: ScannedFile, keeper: ScannedFile, onBytes: (Long) -> Unit): Read? {
        val digest = affected.firstOrNull { file in it.files && keeper in it.files }?.digest ?: return null
        val target = File(file.path)
        if (!inside(root, target) || target.exists()) return null
        return verify(keeper, digest, onBytes)
    }

    fun readCopy(file: ScannedFile, part: File, onBytes: (Long) -> Unit): Read? {
        val digest = affected.firstOrNull { file in it.files }?.digest ?: return null
        return verify(ScannedFile(part.path, file.size, 0), digest, onBytes)
    }

    fun publishCheck(file: ScannedFile, source: Read, copy: Read?, onBytes: (Long) -> Unit): () -> Boolean {
        val target = File(file.path)
        val checked = recheck(source, onBytes) ?: return { false }
        val part = if (copy == null) null else recheck(copy, onBytes) ?: return { false }
        return {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            (part == null || part.stamp.key != checked.stamp.key && stamp(part.file) == part.stamp) &&
                unchangedEdits(file, source.file) && stamp(source.file) == checked.stamp &&
                inside(root, target) && !target.exists()
        }
    }

    companion object {
        @Suppress("DEPRECATION")
        fun inside(
            root: String, file: File, emulated: String = EMULATED,
            primary: () -> String = { Environment.getExternalStorageDirectory().path }
        ): Boolean = try {
            file.path.startsWith("$root/") && file.canonicalPath == file.path &&
                (!file.path.startsWith(emulated) || currentVolume(root, primary()))
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }

        private const val MAX_CTIME_RETRIES = 5
        private val lock = ReentrantLock()
        private const val EMULATED = "/storage/emulated/"
        internal fun currentVolume(root: String, primary: String) = root == primary
    }
}

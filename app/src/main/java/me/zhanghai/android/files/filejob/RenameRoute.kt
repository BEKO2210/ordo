/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filejob

import android.system.OsConstants
import android.util.Base64
import java.io.FileInputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.security.MessageDigest
import java.util.UUID
import java8.nio.file.AccessDeniedException
import java8.nio.file.Files
import java8.nio.file.LinkOption
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.filejob.RenameBatch.Move
import me.zhanghai.android.files.provider.common.FileSnapshot
import me.zhanghai.android.files.provider.common.toJournalPath
import me.zhanghai.android.files.provider.common.toJournalString
import me.zhanghai.android.files.provider.linux.LinuxFileKey
import me.zhanghai.android.files.provider.linux.LinuxPath
import me.zhanghai.android.files.provider.linux.syscall.Syscall
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import me.zhanghai.android.files.util.undisguised
import me.zhanghai.android.files.util.utf8Prefix
import org.json.JSONArray

/** A chain runs from its free end. Only a closed cycle has to make a free slot first.
 * After each syscall, the free slot is the source of the last successful step. */
internal class RenameRoute(
    val entries: List<Entry>, val spare: Path?, val realFolder: Path?, val ticket: UUID? = null,
    val volumeRoot: Path? = null
) {
    val folder: Path get() = entries.first().from.parent!!

    data class Entry(
        val from: Path, val to: Path, val stamp: String, val privateEdit: Boolean,
        val before: FileSnapshot? = null // live checks only, never persisted
    ) {
        val directory get() = stamp.startsWith("dir:") || stamp.isEmpty()

        fun owns(path: Path) = FileSnapshot.existing(path) != null &&
            stamp.isNotEmpty() && stamp == fingerprint(path, stamp.startsWith("full:"), stamp)
    }

    data class Step(val entry: Entry, val from: Path, val to: Path)

    val steps = buildList {
        val first = entries.first()
        if (spare != null) add(Step(first, first.from, spare))
        for (entry in entries) {
            if (spare == null || entry !== first) add(Step(entry, entry.from, entry.to))
        }
        if (spare != null) add(Step(first, spare, first.to))
    }

    fun encode() = JSONArray().apply {
        val header = JSONArray(listOf(spare?.toJournalString().orEmpty(), realFolder?.toJournalString().orEmpty(),
            ticket?.toString().orEmpty()))
        volumeRoot?.let { header.put(it.toJournalString()) }
        put(header)
        for (e in entries) {
            put(JSONArray(listOf(e.from.toJournalString(), e.to.toJournalString(), e.stamp, e.privateEdit)))
        }
    }

    companion object {
        // The mount boundary can only be found while the volume is present. Persist the
        // path, never a device number. Android can deny access above the shared root.
        private fun volumeRoot(folder: LinuxPath): Path {
            val key = FileSnapshot.read(folder).key as LinuxFileKey
            var root = folder
            while (true) {
                val parent = root.parent ?: return root
                try {
                    if (!key.onSameDevice(FileSnapshot.read(parent).key as LinuxFileKey)) return root
                } catch (_: AccessDeniedException) {
                    return root
                }
                root = parent
            }
        }

        fun order(moves: List<Move>, occupied: Map<Path, Move>): List<RenameRoute> = buildList {
            val movesByTarget = moves.associateBy { it.to }
            val predecessor = occupied.entries.associate { (target, move) -> move.from to movesByTarget.getValue(target) }
            val used = hashSetOf<Path>()
            val folders = mutableMapOf<Path, Pair<LinuxPath, UUID>>()
            val roots = mutableMapOf<LinuxPath, Path>()
            fun visit(start: Move, cycle: Boolean) {
                val group = mutableListOf<Entry>()
                var next = start
                while (used.add(next.from)) {
                    group += Entry(next.from, next.to, fingerprint(next.from), next.privateEdit, next.before)
                    next = predecessor[next.from] ?: break
                }
                // When a chain loses one name, the position of a hole no longer identifies
                // the other files. Resolve identical prefixes in chains as well as cycles.
                val collisions = group.groupingBy { it.stamp }.eachCount()
                val entries = group.map {
                    if ((collisions[it.stamp] ?: 0) > 1 && it.stamp.startsWith("part:")) {
                        it.copy(stamp = fingerprint(it.from, true))
                    } else it
                }
                val spare = if (cycle) {
                    val suffix = " (Ordo-${UUID.randomUUID()})"
                    start.from.resolveSibling(visibleName(start.from).utf8Prefix(255 - suffix.length) + suffix)
                } else null
                val folder = start.from.parent!!
                val (real, ticket) = folders.getOrPut(folder) { RenameBatch.realFolder(folder) to UUID.randomUUID() }
                val root = if (cycle) roots.getOrPut(real) { volumeRoot(real) } else null
                add(RenameRoute(entries, spare, real, ticket, root))
            }
            for (move in moves) if (move.to !in occupied) visit(move, false)
            for (move in moves) if (move.from !in used) visit(move, true)
        }

        fun visibleName(path: Path): String {
            val name = path.fileName.toString().undisguised(255).drop(1).dropLast(1)
            return if (name.startsWith('.')) "Ordo $name" else name
        }

        fun decode(record: String): List<RenameRoute> {
            val array = JSONArray(record.substringAfter(RenameTransaction.PREFIX).substringAfter(':'))
            return List(array.length()) { i ->
                val group = array.getJSONArray(i)
                if (group.get(0) is String) {
                    // Older two-phase records have only volatile dev/ino. Rescue their spares
                    // visibly, never infer ownership of a public file from those numbers.
                    val entry = Entry(group.getString(0).toJournalPath(), group.getString(2).toJournalPath(),
                        "", group.getBoolean(4))
                    RenameRoute(listOf(entry), group.getString(1).toJournalPath(), null)
                } else {
                    val entries = List(group.length() - 1) {
                        val row = group.getJSONArray(it + 1)
                        Entry(row.getString(0).toJournalPath(), row.getString(1).toJournalPath(),
                            row.getString(2), row.getBoolean(3))
                    }
                    val header = group.getJSONArray(0)
                    RenameRoute(entries, header.getString(0).takeIf { it.isNotEmpty() }?.toJournalPath(),
                        header.getString(1).toJournalPath(), header.optString(2).takeIf { it.isNotEmpty() }?.let(UUID::fromString),
                        header.optString(3).takeIf { it.isNotEmpty() }?.toJournalPath())
                }
            }
        }

        // Mount and inode numbers are not stable on SD/FUSE. Keep bytes and modification time
        // instead. Never follow a symlink, including one substituted between stat and open.
        private fun fingerprint(path: Path, full: Boolean = false, expected: String? = null): String {
            if (Thread.interrupted()) throw InterruptedIOException()
            val attributes = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            val bytes = (path as LinuxPath).toByteString()
            val size = attributes.size()
            val metadata = "$size:${attributes.lastModifiedTime().toMillis()}"
            // Never read a large replacement just because the original had a full digest.
            if (expected != null && !expected.substringAfter(':').startsWith("$metadata:")) return ""
            val hash = MessageDigest.getInstance("SHA-256")
            val limit = 64 * 1024
            val kind = try {
                when {
                    attributes.isRegularFile -> {
                        val fd = Syscall.open(bytes, OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW or OsConstants.O_NONBLOCK, 0)
                        try {
                            val stream = FileInputStream(fd)
                            val buffer = ByteArray(8192)
                            var left = if (full) size else minOf(size, limit.toLong())
                            while (left > 0) {
                                if (Thread.interrupted()) throw InterruptedIOException()
                                val count = stream.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                                if (count <= 0) throw IOException("File changed during rename")
                                hash.update(buffer, 0, count)
                                left -= count
                            }
                        } finally {
                            Syscall.close(fd)
                        }
                        if (full || size <= limit) "full" else "part"
                    }
                    attributes.isSymbolicLink -> {
                        hash.update(Syscall.readlink(bytes).borrowBytes())
                        "link"
                    }
                    attributes.isDirectory -> {
                        val names = Files.newDirectoryStream(path).use { it.map { file -> (file as LinuxPath).fileNameByteString!! } }
                        for (name in names.sorted()) {
                            hash.update(name.borrowBytes())
                            hash.update(0)
                        }
                        "dir"
                    }
                    else -> throw IOException("Unsupported file")
                }
            } catch (e: SyscallException) {
                throw e.toFileSystemException(path.toString())
            }
            return "$kind:$metadata:${Base64.encodeToString(hash.digest(), Base64.NO_WRAP)}"
        }
    }
}

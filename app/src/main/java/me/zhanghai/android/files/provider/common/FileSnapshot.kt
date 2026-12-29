/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.provider.common

import java8.nio.file.LinkOption
import java8.nio.file.NoSuchFileException
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import java8.nio.file.attribute.FileTime
import me.zhanghai.android.files.provider.linux.LinuxFileKey
import me.zhanghai.android.files.provider.linux.isLinuxPath

/** A name can be reused with the same size and timestamp. Compare the key too, where available. */
internal data class FileSnapshot private constructor(
    val key: Any?, val state: Pair<Long?, FileTime?>?, private val link: Boolean, val directory: Boolean
) {
    companion object {
        fun read(path: Path): FileSnapshot = FreshFileAttributes.read {
            val attributes = path.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            from(path, attributes)
        }

        fun from(path: Path, attributes: BasicFileAttributes) =
            FileSnapshot(attributes.fileKey(), ForeignCopyMove.movedFileState(path) { attributes },
                attributes.isSymbolicLink, attributes.isDirectory)

        fun unchanged(path: Path, previous: FileSnapshot?): Boolean {
            val current = existing(path)
            return previous?.matches(path, current) ?: (current == null)
        }

        fun existing(path: Path): FileSnapshot? = try {
            read(path)
        } catch (_: NoSuchFileException) {
            null
        }
    }

    fun sameIdentity(path: Path, current: FileSnapshot): Boolean =
        link == current.link && directory == current.directory && key == current.key

    // A recycled inode is only a reason to compare bytes, never permission to unlink.
    fun mayHaveRecycledInode(path: Path, current: FileSnapshot): Boolean =
        key is LinuxFileKey && current.key is LinuxFileKey && state != null &&
            state == current.state && key.matches(current.key, path.toString())

    fun matches(path: Path, current: FileSnapshot?): Boolean =
        current != null && state == current.state && sameIdentity(path, current)

    // A provider can publish size or time after close. Only the bytes may confirm such a write.
    // Returns the state the bytes were confirmed for: read before them, so a later write still differs from it.
    fun checkWritten(path: Path, verifyContent: () -> Unit): FileSnapshot {
        val current = read(path)
        if (!sameIdentity(path, current)) throw FileInUseException(path.toString())
        if (!path.isLinuxPath && state != current.state) verifyContent()
        else ForeignCopyMove.requireUnchanged(path, state, current.state)
        return current
    }

    fun check(path: Path) {
        val current = read(path)
        if (!sameIdentity(path, current)) throw FileInUseException(path.toString())
        ForeignCopyMove.requireUnchanged(path, state, current.state)
    }
}

/** Run the caller's last checks at the provider's actual part rename, before an old name can be lost. */
internal class CopyPublication(
    private val target: Path,
    private val beforeLock: () -> Unit = {},
    private val check: () -> Unit
) {
    private var published = false
    private var result: FileSnapshot? = null
    private var confirmed: FileSnapshot? = null

    fun run(copy: () -> Unit) {
        val previous = pending.get()
        pending.set(this)
        try {
            copy()
            result?.let { before ->
                if (before.key != null && !before.sameIdentity(target, FileSnapshot.read(target))) {
                    throw FileInUseException(target.toString())
                }
            }
        } finally {
            pending.set(previous)
        }
    }

    companion object {
        private val pending = ThreadLocal<CopyPublication>()

        /** For the [check]: [state] is the old file as its bytes were just confirmed, whatever its first state said. */
        fun confirm(state: FileSnapshot) {
            pending.get()?.confirmed = state
        }

        fun confirmed(target: Path): FileSnapshot? = pending.get()?.takeIf { it.target == target }?.confirmed

        fun beforeLocalRename(target: Path) {
            pending.get()?.takeIf { !it.published && it.target == target }?.beforeLock?.invoke()
        }

        fun publish(name: String, part: Path? = null, rename: () -> Unit) {
            val guard = pending.get()
            if (guard == null || guard.target.toString() != name || guard.published) return rename()
            val staged = part?.let { FileSnapshot.read(it) }
            guard.check()
            rename()
            guard.published = true
            val result = FileSnapshot.read(guard.target)
            // Remote keys can be the document URI or the path itself, which changes at rename.
            if (staged != null) {
                val id = staged.key
                val changed = when (id) {
                    is LinuxFileKey -> !staged.matches(guard.target, result)
                    null, is android.os.Parcelable -> false
                    else -> id != result.key
                }
                if (changed) throw FileInUseException(name)
            }
            guard.result = result
        }
    }
}

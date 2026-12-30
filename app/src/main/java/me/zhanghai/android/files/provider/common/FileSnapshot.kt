/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.provider.common

import java8.nio.file.LinkOption
import java8.nio.file.NoSuchFileException
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import java8.nio.file.attribute.FileTime
import me.zhanghai.android.files.provider.linux.LinuxFileKey
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.smb.SmbFileKey

/** A name can be reused with the same size and timestamp. Compare the key too, where available. */
internal data class FileSnapshot private constructor(
    val key: Any?, val state: Pair<Long?, FileTime?>?, private val link: Boolean, val directory: Boolean,
    val verifiedSize: Long? = null
) {
    companion object {
        fun read(path: Path): FileSnapshot = FreshFileAttributes.read {
            val attributes = path.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            from(path, attributes)
        }

        fun from(path: Path, attributes: BasicFileAttributes) =
            FileSnapshot(attributes.fileKey(), ForeignCopyMove.fileState(attributes),
                attributes.isSymbolicLink, attributes.isDirectory)

        /** For a target the user agreed to replace: a card may number the same file anew, see [mayHaveRecycledInode]. */
        fun unchanged(path: Path, previous: FileSnapshot?): Boolean {
            val current = existing(path)
            return previous?.let { it.matches(path, current) || current != null && it.mayHaveRecycledInode(path, current) }
                ?: (current == null)
        }

        fun existing(path: Path): FileSnapshot? = try {
            read(path)
        } catch (_: NoSuchFileException) {
            null
        }
    }

    fun sameIdentity(path: Path, current: FileSnapshot): Boolean =
        link == current.link && directory == current.directory && key == current.key

    /** Whether the key belongs to the file. A path or the URI of a document is any file at that place. */
    private val hasStableKey: Boolean
        get() = when (key) {
            is SmbFileKey -> key.hasFileId
            is LinuxFileKey -> true
            null, is Path, is android.os.Parcelable -> false
            else -> true
        }

    /**
     * Whether [current] is certainly the file that was copied, so that its copy is one too many. After an attempt to
     * delete it that did not end with a clear "no" ([mayBeDeleted]), only the file's own key can tell.
     */
    fun isStill(path: Path, current: FileSnapshot, mayBeDeleted: Boolean): Boolean =
        if (hasStableKey) sameIdentity(path, current)
        else !mayBeDeleted && state?.first != null && state.second != null && matches(path, current)

    fun checkIdentity(path: Path, current: FileSnapshot) {
        if (!sameIdentity(path, current)) throw FileInUseException(path.toString())
    }

    // Keep the actual metadata for rollback, even when it lags behind the bytes.
    fun verified(size: Long): FileSnapshot = copy(verifiedSize = size)

    // A recycled inode is only a reason to compare bytes, never permission to unlink.
    fun mayHaveRecycledInode(path: Path, current: FileSnapshot): Boolean =
        key is LinuxFileKey && current.key is LinuxFileKey && state != null &&
            state == current.state && key.matches(current.key, path.toString())

    fun matches(path: Path, current: FileSnapshot?): Boolean =
        current != null && state == current.state && sameIdentity(path, current)

    // The part has a different name, and setTimes may have changed its timestamp.
    fun checkPublished(
        path: Path, current: FileSnapshot, written: Long? = verifiedSize,
        verify: ((Long) -> Unit)? = null
    ) {
        if (directory != current.directory || link != current.link || hasStableKey && key != current.key) {
            throw FileInUseException(path.toString())
        }
        val expected = written ?: state?.first ?: return
        val reported = current.state?.first
        if (reported == expected || reported == state?.first) return
        if (path.isLinuxPath) throw FileInUseException(path.toString())
        if (verify != null) verify(expected)
        else if (ForeignCopyMove.countStored(path, expected) != expected) {
            throw FileInUseException(path.toString())
        }
        current.checkIdentity(path, read(path))
    }

    // A provider can publish size or time after close. Only the bytes may confirm such a write.
    // Returns the state the bytes were confirmed for: read before them, so a later write still differs from it.
    fun checkWritten(path: Path, verifyContent: () -> Unit): FileSnapshot {
        val current = read(path)
        checkIdentity(path, current)
        if (!path.isLinuxPath && state != current.state) verifyContent()
        else ForeignCopyMove.requireUnchanged(path, state, current.state)
        return current
    }

    fun check(path: Path) {
        val current = read(path)
        checkIdentity(path, current)
        ForeignCopyMove.requireUnchanged(path, state, current.state)
    }
}

/** Run the caller's last checks at the provider's actual part rename, before an old name can be lost. */
internal class CopyPublication(
    private val target: Path,
    private val beforeLock: () -> Unit = {},
    private val requireWholeFile: Boolean = false,
    private val check: () -> Unit
) {
    private var published = false
    private var result: FileSnapshot? = null
    private var confirmed: FileSnapshot? = null
    private var written: Long? = null
    private var verifyContent: (() -> Unit)? = null

    private fun checkPublished(before: FileSnapshot, current: FileSnapshot) {
        before.checkPublished(target, current, written) { expected ->
            val verify = verifyContent
            if (verify != null) verify() else {
                val stored = ForeignCopyMove.countStored(target, expected)
                if (stored < expected || requireWholeFile && stored > expected) {
                    throw FileInUseException(target.toString())
                }
            }
        }
    }

    fun run(copy: () -> Unit) {
        val previous = pending.get()
        pending.set(this)
        try {
            copy()
            result?.let { before ->
                val current = FileSnapshot.read(target)
                if (before.key != null && !before.sameIdentity(target, current)) throw FileInUseException(target.toString())
                checkPublished(before, current)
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

        fun confirmSize(target: Path, size: Long, verifyContent: (() -> Unit)? = null) {
            val guard = pending.get()?.takeIf { it.target == target } ?: return
            guard.written = size
            guard.verifyContent = verifyContent
        }

        // An image replacement may already have moved the previous picture and edit aside.
        fun requiresWholeFile(target: Path) =
            pending.get()?.let { it.target == target && it.requireWholeFile } == true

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
            if (staged != null) guard.checkPublished(staged, result)
            if (staged?.key is LinuxFileKey && !staged.matches(guard.target, result)) throw FileInUseException(name)
            guard.result = result
        }
    }
}

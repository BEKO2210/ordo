/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.provider.common

import java8.nio.file.LinkOption
import java8.nio.file.NoSuchFileException
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import java8.nio.file.attribute.FileTime
import me.zhanghai.android.files.provider.linux.LinuxFileKey

/** A name can be reused with the same size and timestamp. Compare the key too, where available. */
internal data class FileSnapshot private constructor(
    val key: Any?, val state: Pair<Long?, FileTime?>?, private val link: Boolean
) {
    companion object {
        fun read(path: Path): FileSnapshot = FreshFileAttributes.read {
            val attributes = path.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            FileSnapshot(attributes.fileKey(), ForeignCopyMove.movedFileState(path) { attributes }, attributes.isSymbolicLink)
        }

        fun existing(path: Path): FileSnapshot? = try {
            read(path)
        } catch (_: NoSuchFileException) {
            null
        }
    }

    fun check(path: Path) {
        val current = read(path)
        if (key != current.key || link != current.link) throw FileInUseException(path.toString())
        ForeignCopyMove.requireUnchanged(path, state, current.state)
    }
}

/** Run the caller's last checks at the provider's actual part rename, before an old name can be lost. */
internal class CopyPublication(private val target: Path, private val check: () -> Unit) {
    private var published = false
    private var key: Any? = null

    fun run(copy: () -> Unit) {
        val previous = pending.get()
        pending.set(this)
        try {
            copy()
            if (published && key != null && FileSnapshot.read(target).key != key) {
                throw FileInUseException(target.toString())
            }
        } finally {
            pending.set(previous)
        }
    }

    companion object {
        private val pending = ThreadLocal<CopyPublication>()

        fun publish(name: String, part: Path? = null, rename: () -> Unit) {
            val guard = pending.get()
            if (guard == null || guard.target.toString() != name || guard.published) return rename()
            val staged = part?.let { FileSnapshot.read(it) }
            guard.check()
            rename()
            guard.published = true
            val result = FileSnapshot.read(guard.target)
            // Remote keys can be the document URI or the path itself, which changes at rename.
            val id = staged?.key
            if (id != null && (id is LinuxFileKey || id !is android.os.Parcelable) && result.key != id) {
                throw FileInUseException(name)
            }
            guard.key = result.key
        }
    }
}

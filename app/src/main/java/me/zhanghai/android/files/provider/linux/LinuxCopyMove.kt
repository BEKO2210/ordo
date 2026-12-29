/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.linux

import android.os.Build
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.FileSystemException
import java8.nio.file.StandardCopyOption
import me.zhanghai.android.files.analysis.DuplicateStamp
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.CopyOptions
import me.zhanghai.android.files.provider.common.CopyPublication
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.InPlaceWriteJournal
import me.zhanghai.android.files.provider.common.PartFileJournal
import me.zhanghai.android.files.provider.common.PosixFileType
import me.zhanghai.android.files.provider.common.fingerprint
import me.zhanghai.android.files.provider.common.partFileJournal
import me.zhanghai.android.files.provider.common.replaceJournal
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.provider.common.toJournalString
import me.zhanghai.android.files.provider.linux.syscall.Constants
import me.zhanghai.android.files.provider.linux.syscall.StructStat
import me.zhanghai.android.files.provider.linux.syscall.StructTimespec
import me.zhanghai.android.files.provider.linux.syscall.Syscall
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import java.io.File
import java.io.FileDescriptor
import java.io.IOException
import java.io.InterruptedIOException
import java.util.concurrent.locks.ReentrantLock
import java.util.concurrent.ThreadLocalRandom

internal object LinuxCopyMove {
    // As Android's own FileUtils.copy().
    private const val SEND_FILE_COUNT = 512 * 1024

    private val XATTR_NAME_PREFIX_USER = "user.".toByteString()

    private const val NAME_MAX = 255

    private val PART_SUFFIX = ".ordo-part".toByteString()
    private val PART_PREFIX = ".ordo-part-".toByteString()
    private val HYPHEN = "-".toByteString()
    private val DOT = ".".toByteString()
    private val SLASH = '/'.code.toByte()

    @Throws(IOException::class)
    fun copy(source: ByteString, target: ByteString, copyOptions: CopyOptions, sync: Boolean = false) {
        if (copyOptions.atomicMove) {
            throw UnsupportedOperationException(StandardCopyOption.ATOMIC_MOVE.toString())
        }
        val sourceStat = try {
            if (copyOptions.noFollowLinks) Syscall.lstat(source) else Syscall.stat(source)
        } catch (e: SyscallException) {
            throw e.toFileSystemException(source.toString())
        }
        val targetStat = try {
            Syscall.lstat(target)
        } catch (e: SyscallException) {
            if (e.errno != OsConstants.ENOENT) {
                throw e.toFileSystemException(target.toString())
            }
            // Ignored.
            null
        }
        copy(source, target, copyOptions, sync, sourceStat, targetStat)
    }

    private fun copy(
        source: ByteString, target: ByteString, copyOptions: CopyOptions, sync: Boolean,
        sourceStat: StructStat, targetStat: StructStat?, published: ((StructStat) -> Unit)? = null
    ) {
        if (targetStat != null) {
            if (sourceStat.st_dev == targetStat.st_dev && sourceStat.st_ino == targetStat.st_ino) {
                copyOptions.progressListener?.invoke(sourceStat.st_size)
                return
            }
            if (OsConstants.S_ISDIR(sourceStat.st_mode) != OsConstants.S_ISDIR(targetStat.st_mode)) {
                throw FileSystemException(
                    source.toString(), target.toString(),
                    "Cannot replace a directory with a file"
                )
            }
            if (!copyOptions.replaceExisting) {
                throw FileAlreadyExistsException(source.toString(), target.toString(), null)
            }
            // Symbolic links may not be supported so we cannot simply remove the target here.
        }
        if (OsConstants.S_ISREG(sourceStat.st_mode)) {
            val sourceFd = try {
                Syscall.open(source, OsConstants.O_RDONLY, 0)
            } catch (e: SyscallException) {
                throw e.toFileSystemException(source.toString())
            }
            try {
                // Also a new file: a killed copy must not leave a truncated file under the real name.
                val (dest, destFd) = openExclusivePart(target, sourceStat.st_mode)
                var successful = false
                try {
                    val progressIntervalMillis = copyOptions.progressIntervalMillis
                    val progressListener = copyOptions.progressListener
                    var lastProgressMillis = System.currentTimeMillis()
                    var copiedSize = 0L
                    var totalSize = 0L
                    while (true) {
                        val sentSize = try {
                            Syscall.sendfile(destFd, sourceFd, null, SEND_FILE_COUNT.toLong())
                        } catch (e: SyscallException) {
                            throw e.toFileSystemException(source.toString(), target.toString())
                        }
                        if (sentSize == 0L) {
                            break
                        }
                        copiedSize += sentSize
                        totalSize += sentSize
                        throwIfInterrupted()
                        val currentTimeMillis = System.currentTimeMillis()
                        if (progressListener != null
                            && currentTimeMillis >= lastProgressMillis + progressIntervalMillis) {
                            progressListener(copiedSize)
                            lastProgressMillis = currentTimeMillis
                            copiedSize = 0
                        }
                    }
                    progressListener?.invoke(copiedSize)
                    if ((sync || targetStat != null) && totalSize < sourceStat.st_size) {
                        throw FileInUseException(source.toString())
                    }
                    // A move removes the source next, a replace the old file, and a stick may be pulled out once the
                    // copy looks done: the content must be on disk first.
                    if (sync || targetStat != null || isRemovable(target.toString())) {
                        destFd.sync()
                    }
                    successful = true
                } finally {
                    try {
                        Syscall.close(destFd)
                    } catch (e: SyscallException) {
                        // A full disk may only show here.
                        successful = false
                        throw e.toFileSystemException(dest.toString())
                    } finally {
                        if (!successful) {
                            try {
                                Syscall.remove(dest)
                                partFileJournal?.forget(journalString(dest))
                            } catch (e: SyscallException) {
                                partFileJournal?.release(journalString(dest))
                                e.printStackTrace()
                            }
                        }
                    }
                }
                try {
                    withNameLock {
                        InPlaceWriteJournal.requireAvailable(LinuxFileSystemProvider.fileSystem.getPath(target))
                        val part = if (published != null) statOf(dest) else null
                        CopyPublication.publish(target.toString()) {
                            renamePartLocked(dest, target, targetStat)
                        }
                        if (part != null) published?.invoke(part)
                    }
                } catch (e: IOException) {
                    // Waiting for the publishing lock can be cancelled after the part was synced.
                    // Keep its record if removal fails (for example after unplugging a card).
                    discardPart(dest, e)
                    throw e
                } finally {
                    finishPart(dest)
                }
            } finally {
                try {
                    Syscall.close(sourceFd)
                } catch (e: SyscallException) {
                    throw e.toFileSystemException(source.toString())
                }
            }
        } else if (OsConstants.S_ISDIR(sourceStat.st_mode)) {
            if (targetStat != null) {
                try {
                    withNameLock {
                        ImageFileUnits.requireFolderAvailable(File(target.toString()))
                        if (requireSameName(target, targetStat)) Syscall.remove(target)
                    }
                } catch (e: SyscallException) {
                    if (e.errno != OsConstants.ENOENT) {
                        throw e.toFileSystemException(target.toString())
                    }
                }
            }
            try {
                Syscall.mkdir(target, sourceStat.st_mode)
            } catch (e: SyscallException) {
                e.maybeThrowInvalidFileNameException(target.toString())
                throw e.toFileSystemException(target.toString())
            }
            copyOptions.progressListener?.invoke(sourceStat.st_size)
        } else if (OsConstants.S_ISLNK(sourceStat.st_mode)) {
            val sourceTarget = try {
                Syscall.readlink(source)
            } catch (e: SyscallException) {
                throw e.toFileSystemException(source.toString())
            }
            // Beside an old file first: only then does it show whether this file system can hold a link at all.
            val dest = if (targetStat != null) uniquePartFile(target) else target
            if (targetStat != null) partFileJournal?.record(journalString(dest))
            try {
                Syscall.symlink(sourceTarget, dest)
            } catch (e: SyscallException) {
                if (targetStat != null) partFileJournal?.forget(journalString(dest))
                e.maybeThrowInvalidFileNameException(target.toString())
                throw e.toFileSystemException(target.toString())
            }
            if (targetStat != null) {
                try {
                    withNameLock { renamePartLocked(dest, target, targetStat) }
                } catch (e: IOException) {
                    discardPart(dest, e)
                    throw e
                } finally {
                    finishPart(dest)
                }
            }
            copyOptions.progressListener?.invoke(sourceStat.st_size)
        } else {
            throw FileSystemException(source.toString(), null, "st_mode ${sourceStat.st_mode}")
        }
        if (!sync) syncCopiedPath(target)
        // We don't take error when copying attribute fatal, so errors will only be logged from now
        // on.
        // Ownership should be copied before permissions so that special permission bits like
        // setuid work properly.
        try {
            if (copyOptions.copyAttributes) {
                Syscall.lchown(target, sourceStat.st_uid, sourceStat.st_gid)
            }
        } catch (e: SyscallException) {
            e.printStackTrace()
        }
        try {
            if (!OsConstants.S_ISLNK(sourceStat.st_mode)) {
                Syscall.chmod(target, sourceStat.st_mode)
            }
        } catch (e: SyscallException) {
            e.printStackTrace()
        }
        // TODO: Change modified time last?
        try {
            val times = arrayOf(
                if (copyOptions.copyAttributes) {
                    sourceStat.st_atim
                } else {
                    StructTimespec(0, Constants.UTIME_OMIT)
                }, sourceStat.st_mtim
            )
            Syscall.lutimens(target, times)
        } catch (e: SyscallException) {
            e.printStackTrace()
        }
        try {
            // TODO: Allow u+rw temporarily if we are to copy xattrs.
            val xattrNames = Syscall.llistxattr(source)
            for (xattrName in xattrNames) {
                if (!(copyOptions.copyAttributes || xattrName.startsWith(XATTR_NAME_PREFIX_USER))) {
                    continue
                }
                val xattrValue = Syscall.lgetxattr(source, xattrName)
                Syscall.lsetxattr(target, xattrName, xattrValue, 0)
            }
        } catch (e: SyscallException) {
            e.printStackTrace()
        }
    }

    @Throws(InterruptedIOException::class)
    private fun throwIfInterrupted() {
        if (Thread.interrupted()) {
            throw InterruptedIOException()
        }
    }

    @Throws(IOException::class)
    fun move(source: ByteString, target: ByteString, copyOptions: CopyOptions) {
        val (original, previous) = withNameLock { tryRename(source, target, copyOptions) } ?: return
        val options = CopyOptions(copyOptions.replaceExisting, true, false, true,
            copyOptions.progressIntervalMillis, copyOptions.progressListener)
        var published: StructStat? = null
        copy(source, target, options, true, original, previous) { published = it }
        // copy sets the target mtime after publishing the part. Use the actual rounded time on disk.
        val written = published?.let {
            val current = statOf(target)
            if (!sameFile(target, it, current) || it.st_size != current.st_size) {
                throw FileInUseException(target.toString())
            }
            current
        }
        syncDirectoryOf(target)
        val renamedInode = published?.st_ino != written?.st_ino
        withNameLock {
            if (finishMove(source, target, original, previous, written, renamedInode)) return
        }
        // Only on a possible FAT eviction. Never hold the name lock over the reads.
        val compared = compareCopy(source, target, original.st_size)
        withNameLock {
            finishMove(source, target, original, previous, written, renamedInode, compared)
        }
    }

    private fun stamp(path: ByteString): DuplicateStamp? {
        val name = path.toString()
        return if (name.toByteString() == path) DuplicateStamp.read(File(name)) else null
    }

    private fun compareCopy(source: ByteString, target: ByteString, size: Long): Pair<DuplicateStamp, DuplicateStamp> {
        val before = stamp(source) ?: throw FileInUseException(source.toString())
        val copy = stamp(target) ?: throw FileInUseException(target.toString())
        val expected = File(source.toString()).inputStream().use { fingerprint(it, size) }
        if (!expected.startsWith("$size:") ||
            File(target.toString()).inputStream().use { fingerprint(it, size) } != expected) {
            throw FileInUseException(source.toString())
        }
        return before to copy
    }

    private fun statOf(path: ByteString): StructStat = try {
        Syscall.lstat(path)
    } catch (e: SyscallException) {
        throw e.toFileSystemException(path.toString())
    }

    private fun requireSameName(path: ByteString, expected: StructStat): Boolean {
        val current = try { statOf(path) } catch (_: java8.nio.file.NoSuchFileException) { return false }
        // Replacement was approved for this name. On FAT the inode can change on eviction.
        // sameFile allows that only for regular files on the same recycling filesystem.
        if (PosixFileType.fromMode(expected.st_mode) != PosixFileType.fromMode(current.st_mode) ||
            hasChanged(path, expected, current)) {
            throw FileInUseException(path.toString())
        }
        return true
    }

    private fun tryRename(source: ByteString, target: ByteString, copyOptions: CopyOptions): Pair<StructStat, StructStat?>? {
        val sourceStat = try {
            Syscall.lstat(source)
        } catch (e: SyscallException) {
            throw e.toFileSystemException(source.toString())
        }
        val targetStat = try {
            Syscall.lstat(target)
        } catch (e: SyscallException) {
            if (e.errno != OsConstants.ENOENT) {
                throw e.toFileSystemException(target.toString())
            }
            // Ignored.
            null
        }
        InPlaceWriteJournal.requireAvailable(LinuxFileSystemProvider.fileSystem.getPath(source))
        InPlaceWriteJournal.requireAvailable(LinuxFileSystemProvider.fileSystem.getPath(target))
        if (OsConstants.S_ISDIR(sourceStat.st_mode)) {
            ImageFileUnits.requireFolderAvailable(File(source.toString()))
            ImageFileUnits.requireFolderAvailable(File(target.toString()))
        } else if (targetStat != null && OsConstants.S_ISDIR(targetStat.st_mode)) {
            ImageFileUnits.requireFolderAvailable(File(target.toString()))
        }
        if (targetStat != null) {
            if (sourceStat.st_dev == targetStat.st_dev && sourceStat.st_ino == targetStat.st_ino) {
                if (sameInodeStillNeedsRename(source, target)) {
                    try {
                        Syscall.rename(source, target)
                    } catch (e: SyscallException) {
                        throw e.toFileSystemException(source.toString(), target.toString())
                    }
                }
                copyOptions.progressListener?.invoke(sourceStat.st_size)
                return null
            }
            if (!copyOptions.replaceExisting) {
                throw FileAlreadyExistsException(source.toString(), target.toString(), null)
            }
            // A file is replaced by rename itself. Empty directories still have to go first.
            if (OsConstants.S_ISDIR(targetStat.st_mode)) {
                try {
                    Syscall.remove(target)
                } catch (e: SyscallException) {
                    throw e.toFileSystemException(target.toString())
                }
            }
        }
        var renameSuccessful = false
        try {
            rename(source, target, targetStat != null && !OsConstants.S_ISDIR(targetStat.st_mode))
            renameSuccessful = true
        } catch (e: SyscallException) {
            if (e.errno == OsConstants.EEXIST) {
                throw e.toFileSystemException(source.toString(), target.toString())
            }
            if (copyOptions.atomicMove) {
                e.maybeThrowAtomicMoveNotSupportedException(source.toString(), target.toString())
                e.maybeThrowInvalidFileNameException(target.toString())
                throw e.toFileSystemException(source.toString(), target.toString())
            }
            // Ignored.
        }
        if (renameSuccessful) {
            copyOptions.progressListener?.invoke(sourceStat.st_size)
            return null
        }
        if (copyOptions.atomicMove) {
            throw AssertionError()
        }
        return sourceStat to targetStat
    }

    /** False requests one unlocked comparison, followed by another check of both names. */
    private fun finishMove(
        source: ByteString, target: ByteString, sourceStat: StructStat, targetStat: StructStat?,
        written: StructStat?, renamedInode: Boolean, compared: Pair<DuplicateStamp, DuplicateStamp>? = null
    ): Boolean {
        InPlaceWriteJournal.requireAvailable(LinuxFileSystemProvider.fileSystem.getPath(source))
        if (OsConstants.S_ISDIR(sourceStat.st_mode)) ImageFileUnits.requireFolderAvailable(File(source.toString()))
        // Last, right before the delete: the sync can take a while on a card.
        if (OsConstants.S_ISREG(sourceStat.st_mode)) {
            val current = statOf(target)
            if (written == null || hasChanged(target, written, current)) throw FileInUseException(target.toString())
            val newSourceStat = statOf(source)
            if (!sameFile(source, sourceStat, newSourceStat)) throw FileInUseException(source.toString())
            if (compared != null) {
                if (stamp(target) != compared.second || stamp(source) != compared.first) {
                    throw FileInUseException(source.toString())
                }
            } else if (renamedInode || written.st_ino != current.st_ino || sourceStat.st_ino != newSourceStat.st_ino) {
                if (metadataChanged(sourceStat, newSourceStat)) throw FileInUseException(source.toString())
                return false
            }
            if (metadataChanged(sourceStat, newSourceStat)) {
                val exception = FileInUseException(source.toString())
                if (mayRemoveCopy(targetStat == null, true) && stillPublished(target, written)) {
                    try {
                        Syscall.remove(target)
                    } catch (e: SyscallException) {
                        exception.addSuppressed(e.toFileSystemException(target.toString()))
                    }
                }
                throw exception
            }
        }
        try {
            Syscall.remove(source)
            return true
        } catch (e: SyscallException) {
            val sourceIsThere = runCatching { Syscall.lstat(source) }.isSuccess
            // ENOENT: what was copied is gone, even if another file has taken its name since.
            if (e.errno != OsConstants.ENOENT && mayRemoveCopy(targetStat == null, sourceIsThere) &&
                stillPublished(target, written)) {
                try {
                    Syscall.remove(target)
                } catch (e2: SyscallException) {
                    e.addSuppressed(e2.toFileSystemException(target.toString()))
                }
            }
            throw e.toFileSystemException(source.toString())
        }
    }

    private fun stillPublished(target: ByteString, written: StructStat?): Boolean {
        if (written == null) return false
        val current = try { statOf(target) } catch (_: IOException) { return false }
        return current.st_ino == written.st_ino && !hasChanged(target, written, current)
    }

    /** A recording or a download still writes to it: what comes after the copy would be lost with the source. */
    private fun sameFile(path: ByteString, old: StructStat, new: StructStat): Boolean =
        old.st_dev == new.st_dev && (old.st_ino == new.st_ino ||
            OsConstants.S_ISREG(old.st_mode) && OsConstants.S_ISREG(new.st_mode) &&
                LinuxFileKey(old.st_dev, old.st_ino).matches(LinuxFileKey(new.st_dev, new.st_ino), path.toString()))

    private fun hasChanged(path: ByteString, old: StructStat, new: StructStat): Boolean =
        metadataChanged(old, new) || !sameFile(path, old, new)

    private fun metadataChanged(old: StructStat, new: StructStat): Boolean =
        old.st_size != new.st_size || old.st_mtim.tv_sec != new.st_mtim.tv_sec
            || old.st_mtim.tv_nsec != new.st_mtim.tv_nsec

    /** Whether [path] is on an SD card or a USB stick, which can be pulled out at any time. */
    internal fun isRemovable(path: String): Boolean =
        path.startsWith("/mnt/media_rw/") || (path.startsWith("/storage/")
            && !path.startsWith("/storage/emulated/") && !path.startsWith("/storage/self/"))

    /** Writes the content of [path] to disk, whoever wrote it. By its bytes: java.io.File only finds names that are text. */
    @Throws(IOException::class)
    internal fun syncFile(path: ByteString) {
        val fd = try {
            Syscall.open(path, OsConstants.O_RDONLY, 0)
        } catch (e: SyscallException) {
            // Only root can open it: what root wrote stays unsynced.
            if (e.errno == OsConstants.EACCES || e.errno == OsConstants.EPERM) return
            throw e.toFileSystemException(path.toString())
        }
        try {
            fd.sync()
        } finally {
            runCatching { Syscall.close(fd) }
        }
    }

    /**
     * Writes the name of [path] to disk. A synced file that was renamed may have its old name again after a power
     * loss (up to a minute later on f2fs), and that is a part file, which the cleanup deletes: with the source of a
     * move gone by then, nothing would be left.
     */
    @Throws(IOException::class)
    internal fun syncDirectoryOf(path: String, requireSync: Boolean = false) {
        val directory = path.substringBeforeLast('/', "").ifEmpty { "/" }
        val fd = try {
            Os.open(directory, OsConstants.O_RDONLY, 0)
        } catch (e: ErrnoException) {
            if (requireSync || e.errno == OsConstants.EIO || e.errno == OsConstants.ENODEV ||
                e.errno == OsConstants.ENXIO || e.errno == OsConstants.ENOTCONN ||
                e.errno == OsConstants.ENOENT && '\uFFFD' !in directory) {
                throw FileSystemException(path, null, e.message).apply { initCause(e) }
            }
            return
        }
        syncDirectory(fd, path, requireSync)
    }

    internal fun syncDirectoryOf(path: ByteString) {
        val directory = path.substring(0, path.lastIndexOf(SLASH) + 1)
        val text = directory.toString()
        if (text.toByteString() == directory) {
            syncDirectoryOf(text)
            return
        }
        val fd = try {
            Syscall.open(directory, OsConstants.O_RDONLY, 0)
        } catch (e: SyscallException) {
            if (e.errno == OsConstants.EACCES || e.errno == OsConstants.EPERM) return
            throw e.toFileSystemException(path.toString())
        }
        syncDirectory(fd, path.toString())
    }

    private fun syncDirectory(fd: FileDescriptor, path: String, requireSync: Boolean = false) {
        try {
            Os.fsync(fd)
        } catch (e: ErrnoException) {
            // This file system cannot sync a folder; drivers for cards say so in different ways.
            if (requireSync || e.errno != OsConstants.EINVAL && e.errno != OsConstants.ENOTSUP && e.errno != OsConstants.ENOSYS) {
                throw FileSystemException(path, null, e.message).apply { initCause(e) }
            }
        } finally {
            runCatching { Os.close(fd) }
        }
    }

    private val copiedDirectories = ThreadLocal<MutableSet<ByteString>>()

    internal fun syncCopiedPath(path: ByteString) {
        val pending = copiedDirectories.get()
        if (pending == null) syncDirectoryOf(path)
        else pending += path.substring(0, path.lastIndexOf(SLASH) + 1)
    }

    internal fun <T> withCopyDirectorySync(copy: () -> T): T {
        if (copiedDirectories.get() != null) return copy()
        val directories = linkedSetOf<ByteString>()
        copiedDirectories.set(directories)
        var failure: Throwable? = null
        try {
            return copy()
        } catch (e: Throwable) {
            failure = e
            throw e
        } finally {
            copiedDirectories.remove()
            var syncFailure: IOException? = null
            for (directory in directories) {
                try {
                    syncDirectoryOf(directory)
                } catch (e: IOException) {
                    if (failure != null) failure.addSuppressed(e)
                    else if (syncFailure == null) syncFailure = e
                    else syncFailure.addSuppressed(e)
                }
            }
            if (failure == null) syncFailure?.let { throw it }
        }
    }

    /**
     * Whether a move whose source could not be deleted may take its copy back. Not when the copy replaced a file:
     * that one is gone, and removing the copy would leave nothing in its place. Not when the source may be gone
     * after all (a delete that worked but was reported as failed): the copy is then the only one.
     */
    internal fun mayRemoveCopy(targetWasFree: Boolean, sourceIsThere: Boolean): Boolean =
        targetWasFree && sourceIsThere

    private fun journalString(path: ByteString): String =
        LinuxFileSystemProvider.fileSystem.getPath(path).toJournalString()

    internal fun partFile(target: ByteString): ByteString = partFile(target, null)

    internal fun uniquePartFile(target: ByteString): ByteString =
        partFile(target, Integer.toHexString(ThreadLocalRandom.current().nextInt()).toByteString())

    private fun partFile(target: ByteString, id: ByteString?): ByteString {
        val index = target.lastIndexOf(SLASH)
        val directory = if (index >= 0) target.substring(0, index + 1) else ByteString.EMPTY
        val name = if (index >= 0) target.substring(index + 1) else target
        val longName = if (id != null) {
            DOT + name + PART_SUFFIX + HYPHEN + id
        } else {
            DOT + name + PART_SUFFIX
        }
        if (longName.length <= NAME_MAX) {
            return directory + longName
        }
        return directory + PART_PREFIX + (id ?: Integer.toHexString(name.hashCode()).toByteString())
    }

    private fun asideFile(target: ByteString): ByteString {
        val index = target.lastIndexOf(SLASH)
        val directory = if (index >= 0) target.substring(0, index + 1) else ByteString.EMPTY
        val name = if (index >= 0) target.substring(index + 1) else target
        val suffix = (".ordo-bak-" + Integer.toHexString(ThreadLocalRandom.current().nextInt())).toByteString()
        val longName = DOT + name + suffix
        return directory + if (longName.length <= NAME_MAX) longName else suffix
    }

    internal fun isPartFileName(name: ByteString): Boolean {
        if (name.startsWith(DOT) && name.endsWith(PART_SUFFIX)
            && name.length > PART_SUFFIX.length + 1) {
            return true
        }
        return name.startsWith(PART_PREFIX) && name.length > PART_PREFIX.length
    }

    internal fun sameInodeStillNeedsRename(source: ByteString, target: ByteString): Boolean =
        source != target

    @Throws(IOException::class)
    private fun openExclusivePart(target: ByteString, mode: Int): Pair<ByteString, FileDescriptor> {
        var last: SyscallException? = null
        for (attempt in 0 until 8) {
            val dest = if (attempt == 0) partFile(target) else uniquePartFile(target)
            // A name that is taken is not this copy's part file: it must never get a record, or a
            // kill right after would let the cleanup delete a file Ordo did not create.
            try {
                Syscall.lstat(dest)
                continue
            } catch (e: SyscallException) {
                // Free; any other error fails the open below the same way.
            }
            partFileJournal?.record(journalString(dest))
            try {
                val fd = Syscall.open(
                    dest, OsConstants.O_WRONLY or OsConstants.O_CREAT or OsConstants.O_EXCL, mode
                )
                return dest to fd
            } catch (e: SyscallException) {
                partFileJournal?.forget(journalString(dest))
                if (e.errno == OsConstants.EEXIST) {
                    last = e
                    continue
                }
                e.maybeThrowInvalidFileNameException(dest.toString())
                throw e.toFileSystemException(dest.toString())
            }
        }
        throw last?.toFileSystemException(target.toString())
            ?: IOException("Cannot create a temporary copy next to $target")
    }

    /** Between looking whether a name is free and taking it: jobs run side by side. */
    internal val nameLock = ReentrantLock()

    // Rollback can itself move files through a provider. Protect those nested lock
    // acquisitions too, without holding the name lock over recovery I/O.
    private val cleaning = ThreadLocal<Boolean>()

    internal fun duringCleanup(action: () -> Unit) {
        val previous = cleaning.get()
        val interrupted = Thread.interrupted()
        cleaning.set(true)
        try {
            action()
        } finally {
            if (previous == null) cleaning.remove() else cleaning.set(previous)
            if (interrupted) Thread.currentThread().interrupt()
        }
    }

    private fun acquireNameLock() {
        if (cleaning.get() == true) return nameLock.lock()
        try {
            nameLock.lockInterruptibly()
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException().apply { initCause(e) }
        }
    }

    internal inline fun <T> withLocalNameLock(path: java8.nio.file.Path, action: () -> T): T =
        if (path.isLinuxPath) withNameLock(action) else action()

    internal inline fun <T> withNameLock(action: () -> T): T {
        acquireNameLock()
        try {
            return action()
        } finally {
            nameLock.unlock()
        }
    }

    private fun discardPart(dest: ByteString, failure: IOException) = duringCleanup {
        try {
            Syscall.remove(dest)
        } catch (cleanup: SyscallException) {
            if (cleanup.errno != OsConstants.ENOENT) failure.addSuppressed(cleanup)
        }
    }

    private fun finishPart(dest: ByteString) {
        val journal = partFileJournal ?: return
        val record = journalString(dest)
        try {
            Syscall.lstat(dest)
            journal.release(record)
        } catch (e: SyscallException) {
            if (e.errno == OsConstants.ENOENT) journal.forget(record) else journal.release(record)
        }
    }

    private fun renamePartLocked(
        temp: ByteString, target: ByteString, previous: StructStat?
    ) {
        val replaceExisting = previous != null && requireSameName(target, previous)
        try {
            rename(temp, target, replaceExisting)
            return
        } catch (e: SyscallException) {
            // The part file is gone (or the folder is): there is nothing to put in the target's place, so the
            // target must not be removed below to make room for it.
            if (e.errno == OsConstants.ENOENT) {
                throw e.toFileSystemException(temp.toString(), target.toString())
            }
            if (!replaceExisting) {
                try {
                    Syscall.remove(temp)
                } catch (e2: SyscallException) {
                    e.addSuppressed(e2.toFileSystemException(temp.toString()))
                }
                e.maybeThrowInvalidFileNameException(target.toString())
                throw e.toFileSystemException(temp.toString(), target.toString())
            }
        }
        // This file system does not rename over a file: the old one steps aside, and comes back if the new one fails.
        val aside = asideFile(target)
        val journalRecord = PartFileJournal.replaceRecord(journalString(target), journalString(aside))
        replaceJournal?.record(journalRecord)
        val movedAside = try {
            val present = requireSameName(target, checkNotNull(previous))
            if (present) rename(target, aside, false)
            present
        } catch (e: IOException) {
            replaceJournal?.forget(journalRecord)
            throw e
        } catch (e: SyscallException) {
            if (e.errno != OsConstants.ENOENT) {
                replaceJournal?.forget(journalRecord)
                throw e.toFileSystemException(target.toString())
            }
            false
        }
        if (!movedAside) replaceJournal?.forget(journalRecord)
        try {
            rename(temp, target, false)
        } catch (e: SyscallException) {
            if (!movedAside) throw e.toFileSystemException(temp.toString(), target.toString())
            try {
                rename(aside, target, false)
                replaceJournal?.forget(journalRecord)
            } catch (e2: SyscallException) {
                // Not now (the drive is gone): the record brings it back later.
                replaceJournal?.release(journalRecord)
                e.addSuppressed(e2.toFileSystemException(aside.toString(), target.toString()))
            }
            try {
                Syscall.remove(temp)
            } catch (e2: SyscallException) {
                e.addSuppressed(e2.toFileSystemException(temp.toString()))
            }
            e.maybeThrowInvalidFileNameException(target.toString())
            throw e.toFileSystemException(temp.toString(), target.toString())
        }
        if (!movedAside) return
        try {
            Syscall.remove(aside)
        } catch (e: SyscallException) {
            if (e.errno != OsConstants.ENOENT) {
                e.printStackTrace()
            }
        }
        replaceJournal?.forget(journalRecord)
    }

    private fun rename(source: ByteString, target: ByteString, replaceExisting: Boolean) {
        if (!replaceExisting) {
            // Older Android seccomp policies may reject the syscall before it can return ENOSYS.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    Syscall.renameNoReplace(source, target)
                    return
                } catch (e: SyscallException) {
                    if (e.errno != OsConstants.ENOSYS && e.errno != OsConstants.EINVAL &&
                        e.errno != OsConstants.ENOTSUP) throw e
                }
            }
            if (!OsConstants.S_ISDIR(Syscall.lstat(source).st_mode)) {
                val linked = try {
                    Syscall.link(source, target)
                    true
                } catch (e: SyscallException) {
                    // Shared storage and FAT can allow rename but refuse hard links.
                    // Linux ENOTSUP is EOPNOTSUPP. Let rename decide a real mount boundary.
                    if (e.errno != OsConstants.EPERM && e.errno != OsConstants.EACCES &&
                        e.errno != OsConstants.EMLINK && e.errno != OsConstants.EXDEV &&
                        e.errno != OsConstants.ENOSYS && e.errno != OsConstants.ENOTSUP &&
                        e.errno != OsConstants.EINVAL) throw e
                    false
                }
                if (linked) {
                    syncDirectoryOf(target)
                    Syscall.remove(source)
                    return
                }
            }
            // Only plain rename can overwrite. Check again immediately before it, under nameLock.
            try {
                Syscall.lstat(target)
                throw SyscallException("rename", OsConstants.EEXIST)
            } catch (e: SyscallException) {
                if (e.errno != OsConstants.ENOENT) throw e
            }
        }
        Syscall.rename(source, target)
    }
}

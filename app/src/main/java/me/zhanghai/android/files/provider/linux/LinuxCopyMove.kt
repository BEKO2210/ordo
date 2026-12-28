/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.linux

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.FileSystemException
import java8.nio.file.StandardCopyOption
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.CopyOptions
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.PartFileJournal
import me.zhanghai.android.files.provider.common.partFileJournal
import me.zhanghai.android.files.provider.common.replaceJournal
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.provider.common.toJournalString
import me.zhanghai.android.files.provider.linux.syscall.Constants
import me.zhanghai.android.files.provider.linux.syscall.StructStat
import me.zhanghai.android.files.provider.linux.syscall.StructTimespec
import me.zhanghai.android.files.provider.linux.syscall.Syscall
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import java.io.FileDescriptor
import java.io.IOException
import java.io.InterruptedIOException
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
                                e.printStackTrace()
                            }
                        }
                    }
                }
                try {
                    renamePartOverTarget(dest, target, copyOptions.replaceExisting)
                } finally {
                    partFileJournal?.forget(journalString(dest))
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
                    Syscall.remove(target)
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
                try {
                    Syscall.symlink(sourceTarget, dest)
                } catch (e: SyscallException) {
                    e.maybeThrowInvalidFileNameException(target.toString())
                    throw e.toFileSystemException(target.toString())
                }
                if (targetStat != null) renamePartOverTarget(dest, target, copyOptions.replaceExisting)
            } finally {
                if (targetStat != null) partFileJournal?.forget(journalString(dest))
            }
            copyOptions.progressListener?.invoke(sourceStat.st_size)
        } else {
            throw FileSystemException(source.toString(), null, "st_mode ${sourceStat.st_mode}")
        }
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
                return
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
            synchronized(nameLock) {
                // Another job may have taken the free name since: rename() would put this file in its place.
                if (!copyOptions.replaceExisting && runCatching { Syscall.lstat(target) }.isSuccess) {
                    throw FileAlreadyExistsException(source.toString(), target.toString(), null)
                }
                Syscall.rename(source, target)
            }
            renameSuccessful = true
        } catch (e: SyscallException) {
            if (copyOptions.atomicMove) {
                e.maybeThrowAtomicMoveNotSupportedException(source.toString(), target.toString())
                e.maybeThrowInvalidFileNameException(target.toString())
                throw e.toFileSystemException(source.toString(), target.toString())
            }
            // Ignored.
        }
        if (renameSuccessful) {
            copyOptions.progressListener?.invoke(sourceStat.st_size)
            return
        }
        if (copyOptions.atomicMove) {
            throw AssertionError()
        }
        var copyOptions = copyOptions
        if (!copyOptions.copyAttributes || !copyOptions.noFollowLinks) {
            copyOptions = CopyOptions(
                copyOptions.replaceExisting, true, false, true, copyOptions.progressIntervalMillis,
                copyOptions.progressListener
            )
        }
        copy(source, target, copyOptions, sync = true)
        syncDirectoryOf(target.toString())
        // Last, right before the delete: the sync can take a while on a card.
        if (OsConstants.S_ISREG(sourceStat.st_mode)) {
            val newSourceStat = runCatching { Syscall.lstat(source) }.getOrNull()
            if (newSourceStat != null && hasChanged(sourceStat, newSourceStat)) {
                val exception = FileInUseException(source.toString())
                if (mayRemoveCopy(targetStat == null, true)) {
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
        } catch (e: SyscallException) {
            val sourceIsThere = runCatching { Syscall.lstat(source) }.isSuccess
            // ENOENT: what was copied is gone, even if another file has taken its name since.
            if (e.errno != OsConstants.ENOENT && mayRemoveCopy(targetStat == null, sourceIsThere)) {
                try {
                    Syscall.remove(target)
                } catch (e2: SyscallException) {
                    e.addSuppressed(e2.toFileSystemException(target.toString()))
                }
            }
            throw e.toFileSystemException(source.toString())
        }
    }

    /** A recording or a download still writes to it: what comes after the copy would be lost with the source. */
    private fun hasChanged(old: StructStat, new: StructStat): Boolean =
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
    internal fun syncDirectoryOf(path: String) {
        val directory = path.substringBeforeLast('/', "").ifEmpty { "/" }
        val fd = try {
            Os.open(directory, OsConstants.O_RDONLY, 0)
        } catch (e: ErrnoException) {
            // A card or a stick that is gone: the name is not on it, and the source must stay.
            if (e.errno == OsConstants.EIO || e.errno == OsConstants.ENODEV || e.errno == OsConstants.ENXIO ||
                e.errno == OsConstants.ENOTCONN ||
                // A name that is no text came here with a replacement character, and such a folder is never found.
                e.errno == OsConstants.ENOENT && '\uFFFD' !in directory) {
                throw FileSystemException(path, null, e.message).apply { initCause(e) }
            }
            // Writable but not readable: nothing more can be done for the name.
            return
        }
        try {
            Os.fsync(fd)
        } catch (e: ErrnoException) {
            // This file system cannot sync a folder; drivers for cards say so in different ways.
            if (e.errno != OsConstants.EINVAL && e.errno != OsConstants.ENOTSUP && e.errno != OsConstants.ENOSYS) {
                throw FileSystemException(path, null, e.message).apply { initCause(e) }
            }
        } finally {
            runCatching { Os.close(fd) }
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
    private val nameLock = Any()

    private fun renamePartOverTarget(
        temp: ByteString,
        target: ByteString,
        replaceExisting: Boolean
    ) {
        // shortcut: checked, then renamed, as move() does; a file another app creates in between is replaced.
        // renameat2() with RENAME_NOREPLACE would close that gap once the syscall layer has it.
        try {
            synchronized(nameLock) {
                if (!replaceExisting && runCatching { Syscall.lstat(target) }.isSuccess) {
                    try {
                        Syscall.remove(temp)
                    } catch (e: SyscallException) {
                        e.printStackTrace()
                    }
                    throw FileAlreadyExistsException(target.toString())
                }
                Syscall.rename(temp, target)
            }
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
        try {
            Syscall.rename(target, aside)
        } catch (e: SyscallException) {
            replaceJournal?.forget(journalRecord)
            if (e.errno != OsConstants.ENOENT) {
                try {
                    Syscall.remove(temp)
                } catch (e2: SyscallException) {
                    e.addSuppressed(e2.toFileSystemException(temp.toString()))
                }
                throw e.toFileSystemException(target.toString())
            }
        }
        try {
            Syscall.rename(temp, target)
        } catch (e: SyscallException) {
            try {
                Syscall.rename(aside, target)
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
        try {
            Syscall.remove(aside)
        } catch (e: SyscallException) {
            if (e.errno != OsConstants.ENOENT) {
                e.printStackTrace()
            }
        }
        replaceJournal?.forget(journalRecord)
    }
}

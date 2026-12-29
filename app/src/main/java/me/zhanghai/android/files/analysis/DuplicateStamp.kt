/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.analysis

import android.os.Environment
import android.system.OsConstants
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.FileTime
import java.util.concurrent.TimeUnit
import java8.nio.file.Paths
import me.zhanghai.android.files.provider.common.getFileStore
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.provider.linux.syscall.Syscall
import me.zhanghai.android.files.provider.linux.syscall.SyscallException

/** One no-follow stat, including the change time which setting mtime back cannot restore. */
internal data class DuplicateStamp(
    val key: Pair<Long, Long>, val size: Long, val modified: Long, val changed: Long
) {
    companion object {
        private val android = System.getProperty("java.vm.name") == "Dalvik"

        fun read(file: File): DuplicateStamp? = try {
            if (android) {
                // Ordo's lstat also provides nanoseconds on API 24 and 25.
                val s = Syscall.lstat(file.path.toByteString())
                if (!OsConstants.S_ISREG(s.st_mode)) null else DuplicateStamp(
                    s.st_dev to s.st_ino, s.st_size,
                    s.st_mtim.tv_sec * 1_000_000_000L + s.st_mtim.tv_nsec,
                    s.st_ctim.tv_sec * 1_000_000_000L + s.st_ctim.tv_nsec
                )
            } else {
                val a = Files.readAttributes(file.toPath(), "unix:dev,ino,size,lastModifiedTime,ctime,isRegularFile",
                    LinkOption.NOFOLLOW_LINKS)
                if (a["isRegularFile"] != true) null else DuplicateStamp(
                    (a["dev"] as Long) to (a["ino"] as Long), a["size"] as Long,
                    (a["lastModifiedTime"] as FileTime).to(TimeUnit.NANOSECONDS),
                    (a["ctime"] as FileTime).to(TimeUnit.NANOSECONDS)
                )
            }
        } catch (_: SyscallException) {
            null
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }

        // LocalLinuxFileStore resolves the longest matching mount from the kernel mount table.
        // vfat/exfat do not supply a trustworthy Unix ctime. A removable card may also appear
        // as fuse, hiding its real type. Never infer the type from a volume name or a timestamp.
        internal fun fileSystemType(file: File): String =
            if (android) Paths.get(file.path).getFileStore().type() else Files.getFileStore(file.toPath()).type()

        private fun emulatedType(type: String) = type == "fuse" || type == "sdcardfs"

        // A coarse ctime or a failed mount lookup alone does not justify ignoring a different inode.
        fun mayRecycleInode(file: File): Boolean = try {
            val type = fileSystemType(file)
            type == "vfat" || type == "exfat" || type == "msdos" ||
                android && emulatedType(type) && Environment.isExternalStorageRemovable(file)
        } catch (_: IOException) {
            false
        } catch (_: RuntimeException) {
            false
        }

        fun reliable(file: File): Boolean = try {
            val type = fileSystemType(file)
            reliableType(type) || android && emulatedType(type) &&
                Environment.isExternalStorageEmulated(file) && !Environment.isExternalStorageRemovable(file) &&
                // Some FUSE implementations expose only whole seconds, even on internal flash.
                read(file)?.changed?.let { it % 1_000_000_000L != 0L } == true
        } catch (_: IOException) {
            false
        } catch (_: RuntimeException) {
            false
        }

        internal fun reliableType(type: String) = when (type) {
            "ext4", "f2fs", "xfs", "btrfs", "tmpfs", "overlay" -> true
            else -> false
        }
    }
}

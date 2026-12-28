/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.testing

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.FileDescriptor
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.NotDirectoryException
import java.nio.file.Paths
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.ConcurrentHashMap
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.Resetter
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers.ClassParameter

// Os covers both Android 7's Posix and newer Android's Linux.
@Implements(Os::class)
class ShadowOpenFolder {
    companion object {
        private val directories = ConcurrentHashMap<FileDescriptor, FileChannel>()

        @JvmStatic
        @Implementation
        fun open(path: String, flags: Int, mode: Int): FileDescriptor {
            if (flags == OsConstants.O_RDONLY) {
                val directory = Paths.get(path)
                val channel = io("open") {
                    if (Files.readAttributes(directory, BasicFileAttributes::class.java).isDirectory) {
                        FileChannel.open(directory, StandardOpenOption.READ)
                    } else null
                }
                if (channel != null) return FileDescriptor().also { directories[it] = channel }
            }
            return directly {
                Shadow.directlyOn(
                    Os::class.java, "open", ClassParameter.from(String::class.java, path),
                    ClassParameter.from(Int::class.javaPrimitiveType!!, flags),
                    ClassParameter.from(Int::class.javaPrimitiveType!!, mode)
                )
            }
        }

        @JvmStatic
        @Implementation
        fun fsync(fd: FileDescriptor) {
            val channel = directories[fd]
            if (channel != null) {
                io("fsync") { channel.force(true) }
            } else directly {
                Shadow.directlyOn<Any?, Os>(Os::class.java, "fsync", ClassParameter.from(FileDescriptor::class.java, fd))
            }
        }

        @JvmStatic
        @Implementation
        fun close(fd: FileDescriptor) {
            val channel = directories.remove(fd)
            if (channel != null) {
                io("close") { channel.close() }
            } else directly {
                Shadow.directlyOn<Any?, Os>(Os::class.java, "close", ClassParameter.from(FileDescriptor::class.java, fd))
            }
        }

        private fun <T> io(function: String, action: () -> T): T = try {
            action()
        } catch (e: IOException) {
            val errno = when (e) {
                is NoSuchFileException -> OsConstants.ENOENT
                is NotDirectoryException -> OsConstants.ENOTDIR
                is AccessDeniedException -> OsConstants.EACCES
                else -> OsConstants.EIO
            }
            throw ErrnoException(function, errno, e)
        }

        private fun <T> directly(action: () -> T): T = try {
            action()
        } catch (e: RuntimeException) {
            throw (e.cause as? ErrnoException ?: e)
        }

        @JvmStatic
        @Resetter
        fun reset() {
            var failure: IOException? = null
            for (channel in directories.values) {
                try {
                    channel.close()
                } catch (e: IOException) {
                    if (failure == null) failure = e else failure.addSuppressed(e)
                }
            }
            directories.clear()
            failure?.let { throw it }
        }
    }
}

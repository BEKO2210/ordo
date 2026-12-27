/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.linux

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.FileTime
import java.util.IdentityHashMap
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.toByteString
import android.system.Int64Ref
import me.zhanghai.android.files.provider.linux.syscall.StructStat
import me.zhanghai.android.files.provider.linux.syscall.StructTimespec
import me.zhanghai.android.files.provider.linux.syscall.Syscall
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/** What a test sees and decides about the system calls; [reset] it before each test. */
object SyscallLog {
    /** "rename /a -> /b", in the order the code under test made them. */
    val calls = mutableListOf<String>()
    /** Runs before every call: throw a [SyscallException] to let it fail, or change files as another app would. */
    var before: (String) -> Unit = {}
    /** Files opened for writing get a descriptor whose content cannot be written to disk: sync() fails. */
    var unsyncable = false
    val xattrs = mutableMapOf<String, MutableMap<String, ByteArray>>()

    fun reset() {
        calls.clear()
        before = {}
        unsyncable = false
        xattrs.clear()
    }

    fun called(call: String) {
        calls += call
        before(call)
    }
}

/**
 * The system call library is native and does not load on the JVM. This puts java.nio in its place, on real files, so
 * the order and the error handling of the code above it run for real. A test turns it on with
 * `@Config(shadows = [ShadowSyscall::class, ShadowFolderSync::class], instrumentedPackages = [SYSCALL_PACKAGE])`.
 */
const val SYSCALL_PACKAGE = "me.zhanghai.android.files.provider.linux.syscall"

@Implements(Syscall::class, isInAndroidSdk = false)
class ShadowSyscall {
    private class OpenFile(val input: FileInputStream?, val output: FileOutputStream?)

    private fun path(path: ByteString): Path = Paths.get(path.toString())

    private fun <T> call(name: String, what: String, block: () -> T): T {
        SyscallLog.called("$name $what")
        return try {
            block()
        } catch (e: NoSuchFileException) {
            throw SyscallException(name, OsConstants.ENOENT, e)
        } catch (e: FileAlreadyExistsException) {
            throw SyscallException(name, OsConstants.EEXIST, e)
        } catch (e: DirectoryNotEmptyException) {
            throw SyscallException(name, OsConstants.ENOTEMPTY, e)
        }
    }

    private fun stat(path: Path, vararg options: LinkOption): StructStat {
        val a = Files.readAttributes(path, "unix:*", *options)
        fun time(name: String) = (a.getValue(name) as FileTime).toInstant().let { StructTimespec(it.epochSecond, it.nano.toLong()) }
        val size = a.getValue("size") as Long
        return StructStat(
            a.getValue("dev") as Long, a.getValue("ino") as Long, a.getValue("mode") as Int, (a.getValue("nlink") as Int).toLong(),
            a.getValue("uid") as Int, a.getValue("gid") as Int, a.getValue("rdev") as Long, size, 4096, (size + 511) / 512,
            time("lastAccessTime"), time("lastModifiedTime"), time("ctime")
        )
    }

    @Implementation
    fun stat(path: ByteString): StructStat = call("stat", "$path") { stat(path(path)) }

    @Implementation
    fun lstat(path: ByteString): StructStat = call("lstat", "$path") { stat(path(path), LinkOption.NOFOLLOW_LINKS) }

    @Implementation
    fun open(path: ByteString, flags: Int, mode: Int): FileDescriptor {
        val write = flags and OsConstants.O_WRONLY != 0
        val how = if (flags and OsConstants.O_EXCL != 0) "exclusively " else ""
        return call("open", "$how$path") {
            if (!write) {
                val input = FileInputStream(path(path).toFile())
                return@call input.fd.also { open[it] = OpenFile(input, null) }
            }
            // O_CREAT, with O_EXCL only when nothing is there
            if (flags and OsConstants.O_EXCL != 0) {
                Files.newByteChannel(path(path), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).close()
            }
            val output = FileOutputStream(path(path).toFile())
            val fd = if (SyscallLog.unsyncable) FileDescriptor() else output.fd
            fd.also { open[it] = OpenFile(null, output) }
        }
    }

    @Implementation
    fun sendfile(outFd: FileDescriptor, inFd: FileDescriptor, offset: Int64Ref?, count: Long): Long =
        call("sendfile", "") {
            val buffer = ByteArray(count.toInt())
            val read = open.getValue(inFd).input!!.read(buffer)
            if (read <= 0) 0 else read.toLong().also { open.getValue(outFd).output!!.write(buffer, 0, read) }
        }

    @Implementation
    fun close(fd: FileDescriptor) = call("close", "") {
        val file = open.remove(fd)!!
        file.input?.close()
        file.output?.close()
        Unit
    }

    @Implementation
    fun remove(path: ByteString) = call("remove", "$path") { Files.delete(path(path)) }

    @Implementation
    fun rename(oldPath: ByteString, newPath: ByteString) {
        call("rename", "$oldPath -> $newPath") {
            Files.move(path(oldPath), path(newPath), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    @Implementation
    fun mkdir(path: ByteString, mode: Int) {
        call("mkdir", "$path") { Files.createDirectory(path(path)) }
    }

    @Implementation
    fun readlink(path: ByteString): ByteString =
        call("readlink", "$path") { Files.readSymbolicLink(path(path)).toString().toByteString() }

    @Implementation
    fun symlink(target: ByteString, linkPath: ByteString) {
        call("symlink", "$linkPath") { Files.createSymbolicLink(path(linkPath), path(target)) }
    }

    // attributes: nothing a test here looks at, apart from the extended ones
    @Implementation
    fun lchown(path: ByteString, uid: Int, gid: Int) = Unit

    @Implementation
    fun chmod(path: ByteString, mode: Int) = Unit

    @Implementation
    fun lutimens(path: ByteString, times: Array<StructTimespec>) = Unit

    @Implementation
    fun llistxattr(path: ByteString): Array<ByteString> =
        SyscallLog.xattrs[path.toString()].orEmpty().keys.map { it.toByteString() }.toTypedArray()

    @Implementation
    fun lgetxattr(path: ByteString, name: ByteString): ByteArray =
        SyscallLog.xattrs[path.toString()]?.get(name.toString()) ?: throw SyscallException("lgetxattr", OsConstants.ENODATA)

    @Implementation
    fun lsetxattr(path: ByteString, name: ByteString, value: ByteArray, flags: Int) {
        SyscallLog.xattrs.getOrPut(path.toString()) { mutableMapOf() }[name.toString()] = value
    }

    // As on a card without SELinux.
    @Implementation
    fun getfilecon(path: ByteString): ByteString = throw SyscallException("getfilecon", OsConstants.ENODATA)

    @Implementation
    fun lgetfilecon(path: ByteString): ByteString = throw SyscallException("lgetfilecon", OsConstants.ENODATA)

    @Implementation
    fun strerror(errno: Int): String = "errno $errno"

    companion object {
        private val open = IdentityHashMap<FileDescriptor, OpenFile>()
    }
}

/** Opening a folder and writing its names to disk, which the JVM cannot do: "fsync /folder" in [SyscallLog]. */
@Implements(Os::class)
class ShadowFolderSync {
    companion object {
        private val folders = IdentityHashMap<FileDescriptor, String>()

        @JvmStatic
        @Implementation
        fun open(path: String, flags: Int, mode: Int): FileDescriptor = FileDescriptor().also { folders[it] = path }

        @JvmStatic
        @Implementation
        fun fsync(fd: FileDescriptor) {
            try {
                SyscallLog.called("fsync ${folders.getValue(fd)}")
            } catch (e: SyscallException) {
                throw ErrnoException("fsync", e.errno)
            }
        }

        @JvmStatic
        @Implementation
        fun close(fd: FileDescriptor) {
            folders.remove(fd)
        }
    }
}

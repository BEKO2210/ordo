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
import java.io.IOException
import java.io.SyncFailedException
import java.nio.file.AccessDeniedException
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.NotDirectoryException
import java.nio.file.NotLinkException
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.FileTime
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.toByteString
import android.system.Int64Ref
import me.zhanghai.android.files.provider.linux.syscall.StructDirent
import me.zhanghai.android.files.provider.linux.syscall.StructGroup
import me.zhanghai.android.files.provider.linux.syscall.StructPasswd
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
    var noReplaceSupported = true
    var fileContext: (ByteString) -> ByteString = { ByteString.EMPTY }
    val xattrs = mutableMapOf<String, MutableMap<String, ByteArray>>()
    /** Folders that are volumes of their own: a rename from one to another, or to the rest of the disk, is refused. */
    var volumes = listOf<String>()
    var inode: (Long) -> Long = { it }
    /** Folders by a path only the provider can open, as root can: java.io.File finds nothing there. */
    var onlyForTheProvider = mapOf<String, String>()

    fun volumeOf(path: String): Int = volumes.indexOfFirst { path == it || path.startsWith("$it/") }

    fun reset() {
        volumes = listOf()
        inode = { it }
        onlyForTheProvider = mapOf()
        calls.clear()
        before = {}
        unsyncable = false
        noReplaceSupported = true
        fileContext = { ByteString.EMPTY }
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

    private fun path(path: ByteString): Path {
        val name = nameOnDisk(path)
        val (from, to) = SyscallLog.onlyForTheProvider.entries.firstOrNull { name.startsWith(it.key) } ?: return Paths.get(name)
        return Paths.get(to + name.removePrefix(from))
    }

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
        } catch (e: NotDirectoryException) {
            throw SyscallException(name, OsConstants.ENOTDIR, e)
        } catch (e: NotLinkException) {
            throw SyscallException(name, OsConstants.EINVAL, e)
        } catch (e: AccessDeniedException) {
            throw SyscallException(name, OsConstants.EACCES, e)
        } catch (e: IOException) {
            throw SyscallException(name, OsConstants.EIO, e)
        }
    }

    // The names of the folders opendir() opened; what is there when it is opened, as readdir() mostly tells.
    @Implementation
    fun opendir(path: ByteString): Long = call("opendir", "$path") {
        val names = Files.newDirectoryStream(path(path)).use { files -> files.map { it.fileName.toString() } }
        nextFolder.incrementAndGet().also { folders[it] = names.iterator() }
    }

    @Implementation
    fun readdir(dir: Long): StructDirent? =
        folders.getValue(dir).takeIf { it.hasNext() }?.next()?.let { StructDirent(0, 0, 0, 0, nameOfDisk(it)) }

    @Implementation
    fun closedir(dir: Long) {
        folders.remove(dir)
    }

    @Implementation
    fun access(path: ByteString, mode: Int): Boolean = call("access", "$path") {
        val file = path(path)
        if (!Files.exists(file)) throw NoSuchFileException(file.toString())
        (mode and OsConstants.R_OK == 0 || Files.isReadable(file)) &&
            (mode and OsConstants.W_OK == 0 || Files.isWritable(file)) &&
            (mode and OsConstants.X_OK == 0 || Files.isExecutable(file))
    }

    private fun stat(path: Path, vararg options: LinkOption): StructStat {
        val a = Files.readAttributes(path, "unix:*", *options)
        fun time(name: String) = (a.getValue(name) as FileTime).toInstant().let { StructTimespec(it.epochSecond, it.nano.toLong()) }
        val size = a.getValue("size") as Long
        return StructStat(
            (a.getValue("dev") as Long) + SyscallLog.volumeOf(path.toString()) + 1,
            SyscallLog.inode(a.getValue("ino") as Long), a.getValue("mode") as Int, (a.getValue("nlink") as Int).toLong(),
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
            if (!write && Files.isDirectory(path(path))) return@call Os.open(path(path).toString(), flags, mode)
            if (!write) {
                val input = FileInputStream(path(path).toFile())
                return@call input.fd.also { open[it] = OpenFile(input, null) }
            }
            // O_CREAT, with O_EXCL only when nothing is there
            if (flags and OsConstants.O_EXCL != 0) {
                Files.newByteChannel(path(path), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).close()
            }
            val output = try {
                FileOutputStream(path(path).toFile())
            } catch (e: IOException) {
                // One call for the system: it makes the file and opens it, or neither.
                if (flags and OsConstants.O_EXCL != 0) path(path).toFile().delete()
                throw e
            }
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
            if (SyscallLog.volumeOf(oldPath.toString()) != SyscallLog.volumeOf(newPath.toString())) {
                throw SyscallException("rename", OsConstants.EXDEV)
            }
            Files.move(path(oldPath), path(newPath), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    @Implementation
    fun renameNoReplace(oldPath: ByteString, newPath: ByteString) {
        call("rename", "$oldPath -> $newPath") {
            if (!SyscallLog.noReplaceSupported) throw SyscallException("renameat2", OsConstants.ENOSYS)
            if (SyscallLog.volumeOf(oldPath.toString()) != SyscallLog.volumeOf(newPath.toString())) {
                throw SyscallException("renameat2", OsConstants.EXDEV)
            }
            Files.move(path(oldPath), path(newPath))
        }
    }

    @Implementation
    fun link(oldPath: ByteString, newPath: ByteString) {
        call("link", "$oldPath -> $newPath") {
            if (SyscallLog.volumeOf(oldPath.toString()) != SyscallLog.volumeOf(newPath.toString())) {
                throw SyscallException("link", OsConstants.EXDEV)
            }
            Files.createLink(path(newPath), path(oldPath))
        }
    }

    @Implementation
    fun realpath(value: ByteString): ByteString = call("realpath", "$value") {
        nameOfDisk(path(value).toRealPath().toString())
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

    @Implementation
    fun lchown(path: ByteString, uid: Int, gid: Int) = Unit

    @Implementation
    fun chmod(path: ByteString, mode: Int) = Unit

    @Implementation
    fun lutimens(path: ByteString, times: Array<StructTimespec>) = call("lutimens", "$path") {
        val modified = times[1]
        Files.getFileAttributeView(path(path), java.nio.file.attribute.BasicFileAttributeView::class.java,
            LinkOption.NOFOLLOW_LINKS).setTimes(
            FileTime.from(java.time.Instant.ofEpochSecond(modified.tv_sec, modified.tv_nsec)), null, null
        )
    }

    @Implementation
    fun utimens(path: ByteString, times: Array<StructTimespec>) = lutimens(path, times)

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

    // Nobody has a name here, and there is no SELinux.
    @Implementation
    fun getpwuid(uid: Int): StructPasswd? = null

    @Implementation
    fun getgrgid(gid: Int): StructGroup? = null

    @Implementation
    fun getfilecon(path: ByteString): ByteString = SyscallLog.fileContext(path)

    @Implementation
    fun lgetfilecon(path: ByteString): ByteString = SyscallLog.fileContext(path)

    @Implementation
    fun strerror(errno: Int): String = "errno $errno"

    companion object {
        private val open = IdentityHashMap<FileDescriptor, OpenFile>()
        private val folders = ConcurrentHashMap<Long, Iterator<String>>()
        private val nextFolder = AtomicLong()
    }
}

/**
 * Names on a real disk are bytes, and java.nio here only takes text: a byte that is no text lies on the disk as a character
 * of its own (U+F780 to U+F7FF). As on a phone, java.io.File does not find such a file by what toString() gives.
 */
fun nameOnDisk(name: ByteString): String = buildString {
    val bytes = ByteArray(name.length) { name[it] }
    var i = 0
    while (i < bytes.size) {
        val length = when (bytes[i].toInt() and 0xFF) { in 0..0x7F -> 1; in 0xC2..0xDF -> 2; in 0xE0..0xEF -> 3; else -> 4 }
        val encoded = bytes.copyOfRange(i, minOf(i + length, bytes.size))
        val text = encoded.decodeToString()
        // A literal U+FFFD (EF BF BD) must be a different file from a malformed byte.
        if ('\uFFFD' in text && !text.toByteArray().contentEquals(encoded)) {
            append('\uF700' + (bytes[i++].toInt() and 0xFF))
        } else {
            append(text)
            i += length
        }
    }
}

fun nameOfDisk(name: String): ByteString =
    name.split(Regex("(?<=[\uF780-\uF7FF])|(?=[\uF780-\uF7FF])")).fold(ByteArray(0)) { bytes, text ->
        bytes + if (text.isNotEmpty() && text[0] in '\uF780'..'\uF7FF') byteArrayOf((text[0] - '\uF700').toByte()) else text.toByteArray()
    }.toByteString()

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
                val folder = folders[fd]
                // Not a folder: the JVM says for a pipe what a phone does, but not the errno.
                if (folder == null) {
                    try {
                        fd.sync()
                    } catch (e: SyncFailedException) {
                        throw SyscallException("fsync", OsConstants.EINVAL, e)
                    }
                    return
                }
                SyscallLog.called("fsync $folder")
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

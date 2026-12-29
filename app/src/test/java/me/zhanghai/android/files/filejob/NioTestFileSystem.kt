/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import java8.nio.channels.SeekableByteChannel
import java8.nio.file.AccessDeniedException
import java8.nio.file.AccessMode
import java8.nio.file.AtomicMoveNotSupportedException
import java8.nio.file.CopyOption
import java8.nio.file.DirectoryNotEmptyException
import java8.nio.file.DirectoryStream
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.FileStore
import java8.nio.file.FileSystem
import java8.nio.file.FileSystemException
import java8.nio.file.LinkOption
import java8.nio.file.NoSuchFileException
import java8.nio.file.NotDirectoryException
import java8.nio.file.OpenOption
import java8.nio.file.Path
import java8.nio.file.StandardCopyOption
import java8.nio.file.StandardOpenOption
import java8.nio.file.WatchEvent
import java8.nio.file.WatchService
import java8.nio.file.attribute.BasicFileAttributes
import java8.nio.file.attribute.FileAttribute
import java8.nio.file.attribute.FileAttributeView
import java8.nio.file.attribute.FileTime
import java8.nio.file.attribute.UserPrincipalLookupService
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.ByteStringListPath
import me.zhanghai.android.files.provider.common.ByteStringPath
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.PosixFileAttributeView
import me.zhanghai.android.files.provider.common.PosixFileAttributes
import me.zhanghai.android.files.provider.common.PosixFileModeBit
import me.zhanghai.android.files.provider.common.PosixGroup
import me.zhanghai.android.files.provider.common.PosixUser
import me.zhanghai.android.files.provider.common.toByteString
import java.nio.file.Files as NioFiles
import java.nio.file.Paths as NioPaths

/**
 * A real folder on disk as a file system the jobs can work on: the Linux provider needs Android's native syscalls,
 * this one maps every call to java.nio. Copy goes through [ForeignCopyMove], the provider-neutral copy the app uses
 * between file systems; move renames like the Linux provider (no replace without REPLACE_EXISTING). Two instances
 * are two volumes: a move between them is a copy plus delete, as from internal storage to an SD card.
 */
internal class NioTestFileSystem : FileSystem() {
    private val provider = Provider()

    /** Called before a file is opened for reading, e.g. to cancel the job or delete a file mid-copy. */
    @Volatile
    var beforeRead: (Path) -> Unit = {}

    @Volatile
    var afterOpenRead: (Path) -> Unit = {}

    /** Called before a channel read, e.g. to hold a media loader while testing its UI. */
    @Volatile
    var beforeChannelRead: (Path) -> Unit = {}

    @Volatile
    var afterChannelWrite: (Path) -> Unit = {}

    /** Called before a folder is listed, e.g. to make it unreadable. */
    @Volatile
    var beforeList: (Path) -> Unit = {}

    /** Deletes a folder with its content, as SAF and WebDAV do. */
    @Volatile
    var recursiveDelete = false

    /** Called after a file was deleted, e.g. to lose the server's answer. */
    @Volatile
    var afterDelete: (Path) -> Unit = {}

    /** Called before a file is moved; throws for one that must fail. */
    @Volatile
    var beforeMove: (Path, Path) -> Unit = { _, _ -> }

    /** Called with the target after a file was moved, e.g. to put something beside it. */
    @Volatile
    var afterMove: (Path) -> Unit = {}

    @Volatile
    var beforeCreate: (Path) -> Unit = {}

    @Volatile
    var beforeReadAttributes: (Path) -> Unit = {}

    @Volatile
    var wrapAttributes: (BasicFileAttributes) -> BasicFileAttributes = { it }

    /** Called before a file's times are set; throws where that must fail. */
    @Volatile
    var beforeSetTimes: (Path) -> Unit = {}

    /** Called before a delete; throws for one that must fail. */
    @Volatile
    var beforeDelete: (Path) -> Unit = {}

    /** Whether links can be made; FAT and cloud apps know none. */
    @Volatile
    var knowsLinks = true

    /** Files are written through a pipe, as cloud apps hand them out: it takes everything, but nobody can sync it. */
    @Volatile
    var writesThroughPipes = false

    /** Wraps every stream opened for reading, e.g. to end it early. */
    @Volatile
    var wrapInput: (InputStream) -> InputStream = { it }

    /** Wraps every stream opened for writing, e.g. to fail mid-write like a dropped network connection. */
    @Volatile
    var wrapOutput: (Path, OutputStream) -> OutputStream = { _, stream -> stream }

    fun path(file: File): Path = getPath(file.absolutePath)

    override fun provider(): FileSystemProvider = provider
    override fun close() = Unit
    override fun isOpen(): Boolean = true
    override fun isReadOnly(): Boolean = false
    override fun getSeparator(): String = "/"
    override fun getRootDirectories(): Iterable<Path> = listOf(getPath("/"))
    override fun getFileStores(): Iterable<FileStore> = emptyList()
    override fun supportedFileAttributeViews(): Set<String> = setOf("basic")
    override fun getPath(first: String, vararg more: String): Path =
        NioTestPath(this, (listOf(first) + more).joinToString("/").toByteString())
    override fun getPathMatcher(syntaxAndPattern: String) = throw UnsupportedOperationException()
    override fun getUserPrincipalLookupService(): UserPrincipalLookupService = throw UnsupportedOperationException()
    override fun newWatchService(): WatchService = throw UnsupportedOperationException()

    private inner class Provider : FileSystemProvider() {
        override fun getScheme(): String = "nio-test"
        override fun newFileSystem(uri: URI, env: Map<String, *>): FileSystem = this@NioTestFileSystem
        override fun getFileSystem(uri: URI): FileSystem = this@NioTestFileSystem
        override fun getPath(uri: URI): Path = this@NioTestFileSystem.getPath(uri.path)

        // java.io streams, not channels: a channel closes itself when the thread is interrupted, the app's
        // native reads do not, and a cancel must reach the job as an InterruptedIOException.
        override fun newInputStream(path: Path, vararg options: OpenOption): InputStream {
            beforeRead(path)
            io { NioFiles.newInputStream(path.nio, *options.nio()).close() }
            val input = FileInputStream(path.toString())
            try {
                afterOpenRead(path)
                return wrapInput(input)
            } catch (e: Throwable) {
                input.close()
                throw e
            }
        }

        // shortcut: opening without TRUNCATE_EXISTING still truncates; no job writes into the middle of a file.
        override fun newOutputStream(path: Path, vararg options: OpenOption): OutputStream {
            if (StandardOpenOption.CREATE_NEW in options) beforeCreate(path)
            io { NioFiles.newOutputStream(path.nio, *options.nio()).close() }
            val stream = try {
                if (writesThroughPipes) PipeTo(File(path.toString()))
                else FileOutputStream(path.toString(), StandardOpenOption.APPEND in options)
            } catch (e: IOException) {
                // For a real file system this is one call with the one above.
                if (StandardOpenOption.CREATE_NEW in options) NioFiles.delete(path.nio)
                throw e
            }
            return wrapOutput(path, stream)
        }

        override fun newByteChannel(
            file: Path,
            options: Set<OpenOption>,
            vararg attributes: FileAttribute<*>
        ): SeekableByteChannel {
            if (StandardOpenOption.CREATE_NEW in options) beforeCreate(file)
            val reading = StandardOpenOption.WRITE !in options && StandardOpenOption.APPEND !in options
            if (reading) beforeRead(file)
            val channel = io { java.nio.channels.FileChannel.open(file.nio, options.toTypedArray().nio().toSet()) }
            try {
                if (reading) afterOpenRead(file)
            } catch (e: Throwable) {
                channel.close()
                throw e
            }
            return object : SeekableByteChannel {
                override fun read(destination: ByteBuffer): Int {
                    beforeChannelRead(file)
                    return channel.read(destination)
                }
                override fun write(source: ByteBuffer): Int = channel.write(source).also { afterChannelWrite(file) }
                override fun position(): Long = channel.position()
                override fun position(newPosition: Long): SeekableByteChannel = apply { channel.position(newPosition) }
                override fun size(): Long = channel.size()
                override fun truncate(size: Long): SeekableByteChannel = apply { channel.truncate(size) }
                override fun isOpen(): Boolean = channel.isOpen
                override fun close() = channel.close()
            }
        }

        override fun newDirectoryStream(
            directory: Path,
            filter: DirectoryStream.Filter<in Path>
        ): DirectoryStream<Path> {
            beforeList(directory)
            val names = io { NioFiles.newDirectoryStream(directory.nio).use { stream -> stream.map { it.fileName.toString() } } }
            val children = names.map { directory.resolve(it) }.filter { filter.accept(it) }
            return object : DirectoryStream<Path> {
                override fun iterator(): MutableIterator<Path> = children.toMutableList().iterator()
                override fun close() = Unit
            }
        }

        override fun createDirectory(directory: Path, vararg attributes: FileAttribute<*>) {
            io { NioFiles.createDirectory(directory.nio) }
        }

        override fun createSymbolicLink(link: Path, target: Path, vararg attributes: FileAttribute<*>) {
            if (!knowsLinks && NioFiles.notExists(link.nio)) throw FileSystemException(link.toString(), null, "No links")
            io { NioFiles.createSymbolicLink(link.nio, NioPaths.get(target.toString())) }
        }

        override fun readSymbolicLink(link: Path): Path =
            ByteStringPath(io { NioFiles.readSymbolicLink(link.nio) }.toString().toByteString())

        override fun delete(path: Path) {
            beforeDelete(path)
            if (recursiveDelete) File(path.toString()).deleteRecursively() else io { NioFiles.delete(path.nio) }
            afterDelete(path)
        }

        override fun copy(source: Path, target: Path, vararg options: CopyOption) {
            ForeignCopyMove.copy(source, target, *options)
        }

        override fun move(source: Path, target: Path, vararg options: CopyOption) {
            if (NioFiles.exists(target.nio, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                // Same file under another name (a case-only rename on a case-insensitive volume): rename.
                val sameFile = NioFiles.isSameFile(source.nio, target.nio)
                if (!sameFile && StandardCopyOption.REPLACE_EXISTING !in options) {
                    throw FileAlreadyExistsException(source.toString(), target.toString(), null)
                }
            }
            beforeMove(source, target)
            val nioOptions = options.mapNotNull {
                when (it) {
                    StandardCopyOption.ATOMIC_MOVE -> java.nio.file.StandardCopyOption.ATOMIC_MOVE
                    StandardCopyOption.REPLACE_EXISTING -> java.nio.file.StandardCopyOption.REPLACE_EXISTING
                    else -> null
                }
            }.toTypedArray()
            io { NioFiles.move(source.nio, target.nio, *nioOptions) }
            afterMove(target)
        }

        override fun isSameFile(path: Path, path2: Path): Boolean = io { NioFiles.isSameFile(path.nio, path2.nio) }
        override fun isHidden(path: Path): Boolean = path.fileName?.toString()?.startsWith(".") == true
        override fun getFileStore(path: Path): FileStore = throw UnsupportedOperationException()

        override fun checkAccess(path: Path, vararg modes: AccessMode) {
            readAttributes(path, BasicFileAttributes::class.java)
            val file = path.nio
            for (mode in modes) {
                val allowed = when (mode) {
                    AccessMode.READ -> NioFiles.isReadable(file)
                    AccessMode.WRITE -> NioFiles.isWritable(file)
                    AccessMode.EXECUTE -> NioFiles.isExecutable(file)
                }
                if (!allowed) throw AccessDeniedException(path.toString())
            }
        }

        @Suppress("UNCHECKED_CAST")
        override fun <V : FileAttributeView> getFileAttributeView(
            path: Path,
            type: Class<V>,
            vararg options: LinkOption
        ): V? = View(path, options).takeIf { type.isInstance(it) } as V?

        /** Times, mode, owner and group as java.nio sets them; there is no SELinux on the JVM. */
        private inner class View(private val path: Path, private val options: Array<out LinkOption>) :
            PosixFileAttributeView {
            override fun name(): String = "posix"
            override fun readAttributes(): PosixFileAttributes = throw UnsupportedOperationException()

            override fun setTimes(lastModifiedTime: FileTime?, lastAccessTime: FileTime?, createTime: FileTime?) {
                beforeSetTimes(path)
                io {
                    NioFiles.getFileAttributeView(
                        path.nio, java.nio.file.attribute.BasicFileAttributeView::class.java, *options.nio()
                    ).setTimes(lastModifiedTime.nio(), lastAccessTime.nio(), createTime.nio())
                }
            }

            override fun setOwner(owner: PosixUser) {
                io { NioFiles.setAttribute(path.nio, "unix:uid", owner.id, *options.nio()) }
            }

            override fun setGroup(group: PosixGroup) {
                io { NioFiles.setAttribute(path.nio, "unix:gid", group.id, *options.nio()) }
            }

            override fun setMode(mode: Set<PosixFileModeBit>) {
                val names = java.nio.file.attribute.PosixFilePermission.values().map { it.name }
                io {
                    NioFiles.setPosixFilePermissions(
                        path.nio,
                        mode.filter { it.name in names }
                            .map { java.nio.file.attribute.PosixFilePermission.valueOf(it.name) }.toSet()
                    )
                }
            }

            override fun setSeLinuxContext(context: ByteString) =
                throw FileSystemException(path.toString(), null, "No SELinux")

            override fun restoreSeLinuxContext() = throw FileSystemException(path.toString(), null, "No SELinux")
        }

        override fun <A : BasicFileAttributes> readAttributes(
            path: Path,
            type: Class<A>,
            vararg options: LinkOption
        ): A {
            if (type != BasicFileAttributes::class.java) throw UnsupportedOperationException(type.name)
            beforeReadAttributes(path)
            val attributes = io {
                NioFiles.readAttributes(
                    path.nio, java.nio.file.attribute.BasicFileAttributes::class.java, *options.nio()
                )
            }
            @Suppress("UNCHECKED_CAST")
            return wrapAttributes(Attributes(attributes)) as A
        }

        override fun readAttributes(path: Path, attributes: String, vararg options: LinkOption): Map<String, Any> =
            throw UnsupportedOperationException()
        override fun setAttribute(path: Path, attribute: String, value: Any, vararg options: LinkOption) =
            throw UnsupportedOperationException()
    }

    private class Attributes(private val attributes: java.nio.file.attribute.BasicFileAttributes) :
        BasicFileAttributes {
        override fun lastModifiedTime(): FileTime = FileTime.fromMillis(attributes.lastModifiedTime().toMillis())
        override fun lastAccessTime(): FileTime = FileTime.fromMillis(attributes.lastAccessTime().toMillis())
        override fun creationTime(): FileTime = FileTime.fromMillis(attributes.creationTime().toMillis())
        override fun isRegularFile(): Boolean = attributes.isRegularFile
        override fun isDirectory(): Boolean = attributes.isDirectory
        override fun isSymbolicLink(): Boolean = attributes.isSymbolicLink
        override fun isOther(): Boolean = attributes.isOther
        override fun size(): Long = attributes.size()
        override fun fileKey(): Any? = attributes.fileKey()
    }
}

private val Path.nio: java.nio.file.Path
    get() = NioPaths.get(toString())

private fun FileTime?.nio(): java.nio.file.attribute.FileTime? =
    this?.let { java.nio.file.attribute.FileTime.fromMillis(it.toMillis()) }

private fun Array<out OpenOption>.nio(): Array<java.nio.file.OpenOption> = map {
    when (it) {
        LinkOption.NOFOLLOW_LINKS -> java.nio.file.LinkOption.NOFOLLOW_LINKS
        is StandardOpenOption -> java.nio.file.StandardOpenOption.valueOf(it.name)
        else -> throw UnsupportedOperationException(it.toString())
    }
}.toTypedArray()

@JvmName("nioLinkOptions")
private fun Array<out LinkOption>.nio(): Array<java.nio.file.LinkOption> =
    map { java.nio.file.LinkOption.NOFOLLOW_LINKS }.toTypedArray()

/** The java.nio exception as the java8.nio one the app catches. */
private inline fun <T> io(block: () -> T): T =
    try {
        block()
    } catch (e: java.nio.file.FileSystemException) {
        throw when (e) {
            is java.nio.file.NoSuchFileException -> NoSuchFileException(e.file, e.otherFile, e.reason)
            is java.nio.file.FileAlreadyExistsException -> FileAlreadyExistsException(e.file, e.otherFile, e.reason)
            is java.nio.file.DirectoryNotEmptyException -> DirectoryNotEmptyException(e.file)
            is java.nio.file.AccessDeniedException -> AccessDeniedException(e.file, e.otherFile, e.reason)
            is java.nio.file.AtomicMoveNotSupportedException ->
                AtomicMoveNotSupportedException(e.file, e.otherFile, e.reason)
            is java.nio.file.NotDirectoryException -> NotDirectoryException(e.file)
            else -> FileSystemException(e.file, e.otherFile, e.reason)
        }.apply { initCause(e) }
    }

internal class NioTestPath : ByteStringListPath<NioTestPath> {
    private val fileSystem: NioTestFileSystem

    constructor(fileSystem: NioTestFileSystem, path: ByteString) : super('/'.code.toByte(), path) {
        this.fileSystem = fileSystem
    }

    private constructor(fileSystem: NioTestFileSystem, absolute: Boolean, segments: List<ByteString>) :
        super('/'.code.toByte(), absolute, segments) {
        this.fileSystem = fileSystem
    }

    override fun isPathAbsolute(path: ByteString): Boolean = path.isNotEmpty() && path[0] == '/'.code.toByte()
    override fun createPath(path: ByteString) = NioTestPath(fileSystem, path)
    override fun createPath(absolute: Boolean, segments: List<ByteString>) =
        NioTestPath(fileSystem, absolute, segments)
    override val defaultDirectory: NioTestPath
        get() = NioTestPath(fileSystem, File("").absolutePath.toByteString())
    override fun getFileSystem(): FileSystem = fileSystem
    override fun getRoot(): NioTestPath? = if (isAbsolute) NioTestPath(fileSystem, "/".toByteString()) else null
    override fun toRealPath(vararg options: LinkOption): NioTestPath =
        NioTestPath(fileSystem, File(toString()).canonicalPath.toByteString())
    override fun toFile(): File = File(toString())
    override fun register(
        watcher: WatchService,
        events: Array<WatchEvent.Kind<*>>,
        vararg modifiers: WatchEvent.Modifier
    ) = throw UnsupportedOperationException()
}

/** A real pipe of the system whose other end writes to [file], as another app does. */
private class PipeTo private constructor(private val pipe: File, file: File) : FileOutputStream(openBothEnds(pipe, file)) {
    constructor(file: File) : this(newPipe(), file)

    private val reader = readers.remove(pipe)!!

    override fun close() {
        super.close()
        reader.join()
        pipe.delete()
    }

    companion object {
        private val readers = ConcurrentHashMap<File, Thread>()

        private fun newPipe(): File {
            val pipe = File(System.getProperty("java.io.tmpdir"), "pipe-${UUID.randomUUID()}")
            check(ProcessBuilder(listOf("/usr/bin/mkfifo", pipe.path)).start().waitFor() == 0) { "No pipe" }
            return pipe
        }

        // Opening one end waits for the other.
        private fun openBothEnds(pipe: File, file: File): File {
            readers[pipe] = thread { FileInputStream(pipe).use { input -> file.outputStream().use { input.copyTo(it) } } }
            return pipe
        }
    }
}

/** Lets [limit] bytes through, then fails like a server that went away, a volume that filled up or a pulled card. */
internal class FailingAfter(
    out: OutputStream, private var limit: Int, private val message: String = "connection lost"
) : FilterOutputStream(out) {
    override fun write(b: Int) {
        if (limit-- <= 0) throw IOException(message)
        out.write(b)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        for (i in off until off + len) write(b[i].toInt())
    }
}

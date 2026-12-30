/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.document

import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.core.net.toUri
import java.io.InterruptedIOException
import java8.nio.channels.FileChannel
import java8.nio.channels.SeekableByteChannel
import java8.nio.file.AccessDeniedException
import java8.nio.file.AccessMode
import java8.nio.file.CopyOption
import java8.nio.file.DirectoryNotEmptyException
import java8.nio.file.DirectoryStream
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.FileStore
import java8.nio.file.FileSystem
import java8.nio.file.FileSystemAlreadyExistsException
import java8.nio.file.FileSystemNotFoundException
import java8.nio.file.LinkOption
import java8.nio.file.OpenOption
import java8.nio.file.Path
import java8.nio.file.ProviderMismatchException
import java8.nio.file.StandardOpenOption
import java8.nio.file.attribute.BasicFileAttributes
import java8.nio.file.attribute.FileAttribute
import java8.nio.file.attribute.FileAttributeView
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.provider.common.giveNameBack
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.common.toJournalString
import me.zhanghai.android.files.provider.common.replaceJournal
import me.zhanghai.android.files.provider.common.PartFileJournal
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.linux.media.MediaScanner
import me.zhanghai.android.files.storage.VolumeAccess
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.provider.common.ByteStringPath
import me.zhanghai.android.files.provider.common.PathListDirectoryStream
import me.zhanghai.android.files.provider.common.PathObservable
import me.zhanghai.android.files.provider.common.PathObservableProvider
import me.zhanghai.android.files.provider.common.Searchable
import me.zhanghai.android.files.provider.common.WalkFileTreeSearchable
import me.zhanghai.android.files.provider.common.decodedPathByteString
import me.zhanghai.android.files.provider.common.decodedQueryByteString
import me.zhanghai.android.files.provider.common.open
import me.zhanghai.android.files.provider.common.toAccessModes
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.provider.common.toCopyOptions
import me.zhanghai.android.files.provider.common.toOpenOptions
import me.zhanghai.android.files.provider.content.resolver.Resolver
import me.zhanghai.android.files.provider.content.resolver.ResolverException
import me.zhanghai.android.files.provider.document.resolver.DocumentResolver
import me.zhanghai.android.files.util.hasBits
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.URI

object DocumentFileSystemProvider : FileSystemProvider(), PathObservableProvider, Searchable {
    private const val SCHEME = "document"

    private val HIDDEN_FILE_NAME_PREFIX = ".".toByteString()

    private val fileSystems = mutableMapOf<Uri, DocumentFileSystem>()

    private val lock = Any()

    override fun getScheme(): String = SCHEME

    override fun newFileSystem(uri: URI, env: Map<String, *>): FileSystem {
        uri.requireSameScheme()
        val treeUri = uri.treeUri
        synchronized(lock) {
            if (fileSystems[treeUri] != null) {
                throw FileSystemAlreadyExistsException(treeUri.toString())
            }
            return newFileSystemLocked(treeUri)
        }
    }

    internal fun getOrNewFileSystem(treeUri: Uri): DocumentFileSystem =
        synchronized(lock) { fileSystems[treeUri] ?: newFileSystemLocked(treeUri) }

    private fun newFileSystemLocked(treeUri: Uri): DocumentFileSystem {
        val fileSystem = DocumentFileSystem(this, treeUri)
        fileSystems[treeUri] = fileSystem
        return fileSystem
    }

    override fun getFileSystem(uri: URI): FileSystem {
        uri.requireSameScheme()
        val treeUri = uri.treeUri
        return synchronized(lock) { fileSystems[treeUri] }
            ?: throw FileSystemNotFoundException(treeUri.toString())
    }

    internal fun removeFileSystem(fileSystem: DocumentFileSystem) {
        val treeUri = fileSystem.treeUri
        synchronized(lock) { fileSystems.remove(treeUri) }
    }

    override fun getPath(uri: URI): Path {
        uri.requireSameScheme()
        val treeUri = uri.treeUri
        val path = uri.decodedQueryByteString
            ?: throw IllegalArgumentException("URI must have a query")
        return getOrNewFileSystem(treeUri).getPath(path)
    }

    private fun URI.requireSameScheme() {
        val scheme = scheme
        require(scheme == SCHEME) { "URI scheme $scheme must be $SCHEME" }
    }

    private val URI.treeUri: Uri
        get() {
            val path = decodedPathByteString
                ?: throw IllegalArgumentException("URI must have a path")
            // Drop the first character which is always a slash.
            return path.toString().drop(1).toUri()
        }

    @Throws(IOException::class)
    override fun newInputStream(file: Path, vararg options: OpenOption): InputStream {
        file as? DocumentPath ?: throw ProviderMismatchException(file.toString())
        val optionsSet = mutableSetOf(*options)
        val create = optionsSet.remove(StandardOpenOption.CREATE)
        val createNew = optionsSet.remove(StandardOpenOption.CREATE_NEW)
        val openOptions = optionsSet.toOpenOptions()
        if (openOptions.write) {
            throw UnsupportedOperationException(StandardOpenOption.WRITE.toString())
        }
        if (openOptions.append) {
            throw UnsupportedOperationException(StandardOpenOption.APPEND.toString())
        }
        val mode = openOptions.toDocumentMode()
        if (create || createNew) {
            val exists = exists(file)
            if (createNew && exists) {
                throw FileAlreadyExistsException(file.toString())
            }
            if (!exists) {
                val uri = try {
                    // TODO: Allow passing in a mime type?
                    DocumentResolver.create(file, MimeType.GENERIC.value)
                } catch (e: ResolverException) {
                    throw e.toFileSystemException(file.toString())
                }
                return try {
                    Resolver.openInputStream(uri, mode)
                } catch (e: ResolverException) {
                    throw e.toFileSystemException(uri.toString())
                }
            }
        }
        return try {
            DocumentResolver.openInputStream(file, mode)
        } catch (e: ResolverException) {
            throw e.toFileSystemException(file.toString())
        }
    }

    @Throws(IOException::class)
    override fun newOutputStream(file: Path, vararg options: OpenOption): OutputStream {
        file as? DocumentPath ?: throw ProviderMismatchException(file.toString())
        val optionsSet = mutableSetOf(*options)
        if (optionsSet.isEmpty()) {
            optionsSet += StandardOpenOption.CREATE
            optionsSet += StandardOpenOption.TRUNCATE_EXISTING
        }
        optionsSet += StandardOpenOption.WRITE
        val create = optionsSet.remove(StandardOpenOption.CREATE)
        val createNew = optionsSet.remove(StandardOpenOption.CREATE_NEW)
        val openOptions = optionsSet.toOpenOptions()
        val mode = openOptions.toDocumentMode()
        if (create || createNew) {
            val exists = exists(file)
            if (createNew && exists) {
                throw FileAlreadyExistsException(file.toString())
            }
            if (!exists) {
                val uri = try {
                    // TODO: Allow passing in a mime type?
                    DocumentResolver.create(file, MimeType.GENERIC.value)
                } catch (e: ResolverException) {
                    throw e.toFileSystemException(file.toString())
                }
                return try {
                    Resolver.openOutputStream(uri, mode)
                } catch (e: ResolverException) {
                    throw e.toFileSystemException(uri.toString())
                }
            }
        }
        return try {
            DocumentResolver.openOutputStream(file, mode)
        } catch (e: ResolverException) {
            throw e.toFileSystemException(file.toString())
        }
    }

    @Throws(IOException::class)
    override fun newFileChannel(
        file: Path,
        options: Set<OpenOption>,
        vararg attributes: FileAttribute<*>
    ): FileChannel {
        file as? DocumentPath ?: throw ProviderMismatchException(file.toString())
        val options = options.toMutableSet()
        val hasCreate = options.remove(StandardOpenOption.CREATE)
        val hasCreateNew = options.remove(StandardOpenOption.CREATE_NEW)
        val openOptions = options.toOpenOptions()
        val mode = openOptions.toDocumentMode()
        if (attributes.isNotEmpty()) {
            throw UnsupportedOperationException(attributes.contentToString())
        }
        var pfd: ParcelFileDescriptor? = null
        if (hasCreate || hasCreateNew) {
            val exists = exists(file)
            if (hasCreateNew && exists) {
                throw FileAlreadyExistsException(file.toString())
            }
            if (!exists) {
                val uri = try {
                    // TODO: Allow passing in a mime type?
                    DocumentResolver.create(file, MimeType.GENERIC.value)
                } catch (e: ResolverException) {
                    throw e.toFileSystemException(file.toString())
                }
                pfd = try {
                    Resolver.openParcelFileDescriptor(uri, mode)
                } catch (e: ResolverException) {
                    throw e.toFileSystemException(uri.toString())
                }
            }
        }
        if (pfd == null) {
            pfd = try {
                DocumentResolver.openParcelFileDescriptor(file, mode)
            } catch (e: ResolverException) {
                throw e.toFileSystemException(file.toString())
            }
        }
        // TODO: kotlinc: Type mismatch: inferred type is ParcelFileDescriptor? but
        //  ParcelFileDescriptor was expected
        //return FileChannel::class.open(pfd, mode)
        return FileChannel::class.open(pfd!!, mode)
    }

    @Throws(IOException::class)
    override fun newByteChannel(
        file: Path,
        options: Set<OpenOption>,
        vararg attributes: FileAttribute<*>
    ): SeekableByteChannel {
        file as? DocumentPath ?: throw ProviderMismatchException(file.toString())
        return newFileChannel(file, options, *attributes)
    }

    @Throws(IOException::class)
    override fun newDirectoryStream(
        directory: Path,
        filter: DirectoryStream.Filter<in Path>
    ): DirectoryStream<Path> {
        directory as? DocumentPath ?: throw ProviderMismatchException(directory.toString())
        val children = try {
            @Suppress("UNCHECKED_CAST")
            DocumentResolver.queryChildren(directory) as List<Path>
        } catch (e: ResolverException) {
            throw e.toFileSystemException(directory.toString())
        }
        // TODO: Handle DocumentsContract.EXTRA_LOADING, EXTRA_INFO and EXTRA_ERROR.
        return PathListDirectoryStream(children, filter)
    }

    @Throws(IOException::class)
    override fun createDirectory(directory: Path, vararg attributes: FileAttribute<*>) {
        directory as? DocumentPath ?: throw ProviderMismatchException(directory.toString())
        if (attributes.isNotEmpty()) {
            throw UnsupportedOperationException(attributes.contentToString())
        }
        try {
            DocumentResolver.create(directory, MimeType.DIRECTORY.value)
        } catch (e: ResolverException) {
            throw e.toFileSystemException(directory.toString())
        }
    }

    override fun createSymbolicLink(link: Path, target: Path, vararg attributes: FileAttribute<*>) {
        link as? DocumentPath ?: throw ProviderMismatchException(link.toString())
        when (target) {
            is DocumentPath, is ByteStringPath -> {}
            else -> throw ProviderMismatchException(target.toString())
        }
        throw UnsupportedOperationException()
    }

    override fun createLink(link: Path, existing: Path) {
        link as? DocumentPath ?: throw ProviderMismatchException(link.toString())
        existing as? DocumentPath ?: throw ProviderMismatchException(existing.toString())
        throw UnsupportedOperationException()
    }

    @Throws(IOException::class)
    override fun delete(path: Path) {
        path as? DocumentPath ?: throw ProviderMismatchException(path.toString())
        try {
            if (DocumentResolver.getMimeType(path) == MimeType.DIRECTORY.value) deleteDirectory(path)
            else DocumentResolver.remove(path)
        } catch (e: ResolverException) {
            throw e.toFileSystemException(path.toString())
        }
        scanVolume(path, true)
    }

    /**
     * Deletes a folder only while it is empty, as every other provider does. The system deletes one with all it holds,
     * also what another app put there a moment ago: so the folder takes a name nobody else knows first, and goes only when
     * it is still empty then. The name is visible and recorded: after a kill the next start gives the old one back.
     */
    @Throws(IOException::class, ResolverException::class)
    internal fun deleteDirectory(path: Path) {
        path as DocumentPath
        if (DocumentResolver.queryChildren(path).isNotEmpty()) throw DirectoryNotEmptyException(path.toString())
        val aside = ForeignCopyMove.duplicateBackup(path) as DocumentPath
        val record = PartFileJournal.replaceRecord(path.toJournalString(), aside.toJournalString())
        replaceJournal?.recordRequired(record)
        try {
            DocumentResolver.rename(path, aside.displayName!!)
        } catch (e: ResolverException) {
            if (e.cause is UnsupportedOperationException && !DocumentResolver.isLocal(path)) {
                // shortcut: a cloud app without rename could else delete no folder at all; it keeps the check alone.
                replaceJournal?.forget(record)
                DocumentResolver.remove(path)
                return
            }
            // Whether it stepped aside may be unknown.
            putBack(aside, path, record, e)
            throw e
        }
        var failure: Exception = DirectoryNotEmptyException(path.toString())
        try {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            // shortcut: a file that another app puts in between this look and the delete goes with the folder. It needs
            // the folder open since before the rename; the system has no "delete only when empty".
            if (DocumentResolver.queryChildren(aside).isEmpty()) {
                DocumentResolver.remove(aside)
                replaceJournal?.forget(record)
                return
            }
        } catch (e: ResolverException) {
            failure = e
        } catch (e: InterruptedIOException) {
            failure = e
        }
        putBack(aside, path, record, failure)
        throw failure
    }

    /** Gives the folder [aside] its name back when it is there. What cannot be told now is left to the next start. */
    private fun putBack(aside: DocumentPath, path: DocumentPath, record: String, failure: Exception) {
        try {
            when (DocumentResolver.isThere(aside)) {
                null -> return replaceJournal?.release(record) ?: Unit
                true -> LinuxCopyMove.duringCleanup { giveNameBack(path, aside) }
                false -> {}
            }
            replaceJournal?.forget(record)
        } catch (e: IOException) {
            replaceJournal?.release(record)
            failure.addSuppressed(e)
        }
    }

    @Throws(IOException::class)
    private fun exists(file: DocumentPath): Boolean =
        try {
            DocumentResolver.exists(file)
        } catch (e: ResolverException) {
            throw e.toFileSystemException(file.toString())
        }

    override fun readSymbolicLink(link: Path): Path {
        link as? DocumentPath ?: throw ProviderMismatchException(link.toString())
        throw UnsupportedOperationException()
    }

    @Throws(IOException::class)
    override fun copy(source: Path, target: Path, vararg options: CopyOption) {
        source as? DocumentPath ?: throw ProviderMismatchException(source.toString())
        target as? DocumentPath ?: throw ProviderMismatchException(target.toString())
        val copyOptions = options.toCopyOptions()
        DocumentCopyMove.copy(source, target, copyOptions)
        scanVolume(target)
    }

    @Throws(IOException::class)
    override fun move(source: Path, target: Path, vararg options: CopyOption) {
        source as? DocumentPath ?: throw ProviderMismatchException(source.toString())
        target as? DocumentPath ?: throw ProviderMismatchException(target.toString())
        val copyOptions = options.toCopyOptions()
        DocumentCopyMove.move(source, target, copyOptions)
        scanVolume(source, true)
        scanVolume(target)
    }

    /** Android 7's own provider tells MediaStore only about written files, not about renamed and deleted ones. */
    private fun scanVolume(path: Path, isDeleted: Boolean = false) {
        val directPath = VolumeAccess.directPath(path)
        if (directPath !== path) MediaScanner.scan(directPath.toFile(), isDeleted)
    }

    override fun isSameFile(path: Path, path2: Path): Boolean {
        path as? DocumentPath ?: throw ProviderMismatchException(path.toString())
        // TODO: DocumentsContract.findDocumentPath()?
        return path == path2
    }

    override fun isHidden(path: Path): Boolean {
        path as? DocumentPath ?: throw ProviderMismatchException(path.toString())
        val fileName = path.fileNameByteString ?: return false
        return fileName.startsWith(HIDDEN_FILE_NAME_PREFIX)
    }

    override fun getFileStore(path: Path): FileStore {
        path as? DocumentPath ?: throw ProviderMismatchException(path.toString())
        throw UnsupportedOperationException()
    }

    @Throws(IOException::class)
    override fun checkAccess(path: Path, vararg modes: AccessMode) {
        path as? DocumentPath ?: throw ProviderMismatchException(path.toString())
        // This checks existence as well.
        val mimeType = try {
            DocumentResolver.getMimeType(path)
        } catch (e: ResolverException) {
            throw e.toFileSystemException(path.toString())
        }
        val isDirectory = mimeType == MimeType.DIRECTORY.value
        if (isDirectory) {
            // There's no elegant way to check access to a directory beyond its existence.
            return
        }
        val accessModes = modes.toAccessModes()
        if (accessModes.execute) {
            throw AccessDeniedException(path.toString())
        }
        if (accessModes.write) {
            // Never open for write just to probe: on API 29+ mode "w" truncates, and FTP LIST calls
            // isWritable for every entry. Use the document flag instead.
            val flags = try {
                DocumentResolver.getFlags(path)
            } catch (e: ResolverException) {
                throw e.toFileSystemException(path.toString())
            }
            if (!flags.hasBits(DocumentsContract.Document.FLAG_SUPPORTS_WRITE)) {
                throw AccessDeniedException(path.toString())
            }
        }
        if (accessModes.read) {
            try {
                DocumentResolver.openInputStream(path, "r").use {}
            } catch (e: ResolverException) {
                throw e.toFileSystemException(path.toString())
            }
        }
    }

    override fun <V : FileAttributeView> getFileAttributeView(
        path: Path,
        type: Class<V>,
        vararg options: LinkOption
    ): V? {
        if (!supportsFileAttributeView(type)) {
            return null
        }
        @Suppress("UNCHECKED_CAST")
        return getFileAttributeView(path) as V
    }

    internal fun supportsFileAttributeView(type: Class<out FileAttributeView>): Boolean =
        type.isAssignableFrom(DocumentFileAttributeView::class.java)

    @Throws(IOException::class)
    override fun <A : BasicFileAttributes> readAttributes(
        path: Path,
        type: Class<A>,
        vararg options: LinkOption
    ): A {
        if (!type.isAssignableFrom(DocumentFileAttributes::class.java)) {
            throw UnsupportedOperationException(type.toString())
        }
        @Suppress("UNCHECKED_CAST")
        return getFileAttributeView(path).readAttributes() as A
    }

    private fun getFileAttributeView(path: Path): DocumentFileAttributeView {
        path as? DocumentPath ?: throw ProviderMismatchException(path.toString())
        return DocumentFileAttributeView(path)
    }

    override fun readAttributes(
        path: Path,
        attributes: String,
        vararg options: LinkOption
    ): Map<String, Any> {
        path as? DocumentPath ?: throw ProviderMismatchException(path.toString())
        throw UnsupportedOperationException()
    }

    override fun setAttribute(
        path: Path,
        attribute: String,
        value: Any,
        vararg options: LinkOption
    ) {
        path as? DocumentPath ?: throw ProviderMismatchException(path.toString())
        throw UnsupportedOperationException()
    }

    @Throws(IOException::class)
    override fun observe(path: Path, intervalMillis: Long): PathObservable {
        path as? DocumentPath ?: throw ProviderMismatchException(path.toString())
        return DocumentPathObservable(path, intervalMillis)
    }

    @Throws(IOException::class)
    override fun search(
        directory: Path,
        query: String,
        intervalMillis: Long,
        showHiddenFiles: Boolean,
        listener: (List<Path>) -> Unit
    ) {
        directory as? DocumentPath ?: throw ProviderMismatchException(directory.toString())
        WalkFileTreeSearchable.search(directory, query, intervalMillis, showHiddenFiles, listener)
    }
}

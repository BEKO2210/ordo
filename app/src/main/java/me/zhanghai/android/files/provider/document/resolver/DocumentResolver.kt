/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.document.resolver

import android.database.ContentObserver
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Point
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.DocumentsContract
import androidx.annotation.RequiresApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.common.PartFileJournal
import me.zhanghai.android.files.provider.common.giveNameBack
import me.zhanghai.android.files.provider.common.toJournalString
import me.zhanghai.android.files.provider.common.InvalidFileNameException
import me.zhanghai.android.files.filejob.adaptFileName
import me.zhanghai.android.files.provider.document.DocumentFileSystemProvider
import me.zhanghai.android.files.app.contentResolver
import me.zhanghai.android.files.compat.DocumentsContractCompat
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.provider.common.CopyPublication
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.FileSnapshot
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.FreshFileAttributes
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.replaceJournal
import me.zhanghai.android.files.provider.content.resolver.Resolver
import me.zhanghai.android.files.provider.content.resolver.ResolverException
import me.zhanghai.android.files.provider.content.resolver.getInt
import me.zhanghai.android.files.provider.content.resolver.getLong
import me.zhanghai.android.files.provider.content.resolver.getString
import me.zhanghai.android.files.provider.content.resolver.moveToFirstOrThrow
import me.zhanghai.android.files.provider.content.resolver.requireString
import me.zhanghai.android.files.util.AbstractLocalCursor
import java.io.InterruptedIOException
import java8.nio.file.FileAlreadyExistsException
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.SocketTimeoutException
import java.util.Collections
import java.util.WeakHashMap
import java8.nio.file.DirectoryNotEmptyException
import kotlin.coroutines.resume

object DocumentResolver {
    // As long as Android's own Files app waits for a folder that is still loading.
    private const val LOADING_TIMEOUT_MILLIS = 60_000L
    private const val LOADING_RETRY_MILLIS = 5_000L

    // @see com.android.shell.BugreportStorageProvider#AUTHORITY
    private const val BUGREPORT_STORAGE_PROVIDER_AUTHORITY = "com.android.shell.documents"
    // @see com.android.mtp.MtpDocumentsProvider#AUTHORITY
    private const val MTP_DOCUMENTS_PROVIDER_AUTHORITY = "com.android.mtp.documents"

    private val LOCAL_AUTHORITIES = setOf(
        BUGREPORT_STORAGE_PROVIDER_AUTHORITY,
        DocumentsContractCompat.EXTERNAL_STORAGE_PROVIDER_AUTHORITY,
        MTP_DOCUMENTS_PROVIDER_AUTHORITY
    )
    private val COPY_UNSUPPORTED_AUTHORITIES = setOf(
        BUGREPORT_STORAGE_PROVIDER_AUTHORITY,
        DocumentsContractCompat.EXTERNAL_STORAGE_PROVIDER_AUTHORITY,
        MTP_DOCUMENTS_PROVIDER_AUTHORITY
    )
    private val MOVE_UNSUPPORTED_AUTHORITIES = setOf(
        MTP_DOCUMENTS_PROVIDER_AUTHORITY
    )
    private val REMOVE_UNSUPPORTED_AUTHORITIES = setOf(
        BUGREPORT_STORAGE_PROVIDER_AUTHORITY,
        DocumentsContractCompat.EXTERNAL_STORAGE_PROVIDER_AUTHORITY,
        MTP_DOCUMENTS_PROVIDER_AUTHORITY
    )

    private val pathDocumentIdCache = Collections.synchronizedMap(WeakHashMap<Path, String>())

    private val directoryCursorCache = Collections.synchronizedMap(WeakHashMap<Path, Cursor>())

    // Strong keys for the job. A scan may precede the first destructive operation.
    private class Listing(val names: Set<String>, val fresh: Boolean)
    private val listings = ThreadLocal<MutableMap<Path, Listing>>()

    internal fun <T> withListings(action: () -> T): T {
        val previous = listings.get()
        listings.set(mutableMapOf())
        try {
            return action()
        } finally {
            if (previous == null) listings.remove() else listings.set(previous)
        }
    }

    internal fun listedSiblings(path: Path): Set<String>? {
        val cache = listings.get() ?: return null
        val parent = path.parent ?: return null
        val listed = cache[parent]
        if (listed == null || FreshFileAttributes.required && !listed.fresh) {
            try { queryChildren(parent, siblingsOnly = true) } catch (e: ResolverException) {
                throw e.toFileSystemException(parent.toString())
            }
        }
        return cache[parent]?.names
    }

    @Throws(ResolverException::class)
    fun checkExistence(path: Path) {
        // Prevent cache from interfering with our check. Cache will be added again if
        // queryDocumentId() succeeds.
        pathDocumentIdCache -= path
        queryDocumentId(path)
    }

    @Throws(ResolverException::class)
    fun copy(
        sourcePath: Path,
        targetPath: Path,
        intervalMillis: Long,
        listener: ((Long) -> Unit)?
    ): Uri {
        val replacing = ForeignCopyMove.isReplacingDocument(targetPath as java8.nio.file.Path) ||
            CopyPublication.requiresWholeFile(targetPath) || ForeignCopyMove.isPartFileName(targetPath.displayName!!)
        val before = if (replacing) FileSnapshot.read(sourcePath as java8.nio.file.Path) else null
        val result = copy(sourcePath, targetPath, before, intervalMillis, listener)
        if (before != null) result.check(targetPath, before)
        return result.uri
    }

    @Throws(ResolverException::class)
    private fun copy(
        sourcePath: Path,
        targetPath: Path,
        before: FileSnapshot?,
        intervalMillis: Long,
        listener: ((Long) -> Unit)?
    ): CopyResult {
        // copyDocument has no byte count. A cloud document may initially report zero.
        val needsCount = before != null && !before.directory && (before.state?.first ?: 0L) == 0L
        return if (!needsCount && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
            && sourcePath.hasSameAuthority(targetPath) && !sourcePath.isCopyUnsupported) {
            copyApi24(sourcePath, targetPath, before, intervalMillis, listener)
        } else {
            copyManually(sourcePath, targetPath, before, intervalMillis, listener)
        }
    }

    // A provider-side copy has no byte count. For a stream also check the actual
    // length written, since a successful close alone cannot prove it was stored.
    private class CopyResult(val uri: Uri, val written: Long? = null) {
        fun check(path: Path, before: FileSnapshot, moving: Boolean = false): FileSnapshot {
            val copy = FileSnapshot.read(path as java8.nio.file.Path)
            if (copy.key != uri || copy.key == before.key || copy.directory != before.directory) {
                throw FileInUseException(path.toString())
            }
            val length = written ?: before.state?.first ?: return copy
            if (copy.state?.first == length) return copy
            val stored = ForeignCopyMove.countStored(path, length)
            if (stored < length) {
                // A short copy still occupies the name needed to restore the previous document.
                val failure = FileInUseException(path.toString())
                try {
                    replaceJournal?.rememberShortDocument(path, copy)
                } catch (journal: IOException) {
                    failure.addSuppressed(journal)
                }
                try {
                    val parent = getDocumentUri(path.requireParent())
                    copy.check(path)
                    remove(uri, parent)
                } catch (cleanup: Exception) {
                    if (cleanup !is ResolverException && cleanup !is IOException) throw cleanup
                    failure.addSuppressed(cleanup)
                } finally {
                    pathDocumentIdCache -= path
                    directoryCursorCache -= path
                }
                throw failure
            }
            if (moving && stored > length) {
                throw FileInUseException(path.toString())
            }
            copy.checkIdentity(path, FileSnapshot.read(path))
            // A rollback may only remove the document we saw before the read.
            return copy
        }
    }

    private val Path.isCopyUnsupported: Boolean
        get() = treeUri.authority in COPY_UNSUPPORTED_AUTHORITIES

    @RequiresApi(Build.VERSION_CODES.N)
    @Throws(ResolverException::class)
    private fun copyApi24(
        sourcePath: Path,
        targetPath: Path,
        before: FileSnapshot?,
        intervalMillis: Long,
        listener: ((Long) -> Unit)?
    ): CopyResult {
        val sourceUri = getDocumentUri(sourcePath)
        val targetParentUri = getDocumentUri(targetPath.requireParent())
        val copiedTargetUri = try {
            // This doesn't support progress interval millis and interruption.
            DocumentsContract.copyDocument(contentResolver, sourceUri, targetParentUri)
        } catch (e: UnsupportedOperationException) {
            // Ignored.
            return copyManually(sourcePath, targetPath, before, intervalMillis, listener)
        } catch (e: Exception) {
            throw ResolverException(e)
        } ?: throw ResolverException(
            "DocumentsContract.copyDocument() with $sourceUri and $targetParentUri returned null"
        )
        val sourceDisplayName = sourcePath.displayName
        val targetDisplayName = targetPath.displayName
        if (sourceDisplayName == targetDisplayName) {
            listener?.invokeWithSize(copiedTargetUri)
            return CopyResult(copiedTargetUri)
        }
        val renamedTargetUri = try {
            rename(copiedTargetUri, targetPath.requireParent(), targetDisplayName!!)
        } catch (e: ResolverException) {
            try {
                remove(copiedTargetUri, targetParentUri)
            } catch (e2: ResolverException) {
                e.addSuppressed(e2)
            }
            throw e
        }
        listener?.invokeWithSize(renamedTargetUri)
        return CopyResult(renamedTargetUri)
    }

    @Throws(ResolverException::class)
    private fun copyManually(
        sourcePath: Path,
        targetPath: Path,
        before: FileSnapshot?,
        intervalMillis: Long,
        listener: ((Long) -> Unit)?
    ): CopyResult {
        val sourceUri = getDocumentUri(sourcePath)
        val mimeType = try {
            getMimeType(sourceUri)
        } catch (e: ResolverException) {
            e.printStackTrace()
            null
        } ?: MimeType.GENERIC.value
        if (mimeType == MimeType.DIRECTORY.value) {
            return CopyResult(create(targetPath, MimeType.DIRECTORY.value))
        }
        // The type is only told where the extension says it: the system would add another one to a part file.
        val isPart = ForeignCopyMove.isPartFileName(targetPath.displayName!!)
        val targetUri = create(targetPath, if (isPart) MimeType.GENERIC.value else mimeType)
        val written = try {
            Resolver.openInputStream(sourceUri, "r").use { inputStream ->
                Resolver.openOutputStream(targetUri, "wt").use { outputStream ->
                    val copiedSize = inputStream.copyTo(outputStream, intervalMillis, listener)
                    if (before != null) requireWholeDocument(sourceUri, before.state?.first, copiedSize)
                    ForeignCopyMove.syncIfLocal(outputStream)
                    copiedSize
                }
            }
        } catch (e: Exception) {
            // Also when opening failed: an empty file must not keep the name.
            if (e !is IOException && e !is ResolverException) throw e
            val targetParentPath = targetPath.parent
            if (targetParentPath != null) {
                try {
                    val targetParentUri = getDocumentUri(targetParentPath)
                    remove(targetUri, targetParentUri)
                } catch (e2: ResolverException) {
                    e.addSuppressed(e2)
                }
            }
            throw e as? ResolverException ?: ResolverException(e)
        }
        return CopyResult(targetUri, written)
    }

    @Throws(IOException::class)
    private fun requireWholeDocument(sourceUri: Uri, knownSize: Long?, copiedSize: Long) {
        val size = knownSize ?: try {
            getSize(sourceUri)
        } catch (e: ResolverException) {
            // Without a size there is nothing to compare with.
            null
        } ?: return
        if (copiedSize < size) {
            throw IOException("Only $copiedSize of $size bytes were transferred")
        }
    }

    @Throws(ResolverException::class)
    fun create(path: Path, mimeType: String): Uri {
        val parent = path.requireParent()
        val parentUri = getDocumentUri(parent)
        val name = path.displayName!!
        val uri = try {
            DocumentsContract.createDocument(contentResolver, parentUri, mimeType, name)
        } catch (e: Exception) {
            throw ResolverException(e)
        } ?: throw ResolverException(
            "DocumentsContract.createDocument() with $parentUri returned null"
        )
        val failure = otherNameOf(uri, name, path.treeUri) ?: return uri
        // What was made has another name than asked for, and [path] may be somebody else's: ours goes, by its own URI.
        try {
            if (mimeType == MimeType.DIRECTORY.value) {
                DocumentFileSystemProvider.deleteDirectory(parent.resolve(failure.actualName) as java8.nio.file.Path)
            } else remove(uri, parentUri)
        } catch (e: Exception) {
            if (e !is ResolverException && e !is IOException) throw e
            failure.addSuppressed(e)
        }
        throw ResolverException(failure.toCause(name))
    }

    /** A provider gave a document [actualName] instead: the name was taken, or it holds characters a card cannot. */
    private class OtherNameException(val actualName: String) : Exception(actualName) {
        fun toCause(name: String): Exception =
            if (adaptFileName(name).equals(actualName, true)) InvalidFileNameException(name)
            else FileAlreadyExistsException(name, actualName, "The name is taken, it became $actualName")
    }

    /** Null when the document [uri] is called [name], as it should be. */
    @Throws(ResolverException::class)
    private fun otherNameOf(uri: Uri, name: String, treeUri: Uri): OtherNameException? {
        val actualName = query(uri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null).use {
            if (it.moveToFirst()) it.getString(DocumentsContract.Document.COLUMN_DISPLAY_NAME) else null
        } ?: throw ResolverException("Cannot verify the name of $uri")
        return if (isSameName(actualName, name, treeUri)) null else OtherNameException(actualName)
    }

    /** The storage of Android does not tell upper from lower case; another app's folder may. */
    private fun isSameName(name: String, other: String, treeUri: Uri): Boolean =
        name.equals(other, treeUri.authority == DocumentsContractCompat.EXTERNAL_STORAGE_PROVIDER_AUTHORITY)

    /** On the device itself, where part files can be renamed: a card, a stick or the internal storage. */
    fun isStorage(path: Path): Boolean =
        path.treeUri.authority == DocumentsContractCompat.EXTERNAL_STORAGE_PROVIDER_AUTHORITY

    @Deprecated("", ReplaceWith("remove(path)"))
    @Throws(ResolverException::class)
    fun delete(path: Path) {
        val uri = getDocumentUri(path)
        // Always remove the path from cache, in case a deletion actually succeeded despite
        // exception being thrown.
        pathDocumentIdCache -= path
        directoryCursorCache -= path
        @Suppress("DEPRECATION")
        delete(uri)
    }

    @Deprecated("", ReplaceWith("remove(uri)"))
    @Throws(ResolverException::class)
    fun delete(uri: Uri) {
        val deleted = try {
            DocumentsContract.deleteDocument(contentResolver, uri)
        } catch (e: Exception) {
            throw ResolverException(e)
        }
        if (!deleted) {
            throw ResolverException("DocumentsContract.deleteDocument() with $uri returned false")
        }
    }

    /** Thrown only after a listing that worked. Any other failure may be a card that is out or an app without answer. */
    private class NoSuchDocumentException(message: String) : FileNotFoundException(message)

    /** Whether [path] is there; null when nobody can tell now, as for a card that was pulled out. */
    fun isThere(path: Path): Boolean? {
        for (isRetry in listOf(false, true)) {
            try {
                if (path.parent == null) query(getDocumentUri(path), null, null).use { it.moveToFirstOrThrow() }
                else checkExistence(path)
                return true
            } catch (e: ResolverException) {
                if (e.cause is NoSuchDocumentException) return false
                // An ID from before a rename of a folder above leads nowhere: once more from the top.
                if (!isRetry) generateSequence(path) { it.parent }.forEach { pathDocumentIdCache -= it }
            }
        }
        return null
    }

    /**
     * The document at [path], a name of [ForeignCopyMove.awayFile]. The provider may have changed the end of it, as for a
     * name that is taken (" (1)") or an unknown type (".bin"); throws when more than one has such a name.
     */
    @Throws(ResolverException::class)
    fun findAway(path: Path): java8.nio.file.Path? {
        val parent = path.requireParent()
        if (!exists(parent)) return null
        val name = path.displayName!!
        val names = queryRows(parent).mapNotNull { it.name }
        val changed = Regex(Regex.escape(name) + """( ?\(\d+\)|\.\w+)+""", RegexOption.IGNORE_CASE)
        val found = names.filter { it.equals(name, true) }.ifEmpty { names.filter(changed::matches) }
        if (found.size > 1) throw ResolverException("Cannot tell which one is $path: $found")
        return found.firstOrNull()?.let { parent.resolve(it) as java8.nio.file.Path }
    }

    @Throws(ResolverException::class)
    fun exists(path: Path): Boolean = isThere(path) ?: throw ResolverException("Cannot reach $path")

    @Throws(ResolverException::class)
    fun getMimeType(path: Path): String? {
        val uri = getDocumentUri(path)
        return getMimeType(uri)
    }

    @Throws(ResolverException::class)
    fun getMimeType(uri: Uri): String? =
        query(uri, arrayOf(DocumentsContract.Document.COLUMN_MIME_TYPE), null).use { cursor ->
            cursor.moveToFirstOrThrow()
            cursor.getString(DocumentsContract.Document.COLUMN_MIME_TYPE)
        }?.takeIf { it.isNotEmpty() && it != MimeType.GENERIC.value }

    @Throws(ResolverException::class)
    fun getSize(path: Path): Long? {
        val uri = getDocumentUri(path)
        return getSize(uri)
    }

    @Throws(ResolverException::class)
    fun getSize(uri: Uri): Long? =
        query(uri, arrayOf(DocumentsContract.Document.COLUMN_SIZE), null).use { cursor ->
            cursor.moveToFirstOrThrow()
            cursor.getLong(DocumentsContract.Document.COLUMN_SIZE)
        }

    @Throws(ResolverException::class)
    fun getFlags(path: Path): Int {
        val uri = getDocumentUri(path)
        return query(uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null).use { cursor ->
            cursor.moveToFirstOrThrow()
            cursor.getInt(DocumentsContract.Document.COLUMN_FLAGS) ?: 0
        }
    }

    @Throws(ResolverException::class)
    fun getThumbnail(path: Path, width: Int, height: Int, signal: CancellationSignal): Bitmap? {
        val uri = getDocumentUri(path)
        return try {
            DocumentsContract.getDocumentThumbnail(
                contentResolver, uri, Point(width, height), signal
            )
        } catch (e: Exception) {
            throw ResolverException(e)
        }
    }

    fun isLocal(path: Path): Boolean {
        val authority = path.treeUri.authority
        return authority in LOCAL_AUTHORITIES
    }

    @Throws(ResolverException::class)
    fun move(
        sourcePath: Path,
        targetPath: Path,
        moveOnly: Boolean,
        intervalMillis: Long,
        listener: ((Long) -> Unit)?
    ): Uri {
        val sourceParentPath = sourcePath.requireParent()
        val targetParentPath = targetPath.requireParent()
        if (sourceParentPath == targetParentPath) {
            try {
                return rename(sourcePath, targetPath.displayName!!)
            } catch (e: ResolverException) {
                // Some providers cannot rename.
                // A part file has to get its name by a rename: its copy would need a part file again.
                if (moveOnly || e.cause !is UnsupportedOperationException ||
                    isStorage(sourcePath) && ForeignCopyMove.isPartFileName(sourcePath.displayName!!)) throw e
            }
            return moveByCopy(sourcePath, targetPath, intervalMillis, listener)
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
            && sourcePath.hasSameAuthority(targetPath) && !sourcePath.isMoveUnsupported) {
            moveApi24(sourcePath, targetPath, moveOnly, intervalMillis, listener)
        } else {
            if (moveOnly) {
                // @see DocumentsProvider.moveDocument(String, String, String)
                throw ResolverException(UnsupportedOperationException("Move not supported"))
            }
            moveByCopy(sourcePath, targetPath, intervalMillis, listener)
        }
    }

    private fun Path.hasSameAuthority(other: Path): Boolean =
        treeUri.authority == other.treeUri.authority

    private val Path.isMoveUnsupported: Boolean
        get() = treeUri.authority in MOVE_UNSUPPORTED_AUTHORITIES

    @RequiresApi(Build.VERSION_CODES.N)
    @Throws(ResolverException::class)
    private fun moveApi24(
        sourcePath: Path,
        targetPath: Path,
        moveOnly: Boolean,
        intervalMillis: Long,
        listener: ((Long) -> Unit)?
    ): Uri {
        val sourceParent = sourcePath.requireParent()
        val targetParent = targetPath.requireParent()
        val sourceName = sourcePath.displayName!!
        val targetName = targetPath.displayName!!
        // A document is moved with its name, and refused where that is taken ("Keep both"): then it travels under another.
        // Always a new one, also for a user's file that has such a name: only then it proves whose file that is.
        val movingName = if (sourceName == targetName) sourceName
            else ForeignCopyMove.awayFile(sourcePath as java8.nio.file.Path).fileName.toString()
        fun move(uri: Uri, from: Path, to: Path): Uri? =
            // This doesn't support progress interval millis and interruption.
            DocumentsContract.moveDocument(contentResolver, uri, getDocumentUri(from), getDocumentUri(to))
        fun requireNotCancelled() {
            if (Thread.currentThread().isInterrupted) throw ResolverException(InterruptedIOException())
        }
        val sourceUri = getDocumentUri(sourcePath)
        // Before the first step: wherever the process ends, the next start knows where the travelling name leads.
        val sourceAway = sourceParent.resolve(movingName)
        val targetAway = targetParent.resolve(movingName)
        val records = if (movingName == sourceName) emptyList() else {
            listOf(sourcePath to sourceAway, targetPath to targetAway).map { (home, away) ->
                PartFileJournal.replaceRecord(
                    (home as java8.nio.file.Path).toJournalString(), (away as java8.nio.file.Path).toJournalString()
                )
            }
        }
        try {
            records.forEach { replaceJournal?.recordRequired(it) }
        } catch (e: IOException) {
            records.forEach { replaceJournal?.forget(it) }
            throw ResolverException(e)
        }
        pathDocumentIdCache -= sourcePath
        val targetUri = try {
            requireNotCancelled()
            val movingUri = if (sourceName == movingName) sourceUri else rename(sourceUri, sourceParent, movingName)
            requireNotCancelled()
            val movedUri = changingPlace(
                movingUri, sourceParent, targetParent, movingName, { move(it, targetParent, sourceParent) }
            ) { move(movingUri, sourceParent, targetParent) }
            requireNotCancelled()
            if (movingName == targetName) movedUri else rename(movedUri, targetParent, targetName)
        } catch (e: ResolverException) {
            // Not left behind under a name nobody chose. What does not work now is left to the next start.
            var isHome = true
            if (records.isNotEmpty()) try {
                LinuxCopyMove.duringCleanup {
                    findAway(targetAway)?.let {
                        // Android 7 can report a failed move by returning null.
                        if (move(getDocumentUri(it as Path), targetParent, sourceParent) == null ||
                            findAway(targetAway) != null || findAway(sourceAway) == null) {
                            throw ResolverException("Cannot confirm the move back to $sourceParent")
                        }
                    }
                    giveNameBack(sourcePath as java8.nio.file.Path, sourceAway as java8.nio.file.Path)
                    isHome = exists(sourcePath) && findAway(sourceAway) == null
                }
            } catch (e2: Exception) {
                isHome = false
                e.addSuppressed(e2)
            }
            records.forEach { if (isHome) replaceJournal?.forget(it) else replaceJournal?.release(it) }
            if (!isHome || moveOnly || e.cause !is UnsupportedOperationException) throw e
            return moveByCopy(sourcePath, targetPath, intervalMillis, listener)
        }
        records.forEach { replaceJournal?.forget(it) }
        listener?.invokeWithSize(targetUri)
        return targetUri
    }

    private fun ((Long) -> Unit).invokeWithSize(uri: Uri) {
        val size = try {
            getSize(uri)
        } catch (e: ResolverException) {
            e.printStackTrace()
            return
        } ?: return
        this(size)
    }

    @Throws(ResolverException::class)
    private fun moveByCopy(
        sourcePath: Path,
        targetPath: Path,
        intervalMillis: Long,
        listener: ((Long) -> Unit)?
    ): Uri {
        // Only the folder itself would arrive, and the delete below takes everything in it. A listing that fails
        // throws here as well.
        if (getMimeType(sourcePath) == MimeType.DIRECTORY.value && queryChildren(sourcePath).isNotEmpty()) {
            throw ResolverException(DirectoryNotEmptyException(sourcePath.toString()))
        }
        val source = sourcePath as java8.nio.file.Path
        val before = FileSnapshot.read(source)
        // As DocumentCopyMove.copy: never a half file under the real name.
        val result = if (isStorage(targetPath) && !before.directory) {
            var written: Long? = null
            ForeignCopyMove.createThroughPart(targetPath as java8.nio.file.Path) {
                val part = copy(sourcePath, it as Path, before, intervalMillis, listener)
                part.check(it, before, moving = true)
                written = part.written
            }
            CopyResult(getDocumentUri(targetPath), written)
        } else copy(sourcePath, targetPath, before, intervalMillis, listener)
        val targetUri = result.uri
        val published = result.check(targetPath, before, moving = true)
        val sourceParentUri = getDocumentUri(sourcePath.requireParent())
        // Until the same document is confirmed, the copy may be the only one.
        val unchanged = ForeignCopyMove.matchesMoveSource(source, before, FileSnapshot.read(source),
            targetPath as java8.nio.file.Path, published, result.written ?: before.state?.first)
        // Whatever fails from here on, both files stay: after a lost answer or an exchanged source the copy may be the
        // last one, and neither the ID nor the size nor the time would tell.
        if (!unchanged) throw FileInUseException(source.toString())
        if (before.directory) DocumentFileSystemProvider.deleteDirectory(source)
        else remove(before.key as Uri, sourceParentUri)
        return targetUri
    }

    @Throws(ResolverException::class)
    fun openInputStream(path: Path, mode: String): InputStream {
        val uri = getDocumentUri(path)
        return Resolver.openInputStream(uri, mode)
    }

    @Throws(ResolverException::class)
    fun openOutputStream(path: Path, mode: String): OutputStream {
        val uri = getDocumentUri(path)
        return Resolver.openOutputStream(uri, mode)
    }

    @Throws(ResolverException::class)
    fun openParcelFileDescriptor(
        path: Path,
        mode: String
    ): ParcelFileDescriptor {
        val uri = getDocumentUri(path)
        return Resolver.openParcelFileDescriptor(uri, mode)
    }

    @Throws(ResolverException::class)
    fun queryChildren(parentPath: Path): List<Path> = queryChildren(parentPath, siblingsOnly = false)

    private fun queryChildren(parentPath: Path, siblingsOnly: Boolean): List<Path> {
        val parentDocumentId = queryDocumentId(parentPath)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            parentPath.treeUri, parentDocumentId
        )
        val deadline = SystemClock.elapsedRealtime() + LOADING_TIMEOUT_MILLIS
        val cache = listings.get()
        cache?.remove(parentPath)
        while (true) {
            // A null projection means all supported columns should be included according to
            // [DocumentsProvider.queryChildDocuments]. This is fine for functionality and
            // performance as DocumentsProviderHelper in DocumentsUI is doing the same thing.
            query(childrenUri, null, null).use { cursor ->
                if (cursor.extras.getBoolean(DocumentsContract.EXTRA_LOADING)) {
                    if (SystemClock.elapsedRealtime() > deadline) {
                        throw ResolverException(SocketTimeoutException("Still loading $childrenUri"))
                    }
                    cursor.waitUntilChanged()
                    return@use
                }
                val childrenPaths = mutableListOf<Path>()
                val names = cache?.let { hashSetOf<String>() }
                while (cursor.moveToNext()) {
                    val childDocumentId = cursor.requireString(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID
                    )
                    val childDisplayName = cursor.requireString(
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME
                    )
                    val childPath = parentPath.resolve(childDisplayName)
                    // Looking for edits must not rebind an already selected name to a different document.
                    if (siblingsOnly) pathDocumentIdCache.putIfAbsent(childPath, childDocumentId)
                    else {
                        pathDocumentIdCache[childPath] = childDocumentId
                        directoryCursorCache[childPath] = cursor.toRowCursor()
                        childrenPaths += childPath
                    }
                    names?.add(childDisplayName)
                }
                if (childrenPaths.isEmpty()) cursor.throwIfFailed()
                if (names != null && cursor.extras.getString(DocumentsContract.EXTRA_ERROR) == null) {
                    cache?.set(parentPath, Listing(names, FreshFileAttributes.required))
                }
                return childrenPaths
            }
        }
    }

    @Throws(ResolverException::class)
    fun queryDocument(path: Path, uri: Uri): Cursor {
        directoryCursorCache.remove(path)?.let {
            if (!FreshFileAttributes.required) return it
            it.close()
        }
        // A null projection means all supported columns should be included according to
        // [DocumentsProvider.queryDocument]. This is fine for functionality and performance as
        // DocumentsProviderHelper in DocumentsUI is doing the same thing.
        var cursor: Cursor? = null
        try {
            cursor = query(uri, null, null)
            cursor.moveToFirstOrThrow()
            if (FreshFileAttributes.required && path.displayName != null) {
                val name = cursor.getString(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                if (name != null && !isSameName(name, path.displayName!!, path.treeUri)) throw FileInUseException(path.toString())
            }
            return cursor
        } catch (e: Exception) {
            pathDocumentIdCache -= path
            cursor?.close()
            throw e
        }
    }

    @Throws(ResolverException::class)
    fun remove(path: Path) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && !isRemoveUnsupported(path)) {
            removeApi24(path)
        } else {
            @Suppress("DEPRECATION")
            delete(path)
        }
    }

    @Throws(ResolverException::class)
    fun remove(uri: Uri, parentUri: Uri) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && !isRemoveUnsupported(uri)) {
            removeApi24(uri, parentUri)
        } else {
            delete(uri)
        }
    }

    private fun isRemoveUnsupported(path: Path): Boolean = isRemoveUnsupported(path.treeUri)

    private fun isRemoveUnsupported(uri: Uri): Boolean =
        uri.authority in REMOVE_UNSUPPORTED_AUTHORITIES

    @RequiresApi(Build.VERSION_CODES.N)
    @Throws(ResolverException::class)
    private fun removeApi24(path: Path) {
        val uri = getDocumentUri(path)
        val parentUri = getDocumentUri(path.requireParent())
        // Always remove the path from cache, in case a removal actually succeeded despite exception
        // being thrown.
        pathDocumentIdCache -= path
        directoryCursorCache -= path
        removeApi24(uri, parentUri)
    }

    @RequiresApi(Build.VERSION_CODES.N)
    @Throws(ResolverException::class)
    private fun removeApi24(uri: Uri, parentUri: Uri) {
        val removed = try {
            DocumentsContract.removeDocument(contentResolver, uri, parentUri)
        } catch (e: UnsupportedOperationException) {
            // Ignored.
            @Suppress("DEPRECATION")
            delete(uri)
            return
        } catch (e: Exception) {
            throw ResolverException(e)
        }
        if (!removed) {
            throw ResolverException("DocumentsContract.removeDocument() $uri returned false")
        }
    }

    @Throws(ResolverException::class)
    fun rename(path: Path, displayName: String): Uri {
        val uri = getDocumentUri(path)
        // Always remove the path from cache, in case a rename actually succeeded despite exception
        // being thrown.
        pathDocumentIdCache -= path
        directoryCursorCache -= path
        return rename(uri, path.requireParent(), displayName)
    }

    @Throws(ResolverException::class)
    private fun rename(uri: Uri, parent: Path, displayName: String): Uri =
        changingPlace(uri, parent, parent, displayName) {
            DocumentsContract.renameDocument(contentResolver, uri, displayName)
        }

    /**
     * Runs [change], which gives the document [uri] in [parent] the name [newName] in [newParent]. A failure is only
     * believed after a look at both folders: Android 9 renames the file and then throws, because it asks for the old
     * name once more (FileSystemProvider.renameDocument, onDocIdChanged), and a replaced file would stay hidden.
     */
    @Throws(ResolverException::class)
    private fun changingPlace(
        uri: Uri, parent: Path, newParent: Path, newName: String, undoMove: ((Uri) -> Uri?)? = null, change: () -> Uri?
    ): Uri {
        val before = try {
            query(uri, null, null).use { if (it.moveToFirst()) Row(it) else null }
        } catch (e: ResolverException) {
            null
        }
        val result = try {
            change()
        } catch (e: Exception) {
            e
        }
        if (result is Uri) {
            val failure = otherNameOf(result, newName, newParent.treeUri) ?: return result
            // The new name was taken, and our document has one that nobody asked for.
            val oldName = before?.name
            var isUndone = false
            try {
                LinuxCopyMove.duringCleanup {
                    val back = if (undoMove != null) undoMove(result)
                        else oldName?.let { DocumentsContract.renameDocument(contentResolver, result, it) }
                    isUndone = back != null && oldName != null && otherNameOf(back, oldName, parent.treeUri) == null
                }
            } catch (e: Exception) {
                failure.addSuppressed(e)
            }
            // "The name is taken" also says that nothing has changed: only then nobody has to look for the document.
            val cause = if (isUndone) failure.toCause(newName)
                else IOException("$newName became ${failure.actualName}, and that could not be undone")
            throw ResolverException(cause.apply { failure.suppressed.forEach(::addSuppressed) })
        }
        val failure = if (result is Exception) ResolverException(result)
            else ResolverException("Changing $uri to $newName returned null")
        if (before == null || failure.cause is UnsupportedOperationException) throw failure
        val changed = try {
            val rows = queryRows(newParent)
            rows.find { it.name != null && isSameName(it.name, newName, newParent.treeUri) }?.takeIf { row ->
                row.id == before.id || before.isSameFile(row) &&
                    (if (parent == newParent) rows else queryRows(parent)).none { it.id == before.id }
            }
        } catch (e: ResolverException) {
            failure.addSuppressed(e)
            null
        } ?: throw failure
        return DocumentsContract.buildDocumentUriUsingTree(uri, changed.id)
    }

    /** What stays with a file that gets another name. The type does not: it follows the extension. */
    private class Row(cursor: Cursor) {
        val id = cursor.requireString(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
        val name = cursor.getString(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        private val isDirectory =
            cursor.getString(DocumentsContract.Document.COLUMN_MIME_TYPE) == MimeType.DIRECTORY.value
        private val size = cursor.getLong(DocumentsContract.Document.COLUMN_SIZE)
        private val lastModified = cursor.getLong(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

        fun isSameFile(other: Row): Boolean =
            if (isDirectory) other.isDirectory
            else !other.isDirectory && size != null && size == other.size && lastModified == other.lastModified
    }

    @Throws(ResolverException::class)
    private fun queryRows(parent: Path): List<Row> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(parent.treeUri, queryDocumentId(parent))
        return query(uri, null, null).use { cursor ->
            val rows = mutableListOf<Row>()
            while (cursor.moveToNext()) rows += Row(cursor)
            cursor.throwIfFailed()
            rows
        }
    }

    @Throws(ResolverException::class)
    fun getDocumentUri(path: Path): Uri {
        val documentId = queryDocumentId(path)
        return DocumentsContract.buildDocumentUriUsingTree(path.treeUri, documentId)
    }

    @Throws(ResolverException::class)
    fun getDocumentChildrenUri(path: Path): Uri {
        val documentId = queryDocumentId(path)
        return DocumentsContract.buildChildDocumentsUriUsingTree(path.treeUri, documentId)
    }

    @Throws(ResolverException::class)
    private fun queryDocumentId(path: Path): String {
        // Fresh attributes need a new document row, not a new listing of every ancestor.
        // Query by ID so an unrelated file now occupying this name is never deleted instead.
        pathDocumentIdCache[path]?.let { return it }
        val parentPath = path.parent
        val treeUri = path.treeUri
        val documentId = if (parentPath != null) {
            queryChildDocumentId(parentPath, path.displayName!!, treeUri)
        } else {
            // TODO: kotlinc: Type mismatch: inferred type is String? but String was expected
            //DocumentsContract.getTreeDocumentId(treeUri)
            DocumentsContract.getTreeDocumentId(treeUri)!!
        }
        pathDocumentIdCache[path] = documentId
        return documentId
    }

    @Throws(ResolverException::class)
    private fun queryChildDocumentId(parentPath: Path, displayName: String, treeUri: Uri): String {
        val parentDocumentId = queryDocumentId(parentPath)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri, parentDocumentId
        )
        query(
            childrenUri, arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME
            ), null
        ).use { cursor ->
            var inOtherCase: String? = null
            while (cursor.moveToNext()) {
                val childDocumentId = cursor.requireString(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID
                )
                val childDisplayName = cursor.requireString(
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME
                )
                val childPath = parentPath.resolve(childDisplayName)
                pathDocumentIdCache[childPath] = childDocumentId
                if (childDisplayName == displayName) {
                    return childDocumentId
                }
                if (isSameName(childDisplayName, displayName, treeUri)) inOtherCase = childDocumentId
            }
            cursor.throwIfFailed()
            inOtherCase?.let { return it }
        }
        throw ResolverException(
            NoSuchDocumentException("Cannot find document ID for ${parentPath.resolve(displayName)}")
        )
    }

    @Throws(ResolverException::class)
    fun query(uri: Uri, projection: Array<out String?>?, sortOrder: String?): Cursor {
        // DocumentsProvider doesn't support selection and selectionArgs.
        var cursor = Resolver.query(uri, projection, null, null, sortOrder)
        cursor = ExternalStorageProviderHacks.transformQueryResult(uri, cursor)
        return cursor
    }

    @Throws(ResolverException::class)
    private fun Path.requireParent(): Path =
        parent ?: throw ResolverException("Path.getParent() with $this returned null")

    interface Path {
        val treeUri: Uri
        val displayName: String?
        val parent: Path?
        fun resolve(other: String): Path
    }

    @Throws(ResolverException::class)
    private fun Cursor.waitUntilChanged() {
        try {
            runBlocking {
                // Asks again by itself: the change may have come before the observer was there.
                withTimeoutOrNull(LOADING_RETRY_MILLIS) { suspendCancellableCoroutine<Unit> { continuation ->
                    val observer = object : ContentObserver(null) {
                        override fun onChange(selfChange: Boolean) {
                            unregisterContentObserver(this)
                            continuation.resume(Unit)
                        }
                    }
                    registerContentObserver(observer)
                    continuation.invokeOnCancellation {
                        try {
                            unregisterContentObserver(observer)
                        // This may be invoked when continuation is resumed but still cancelled
                        // while waiting to be dispatched.
                        } catch (ignored: IllegalStateException) {}
                    }
                } }
            }
        } catch (e: InterruptedException) {
            throw ResolverException(e)
        }
    }

    /** A provider that could not read a folder says so beside the rows; without them it must not pass as empty. */
    @Throws(ResolverException::class)
    private fun Cursor.throwIfFailed() {
        extras.getString(DocumentsContract.EXTRA_ERROR)?.let { throw ResolverException(it) }
    }

    private fun Cursor.toRowCursor(): Cursor {
        val columnNames = columnNames
        val rowValues = Array<Any?>(columnNames.size) {
            when (val type = getType(it)) {
                Cursor.FIELD_TYPE_NULL -> null
                Cursor.FIELD_TYPE_INTEGER -> getLong(it)
                Cursor.FIELD_TYPE_FLOAT -> getDouble(it)
                Cursor.FIELD_TYPE_STRING -> getString(it)
                Cursor.FIELD_TYPE_BLOB -> getBlob(it)
                else -> throw ResolverException("Unknown cursor column type $type")
            }
        }
        return RowCursor(columnNames, rowValues)
    }

    private class RowCursor(
        private val columnNames: Array<String>,
        private val rowValues: Array<Any?>
    ) : AbstractLocalCursor() {
        override fun getCount(): Int = 1

        override fun getColumnNames(): Array<String> = columnNames

        override fun getObject(columnIndex: Int): Any? = rowValues[columnIndex]
    }
}

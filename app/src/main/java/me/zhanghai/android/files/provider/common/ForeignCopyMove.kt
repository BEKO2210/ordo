/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.common

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java8.nio.file.AccessDeniedException
import java8.nio.file.AtomicMoveNotSupportedException
import java8.nio.file.CopyOption
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.FileSystemException
import java8.nio.file.LinkOption
import java8.nio.file.NoSuchFileException
import java8.nio.file.Path
import java8.nio.file.StandardCopyOption
import java8.nio.file.StandardOpenOption
import java8.nio.file.attribute.BasicFileAttributeView
import java8.nio.file.attribute.BasicFileAttributes
import java8.nio.file.attribute.FileTime
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.io.OutputStream
import java.io.SyncFailedException
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadLocalRandom
import me.zhanghai.android.files.provider.document.resolver.DocumentResolver
import me.zhanghai.android.files.storage.VolumeAccess
import java.security.SecureRandom
import java.util.Locale
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.provider.content.isContentPath
import me.zhanghai.android.files.provider.document.isDocumentPath
import me.zhanghai.android.files.provider.ftp.client.NegativeReplyCodeException
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.linux.LinuxPath
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.provider.smb.SmbFileKey

internal object ForeignCopyMove {
    @Throws(IOException::class)
    fun copy(source: Path, target: Path, vararg options: CopyOption, sync: Boolean = false) {
        val copyOptions = options.toCopyOptions()
        if (copyOptions.atomicMove) {
            throw UnsupportedOperationException(StandardCopyOption.ATOMIC_MOVE.toString())
        }
        val linkOptions = if (copyOptions.noFollowLinks) {
            arrayOf(LinkOption.NOFOLLOW_LINKS)
        } else {
            emptyArray()
        }
        val sourceAttributes = source.readAttributes(BasicFileAttributes::class.java, *linkOptions)
        if (!copyOptions.replaceExisting && target.exists(LinkOption.NOFOLLOW_LINKS)) {
            throw FileAlreadyExistsException(source.toString(), target.toString(), null)
        }
        copy(source, target, sourceAttributes, copyOptions, sync,
            if (copyOptions.replaceExisting) FileSnapshot.existing(target) else null)
    }

    private fun copy(source: Path, target: Path, sourceAttributes: BasicFileAttributes,
                     copyOptions: CopyOptions, sync: Boolean, previous: FileSnapshot?): FileSnapshot? {
        if (!(sourceAttributes.isRegularFile || sourceAttributes.isDirectory
                || sourceAttributes.isSymbolicLink)) {
            throw IOException("Cannot copy special file to foreign provider")
        }
        if (previous != null && previous.directory != sourceAttributes.isDirectory) {
            throw FileSystemException(
                source.toString(), target.toString(), "Cannot replace a directory with a file"
            )
        }
        var staged: FileSnapshot? = null
        when {
            sourceAttributes.isRegularFile -> {
                val openOptions = if (copyOptions.noFollowLinks) {
                    arrayOf(LinkOption.NOFOLLOW_LINKS)
                } else {
                    emptyArray()
                }
                val size = if (sourceAttributes is ReportedFileMetadata) {
                    sourceAttributes.reportedSize
                } else sourceAttributes.size()
                staged = copyRegularFileToPart(
                    source, size, target, openOptions, copyOptions, sync, previous
                )
            }
            sourceAttributes.isDirectory -> {
                if (previous != null) {
                    LinuxCopyMove.withLocalNameLock(target) {
                        if (target.isLinuxPath) ImageFileUnits.requireFolderAvailable(target.toFile())
                        if (previous.requireReplaceable(target)) target.deleteIfExists()
                    }
                }
                target.createDirectory()
                copyOptions.progressListener?.invoke(sourceAttributes.size())
            }
            sourceAttributes.isSymbolicLink -> {
                val sourceTarget = source.readSymbolicLink()
                if (previous != null) {
                    // Many targets know no links: the old file only goes once the new link is there.
                    throughPart(target, previous) { it.createSymbolicLink(sourceTarget) }
                } else {
                    target.createSymbolicLink(sourceTarget)
                }
                copyOptions.progressListener?.invoke(sourceAttributes.size())
            }
            else -> throw AssertionError()
        }
        if (staged?.key is SmbFileKey) staged.checkPublished(target, FileSnapshot.read(target))
        if (!sync && target is LinuxPath) LinuxCopyMove.syncCopiedPath(target.toByteString())
        // We don't take error when copying attribute fatal, so errors will only be logged from
        // now on.
        // A copied symlink must not have its times written through to the link target.
        val targetAttributeView = target.getFileAttributeView(
            BasicFileAttributeView::class.java,
            *if (sourceAttributes.isSymbolicLink) arrayOf(LinkOption.NOFOLLOW_LINKS) else emptyArray()
        )!!
        val lastModifiedTime = sourceAttributes.lastModifiedTime()
            .takeIf { it != FileTime::class.EPOCH }
        val lastAccessTime = if (copyOptions.copyAttributes) {
            sourceAttributes.lastAccessTime().takeIf { it != FileTime::class.EPOCH }
        } else {
            null
        }
        val creationTime = if (copyOptions.copyAttributes) {
            sourceAttributes.creationTime().takeIf { it != FileTime::class.EPOCH }
        } else {
            null
        }
        try {
            targetAttributeView.setTimes(lastModifiedTime, lastAccessTime, creationTime)
        } catch (e: IOException) {
            e.printStackTrace()
        } catch (e: UnsupportedOperationException) {
            e.printStackTrace()
        }
        return staged
    }

    @Throws(IOException::class)
    fun move(source: Path, target: Path, vararg options: CopyOption) {
        val copyOptions = options.toCopyOptions()
        if (copyOptions.atomicMove) {
            throw AtomicMoveNotSupportedException(
                source.toString(), target.toString(),
                "Cannot move file atomically to foreign provider"
            )
        }
        val previous = FileSnapshot.existing(target)
        if (previous != null && !copyOptions.replaceExisting) {
            throw FileAlreadyExistsException(source.toString(), target.toString(), null)
        }
        moveByCopy(source, target, copyOptions, previous)
    }

    private fun moveByCopy(source: Path, target: Path, copyOptions: CopyOptions, previous: FileSnapshot?) {
        val optionsForCopy = CopyOptions(copyOptions.replaceExisting, true, false, true,
            copyOptions.progressIntervalMillis, copyOptions.progressListener)
        val targetWasFree = previous == null
        if (copyOptions.replaceExisting && !targetWasFree) requireOtherFile(source, target)
        val attributes = FreshFileAttributes.read {
            source.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        }
        val sourceState = FileSnapshot.from(source, attributes)
        val staged = copy(source, target, attributes, optionsForCopy, sync = true, previous = previous)
        // Keep this name reserved during a provider delete. Only local checks and unlink need the lock.
        InPlaceWriteJournal.withReservation(target) {
            val published = FileSnapshot.read(target)
            staged?.checkPublished(target, published)
            if (target.isLinuxPath) {
                LinuxCopyMove.syncDirectoryOf(target.toString())
                published.check(target)
            }
            InPlaceWriteJournal.withReservation(source) {
                var canRollBack = false
                var isTried = false
                try {
                    val recycled = LinuxCopyMove.withLocalNameLock(source) {
                        val current = FileSnapshot.read(source)
                        if (!sourceState.sameIdentity(source, current)) {
                            if (sourceState.mayHaveRecycledInode(source, current)) return@withLocalNameLock current
                            throw FileInUseException(source.toString())
                        }
                        if (source.isLinuxPath) ImageFileUnits.requireFolderAvailable(source.toFile())
                        val unchanged = if (source.isLinuxPath || staged == null) sourceState.state == current.state
                            else matchesMoveSource(source, sourceState, current, target, published, staged.verifiedSize)
                        canRollBack = true
                        if (!unchanged) throw FileInUseException(source.toString())
                        isTried = true
                        source.delete()
                        null
                    }
                    if (recycled != null) {
                        if (!sameBytes(source, target, attributes.size())) throw FileInUseException(source.toString())
                        published.check(target)
                        LinuxCopyMove.withLocalNameLock(source) {
                            if (source.isLinuxPath) ImageFileUnits.requireFolderAvailable(source.toFile())
                            recycled.check(source)
                            source.delete()
                        }
                    }
                } catch (e: Exception) {
                    if (canRollBack && targetWasFree && (e is IOException || e is UnsupportedOperationException)) {
                        removeCopyIfSafe(source, target, published, e, sourceUnchanged = {
                            sourceState.isStill(source, FileSnapshot.read(source), isTried && e !is AccessDeniedException)
                        })
                    }
                    throw e
                }
            }
        }
    }

    /**
     * The same file can be reached in two ways (a server on this very phone, a folder of the system's file picker):
     * deleting the source of such a move would delete its target. An empty file made beside [target] shows it, as it
     * then lies beside [source] too.
     */
    @Throws(IOException::class)
    internal fun requireOtherFile(source: Path, target: Path) {
        if (source.fileName?.toString() != target.fileName?.toString()) return
        if (source == target) {
            throw FileSystemException(source.toString(), target.toString(), "Source and target are the same file")
        }
        var lastExists: FileAlreadyExistsException? = null
        repeat(8) {
            val probe = uniquePartFile(target)
            val journalPath = probe.toJournalString()
            // A taken name is not our probe: keep it out of the journal and never delete it.
            if (probe.exists(LinkOption.NOFOLLOW_LINKS)) {
                lastExists = FileAlreadyExistsException(probe.toString())
                return@repeat
            }
            partFileJournal?.record(journalPath)
            var isOurs = false
            var isGone = false
            try {
                val besideSource = try {
                    probe.createFile()
                    isOurs = true
                    source.resolveSibling(probe.fileName.toString())
                } catch (e: FileAlreadyExistsException) {
                    if (!isOurs) {
                        isGone = true
                        lastExists = e
                        return@repeat
                    }
                    throw e
                } catch (e: IOException) {
                    e.printStackTrace()
                    return
                } catch (e: UnsupportedOperationException) {
                    e.printStackTrace()
                    return
                }
                if (besideSource.exists(LinkOption.NOFOLLOW_LINKS)) {
                    throw FileSystemException(
                        source.toString(), target.toString(), "Source and target are the same file"
                    )
                }
                return
            } finally {
                if (isOurs) {
                    // Retry once; a kill or permanent failure stays in the journal for the next start.
                    for (attempt in 0..1) {
                        try {
                            probe.deleteIfExists()
                            break
                        } catch (e: IOException) {
                            if (attempt == 1) e.printStackTrace()
                        } catch (e: UnsupportedOperationException) {
                            e.printStackTrace()
                            break
                        }
                    }
                }
                if (isGone) partFileJournal?.forget(journalPath) else partFileJournal?.forgetIfGone(journalPath)
            }
        }
        throw lastExists ?: IOException("Cannot create a temporary probe next to $target")
    }

    // The stream providers report their byte count in requireWholeFile. Keep it only
    // for this move, without retaining its path if the transfer fails.
    internal class MoveSource(var first: FileSnapshot)
    private val transfer = ThreadLocal<WeakReference<MoveSource>>()

    internal fun movedFileState(source: Path, read: () -> BasicFileAttributes): MoveSource? =
        FreshFileAttributes.read {
            val attributes = read()
            if (!attributes.isRegularFile) null else MoveSource(FileSnapshot.from(source, attributes))
                .also { transfer.set(WeakReference(it)) }
        }

    private fun sameBytes(source: Path, target: Path, written: Long?): Boolean {
        val expected = source.newInputStream(LinkOption.NOFOLLOW_LINKS).use { fingerprint(it) }
        return (written == null || expected.startsWith("$written:")) &&
            target.newInputStream().use { fingerprint(it) } == expected
    }

    // Only a persistent discrepancy warrants a second download. A change of identity
    // or a failed read leaves both files. Only a proven content mismatch returns false.
    internal fun matchesMoveSource(
        source: Path, before: FileSnapshot, current: FileSnapshot, target: Path, published: FileSnapshot,
        written: Long?, readSource: () -> FileSnapshot = { FileSnapshot.read(source) },
        readTarget: () -> FileSnapshot = { FileSnapshot.read(target) }
    ): Boolean {
        before.checkIdentity(source, current)
        if (before.state == current.state) return true
        val again = readSource()
        before.checkIdentity(source, again)
        if (before.state == again.state) return true
        val same = sameBytes(source, target, written)
        if (!published.matches(target, readTarget())) throw FileInUseException(target.toString())
        before.checkIdentity(source, readSource())
        return same
    }

    internal fun requireUnchanged(
        source: Path, state: MoveSource?, rollback: Rollback, read: () -> BasicFileAttributes
    ) {
        if (state == null) return
        fun current() = FreshFileAttributes.read { FileSnapshot.from(source, read()) }
        if (!matchesMoveSource(source, state.first, current(), rollback.target, rollback.published,
                state.first.verifiedSize, ::current, rollback.read)) {
            throw FileInUseException(source.toString()).also { rollback(it) }
        }
    }

    internal fun requireUnchanged(source: Path, state: Pair<Long?, FileTime?>?, newState: Pair<Long?, FileTime?>?) {
        if (state == null) return
        if (newState == null || state.first != null && state.first != newState.first ||
            state.second != null && state.second != newState.second) {
            throw FileInUseException(source.toString())
        }
    }

    /** Size and time of a file, null for anything else: both change while a recording or a download writes to it. */
    internal fun fileState(attributes: BasicFileAttributes): Pair<Long?, FileTime?>? {
        if (!attributes.isRegularFile) return null
        if (attributes !is ReportedFileMetadata) return attributes.size() to attributes.lastModifiedTime()
        val time = attributes.lastModifiedTime().takeIf { attributes.hasLastModifiedTime }
        return (attributes.reportedSize to time).takeIf { it.first != null || time != null }
    }

    internal class Rollback(
        val target: Path, val published: FileSnapshot, val read: () -> FileSnapshot,
        private val remove: (Exception) -> Unit
    ) {
        operator fun invoke(cause: Exception) = remove(cause)
    }

    /** Capture the published name before checking or attempting to delete the source. */
    internal fun rollbackFor(
        source: Path, target: Path, first: FileSnapshot?,
        readSource: () -> FileSnapshot = { FileSnapshot.read(source) }, read: () -> BasicFileAttributes
    ): Rollback {
        transfer.remove()
        val written = first?.let { it.verifiedSize ?: throw FileInUseException(source.toString()) }
        fun snapshot() = FreshFileAttributes.read { FileSnapshot.from(target, read()) }
        val published = snapshot()
        if (written != null && published.state?.first != written) {
            if (countStored(target, written) != written) throw FileInUseException(target.toString())
            published.checkIdentity(target, snapshot())
        }
        return Rollback(target, published, ::snapshot) { cause ->
            removeCopyIfSafe(source, target, published, cause, {
                first != null && first.isStill(source, readSource(), cause !is AccessDeniedException)
            }, ::snapshot)
        }
    }

    internal fun removeCopyIfSafe(
        source: Path, target: Path, published: FileSnapshot, cause: Exception,
        sourceUnchanged: () -> Boolean = { true }, read: () -> FileSnapshot = { FileSnapshot.read(target) }
    ) {
        // What was copied is gone, even if another file has taken its name since. The URI of a document does not tell
        // whether that happened: then both files stay.
        if (source.isDocumentPath || cause is NoSuchFileException || published.key == null ||
            published.key is Path && published.state == null) return
        try {
            if (!FreshFileAttributes.read { source.exists(LinkOption.NOFOLLOW_LINKS) && sourceUnchanged() }) return
            LinuxCopyMove.duringCleanup {
                LinuxCopyMove.withLocalNameLock(target) {
                    if (!published.matches(target, read())) throw FileInUseException(target.toString())
                    target.delete()
                }
            }
        } catch (e: IOException) {
            cause.addSuppressed(e)
        } catch (e: UnsupportedOperationException) {
            cause.addSuppressed(e)
        }
    }

    /** A transfer can end early without any error; what is missing would be lost once a move deletes [source]. */
    @Throws(IOException::class)
    internal fun requireWholeFile(source: Path, sourceSize: Long, copiedSize: Long) {
        if (copiedSize < sourceSize) {
            throw FileSystemException(
                source.toString(), null, "Only $copiedSize of $sourceSize bytes were transferred"
            )
        }
        transfer.get()?.get()?.let { if (it.first.key === source) it.first = it.first.verified(copiedSize) }
    }

    @Throws(IOException::class)
    private fun copyRegularFileToPart(
        source: Path,
        sourceSize: Long?,
        target: Path,
        openOptions: Array<LinkOption>,
        copyOptions: CopyOptions,
        sync: Boolean,
        previous: FileSnapshot?
    ): FileSnapshot? {
        // For a move, or when the old file goes away next, or the stick may be pulled out once this looks done.
        val destructive = sync || previous != null || CopyPublication.requiresWholeFile(target)
        val mustSync = destructive || copyOptions.replaceExisting || LinuxCopyMove.isRemovable(target.toString())
        fun copyTo(dest: Path, listener: ((Long) -> Unit)?, setOwned: (Boolean) -> Unit): FileSnapshot? {
            val written = source.newInputStream(*openOptions).use { inputStream ->
                val outputStream = dest.newOutputStream(
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE
                )
                try {
                    setOwned(true)
                    val copiedSize = inputStream.copyTo(outputStream, copyOptions.progressIntervalMillis, listener)
                    // Not for a plain copy of a document or a local file: a cloud app may name a size it does not
                    // deliver, and so does the system for its own files (/sys).
                    if (sourceSize != null && (destructive ||
                            !(source.isDocumentPath || source.isContentPath || source.isLinuxPath))) {
                        requireWholeFile(source, sourceSize, copiedSize)
                    }
                    if (mustSync) syncIfLocal(outputStream)
                    copiedSize
                } finally {
                    outputStream.close()
                }
            }
            val staged = if (sync || destructive && dest.isDocumentPath) FileSnapshot.read(dest).verified(written) else null
            if (staged != null && staged.state?.first != written) {
                if (dest.isLinuxPath) throw FileInUseException(dest.toString())
                val stored = try {
                    countStored(dest, written)
                } finally {
                    // The read can span a rename. Never clean up a different file at this name.
                    setOwned(false)
                    staged.checkIdentity(dest, FileSnapshot.read(dest))
                    setOwned(true)
                }
                if (stored < written || sync && stored > written) throw FileInUseException(dest.toString())
            }
            CopyPublication.confirmSize(target, written)
            // The stream of a local file does not tell its descriptor; any other one writes out the whole file as well.
            if (mustSync && dest is LinuxPath) LinuxCopyMove.syncFile(dest.toByteString())
            return staged
        }
        fun copyToTarget(listener: ((Long) -> Unit)?): FileSnapshot? {
            var isCreated = false
            var isCopied = false
            try {
                val staged = copyTo(target, listener) { isCreated = it }
                isCopied = true
                return staged
            } finally {
                if (isCreated && !isCopied) deleteQuietly(target)
            }
        }
        if (isRenameRefused(target) && target.notExists(LinkOption.NOFOLLOW_LINKS)) {
            return copyToTarget(copyOptions.progressListener)
        }
        var lastExists: FileAlreadyExistsException? = null
        repeat(8) { attempt ->
            // Also a new file: a killed copy must not leave a truncated file under the real name.
            val dest = if (attempt == 0) partFile(target) else uniquePartFile(target)
            val journalPath = dest.toJournalString()
            // A name that is taken is not this copy's part file: it must never get a record, or
            // a kill right after would let the cleanup delete a file Ordo did not create.
            if (dest.exists(LinkOption.NOFOLLOW_LINKS)) {
                lastExists = FileAlreadyExistsException(dest.toString())
                return@repeat
            }
            partFileJournal?.record(journalPath)
            var created = false
            var copied = false
            var isGone = false
            try {
                var staged = copyTo(dest, copyOptions.progressListener) { owned ->
                    created = owned
                    isGone = !owned
                }
                // Only after both are closed: network streams report a failed transfer there.
                copied = true
                try {
                    namePart(source.takeIf { sync }, dest, target, previous)
                } catch (e: RenameRefusedException) {
                    // Its bytes were counted already.
                    staged = copyToTarget(null)
                }
                isGone = true
                return staged
            } catch (e: FileAlreadyExistsException) {
                if (!created) {
                    // Somebody else's.
                    isGone = true
                    lastExists = e
                    return@repeat
                }
                throw e
            } finally {
                if (created && !copied) {
                    deleteQuietly(dest)
                }
                if (isGone) partFileJournal?.forget(journalPath) else partFileJournal?.forgetIfGone(journalPath)
            }
        }
        throw lastExists ?: IOException("Cannot create a temporary copy next to $target")
    }

    internal fun countStored(path: Path, expected: Long): Long = path.newInputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        var size = 0L
        while (size <= expected) {
            if (Thread.interrupted()) throw InterruptedIOException()
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) throw FileInUseException(path.toString())
            size += count
        }
        size
    }

    /** A move deletes the source next, so the copy must be on disk; a network upload is final on close. */
    internal fun syncIfLocal(outputStream: OutputStream) {
        var stream = outputStream
        while (stream is DelegateOutputStream) {
            stream = stream.outputStream
        }
        val fd = (stream as? FileOutputStream)?.fd ?: return
        try {
            fd.sync()
        } catch (e: SyncFailedException) {
            // It does not say why, so the system is asked once more. The system tells a write error only once: only "this
            // cannot be synced" is no error, for a pipe (a cloud document), whose provider takes over on close.
            val errno = try {
                Os.fsync(fd)
                throw e
            } catch (e2: ErrnoException) {
                e2.errno
            }
            if (errno != OsConstants.EINVAL && errno != OsConstants.ENOTSUP && errno != OsConstants.ENOSYS) throw e
        }
    }

    private const val NAME_MAX = 255

    // Through the system two jobs can both find a name free and both get it, one as "name (1)": there each has its own.
    private fun isSharedName(target: Path): Boolean = target.isDocumentPath || VolumeAccess.volumeOf(target) != null

    internal fun partFile(target: Path): Path =
        if (isSharedName(target)) uniquePartFile(target) else sidecarFile(target, "part", null)

    internal fun uniquePartFile(target: Path): Path =
        sidecarFile(target, "part", uniqueSidecarId())

    internal fun isPartFileName(name: String): Boolean =
        PART_FILE_NAME.matches(name)
            || (name.startsWith(PART_PREFIX) && name.length > PART_PREFIX.length)
            || (name.startsWith(RESTORE_PART_PREFIX) && name.endsWith(RESTORE_PART_SUFFIX))

    // ".photo.jpg.ordo-part", and with the id of [uniquePartFile] ".photo.jpg.ordo-part-1b2c3d4e".
    private val PART_FILE_NAME = Regex("""\..+\.ordo-part(-[0-9a-f]+)?""", RegexOption.DOT_MATCHES_ALL)

    internal const val PART_PREFIX = ".ordo-part-"

    /** The part files of a backup's restore (RestoreEntrySink). */
    internal const val RESTORE_PART_PREFIX = ".ordo-restore-"
    internal const val RESTORE_PART_SUFFIX = ".part"

    internal fun backupFile(target: Path): Path =
        if (isSharedName(target)) uniqueBackupFile(target) else sidecarFile(target, "bak", null)

    // A single FAT directory entry, even when the original has a long name.
    internal fun duplicateBackup(target: Path): Path =
        if (target.isDocumentPath) awayFile(target)
        else target.resolveSibling("D" + uniqueSidecarId().padStart(8, '0').takeLast(7).uppercase() + ".ORD")

    private val DUPLICATE_BACKUP = Regex("""D[0-9A-F]{7}\.ORD""")

    /** [path] may be a plain path or a URI; the mark is the same in both. */
    internal fun isBackupFileName(path: String): Boolean =
        path.substringAfterLast('/').let { it.startsWith(".") && ".ordo-bak" in it || DUPLICATE_BACKUP.matches(it) }

    internal fun uniqueBackupFile(target: Path): Path =
        if (target.isDocumentPath) awayFile(target) else sidecarFile(target, "bak", uniqueSidecarId())

    /**
     * Where the document [target] is for a moment. Chance alone makes the name, so that whatever has it later is that
     * document, and nothing in it is an extension Android knows and would add another one to.
     */
    internal fun awayFile(target: Path): Path = target.resolveSibling(".ordo-bak-" + uniqueSidecarId())

    /** [path] as in [isBackupFileName]. Versions before 1.5.2 had other names, which tell less. */
    internal fun isAwayFile(path: Any): Boolean = AWAY_FILE.matches(path.toString().substringAfterLast('/'))

    private val AWAY_FILE = Regex("""\.ordo-bak-[0-9a-f]{16}""")

    private val random = SecureRandom()

    private fun uniqueSidecarId(): String = "%016x".format(Locale.ROOT, random.nextLong())

    private fun sidecarFile(target: Path, kind: String, id: String?): Path {
        val name = target.fileName?.toString()
            ?: throw IOException("Cannot copy to $target without a file name")
        return target.resolveSibling(sidecarName(name, kind, id))
    }

    /** The name of [uniqueBackupFile] for a file called [name]. */
    internal fun uniqueBackupName(name: String): String = sidecarName(name, "bak", uniqueSidecarId())

    private fun sidecarName(name: String, kind: String, id: String?): String {
        val suffix = if (id != null) ".ordo-$kind-$id" else ".ordo-$kind"
        val longName = ".$name$suffix"
        if (longName.toByteArray(Charsets.UTF_8).size <= NAME_MAX) {
            return longName
        }
        return ".ordo-$kind-${id ?: Integer.toHexString(name.hashCode())}"
    }

    /**
     * Copies over the existing non-directory [target] of a network provider: its own [copy] writes a new
     * part file next to the target, which replaces the target only once it is complete.
     */
    @Throws(IOException::class)
    fun copyReplacing(target: Path, copyOptions: CopyOptions, copy: (Path, CopyOptions) -> Unit) {
        try {
            // Not read anew: the user agreed to replace the file that was there then.
            val previous = if (target.isDocumentPath) replacementTarget(target) else FileSnapshot.existing(target)
            throughPart(target, previous) { part -> copy(part, partOptions(copyOptions)) }
        } catch (e: RenameRefusedException) {
            // The old file is gone by now.
            copy(target, partOptions(copyOptions))
        }
    }

    /** The options for writing a part file: always a new file. */
    internal fun partOptions(copyOptions: CopyOptions): CopyOptions =
        CopyOptions(
            false, copyOptions.copyAttributes, false, copyOptions.noFollowLinks,
            copyOptions.progressIntervalMillis, copyOptions.progressListener
        )

    /**
     * Lets [write] create a new file under a part name; it gets the name of [target] only once it is complete. Where the
     * server does not let it, [write] makes the target itself. A half target is then its own to remove: only [write]
     * knows whether the file there is the one it created.
     */
    @Throws(IOException::class)
    fun createThroughPart(target: Path, write: (Path) -> Unit) {
        if (target.exists(LinkOption.NOFOLLOW_LINKS)) {
            throw FileAlreadyExistsException(target.toString())
        }
        if (!isRenameRefused(target)) {
            try {
                throughPart(target, null, write)
                return
            } catch (e: RenameRefusedException) {
                // The part file is gone again, see below.
            }
        }
        write(target)
    }

    /**
     * Folders of servers whose account may upload but not rename, as some drop boxes have it: there a file cannot get its
     * name afterwards, so it is written under it at once. Only for as long as Ordo runs, the rights may change.
     */
    private val renameRefused = ConcurrentHashMap.newKeySet<Path>()

    private fun isRenameRefused(target: Path): Boolean = target.parent.let { it != null && it in renameRefused }

    /** A complete part file could not get the free name [target], and never will for this account. */
    private class RenameRefusedException(target: Path, cause: FileSystemException) :
        FileSystemException(target.toString(), null, cause.message) {
        init {
            initCause(cause)
        }
    }

    /** Gives the complete file [part] the name [target], see [replaceWithPart]; a clear "no" to that name is told apart. */
    private fun namePart(movedSource: Path?, part: Path, target: Path, previous: FileSnapshot?) {
        try {
            var started = false
            fun publish() {
                CopyPublication.publish(target.toString(), part) {
                    started = true
                    replaceWithPart(movedSource, part, target, CopyPublication.confirmed(target) ?: previous)
                }
            }
            try {
                if (target.isLinuxPath) {
                    CopyPublication.beforeLocalRename(target)
                    // replaceAside probes the source after the old target steps aside. A provider
                    // can block here, so reserve the name and let each local rename lock itself.
                    if (previous != null && movedSource != null && !movedSource.isLinuxPath) {
                        InPlaceWriteJournal.withReservation(target) { publish() }
                    } else LinuxCopyMove.withNameLock {
                        InPlaceWriteJournal.requireAvailable(target)
                        publish()
                    }
                } else {
                    // Remote renames have no local lock wait to notice a cancel during sync.
                    if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                    publish()
                }
            } catch (e: Exception) {
                // Until replaceWithPart takes ownership this is still our completed part,
                // even if we were cancelled before entering the critical section.
                if (!started) deleteQuietly(part, e)
                throw e
            }
        } catch (e: FileSystemException) {
            val isRefused = e is AccessDeniedException || (e.cause as? NegativeReplyCodeException)?.isRefusal == true
            val parent = target.parent
            // On a card every app can rename; without it nothing is written under the real name.
            val isStorage = target is DocumentResolver.Path && DocumentResolver.isStorage(target)
            if (!isRefused || target.isLinuxPath || isStorage || parent == null || !target.notExists(LinkOption.NOFOLLOW_LINKS)) throw e
            renameRefused.add(parent)
            throw RenameRefusedException(target, e)
        }
    }

    private fun throughPart(target: Path, previous: FileSnapshot?, write: (Path) -> Unit) {
        val part = uniquePartFile(target)
        // A name that is taken is not this copy's part file and must never be recorded or deleted.
        if (part.exists(LinkOption.NOFOLLOW_LINKS)) {
            throw FileAlreadyExistsException(part.toString())
        }
        val journalPath = part.toJournalString()
        partFileJournal?.record(journalPath)
        var mayBeLeft = true
        try {
            try {
                write(part)
            } catch (e: FileAlreadyExistsException) {
                // Someone else made a file of that name just now.
                mayBeLeft = false
                throw e
            } catch (e: Exception) {
                deleteQuietly(part, e)
                throw e
            }
            namePart(null, part, target, previous)
            mayBeLeft = false
        } finally {
            // Without a connection it could not be deleted: its record stays for the cleanup.
            if (mayBeLeft) partFileJournal?.forgetIfGone(journalPath) else partFileJournal?.forget(journalPath)
        }
    }

    /**
     * Moves [source] over the existing non-directory [target] of the same provider. The target is renamed
     * aside first and only deleted once the source is in its place; without renames the source is copied
     * through a part file instead.
     */
    @Throws(IOException::class)
    fun moveReplacing(source: Path, target: Path, sourceSize: Long, copyOptions: CopyOptions) {
        val previous = FileSnapshot.existing(target)
        try {
            replaceWithPart(source, source, target, previous, false)
            copyOptions.progressListener?.invoke(sourceSize)
            return
        } catch (e: IOException) {
            // A source that is gone cannot be copied either, see [replaceAside].
            if (copyOptions.atomicMove || e is InterruptedIOException || e is NoSuchFileException ||
                e is FileInUseException || e is OldFileKeptException) {
                throw e
            }
        }
        moveByCopy(source, target, copyOptions, previous)
    }

    private fun replaceWithPart(
        movedSource: Path?,
        temp: Path,
        target: Path,
        previous: FileSnapshot?,
        deleteTempOnFailure: Boolean = true
    ) {
        try {
            if (previous != null) {
                replaceAside(movedSource, target, previous) { moveWithoutReplace(temp, target) }
            } else {
                // Without a target there is nothing to set aside: a file of that name is an older version left by a
                // replace that was cut off, or not Ordo's at all.
                moveWithoutReplace(temp, target)
            }
        } catch (e: OldFileKeptException) {
            throw e
        } catch (e: Exception) {
            if (deleteTempOnFailure) deleteQuietly(temp, e)
            throw e
        }
    }

    private fun FileSnapshot.requireReplaceable(target: Path): Boolean {
        val current = FileSnapshot.existing(target) ?: return false
        if (key == null && state == null || !FileSnapshot.unchanged(target, this)) throw FileInUseException(target.toString())
        return true
    }

    // DocumentCopyMove puts the old file aside before calling DocumentResolver.copy.
    // The free name alone can no longer tell that copy from a plain export.
    private val replacingDocument = ThreadLocal<Pair<Path, FileSnapshot?>>()

    internal fun isReplacingDocument(target: Path) =
        replacingDocument.get()?.let { it.first == target && it.second != null } == true

    internal fun <T> withDocumentTarget(target: Path, previous: FileSnapshot?, action: () -> T): T {
        val outer = replacingDocument.get()
        replacingDocument.set(target to previous)
        try {
            return action()
        } finally {
            replacingDocument.set(outer)
        }
    }

    private fun replacementTarget(target: Path): FileSnapshot {
        val initial = replacingDocument.get()
        if (initial?.first == target) return initial.second ?: throw FileInUseException(target.toString())
        return FileSnapshot.read(target)
    }

    /** The old file could not get its name back; [replaceJournal] knows where it is. */
    private class OldFileKeptException(target: Path, backup: Path, cause: Exception) : FileSystemException(
        target.toString(), null, "The old file is kept as ${backup.fileName}. $cause"
    ) {
        init {
            initCause(cause)
        }
    }

    /**
     * Renames the existing [target] aside, runs [replace], which puts the new file in its place, and deletes the old
     * file only after that. When [replace] fails, the old file gets its name back. [movedSource] is the file that is
     * deleted after a move, null for a copy.
     */
    @Throws(IOException::class)
    internal fun <T> replaceAside(
        movedSource: Path?, target: Path, previous: FileSnapshot? = null, replace: (backup: Path) -> T
    ): T {
        val expected = previous ?: replacementTarget(target)
        var backup = backupFile(target)
        var journalRecord = ""
        var lastExists: FileAlreadyExistsException? = null
        for (attempt in 0 until 8) {
            backup = if (attempt == 0) backupFile(target) else uniqueBackupFile(target)
            journalRecord = PartFileJournal.replaceRecord(target.toJournalString(), backup.toJournalString())
            // Without its record a document does not step aside: nobody could tell later where it belongs.
            if (target.isDocumentPath) replaceJournal?.recordRequired(journalRecord) else replaceJournal?.record(journalRecord)
            var attempted = false
            try {
                LinuxCopyMove.withLocalNameLock(target) {
                    if (expected.requireReplaceable(target)) {
                        attempted = true
                        moveWithoutReplace(target, backup)
                    }
                }
            } catch (e: FileAlreadyExistsException) {
                replaceJournal?.forget(journalRecord)
                lastExists = e
                continue
            } catch (e: Exception) {
                // Its answer may be lost while the file did step aside: then the record brings it back. A document is
                // looked for at once: until the next start its owner would see no file at all.
                if (attempted && target.isDocumentPath) takeBack(target, backup, journalRecord, e)
                else if (attempted) replaceJournal?.release(journalRecord) else replaceJournal?.forget(journalRecord)
                throw e
            }
            if (!attempted) {
                replaceJournal?.forget(journalRecord)
                if (previous != null || target.isDocumentPath) return replace(backup)
                throw NoSuchFileException(target.toString())
            }
            lastExists = null
            break
        }
        lastExists?.let { throw it }
        val result = try {
            // One file under two paths (a linked folder, two shares, a folder opened through another app): the source
            // has stepped aside with the target, and replacing it with itself would end in deleting it.
            if (movedSource?.notExists(LinkOption.NOFOLLOW_LINKS) == true) {
                throw NoSuchFileException(movedSource.toString(), target.toString(), "The source is gone")
            }
            if (target.isDocumentPath) {
                withDocumentTarget(target, expected) { replace(backup) }
            } else replace(backup)
        } catch (e: Exception) {
            if (target.isDocumentPath) {
                takeBack(target, backup, journalRecord, e)
                throw e
            }
            try {
                LinuxCopyMove.duringCleanup { moveWithoutReplace(backup, target) }
            } catch (e2: Exception) {
                // The record stays, so the next start can put it back once the server answers again.
                replaceJournal?.release(journalRecord)
                if (e is InterruptedIOException) {
                    e.addSuppressed(e2)
                    throw e
                }
                throw OldFileKeptException(target, backup, e).apply { addSuppressed(e2) }
            }
            replaceJournal?.forget(journalRecord)
            throw e
        }
        // As LinuxCopyMove.renamePartLocked: the old file first, then its record. A record is never kept for one that
        // could not be deleted: it would put the old file back once the new one is deleted or moved away. Only a
        // document that is still there gets a name its owner can see, with the next start.
        deleteQuietly(backup)
        if (target.isDocumentPath && !backup.notExists()) replaceJournal?.release(journalRecord)
        else replaceJournal?.forget(journalRecord)
        return result
    }

    private fun takeBack(target: Path, backup: Path, journalRecord: String, cause: Exception) {
        val left = takeBack(journalRecord, target, backup) ?: return
        if (cause !is InterruptedIOException) throw OldFileKeptException(target, backup, cause).apply { addSuppressed(left) }
        cause.addSuppressed(left)
    }

    /**
     * For a [target] that exists: true when that was only [source] itself, found by a server that ignores upper and
     * lower case, and it has its new name now. It takes a name in between, since servers refuse a name that exists or
     * delete the file that has it.
     */
    @Throws(IOException::class)
    internal fun renameInOtherCase(source: Path, target: Path): Boolean {
        val oldName = source.fileName?.toString() ?: return false
        val newName = target.fileName?.toString() ?: return false
        if (oldName == newName || !oldName.equals(newName, true) || source.parent != target.parent) return false
        // Only the list of names tells it from a second file on a server that does not ignore case.
        val names = source.parent.newDirectoryStream().use { files -> files.map { it.fileName.toString() } }
        if (oldName !in names || newName in names) return false
        replaceAside(null, source) { moveWithoutReplace(it, target) }
        return true
    }

    private fun moveWithoutReplace(source: Path, target: Path) {
        try {
            source.moveTo(target, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            // A Linux part is already in its final directory. Falling back here could
            // stream it a second time while namePart holds the publishing lock.
            if (target.isLinuxPath) throw e
            source.moveTo(target)
        } catch (e: UnsupportedOperationException) {
            if (target.isLinuxPath) throw e
            source.moveTo(target)
        }
    }

    private fun deleteQuietly(path: Path, cause: Exception? = null) {
        try {
            LinuxCopyMove.duringCleanup { path.deleteIfExists() }
        } catch (e: IOException) {
            cause?.addSuppressed(e) ?: e.printStackTrace()
        } catch (e: UnsupportedOperationException) {
            cause?.addSuppressed(e) ?: e.printStackTrace()
        }
    }
}

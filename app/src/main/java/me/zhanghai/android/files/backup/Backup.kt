/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.core.content.edit
import androidx.lifecycle.MutableLiveData
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.contentResolver
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.filejob.isJobCancel
import me.zhanghai.android.files.provider.content.resolver.Resolver
import me.zhanghai.android.files.provider.content.resolver.ResolverException
import me.zhanghai.android.files.util.getQuantityString
import org.json.JSONArray
import org.json.JSONException

private const val SKIPPED_NAMES_MAX = 5

/** Says how many files are missing in a backup and names the first of them. */
fun skippedFilesText(context: Context, skipped: List<String>): String {
    var names = skipped.take(SKIPPED_NAMES_MAX).joinToString("\n")
    if (skipped.size > SKIPPED_NAMES_MAX) {
        names += "\n…"
    }
    return context.getQuantityString(R.plurals.backup_done_skipped_format, skipped.size, skipped.size, names)
}

sealed class BackupStatus {
    object Idle : BackupStatus()

    /** [progress] is in percent, or -1 while the files are still being counted. */
    class Running(val jobId: Int, val progress: Int, val fileName: String?) : BackupStatus()

    /** [skipped] are the files that could not be read and are missing in the backup. */
    class Done(val fileCount: Int, val size: Long, val skipped: List<String>) : BackupStatus()

    /**
     * [detail] is null when there was nothing to back up. [isLarge] hints at the 4 GB file limit of
     * FAT32 drives. [message] replaces the general explanation when the cause is known.
     */
    class Failed(
        val detail: String?,
        val isLarge: Boolean,
        val message: String? = null
    ) : BackupStatus()

    class RestoreChecking(val jobId: Int, val source: Uri) : BackupStatus()

    class RestoreNeedsPassword(val source: Uri) : BackupStatus()

    /** [password] stays only in process memory until the user confirms or leaves this preview. */
    class RestorePreview(
        val source: Uri,
        val password: String?,
        val fileCount: Int,
        val size: Long,
        val vaultFileCount: Int
    ) : BackupStatus()

    /** [progress] is in percent; [fileName] is null before the first normal file is read. */
    class RestoreRunning(val jobId: Int, val progress: Int, val fileName: String?) : BackupStatus()

    /** The counts include the [vaultRestored] files that went back into the vault; [vaultSkipped] were left out. */
    class RestoreDone(
        val restored: Int,
        val skipped: Int,
        val failed: Int,
        val vaultSkipped: Int,
        val vaultRestored: Int = 0
    ) : BackupStatus()

    class RestoreFailed(
        val source: Uri?,
        val passwordRequired: Boolean,
        val message: String,
        val restored: Int = 0,
        val skipped: Int = 0,
        val failed: Int = 0,
        val vaultSkipped: Int = 0
    ) : BackupStatus()
}

/** Outlives the backup screen, so the result is still there when the user comes back. */
object BackupStatusLiveData : MutableLiveData<BackupStatus>(BackupStatus.Idle)

/**
 * Idle and a newer job both count as having moved on, so a check or backup that finishes after
 * cancel must not publish its result.
 */
internal fun screenStillShowsJob(currentJobId: Int?, jobId: Int): Boolean =
    currentJobId == jobId

/**
 * Removes the file the picker made for a backup that was not written. The picker can also hand out a file that
 * already holds data, such as an older backup; that one is left alone.
 */
fun deleteDocumentIfEmpty(uri: Uri) {
    val size = try {
        Resolver.getSize(uri)
    } catch (e: ResolverException) {
        e.printStackTrace()
        null
    }
    if (size == 0L) {
        try {
            DocumentsContract.deleteDocument(contentResolver, uri)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}

private const val KEY_UNFINISHED_BACKUP = "backup_unfinished_target"
private const val MAX_UNFINISHED_BACKUPS = 8

// The cleanup at app start and a backup change the list at the same time; neither may write back what the other removed
// or drop what it added.
private val unfinishedBackupsLock = Any()

private const val URI_PERMISSIONS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

/**
 * Remembers [uri] while it holds part of a backup, so the next start removes it if the process is killed meanwhile.
 * Only for a document Ordo has cut: before that it may still be an older backup.
 */
fun markBackupUnfinished(uri: Uri) {
    // The picker's grant ends with the process; the start after a kill needs its own to delete the document.
    try {
        contentResolver.takePersistableUriPermission(uri, URI_PERMISSIONS)
    } catch (e: SecurityException) {
        e.printStackTrace()
    }
    // commit: the record must be on disk before the ZIP grows.
    synchronized(unfinishedBackupsLock) { writeUnfinishedBackups(unfinishedBackups() - uri + uri) }
}

// Several: one whose stick is away stays while the next backup runs. As JSON, since the URI comes from another app and
// may hold any separator: a part of it must never be taken for a document to delete.
private fun unfinishedBackups(): List<Uri> {
    val value = defaultSharedPreferences.getString(KEY_UNFINISHED_BACKUP, null) ?: return emptyList()
    val uris = try {
        JSONArray(value).let { array -> List(array.length()) { array.getString(it) } }
    } catch (e: JSONException) {
        // Until 1.3.8 the one URI itself.
        listOf(value)
    }
    return uris.map { Uri.parse(it) }
}

private fun writeUnfinishedBackups(uris: List<Uri>) {
    // A stick that never comes back: the oldest go, or their records and permissions would pile up.
    uris.dropLast(MAX_UNFINISHED_BACKUPS).forEach { releasePermission(it) }
    defaultSharedPreferences.edit(commit = true) {
        putString(KEY_UNFINISHED_BACKUP, JSONArray(uris.takeLast(MAX_UNFINISHED_BACKUPS).map { it.toString() }).toString())
    }
}

private fun releasePermission(uri: Uri) {
    try {
        contentResolver.releasePersistableUriPermission(uri, URI_PERMISSIONS)
    } catch (e: SecurityException) {
        // Not taken.
    }
}

/** Forgets [uri] once its backup is complete or deleted. */
fun markBackupFinished(uri: Uri) {
    // commit: a record that outlived a complete backup would delete it at the next start.
    synchronized(unfinishedBackupsLock) {
        val unfinished = unfinishedBackups()
        if (uri in unfinished) writeUnfinishedBackups(unfinished - uri)
    }
    releasePermission(uri)
}

/**
 * At app start, before any backup runs: deletes the half ZIP of a backup whose process was killed. A document that
 * ends like a complete ZIP, or that cannot be read, stays.
 */
fun deleteUnfinishedBackup() {
    unfinishedBackups().forEach { deleteUnfinishedBackup(it) }
}

private fun deleteUnfinishedBackup(uri: Uri) {
    try {
        val pfd = contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("Cannot open $uri")
        val isComplete = ParcelFileDescriptor.AutoCloseInputStream(pfd).use { input ->
            val channel = input.channel
            val size = channel.size()
            val complete = channel.isCompleteBackup(size)
            if (channel.size() != size) {
                throw IOException("$uri changed while checking")
            }
            complete
        }
        if (!isComplete && !DocumentsContract.deleteDocument(contentResolver, uri)) {
            throw IOException("Cannot delete $uri")
        }
    } catch (e: Exception) {
        // The stick it lies on is not plugged in, for one: the record stays for a later start.
        e.printStackTrace()
        return
    }
    markBackupFinished(uri)
}

private const val ZIP_END_SIZE = 22
private const val ZIP_END_SEARCH_SIZE = 22L + 65_535
private const val ZIP_CENTRAL_HEADER_SIGNATURE = 0x02014b50L
private const val ZIP_END_SIGNATURE = 0x06054b50L
private const val ZIP64_END_SIGNATURE = 0x06064b50L
private const val ZIP64_LOCATOR_SIGNATURE = 0x07064b50L
private const val ZIP64_END_SIZE = 56
private const val ZIP64_LOCATOR_SIZE = 20
private const val ZIP16_MAX = 0xFFFF
private const val ZIP32_MAX = 0xFFFFFFFFL

private fun FileChannel.isCompleteBackup(size: Long): Boolean {
    if (size < ZIP_END_SIZE) return false
    val tailSize = minOf(size, ZIP_END_SEARCH_SIZE).toInt()
    val tail = readBytes(size - tailSize, tailSize)
    val endOffsetInTail = tail.findZipEnd() ?: return false
    val endOffset = size - tailSize + endOffsetInTail
    val diskNumber = tail.u16(endOffsetInTail + 4)
    val centralDirectoryDisk = tail.u16(endOffsetInTail + 6)
    val entriesOnDisk = tail.u16(endOffsetInTail + 8)
    val totalEntries = tail.u16(endOffsetInTail + 10)
    val centralDirectorySize = tail.u32(endOffsetInTail + 12)
    val centralDirectoryOffset = tail.u32(endOffsetInTail + 16)
    val usesZip64 = diskNumber == ZIP16_MAX || centralDirectoryDisk == ZIP16_MAX ||
        entriesOnDisk == ZIP16_MAX || totalEntries == ZIP16_MAX ||
        centralDirectorySize == ZIP32_MAX || centralDirectoryOffset == ZIP32_MAX
    val centralDirectory: Pair<Long, Long>
    val centralDirectoryEnd: Long
    if (usesZip64) {
        val locatorOffset = endOffset - ZIP64_LOCATOR_SIZE
        if (locatorOffset < 0) return false
        val locator = readBytes(locatorOffset, ZIP64_LOCATOR_SIZE)
        if (locator.u32(0) != ZIP64_LOCATOR_SIGNATURE || locator.u32(4) != 0L || locator.u32(16) != 1L) {
            return false
        }
        val end64Offset = locator.u64(8) ?: return false
        if (end64Offset > locatorOffset - ZIP64_END_SIZE) return false
        val end64 = readBytes(end64Offset, ZIP64_END_SIZE)
        if (end64.u32(0) != ZIP64_END_SIGNATURE) return false
        val recordSize = end64.u64(4) ?: return false
        if (recordSize < 44 || recordSize > locatorOffset - end64Offset - 12) return false
        if (end64.u32(16) != 0L || end64.u32(20) != 0L) return false
        val entriesOnDisk64 = end64.u64(24) ?: return false
        val totalEntries64 = end64.u64(32) ?: return false
        if (entriesOnDisk64 != totalEntries64) return false
        val size64 = end64.u64(40) ?: return false
        val offset64 = end64.u64(48) ?: return false
        centralDirectory = offset64 to size64
        centralDirectoryEnd = end64Offset
    } else {
        if (diskNumber != 0 || centralDirectoryDisk != 0 || entriesOnDisk != totalEntries) return false
        centralDirectory = centralDirectoryOffset to centralDirectorySize
        centralDirectoryEnd = endOffset
    }
    val (offset, directorySize) = centralDirectory
    if (directorySize < 4 || centralDirectoryEnd < offset || centralDirectoryEnd - offset < directorySize) {
        return false
    }
    return readBytes(offset, 4).u32(0) == ZIP_CENTRAL_HEADER_SIGNATURE
}

private fun ByteArray.findZipEnd(): Int? {
    if (size < ZIP_END_SIZE) return null
    for (offset in size - ZIP_END_SIZE downTo 0) {
        if (u32(offset) == ZIP_END_SIGNATURE && u16(offset + 20) == size - ZIP_END_SIZE - offset) {
            return offset
        }
    }
    return null
}

private fun FileChannel.readBytes(position: Long, length: Int): ByteArray {
    val buffer = ByteBuffer.allocate(length)
    position(position)
    while (buffer.hasRemaining()) {
        if (read(buffer) <= 0) throw EOFException()
    }
    return buffer.array()
}

private fun ByteArray.u16(offset: Int): Int =
    (this[offset].toInt() and 0xFF) or ((this[offset + 1].toInt() and 0xFF) shl 8)

private fun ByteArray.u32(offset: Int): Long =
    u16(offset).toLong() or (u16(offset + 2).toLong() shl 16)

private fun ByteArray.u64(offset: Int): Long? {
    var value = 0L
    for (index in 7 downTo 0) {
        value = (value shl 8) or (this[offset + index].toLong() and 0xFFL)
    }
    return value.takeIf { it >= 0 }
}

/** Entry names mirror the folders on the device, so a restored backup looks familiar. */
fun backupEntryName(path: String, storageRoot: String): String {
    // The vault keeps the path a file was moved from, which may be an alias of the storage root ("/sdcard/…"):
    // without mapping it, the backup named it "sdcard/…" and the restore put it into a folder called "sdcard".
    val alias = STORAGE_ROOT_ALIASES.firstOrNull { path == it || path.startsWith("$it/") }
    val canonical = if (alias != null) storageRoot + path.removePrefix(alias) else path
    return canonical.removePrefix("$storageRoot/").removePrefix("/")
}

/** Paths Android offers for the primary shared storage besides /storage/emulated/<user>. */
internal val STORAGE_ROOT_ALIASES = listOf("/sdcard", "/storage/self/primary", "/mnt/sdcard")

/**
 * Only names the restore accepts go into a backup, so every backup Ordo writes can be restored, and only vault files
 * go into the vault folder.
 */
fun isRestorableBackupEntry(name: String, isVault: Boolean = false): Boolean =
    try {
        restoreEntryPath(name).isVault == isVault
    } catch (e: IllegalArgumentException) {
        false
    }

/** Keeps two entries from overwriting each other when the backup is unpacked. */
fun uniqueEntryName(name: String, usedNames: MutableSet<String>): String {
    var uniqueName = name
    var number = 2
    while (!usedNames.add(uniqueName)) {
        val fileName = name.substringAfterLast('/')
        val dotIndex = fileName.lastIndexOf('.')
        val cut = if (dotIndex > 0) name.length - fileName.length + dotIndex else name.length
        uniqueName = "${name.substring(0, cut)} ($number)${name.substring(cut)}"
        ++number
    }
    return uniqueName
}

/** A folder inside another selected folder would be written twice. */
fun withoutNestedFolders(folders: List<String>): List<String> =
    folders.distinct().filter { folder -> folders.none { folder.startsWith("$it/") } }

/** A file that failed while it was read into the backup. Its entry is already started, so the backup stops. */
class BackupSourceException(val fileName: String, cause: IOException) : IOException(cause)

/**
 * Marks read failures, so an unreadable file can be told apart from a failing target. Stops at the size announced
 * in the archive, which also keeps a backup saved into a folder it backs up from reading itself forever. A file that
 * ends before that size fails too, as its entry would be cut short.
 */
class BackupSourceStream(
    private val inputStream: InputStream,
    private var remainingSize: Long,
    private val fileName: String
) : InputStream() {
    @Throws(IOException::class)
    override fun read(): Int {
        val buffer = ByteArray(1)
        return if (read(buffer, 0, 1) == -1) -1 else buffer[0].toInt() and 0xFF
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (remainingSize <= 0) {
            return -1
        }
        val size = try {
            inputStream.read(buffer, offset, minOf(length.toLong(), remainingSize).toInt())
        } catch (e: IOException) {
            if (e is InterruptedIOException && e.isJobCancel()) throw e
            throw BackupSourceException(fileName, e)
        }
        if (size < 0) {
            throw BackupSourceException(fileName, EOFException("$remainingSize bytes missing"))
        }
        remainingSize -= size
        return size
    }

    @Throws(IOException::class)
    override fun close() {
        inputStream.close()
    }
}

internal const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
// The paths behind the shared storage that a file descriptor can show (FUSE, its lower file system, SD cards).
private val EMULATED_PATH = Regex("""^/(?:data/media|mnt/(?:user|pass_through|installer|androidwritable)/\d+/emulated)/(\d+)/(.*)$""")
private val MEDIA_RW_PATH = Regex("""^/mnt/media_rw/([^/]+)/(.*)$""")

/**
 * The file paths (as the backup's folder walk spells them, under /storage) that the backup's own target document
 * can be: from the document id of Android's storage provider ("primary:Backups/x.zip") and from the path of an open
 * file descriptor of it. A backup saved into a folder it backs up must leave itself out.
 */
fun backupTargetPaths(authority: String?, documentId: String?, fdPath: String?, storageRoot: String): Set<String> {
    val paths = mutableSetOf<String>()
    if (authority == EXTERNAL_STORAGE_AUTHORITY && documentId != null && ':' in documentId) {
        val root = documentId.substringBefore(':')
        val relative = documentId.substringAfter(':').trim('/')
        val base = if (root == "primary") storageRoot else "/storage/$root"
        if (relative.isNotEmpty()) paths += "${base.trimEnd('/')}/$relative"
    }
    if (fdPath != null && fdPath.startsWith("/")) { // not "pipe:[…]" of a cloud provider
        paths += EMULATED_PATH.matchEntire(fdPath)?.let { "/storage/emulated/${it.groupValues[1]}/${it.groupValues[2]}" }
            ?: MEDIA_RW_PATH.matchEntire(fdPath)?.let { "/storage/${it.groupValues[1]}/${it.groupValues[2]}" }
            ?: fdPath
    }
    return paths
}

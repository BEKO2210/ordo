/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.filejob

import me.zhanghai.android.files.settings.FolderColors
import me.zhanghai.android.files.settings.HiddenFromView
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ai.CommandRunner

import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.OpenableColumns
import android.provider.DocumentsContract
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructStat
import android.text.format.DateUtils
import android.widget.Toast
import androidx.annotation.AnyRes
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.util.UUID
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.net.SocketTimeoutException
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.Instant
import java.nio.channels.Channels
import java.nio.charset.StandardCharsets
import java8.nio.channels.FileChannel
import java8.nio.file.DirectoryNotEmptyException
import java8.nio.file.AccessDeniedException
import java8.nio.file.CopyOption
import java8.nio.file.DirectoryIteratorException
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.FileVisitResult
import java8.nio.file.FileVisitor
import java8.nio.file.Files
import java8.nio.file.LinkOption
import java8.nio.file.NoSuchFileException
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.SimpleFileVisitor
import java8.nio.file.StandardCopyOption
import java8.nio.file.StandardOpenOption
import java8.nio.file.attribute.BasicFileAttributes
import java8.nio.file.attribute.FileTime
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.runBlocking
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.BackgroundActivityStarter
import me.zhanghai.android.files.app.mainExecutor
import me.zhanghai.android.files.backup.BACKUP_VAULT_FOLDER
import me.zhanghai.android.files.backup.BACKUP_VAULT_INDEX
import me.zhanghai.android.files.backup.BACKUP_VAULT_INDEX_MAX_SIZE
import me.zhanghai.android.files.backup.BackupSourceException
import me.zhanghai.android.files.backup.BackupSourceStream
import me.zhanghai.android.files.backup.BackupStatus
import me.zhanghai.android.files.backup.BackupStatusLiveData
import me.zhanghai.android.files.backup.screenStillShowsJob
import me.zhanghai.android.files.backup.RestoreDestinationState
import me.zhanghai.android.files.backup.backupEntryName
import me.zhanghai.android.files.backup.deleteDocumentIfEmpty
import me.zhanghai.android.files.backup.freeRestorePath
import me.zhanghai.android.files.backup.isBackupFormatMarker
import me.zhanghai.android.files.backup.isProtectedAndroidPath
import me.zhanghai.android.files.backup.isRestorableBackupEntry
import me.zhanghai.android.files.backup.markBackupFinished
import me.zhanghai.android.files.backup.markBackupUnfinished
import me.zhanghai.android.files.backup.resolveRestoreFile
import me.zhanghai.android.files.backup.parseVaultIndex
import me.zhanghai.android.files.backup.restoreEntryPath
import me.zhanghai.android.files.backup.skippedFilesText
import me.zhanghai.android.files.backup.vaultFileRestorePath
import me.zhanghai.android.files.backup.uniqueEntryName
import me.zhanghai.android.files.backup.vaultIndexLine
import me.zhanghai.android.files.backup.vaultIndexText
import me.zhanghai.android.files.backup.EXTERNAL_STORAGE_AUTHORITY
import me.zhanghai.android.files.backup.backupTargetPaths
import me.zhanghai.android.files.backup.withoutNestedFolders
import me.zhanghai.android.files.compat.mainExecutorCompat
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.provider.common.exactName
import me.zhanghai.android.files.editor.image.MAX_RECIPE_FILE_BYTES
import me.zhanghai.android.files.file.AppPrivateStorage
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.file.isAppPrivatePath
import me.zhanghai.android.files.file.isImage
import me.zhanghai.android.files.file.isVideo
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.file.prefersExternalViewer
import me.zhanghai.android.files.filelist.FileListOrigin
import me.zhanghai.android.files.filelist.OpenFileAsDialogActivity
import me.zhanghai.android.files.filelist.OpenFileAsDialogFragment
import me.zhanghai.android.files.filelist.OpenWith
import me.zhanghai.android.files.filelist.OrdoLink
import me.zhanghai.android.files.filelist.OwnWindow
import me.zhanghai.android.files.filelist.putPlayerQueue
import me.zhanghai.android.files.filelist.name
import me.zhanghai.android.files.player.hasOnlyAudioTracks
import me.zhanghai.android.files.player.isLocalWebm
import me.zhanghai.android.files.player.isPlayableAudio
import me.zhanghai.android.files.provider.archive.archiveFile
import me.zhanghai.android.files.provider.archive.archiver.ArchiveWriter
import me.zhanghai.android.files.provider.archive.archiver.ReadArchive
import me.zhanghai.android.files.provider.archive.createArchiveRootPath
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.CopyOptions
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.InvalidFileNameException
import me.zhanghai.android.files.provider.common.PosixFileModeBit
import me.zhanghai.android.files.provider.common.PosixFileType
import me.zhanghai.android.files.provider.common.PosixFileStore
import me.zhanghai.android.files.provider.common.PosixGroup
import me.zhanghai.android.files.provider.common.PosixPrincipal
import me.zhanghai.android.files.provider.common.PosixUser
import me.zhanghai.android.files.provider.common.ProgressCopyOption
import me.zhanghai.android.files.provider.common.ReadOnlyFileSystemException
import me.zhanghai.android.files.provider.common.UnsavedTextException
import me.zhanghai.android.files.provider.common.UserActionRequiredException
import me.zhanghai.android.files.provider.common.asByteStringListPath
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.createDirectories
import me.zhanghai.android.files.provider.common.createDirectory
import me.zhanghai.android.files.provider.common.createFile
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.provider.common.deleteIfExists
import me.zhanghai.android.files.provider.common.exists
import me.zhanghai.android.files.provider.common.getFileStore
import me.zhanghai.android.files.provider.common.getMode
import me.zhanghai.android.files.provider.common.getPath
import me.zhanghai.android.files.provider.common.isDirectory
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.newByteChannel
import me.zhanghai.android.files.provider.common.newDirectoryStream
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.provider.common.newOutputStream
import me.zhanghai.android.files.provider.common.open
import me.zhanghai.android.files.provider.common.forgetIfGone
import me.zhanghai.android.files.provider.common.partFileJournal
import me.zhanghai.android.files.provider.common.PartFileJournal
import me.zhanghai.android.files.provider.common.CopyPublication
import me.zhanghai.android.files.provider.common.FileSnapshot
import me.zhanghai.android.files.provider.common.FreshFileAttributes
import me.zhanghai.android.files.provider.common.inPlaceWrites
import me.zhanghai.android.files.provider.common.PendingReplacementException
import me.zhanghai.android.files.provider.common.replaceJournal
import me.zhanghai.android.files.provider.common.sync
import me.zhanghai.android.files.provider.common.toJournalString
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.provider.common.readFully
import me.zhanghai.android.files.provider.common.readSymbolicLinkByteString
import me.zhanghai.android.files.provider.common.resolveForeign
import me.zhanghai.android.files.provider.common.restoreSeLinuxContext
import me.zhanghai.android.files.provider.common.setGroup
import me.zhanghai.android.files.provider.common.setMode
import me.zhanghai.android.files.provider.common.setOwner
import me.zhanghai.android.files.provider.common.setSeLinuxContext
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.provider.common.toModeString
import me.zhanghai.android.files.provider.ftp.isFtpPath
import me.zhanghai.android.files.provider.sftp.isSftpPath
import me.zhanghai.android.files.provider.smb.isSmbPath
import me.zhanghai.android.files.provider.document.isDocumentPath
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.storage.VolumeAccess
import me.zhanghai.android.files.storage.VolumeAccessRequiredException
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.trash.TrashEntry
import me.zhanghai.android.files.util.asFileName
import me.zhanghai.android.files.util.createInstallPackageIntent
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.createSendStreamIntent
import me.zhanghai.android.files.util.createViewIntent
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.getQuantityString
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.toEnumSet
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.util.withChooser
import me.zhanghai.android.files.vault.VAULT_EDIT_ENDINGS
import me.zhanghai.android.files.vault.Vault
import me.zhanghai.android.files.vault.VaultSession
import me.zhanghai.android.files.vault.VaultEntry
import me.zhanghai.android.files.vault.VaultProvider
import me.zhanghai.android.files.vault.VaultTraces
import me.zhanghai.android.files.vault.VaultTraceBatch
import me.zhanghai.android.files.vault.VaultTraceSnapshot
import me.zhanghai.android.files.vault.DeletedFiles
import me.zhanghai.android.files.vault.hasVideoThumbnail
import me.zhanghai.android.files.vault.restoreShortcuts
import me.zhanghai.android.files.vault.copyInterruptiblyTo
import me.zhanghai.android.files.vault.isEditPlaceTaken
import me.zhanghai.android.files.vault.putBackTime
import me.zhanghai.android.files.vault.putBackTraces
import me.zhanghai.android.files.vault.keptEditBytes
import me.zhanghai.android.files.vault.vaultEditValues
import me.zhanghai.android.files.viewer.audio.AudioPlayerActivity
import me.zhanghai.android.files.viewer.image.ImageViewerActivity
import me.zhanghai.android.files.viewer.pdf.PdfViewerActivity
import me.zhanghai.android.files.viewer.text.TextEditorActivity
import me.zhanghai.android.files.viewer.text.TextMemory
import me.zhanghai.android.files.viewer.text.nameOf
import me.zhanghai.android.files.viewer.video.VideoPlayerActivity
import me.zhanghai.android.files.viewer.text.TextEditorInternalActivity
import me.zhanghai.android.files.viewer.text.allowExternalTextEditorTarget
import me.zhanghai.android.files.viewer.text.fileUri
import me.zhanghai.android.files.viewer.text.canOpenAsText
import me.zhanghai.android.files.viewer.text.withoutExportedTextEditor
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveException
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.linux.LinuxPath
import me.zhanghai.android.files.provider.linux.syscall.Syscall
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import java.util.concurrent.atomic.AtomicBoolean

fun FileJob.getString(@StringRes stringRes: Int): String {
    return service.getString(stringRes)
}

fun FileJob.getString(@StringRes stringRes: Int, vararg formatArguments: Any?): String {
    return service.getString(stringRes, *formatArguments)
}

fun FileJob.getQuantityString(@PluralsRes pluralRes: Int, quantity: Int): String {
    return service.getQuantityString(pluralRes, quantity)
}

fun FileJob.getQuantityString(
    @PluralsRes pluralRes: Int,
    quantity: Int,
    vararg formatArguments: Any?
): String {
    return service.getQuantityString(pluralRes, quantity, *formatArguments)
}

internal fun FileJob.postNotification(
    title: CharSequence,
    text: CharSequence?,
    subText: CharSequence?,
    info: CharSequence?,
    max: Int,
    progress: Int,
    indeterminate: Boolean,
    showCancel: Boolean
) {
    val notification = fileJobNotificationTemplate.createBuilder(service).apply {
        setContentTitle(title)
        setContentText(text)
        setSubText(subText)
        setContentInfo(info)
        setProgress(max, progress, indeterminate)
        // TODO
        //setContentIntent()
        if (showCancel) {
            val intent = FileJobReceiver.createIntent(id)
            val pendingIntent = PendingIntent.getBroadcast(
                service, id + 1, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            addAction(
                R.drawable.close_icon_white_24dp, getString(android.R.string.cancel), pendingIntent
            )
        }
    }.build()
    service.notificationManager.notify(id, notification)
}

private const val PROGRESS_INTERVAL_MILLIS = 200L

private const val NOTIFICATION_INTERVAL_MILLIS = 500L

private fun FileJob.showToast(textRes: Int, duration: Int = Toast.LENGTH_SHORT) {
    service.mainExecutorCompat.execute {
        service.showToast(textRes, duration)
    }
}

private fun FileJob.showToast(text: CharSequence, duration: Int = Toast.LENGTH_SHORT) {
    service.mainExecutorCompat.execute {
        service.showToast(text, duration)
    }
}

private fun FileJob.getFileName(path: Path): String =
    if (path.isAbsolute && path.nameCount == 0) {
        path.fileSystem.separator
    } else {
        path.fileName.toString()
    }

private fun FileJob.getTargetFileName(source: Path): Path {
    if (source.isArchivePath) {
        val archiveFile = source.archiveFile.asByteStringListPath()
        val archiveRoot = archiveFile.createArchiveRootPath()
        if (source == archiveRoot) {
            return archiveFile.fileSystem.getPath(
                archiveFile.fileNameByteString!!.asFileName().baseName
            )
        }
    }
    return source.fileName
}

// The attributes for start path prefers following links, but falls back to not following.
// FileVisitResult returned from visitor may be ignored and always considered CONTINUE.
@Throws(IOException::class)
private fun FileJob.walkFileTreeForSettingAttributes(
    start: Path,
    recursive: Boolean,
    visitor: FileVisitor<in Path>
): Path {
    val attributes = try {
        start.readAttributes(BasicFileAttributes::class.java)
    } catch (ignored: IOException) {
        try {
            start.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        } catch (e: IOException) {
            visitor.visitFileFailed(start, e)
            return start
        }
    }
    if (!recursive || !attributes.isDirectory) {
        visitor.visitFile(start, attributes)
        return start
    }
    val directoryStream = try {
        start.newDirectoryStream()
    } catch (e: IOException) {
        visitor.visitFileFailed(start, e)
        return start
    }
    directoryStream.use {
        visitor.preVisitDirectory(start, attributes)
        try {
            directoryStream.forEach { Files.walkFileTree(it, visitor) }
        } catch (e: DirectoryIteratorException) {
            visitor.postVisitDirectory(start, e.cause)
            return start
        }
    }
    visitor.postVisitDirectory(start, null)
    return start
}

@Throws(InterruptedIOException::class)
private fun FileJob.throwIfInterrupted() {
    if (Thread.interrupted()) {
        throw InterruptedIOException()
    }
}

/** A real cancel (interrupt); [java.net.SocketTimeoutException] is also an InterruptedIOException. */
internal fun InterruptedIOException.isJobCancel(): Boolean {
    if (this is SocketTimeoutException) return false
    var cause: Throwable? = cause
    while (cause != null) {
        if (cause is SocketTimeoutException) return false
        cause = cause.cause
    }
    return true
}

private fun Exception.isInterruptedFileJob(): Boolean =
    this is InterruptedIOException && isJobCancel() ||
        this is ArchiveException && code == OsConstants.EINTR || Thread.interrupted()

@Throws(IOException::class)
private fun FileJob.scan(sources: List<Path?>, @PluralsRes notificationTitleRes: Int): ScanInfo {
    val scanInfo = ScanInfo()
    for (source in sources) {
        Files.walkFileTree(source, object : SimpleFileVisitor<Path>() {
            @Throws(IOException::class)
            override fun preVisitDirectory(
                directory: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult {
                scanPath(attributes, scanInfo, notificationTitleRes)
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                scanPath(attributes, scanInfo, notificationTitleRes)
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
                exception.printStackTrace()
                if (exception is InterruptedIOException && exception.isJobCancel()) {
                    throw exception
                }
                scanInfo.incrementFileCount()
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }
        })
    }
    postScanNotification(scanInfo, notificationTitleRes)
    return scanInfo
}

@Throws(IOException::class)
private fun FileJob.scan(source: Path, @PluralsRes notificationTitleRes: Int): ScanInfo {
    return scan(listOf(source), notificationTitleRes)
}

@Throws(IOException::class)
private fun FileJob.scan(
    source: Path,
    recursive: Boolean,
    @PluralsRes notificationTitleRes: Int
): ScanInfo {
    if (recursive) {
        return scan(source, notificationTitleRes)
    }
    val scanInfo = ScanInfo()
    val attributes = source.readAttributes(
        BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS
    )
    scanPath(attributes, scanInfo, notificationTitleRes)
    throwIfInterrupted()
    return scanInfo
}

private fun FileJob.scanPath(
    attributes: BasicFileAttributes,
    scanInfo: ScanInfo,
    @PluralsRes notificationTitleRes: Int
) {
    scanInfo.incrementFileCount()
    scanInfo.addToSize(attributes.size())
    postScanNotification(scanInfo, notificationTitleRes)
}

private fun FileJob.postScanNotification(scanInfo: ScanInfo, @PluralsRes titleRes: Int) {
    if (!scanInfo.shouldPostNotification()) {
        return
    }
    val size = scanInfo.size.asFileSize().formatHumanReadable(service)
    val fileCount: Int = scanInfo.fileCount
    val title: String = getQuantityString(titleRes, fileCount, fileCount, size)
    postNotification(title, null, null, null, 0, 0, true, true)
}

private class ScanInfo {
    var fileCount = 0
        private set
    var size = 0L
        private set

    private var lastNotificationTimeMillis = -NOTIFICATION_INTERVAL_MILLIS

    fun incrementFileCount() {
        ++fileCount
    }

    fun addToSize(size: Long) {
        this.size += size
    }

    fun shouldPostNotification(): Boolean {
        val currentTimeMillis = SystemClock.elapsedRealtime()
        return if (lastNotificationTimeMillis + NOTIFICATION_INTERVAL_MILLIS < currentTimeMillis) {
            lastNotificationTimeMillis = currentTimeMillis
            true
        } else {
            false
        }
    }
}

/** Minutes of copying must not end with a full drive: asks before the first byte. Moving within a drive needs none. */
@Throws(IOException::class)
private fun FileJob.askIfSpaceIsShort(scanInfo: ScanInfo, sources: List<Path>, targetDirectory: Path, isMove: Boolean) {
    if (!targetDirectory.isLinuxPath) return
    val device = deviceOf(targetDirectory)
    if (isMove && device != null && sources.all { it.isLinuxPath && deviceOf(it) == device }) return
    val free = targetDirectory.toFile().usableSpace
    if (missingSpace(scanInfo.size, free) == null) return
    val result = showErrorDialog(
        getString(R.string.file_job_space_title),
        getString(
            R.string.file_job_space_message_format, scanInfo.size.asFileSize().formatHumanReadable(service),
            free.asFileSize().formatHumanReadable(service)
        ),
        null, false, getString(R.string.file_job_space_try), getString(android.R.string.cancel), null
    )
    if (result.action != FileJobErrorAction.POSITIVE) throw InterruptedIOException()
}

private fun deviceOf(path: Path): Long? =
    try {
        Os.stat(path.toString()).st_dev
    } catch (e: ErrnoException) {
        null
    }

/** What to tell at the end: always when something is missing or renamed, else only after a job one had to wait for. */
private fun FileJob.summaryOf(transferInfo: TransferInfo?, target: Path, @PluralsRes doneRes: Int): String? {
    transferInfo ?: return null
    val took = SystemClock.elapsedRealtime() - transferInfo.startTimeMillis
    val isPlain = transferInfo.skippedFileCount == 0 && transferInfo.adaptedNameCount == 0
    if (isPlain && took < SUMMARY_AFTER_MILLIS && !LinuxCopyMove.isRemovable(target.toString())) return null
    val done = transferInfo.finishedFileCount
    return listOfNotNull(
        getQuantityString(doneRes, done, done),
        transferInfo.skippedFileCount.takeIf { it > 0 }
            ?.let { getQuantityString(R.plurals.file_job_done_skipped_format, it, it) },
        transferInfo.adaptedNameCount.takeIf { it > 0 }
            ?.let { getQuantityString(R.plurals.file_job_done_renamed_format, it, it) }
    ).joinToString(" ")
}

private const val SUMMARY_AFTER_MILLIS = 5_000L

private fun FileJob.postTransferSizeNotification(
    transferInfo: TransferInfo,
    currentSource: Path,
    @StringRes titleOneRes: Int,
    @PluralsRes titleMultipleRes: Int
) {
    if (!transferInfo.shouldPostNotification()) {
        return
    }
    val title: String
    var text: String
    val fileCount = transferInfo.fileCount
    val target = transferInfo.target!!
    val size = transferInfo.size
    val transferredSize = transferInfo.transferredSize
    if (fileCount == 1) {
        title = getString(titleOneRes, getFileName(currentSource), getFileName(target))
        val sizeString = size.asFileSize().formatHumanReadable(service)
        val transferredSizeString = transferredSize.asFileSize().formatHumanReadable(service)
        text = getString(
            R.string.file_job_transfer_size_notification_text_one_format, transferredSizeString,
            sizeString
        )
    } else {
        title = getQuantityString(titleMultipleRes, fileCount, fileCount, getFileName(target))
        val currentFileIndex = (transferInfo.transferredFileCount + 1)
            .coerceAtMost(fileCount)
        text = getString(
            R.string.file_job_transfer_size_notification_text_multiple_format, currentFileIndex,
            fileCount
        )
    }
    val estimate = estimateTransfer(
        transferredSize, size, SystemClock.elapsedRealtime() - transferInfo.startTimeMillis
    )
    if (estimate != null) {
        text = getString(
            R.string.file_job_transfer_speed_format, text,
            estimate.bytesPerSecond.asFileSize().formatHumanReadable(service),
            DateUtils.formatElapsedTime(estimate.remainingSeconds)
        )
    }
    val max: Int
    val progress: Int
    if (size <= Int.MAX_VALUE) {
        max = size.toInt()
        progress = transferredSize.toInt()
    } else {
        var maxLong = size
        var progressLong = transferredSize
        while (maxLong > Int.MAX_VALUE) {
            maxLong /= 2
            progressLong /= 2
        }
        max = maxLong.toInt()
        progress = progressLong.toInt()
    }
    postNotification(title, text, null, null, max, progress, false, true)
}

private fun FileJob.postTransferCountNotification(
    transferInfo: TransferInfo,
    currentPath: Path,
    @StringRes titleOneRes: Int,
    @PluralsRes titleMultipleRes: Int
) {
    if (!transferInfo.shouldPostNotification()) {
        return
    }
    val title: String
    val text: String?
    val max: Int
    val progress: Int
    val indeterminate: Boolean
    val fileCount = transferInfo.fileCount
    if (fileCount == 1) {
        title = getString(titleOneRes, getFileName(currentPath))
        text = null
        max = 0
        progress = 0
        indeterminate = true
    } else {
        title = getQuantityString(titleMultipleRes, fileCount, fileCount)
        val transferredFileCount = transferInfo.transferredFileCount
        val currentFileIndex = (transferredFileCount + 1).coerceAtMost(fileCount)
        text = getString(
            R.string.file_job_transfer_count_notification_text_multiple_format, currentFileIndex,
            fileCount
        )
        max = fileCount
        progress = transferredFileCount
        indeterminate = false
    }
    postNotification(title, text, null, null, max, progress, indeterminate, true)
}

private class TransferInfo(scanInfo: ScanInfo, val target: Path?) {
    var fileCount: Int = scanInfo.fileCount
        private set
    var transferredFileCount = 0
        private set
    var size: Long = scanInfo.size
        private set
    var transferredSize = 0L
        private set

    private var lastNotificationTimeMillis = -NOTIFICATION_INTERVAL_MILLIS

    val startTimeMillis = SystemClock.elapsedRealtime()

    fun incrementTransferredFileCount() {
        ++transferredFileCount
    }

    fun addTransferredFile(path: Path) {
        ++transferredFileCount
        try {
            transferredSize += path.readAttributes(
                BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS
            ).size()
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }

    var skippedFileCount = 0
        private set

    // The files (not folders) that arrived, and those among them whose name had to change.
    var finishedFileCount = 0
    var adaptedNameCount = 0

    fun skipFile(path: Path) {
        --fileCount
        ++skippedFileCount
        try {
            size -= path.readAttributes(
                BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS
            ).size()
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }

    fun skipFileIgnoringSize() {
        --fileCount
        ++skippedFileCount
    }

    fun addToTransferredSize(size: Long) {
        transferredSize += size
    }

    fun shouldPostNotification(): Boolean {
        val currentTimeMillis = SystemClock.elapsedRealtime()
        return if (lastNotificationTimeMillis + NOTIFICATION_INTERVAL_MILLIS < currentTimeMillis) {
            lastNotificationTimeMillis = currentTimeMillis
            true
        } else {
            false
        }
    }
}

// TODO: Make invalid file name, remount etc user actions as well.
@Throws(InterruptedIOException::class)
private fun FileJob.showUserAction(exception: UserActionRequiredException): Boolean {
    var question: Intent? = null
    service.beginWaiting(this)
    return try {
        runBlocking {
            suspendCoroutine { continuation ->
                // A question can be on screen twice, see BackgroundActivityStarter.
                val answered = AtomicBoolean()
                val once = object : Continuation<Boolean> {
                    override val context = continuation.context

                    override fun resumeWith(result: Result<Boolean>) {
                        if (answered.compareAndSet(false, true)) continuation.resumeWith(result)
                    }
                }
                val userAction = exception.getUserAction(once, service)
                question = userAction.intent
                BackgroundActivityStarter.startActivity(
                    userAction.intent, userAction.title, userAction.message, service, isQuestion = true
                )
            }
        }
    } catch (e: InterruptedException) {
        throw InterruptedIOException().apply { initCause(e) }
    } finally {
        question?.let { BackgroundActivityStarter.cancel(it) }
        service.endWaiting(this)
    }
}

/** [path] as this job can change it: asks the user when Android wants to give an SD card to Ordo itself first. */
@Throws(InterruptedIOException::class)
internal fun FileJob.writable(path: Path): Path {
    while (true) {
        try {
            return VolumeAccess.writablePath(path)
        } catch (e: VolumeAccessRequiredException) {
            if (!showUserAction(e)) throw InterruptedIOException()
        }
    }
}

@Throws(InterruptedIOException::class)
private fun FileJob.showErrorDialog(
    title: CharSequence,
    message: CharSequence,
    readOnlyFileStore: PosixFileStore?,
    showAll: Boolean,
    positiveButtonText: CharSequence?,
    negativeButtonText: CharSequence?,
    neutralButtonText: CharSequence?,
    // What the notification says while Ordo is not on screen.
    notificationMessage: CharSequence? = message.takeUnless { namesVaultFiles }
): ErrorResult =
    prompts?.error(title, message, positiveButtonText, negativeButtonText, neutralButtonText)
        ?: ask(title, notificationMessage) { answer ->
            FileJobErrorDialogActivity::class.createIntent().putArgs(
                FileJobErrorDialogFragment.Args(
                    title, message, readOnlyFileStore, showAll, positiveButtonText,
                    negativeButtonText, neutralButtonText, namesVaultFiles
                ) { action, isAll -> answer(ErrorResult(action, isAll)) }
            )
        }

/** Shows the dialog of [createIntent], which gets the function that takes the answer, and waits for that answer. */
@Throws(InterruptedIOException::class)
private fun <T : Any> FileJob.ask(
    title: CharSequence,
    message: CharSequence?,
    createIntent: (answer: (T) -> Unit) -> Intent
): T {
    var question: Intent? = null
    service.beginWaiting(this)
    return try {
        runBlocking {
            suspendCoroutine { continuation ->
                // A question can be on screen twice, see BackgroundActivityStarter.
                val answered = AtomicBoolean()
                val intent = createIntent { if (answered.compareAndSet(false, true)) continuation.resume(it) }
                question = intent
                BackgroundActivityStarter.startActivity(intent, title, message, service, isQuestion = true)
            }
        }
    } catch (e: InterruptedException) {
        throw InterruptedIOException().apply { initCause(e) }
    } finally {
        question?.let { BackgroundActivityStarter.cancel(it) }
        service.endWaiting(this)
    }
}

private fun FileJob.getReadOnlyFileStore(path: Path, exception: IOException): PosixFileStore? {
    if (exception !is ReadOnlyFileSystemException || !path.isLinuxPath) {
        return null
    }
    val fileStore = try {
        path.getFileStore() as PosixFileStore
    } catch (e: IOException) {
        e.printStackTrace()
        return null
    }
    return if (fileStore.isReadOnly) fileStore else null
}

internal class ErrorResult(
    val action: FileJobErrorAction,
    val isAll: Boolean
)

/** Answers a job's error and conflict questions in place of the dialogs; only tests set one (see [FileJob.prompts]). */
internal interface FileJobPrompts {
    fun error(
        title: CharSequence,
        message: CharSequence,
        positiveButtonText: CharSequence?,
        negativeButtonText: CharSequence?,
        neutralButtonText: CharSequence?
    ): ErrorResult

    fun conflict(sourceFile: FileItem, targetFile: FileItem, type: CopyMoveType): ConflictResult
}

@Throws(IOException::class)
private fun FileJob.showConflictDialog(
    sourceFile: FileItem,
    targetFile: FileItem,
    type: CopyMoveType
): ConflictResult =
    prompts?.conflict(sourceFile, targetFile, type) ?: ask(
        FileJobConflictDialogFragment.getTitle(sourceFile, targetFile, service),
        FileJobConflictDialogFragment.getMessage(sourceFile, targetFile, type, service)
    ) { answer ->
        FileJobConflictDialogActivity::class.createIntent().putArgs(
            FileJobConflictDialogFragment.Args(sourceFile, targetFile, type) { action, name, all ->
                answer(ConflictResult(action, name, all))
            }
        )
    }

private fun FileVisitor<Path>.canVisitFolder(directory: Path): Boolean = try {
    ImageFileUnits.checkFolder(directory)
    true
} catch (e: IOException) {
    // Retry walks the folder itself. The original walk must skip it in either case.
    visitFileFailed(directory, e)
    false
}

/**
 * A file or folder that cannot be read while walking a tree: asks to retry, skip or cancel instead
 * of ending the whole job. [type] is null for deleting.
 */
@Throws(IOException::class)
private fun FileJob.handleVisitFailed(
    file: Path,
    exception: IOException,
    visitor: FileVisitor<Path>,
    transferInfo: TransferInfo,
    actionAllInfo: ActionAllInfo,
    type: CopyMoveType?
): FileVisitResult {
    if (exception is InterruptedIOException && exception.isJobCancel()) {
        throw exception
    }
    if (ImageFileUnits.wasHandled(file)) return FileVisitResult.CONTINUE
    exception.printStackTrace()
    // E.g. a header-encrypted archive: ask for the password, then walk the entry again.
    if (exception is UserActionRequiredException && showUserAction(exception)) {
        Files.walkFileTree(file, visitor)
        return FileVisitResult.CONTINUE
    }
    val skipAll = if (type == null) actionAllInfo.skipDeleteError else actionAllInfo.skipCopyMoveError
    if (skipAll) {
        transferInfo.skipFileIgnoringSize()
        return FileVisitResult.CONTINUE
    }
    val title = if (type == null) {
        getString(R.string.file_job_delete_error_title)
    } else {
        getString(
            type.getResourceId(
                R.string.file_job_copy_error_title_format,
                R.string.file_job_extract_error_title_format,
                R.string.file_job_move_error_title_format
            ), getFileName(file)
        )
    }
    val result = showErrorDialog(
        title,
        getString(R.string.file_job_read_error_message_format, getFileName(file), exception.toUserMessage(service)),
        null,
        true,
        getString(R.string.retry),
        getString(R.string.skip),
        getString(android.R.string.cancel)
    )
    return when (result.action) {
        FileJobErrorAction.POSITIVE -> {
            // Walking the entry again either succeeds or lands here again.
            Files.walkFileTree(file, visitor)
            FileVisitResult.CONTINUE
        }
        FileJobErrorAction.NEGATIVE -> {
            if (result.isAll) {
                if (type == null) {
                    actionAllInfo.skipDeleteError = true
                } else {
                    actionAllInfo.skipCopyMoveError = true
                }
            }
            transferInfo.skipFileIgnoringSize()
            FileVisitResult.CONTINUE
        }
        FileJobErrorAction.CANCELED -> {
            transferInfo.skipFileIgnoringSize()
            FileVisitResult.CONTINUE
        }
        FileJobErrorAction.NEUTRAL -> throw InterruptedIOException()
    }
}

enum class CopyMoveType {
    COPY,
    EXTRACT,
    MOVE
}

fun CopyMoveType.getResourceId(
    @AnyRes copyRes: Int,
    @AnyRes extractRes: Int,
    @AnyRes moveRes: Int
): Int =
    when (this) {
        CopyMoveType.COPY -> copyRes
        CopyMoveType.EXTRACT -> extractRes
        CopyMoveType.MOVE -> moveRes
    }

internal class ConflictResult(
    val action: FileJobConflictAction,
    val name: String?,
    val isAll: Boolean
)

private class ActionAllInfo(
    var skipCopyMoveIntoItself: Boolean = false,
    var skipCopyMoveOverItself: Boolean = false,
    var merge: Boolean = false,
    var replace: Boolean = false,
    var skipMerge: Boolean = false,
    var skipReplace: Boolean = false,
    var skipTypeMismatch: Boolean = false,
    var skipCopyMoveError: Boolean = false,
    var skipDeleteError: Boolean = false,
    var skipRestoreSeLinuxContextError: Boolean = false,
    var skipSetGroupError: Boolean = false,
    var skipSetOwnerError: Boolean = false,
    var skipSetModeError: Boolean = false,
    var skipSetSeLinuxContextError: Boolean = false
)

class ArchiveFileJob(
    private val sources: List<Path>,
    private val archiveFile: Path,
    private val format: Int,
    private val filter: Int,
    private val password: String?
) : FileJob() {
    override val unfinishedTarget: Path?
        get() = archiveFile.parent

    private var transferInfo: TransferInfo? = null

    private var skipReadErrors = false

    override fun summary(): String? = summaryOf(transferInfo, archiveFile, R.plurals.file_job_done_archived_format)

    @Throws(IOException::class)
    override fun run() {
        val archiveFile = writable(archiveFile)
        val scanInfo = scan(sources, R.plurals.file_job_archive_scan_notification_title_format)
        // A killed process must not leave a cut archive under the real name.
        ForeignCopyMove.createThroughPart(archiveFile) { part ->
            val channel = part.newByteChannel(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
            var isComplete = false
            try {
                channel.use {
                    ArchiveWriter(channel, format, filter, password).use { writer ->
                        val transferInfo = TransferInfo(scanInfo, archiveFile)
                        this.transferInfo = transferInfo
                        for (source in sources) {
                            val target = getTargetFileName(source)
                            archiveRecursively(source, writer, target, transferInfo)
                            throwIfInterrupted()
                        }
                        // Nothing could be read: no archive is better than an empty one.
                        if (transferInfo.finishedFileCount == 0 && transferInfo.skippedFileCount > 0) {
                            throw InterruptedIOException()
                        }
                    }
                }
                isComplete = true
            } finally {
                // On some servers this is the archive's own name already, see createThroughPart().
                if (!isComplete) runCatching { part.deleteIfExists() }
            }
            // The originals are often deleted next.
            if (part is LinuxPath) LinuxCopyMove.syncFile(part.toByteString())
        }
        // Its name as well: a power cut could give it back the part name, and the next start deletes such files.
        if (archiveFile.isLinuxPath) LinuxCopyMove.syncDirectoryOf(archiveFile.toString())
    }

    /** Asks whether to go on without [file], which cannot be read; false to try it again. */
    @Throws(IOException::class)
    private fun skipUnreadable(file: Path, exception: IOException, transferInfo: TransferInfo): Boolean {
        if (exception is InterruptedIOException && exception.isJobCancel()) throw exception
        exception.printStackTrace()
        if (!skipReadErrors) {
            val result = showErrorDialog(
                getString(R.string.file_job_archive_error_title_format, getFileName(file)),
                getString(
                    R.string.file_job_read_error_message_format, getFileName(file), exception.toUserMessage(service)
                ),
                null, true, getString(R.string.retry), getString(R.string.skip), getString(android.R.string.cancel)
            )
            when (result.action) {
                FileJobErrorAction.POSITIVE -> return false
                FileJobErrorAction.NEGATIVE -> skipReadErrors = result.isAll
                FileJobErrorAction.CANCELED -> {}
                FileJobErrorAction.NEUTRAL -> throw InterruptedIOException()
            }
        }
        transferInfo.skipFileIgnoringSize()
        return true
    }

    @Throws(IOException::class)
    private fun archiveRecursively(
        source: Path,
        writer: ArchiveWriter,
        target: Path,
        transferInfo: TransferInfo
    ) {
        Files.walkFileTree(source, object : SimpleFileVisitor<Path>() {
            @Throws(IOException::class)
            override fun preVisitDirectory(
                directory: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult {
                val directoryInTarget = target.resolveForeign(source.relativize(directory))
                archive(directory, writer, directoryInTarget, archiveFile, transferInfo, ::skipUnreadable)
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                val fileInTarget = target.resolveForeign(source.relativize(file))
                if (file != source && ImageFileUnits.accompaniesPicture(file, attributes)) return FileVisitResult.CONTINUE
                if (archive(file, writer, fileInTarget, archiveFile, transferInfo, ::skipUnreadable)) {
                    ++transferInfo.finishedFileCount
                    if (file != source && ImageFileUnits.isPicture(file)) {
                        try {
                            for ((ending, recipe) in ImageFileUnits.recipes(file, known = attributes)) {
                                archive(
                                    recipe, writer, fileInTarget.resolveSibling(fileInTarget.fileName.toString() + ending),
                                    archiveFile, transferInfo, ::skipUnreadable
                                )
                            }
                        } catch (e: IOException) {
                            if (e is InterruptedIOException && e.isJobCancel()) throw e
                            e.printStackTrace()
                            transferInfo.skipFileIgnoringSize()
                        }
                    }
                }
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
                if (!skipUnreadable(file, exception, transferInfo)) {
                    Files.walkFileTree(file, this)
                }
                return FileVisitResult.CONTINUE
            }
        })
    }
}

@Throws(IOException::class)
private fun FileJob.archive(
    file: Path,
    writer: ArchiveWriter,
    entryName: Path,
    archiveFile: Path,
    transferInfo: TransferInfo,
    skipUnreadable: (Path, IOException, TransferInfo) -> Boolean
): Boolean {
    try {
        postArchiveNotification(transferInfo, file)
        writer.write(file, entryName, PROGRESS_INTERVAL_MILLIS) {
            transferInfo.addToTransferredSize(it)
            postArchiveNotification(transferInfo, file)
        }
        transferInfo.incrementTransferredFileCount()
        postArchiveNotification(transferInfo, file)
        return true
    } catch (e: IOException) {
        if (e is InterruptedIOException && e.isJobCancel()) throw e
        if (!writer.isEntryStarted) {
            return !skipUnreadable(file, e, transferInfo)
                && archive(file, writer, entryName, archiveFile, transferInfo, skipUnreadable)
        }
        e.printStackTrace()
        val result = showErrorDialog(
            getString(R.string.file_job_archive_error_title_format, getFileName(file)),
            getString(
                R.string.file_job_archive_error_message_format, getFileName(archiveFile),
                e.toUserMessage(service)
            ),
            getReadOnlyFileStore(archiveFile, e),
            false,
            null,
            getString(android.R.string.cancel),
            null
        )
        when (result.action) {
            FileJobErrorAction.NEGATIVE, FileJobErrorAction.CANCELED ->
                throw InterruptedIOException()
            else -> throw AssertionError(result.action)
        }
    }
}

private fun FileJob.postArchiveNotification(transferInfo: TransferInfo, currentFile: Path) {
    postTransferSizeNotification(
        transferInfo, currentFile, R.string.file_job_archive_notification_title_one_format,
        R.plurals.file_job_archive_notification_title_multiple_format
    )
}

class CopyFileJob(sources: List<Path>, private val targetDirectory: Path) : FileJob() {
    private val destination by lazy { writable(targetDirectory) }
    private val sources by lazy {
        // Both ends in the same form, or a folder copied into itself would not be recognised.
        val readable = if (destination.isDocumentPath) sources.map { VolumeAccess.systemPath(it) ?: it } else sources
        ImageFileUnits.withoutCompanions(readable, destination)
    }
    override val unfinishedTarget: Path?
        get() = targetDirectory

    private var transferInfo: TransferInfo? = null

    override fun summary(): String? =
        summaryOf(
            transferInfo, targetDirectory, if (sources.all { it.isArchivePath }) {
                R.plurals.file_job_done_extracted_format
            } else {
                R.plurals.file_job_done_copied_format
            }
        )

    @Throws(IOException::class)
    override fun run() = LinuxCopyMove.withCopyDirectorySync {
        val isExtract = sources.all { it.isArchivePath }
        val scanInfo = scan(
            sources, if (isExtract) {
                R.plurals.file_job_extract_scan_notification_title_format
            } else {
                R.plurals.file_job_copy_scan_notification_title_format
            }
        )
        askIfSpaceIsShort(scanInfo, sources, targetDirectory, false)
        val transferInfo = TransferInfo(scanInfo, targetDirectory)
        this.transferInfo = transferInfo
        val actionAllInfo = ActionAllInfo()
        for (source in sources) {
            val target = if (source.parent == destination) {
                getTargetPathForDuplicate(source)
            } else {
                destination.resolveForeign(getTargetFileName(source))
            }
            copyRecursively(source, target, isExtract, transferInfo, actionAllInfo)
            throwIfInterrupted()
        }
    }

    @Throws(IOException::class)
    private fun copyRecursively(
        source: Path,
        target: Path,
        isExtract: Boolean,
        transferInfo: TransferInfo,
        actionAllInfo: ActionAllInfo
    ) {
        val directoryTargets = DirectoryTargets(source, target)
        Files.walkFileTree(source, object : SimpleFileVisitor<Path>() {
            @Throws(IOException::class)
            override fun preVisitDirectory(
                directory: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult {
                val directoryInTarget = directoryTargets.of(directory)
                if (isExtract && directoryInTarget.escapes(directoryTargets.root)) {
                    return FileVisitResult.SKIP_SUBTREE
                }
                var finalTarget = directoryInTarget
                val copied = ImageFileUnits.visiting(directory, attributes) {
                    copy(directory, directoryInTarget, isExtract, transferInfo, actionAllInfo) { finalTarget = it }
                }
                directoryTargets[directory] = finalTarget
                throwIfInterrupted()
                return if (copied) FileVisitResult.CONTINUE else FileVisitResult.SKIP_SUBTREE
            }

            @Throws(IOException::class)
            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                val fileInTarget = directoryTargets.of(file)
                if (file != source && ImageFileUnits.accompaniesPicture(file, attributes, fileInTarget)) return FileVisitResult.CONTINUE
                if (isExtract && fileInTarget.escapes(directoryTargets.root)) {
                    return FileVisitResult.CONTINUE
                }
                // On network targets a link's effect cannot be checked, so links from archives are not created.
                if (isExtract && attributes.isSymbolicLink && !target.isLinuxPath) {
                    return FileVisitResult.CONTINUE
                }
                val copied = ImageFileUnits.visiting(file, attributes) {
                    copy(file, fileInTarget, isExtract, transferInfo, actionAllInfo)
                }
                if (copied) {
                    ++transferInfo.finishedFileCount
                }
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            // A folder whose list broke off in the middle, e.g. on a network drive.
            @Throws(IOException::class)
            override fun postVisitDirectory(directory: Path, exception: IOException?): FileVisitResult =
                if (exception != null) visitFileFailed(directory, exception) else FileVisitResult.CONTINUE

            @Throws(IOException::class)
            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult =
                handleVisitFailed(
                    file, exception, this, transferInfo, actionAllInfo, if (isExtract) {
                        CopyMoveType.EXTRACT
                    } else {
                        CopyMoveType.COPY
                    }
                )
        })
    }

    /**
     * Extracting must stay inside [root]: neither ".." nor a symlink unpacked from the same archive may
     * send a later entry somewhere else ("zip slip"). Such entries are skipped.
     */
    internal fun Path.escapes(root: Path): Boolean {
        if (this == root) {
            return false
        }
        if (!normalize().startsWith(root.normalize())) {
            return true
        }
        if (!isLinuxPath || !root.isLinuxPath) {
            // "/" is not the only separator here: an SMB share (or a Windows server) reads "\" as one and
            // "C:" as a drive, so an entry like "..\..\evil" would leave the target there.
            val normalized = normalize()
            return (root.normalize().nameCount until normalized.nameCount).any {
                val name = normalized.getName(it).toString()
                '\\' in name || (name.length >= 2 && name[1] == ':' && name[0].isLetter())
            }
        }
        val rootFile = java.io.File(root.toString())
        val rootReal = if (rootFile.exists()) {
            rootFile.canonicalPath
        } else {
            java.io.File(rootFile.parentFile!!.canonicalPath, rootFile.name).path
        }
        val parentReal = java.io.File(parent.toString()).canonicalPath
        return parentReal != rootReal && !parentReal.startsWith("$rootReal/")
    }

    internal fun getTargetPathForDuplicate(source: Path): Path {
        source.asByteStringListPath()
        val sourceFileName = source.fileNameByteString!!
        // We do want to follow symbolic links here.
        val countEndIndex = if (source.isDirectory()) {
            sourceFileName.length
        } else {
            // A dot file like ".bashrc" has an empty base name: it is numbered whole, so it stays hidden.
            sourceFileName.asFileName().baseName.length.takeIf { it > 0 } ?: sourceFileName.length
        }
        val countInfo = getDuplicateCountInfo(sourceFileName, countEndIndex)
        var i = countInfo.count.toLong() + 1
        while (i > 0) {
            val targetFileName = setDuplicateCount(sourceFileName, countInfo, i)
            val target = source.resolveSibling(targetFileName)
            if (!target.exists(LinkOption.NOFOLLOW_LINKS)) {
                return target
            }
            ++i
        }
        // Just leave it to conflict handling logic.
        return source
    }

    private fun getDuplicateCountInfo(fileName: ByteString, countEnd: Int): DuplicateCountInfo {
        while (true) {
            // /(?<=.) \(\d+\)$/
            var index = countEnd - 1
            // \)
            if (index < 0 || fileName[index] != ')'.code.toByte()) {
                break
            }
            --index
            // \d+
            val digitsEndInclusive = index
            while (index >= 0) {
                val b = fileName[index]
                if (b < '0'.code.toByte() || b > '9'.code.toByte()) {
                    break
                }
                --index
            }
            if (index == digitsEndInclusive) {
                break
            }
            val countString = fileName.substring(index + 1, digitsEndInclusive + 1).toString()
            val count = try {
                countString.toInt()
            } catch (e: NumberFormatException) {
                break
            }
            // \(
            if (index < 0 || fileName[index] != '('.code.toByte()) {
                break
            }
            --index
            //
            if (index < 0 || fileName[index] != ' '.code.toByte()) {
                break
            }
            // (?<=.)
            if (index == 0) {
                break
            }
            return DuplicateCountInfo(index, countEnd, count)
        }
        return DuplicateCountInfo(countEnd, countEnd, 0)
    }

    private fun setDuplicateCount(
        fileName: ByteString,
        countInfo: DuplicateCountInfo,
        count: Long
    ): ByteString {
        val suffix = " ($count)".toByteString()
        val extension = fileName.substring(countInfo.countEnd)
        val room = 255 - suffix.length
        // Keep raw byte names intact. Never split a UTF-8 character at the cut.
        val keepExtension = extension.length < room
        val base = if (keepExtension) fileName.substring(0, countInfo.countStart) else fileName
        var cut = minOf(base.length, if (keepExtension) room - extension.length else room)
        while (cut > 0 && cut < base.length && base[cut].toInt() and 0xC0 == 0x80) --cut
        return base.substring(0, cut) + suffix + if (keepExtension) extension else ByteString.EMPTY
    }

    private class DuplicateCountInfo(val countStart: Int, val countEnd: Int, val count: Int)
}

@Throws(IOException::class)
private fun FileJob.copy(
    source: Path,
    target: Path,
    isExtract: Boolean,
    transferInfo: TransferInfo,
    actionAllInfo: ActionAllInfo,
    onRenamed: (Path) -> Unit = {}
): Boolean =
    copyOrMove(
        source, target, if (isExtract) CopyMoveType.EXTRACT else CopyMoveType.COPY, true, false,
        transferInfo, actionAllInfo, onRenamed
    )

class CreateFileJob(private val path: Path, private val createDirectory: Boolean) : FileJob() {
    @Throws(IOException::class)
    override fun run() {
        val path = writable(path)
        create(path) { if (createDirectory) path.createDirectory() else path.createFile() }
    }
}

/** Makes the link file [link] to [target], or with [replace] gives an intact one a new target. */
class WriteLinkJob(private val link: Path, private val target: Path, private val replace: Boolean) : FileJob() {
    @Throws(IOException::class)
    override fun run() {
        val file = writable(link)
        val (title, message) = if (replace) {
            R.string.file_job_write_error_title to R.string.file_job_write_error_message_format
        } else R.string.file_job_create_error_title to R.string.file_job_create_error_message_format
        create(file, title, message) {
            val before = if (replace) FileSnapshot.existing(file) else null
            // For the user it is gone: what has this name now is not the link any more.
            if (replace && OrdoLink.read(link) == null) throw NoSuchFileException(link.toString())
            val content = File.createTempFile("link", null, service.cacheDir)
            try {
                content.writeBytes(OrdoLink.format(target))
                // Takes the name only with the whole content on the disk, and without [replace] only when it is free. Under
                // the name lock once more: another app may have put a file of its own there since it was read.
                CopyPublication(file) {
                    if (replace && !FileSnapshot.unchanged(file, before)) throw NoSuchFileException(link.toString())
                }.run {
                    if (file is LinuxPath) {
                        LinuxCopyMove.copy(
                            content.path.toByteString(), file.toByteString(),
                            CopyOptions(replace, false, false, true, PROGRESS_INTERVAL_MILLIS, null), sync = true
                        )
                    } else {
                        val options = if (replace) arrayOf(StandardCopyOption.REPLACE_EXISTING) else emptyArray()
                        ForeignCopyMove.copy(Paths.get(content.path), file, *options, sync = true)
                    }
                }
            } finally {
                content.delete()
            }
            if (file is LinuxPath) LinuxCopyMove.syncDirectoryOf(file.toString())
        }
    }
}

@Throws(IOException::class)
private fun FileJob.create(
    path: Path, @StringRes title: Int = R.string.file_job_create_error_title,
    @StringRes message: Int = R.string.file_job_create_error_message_format, make: () -> Unit
) {
    var retry: Boolean
    do {
        retry = false
        try {
            make()
        } catch (e: IOException) {
            if (e is InterruptedIOException && e.isJobCancel()) throw e
            e.printStackTrace()
            if (e is UserActionRequiredException) {
                val result = showUserAction(e)
                if (result) {
                    retry = true
                    continue
                }
            }
            val result = showErrorDialog(
                getString(title),
                getString(
                    message, getFileName(path), e.toUserMessage(service)
                ),
                getReadOnlyFileStore(path, e),
                false,
                getString(R.string.retry),
                getString(android.R.string.cancel),
                null
            )
            when (result.action) {
                FileJobErrorAction.POSITIVE -> {
                    retry = true
                    continue
                }
                FileJobErrorAction.NEGATIVE, FileJobErrorAction.CANCELED ->
                    throw InterruptedIOException()
                else -> throw AssertionError(result.action)
            }
        }
    } while (retry)
}

class DeleteFileJob(
    paths: List<Path>,
    private val permanently: Boolean = false,
    private val confirmedTrash: Set<Path>? = null
) : FileJob() {
    private val paths by lazy { ImageFileUnits.withoutCompanions(paths) }
    private val trashed = mutableListOf<CommandRunner.Trashed>()
    private var transferInfo: TransferInfo? = null

    override fun summary(): String? = transferInfo?.skippedFileCount?.takeIf { it > 0 }?.let {
        getQuantityString(R.plurals.file_job_done_skipped_format, it, it)
    }

    /** Read after the job finishes, including a partial success before cancellation. */
    internal fun trashJournal() = CommandRunner.Journal("delete", emptyList(), trashed.toList(), 0)

    private val deletedFiles = DeletedFiles()

    @Throws(IOException::class)
    override fun run() = deletedFiles.use { deletePaths() }

    private fun deletePaths() {
        val (trashPaths, permanentPaths) = if (confirmedTrash != null) {
            paths.partition { it in confirmedTrash }
        } else if (!permanently && Trash.isEnabled) {
            paths.partition { Trash.canTrash(it) }
        } else {
            emptyList<Path>() to paths
        }
        val actionAllInfo = ActionAllInfo()
        val deletePaths = permanentPaths.mapTo(mutableListOf()) { writable(it) }
        for (path in trashPaths) {
            if (!moveToTrash(path, actionAllInfo)) {
                deletePaths.add(path)
            }
            throwIfInterrupted()
        }
        if (deletePaths.isEmpty()) {
            return
        }
        val scanInfo = scan(deletePaths, R.plurals.file_job_delete_scan_notification_title_format)
        val transferInfo = TransferInfo(scanInfo, null)
        this.transferInfo = transferInfo
        for (path in deletePaths) {
            val payload = Trash.payloadOf(VolumeAccess.directPath(path))
            if (payload == null) {
                deleteRecursively(path, transferInfo, actionAllInfo)
            } else {
                val claimed = Trash.withClaim(payload) {
                    when {
                        payload.path == VolumeAccess.directPath(path).toString() -> {
                            if (path.exists(LinkOption.NOFOLLOW_LINKS)) {
                                deleteRecursively(path, transferInfo, actionAllInfo, Trash.entryForDeletion(payload))
                            }
                        }
                        // Gone as well when the entry was restored or purged meanwhile.
                        Files.notExists(Paths.get(payload.path), LinkOption.NOFOLLOW_LINKS) ->
                            if (path.exists(LinkOption.NOFOLLOW_LINKS)) {
                                deleteRecursively(path, transferInfo, actionAllInfo)
                            }
                        else -> transferInfo.skipFileIgnoringSize()
                    }
                }
                if (!claimed) transferInfo.skipFileIgnoringSize()
            }
            throwIfInterrupted()
        }
    }

    /**
     * False when the move failed and the user chose "Delete permanently" instead. That way out is offered whatever
     * the setting says: it may hide the choice up front, but a file that can't reach the trash (full volume) must
     * stay deletable. It is the neutral button, never the prominent one, and only ever for this one file: "Skip"
     * is the positive button and the only one "for all" applies to; Back skips too.
     */
    @Throws(IOException::class)
    private fun moveToTrash(path: Path, actionAllInfo: ActionAllInfo): Boolean {
        try {
            val entry = Trash.moveToTrashEntry(path)
            deletedFiles.trashed(entry)
            trashed += CommandRunner.Trashed(File(entry.originalPath), entry)
            return true
        } catch (e: IOException) {
            if (e is InterruptedIOException && e.isJobCancel()) throw e
            e.printStackTrace()
            if (actionAllInfo.skipDeleteError) {
                return true
            }
            val result = showErrorDialog(
                getString(R.string.file_job_trash_error_title),
                getString(
                    R.string.file_job_delete_error_message_format, getFileName(path),
                    e.toUserMessage(service)
                ),
                getReadOnlyFileStore(path, e),
                true,
                getString(R.string.skip),
                getString(android.R.string.cancel),
                getString(R.string.trash_delete_permanently_action)
            )
            return when (result.action) {
                FileJobErrorAction.POSITIVE -> {
                    if (result.isAll) {
                        actionAllInfo.skipDeleteError = true
                    }
                    true
                }
                FileJobErrorAction.NEGATIVE -> throw InterruptedIOException()
                FileJobErrorAction.NEUTRAL -> false
                FileJobErrorAction.CANCELED -> true
            }
        }
    }

    @Throws(IOException::class)
    private fun deleteRecursively(
        path: Path,
        transferInfo: TransferInfo,
        actionAllInfo: ActionAllInfo,
        entry: TrashEntry? = null
    ) {
        fun remove(item: Path, regularFile: Boolean, checkEmpty: Boolean = false): Boolean {
            if (!exactName(item)) {
                return delete(item, transferInfo, actionAllInfo, checkEmpty = checkEmpty)
            }
            val file = File(VolumeAccess.directPath(item).toString())
            val original = if (entry == null) item else entry.originalForDeletion(file)
            val video = regularFile && original != null && hasVideoThumbnail(original, if (entry == null) null else file)
            if (!delete(item, transferInfo, actionAllInfo, checkEmpty = checkEmpty)) return false
            if (entry != null) deletedFiles.deleted(item, video)
            if (original != null) deletedFiles.deleted(original, video)
            return true
        }

        // The folders of what was skipped stay without another question.
        val retainedDirectories = mutableSetOf<String>()
        Files.walkFileTree(path, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(directory: Path, attributes: BasicFileAttributes): FileVisitResult {
                return if (canVisitFolder(directory)) FileVisitResult.CONTINUE else FileVisitResult.SKIP_SUBTREE
            }

            @Throws(IOException::class)
            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                if (ImageFileUnits.wasHandled(file) || file != path && ImageFileUnits.accompaniesPicture(file, attributes)) {
                    return FileVisitResult.CONTINUE
                }
                val removed = ImageFileUnits.visiting(file, attributes) { remove(file, attributes.isRegularFile) }
                if (!removed && file != path) {
                    retainDirectoryAndParents(file.parent, path, retainedDirectories)
                }
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
                val result = handleVisitFailed(
                    file, exception, this, transferInfo, actionAllInfo, null
                )
                // Skipped, not deleted by a retry.
                if (!Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
                    retainDirectoryAndParents(file, path, retainedDirectories)
                }
                return result
            }

            @Throws(IOException::class)
            override fun postVisitDirectory(
                directory: Path,
                exception: IOException?
            ): FileVisitResult {
                if (exception != null) return visitFileFailed(directory, exception)
                if (directory.toString() in retainedDirectories) {
                    transferInfo.skipFileIgnoringSize()
                    postDeleteNotification(transferInfo, directory)
                } else if (!remove(directory, regularFile = false, checkEmpty = !directory.keepsFolderWithContent)) {
                    retainDirectoryAndParents(directory, path, retainedDirectories)
                }
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }
        })
    }
}

/** False when it was skipped and is still there. */
@Throws(IOException::class)
private fun FileJob.delete(
    path: Path, transferInfo: TransferInfo?, actionAllInfo: ActionAllInfo, movedTo: Path? = null,
    targetCreated: Boolean = false, checkEmpty: Boolean = movedTo != null
): Boolean {
    var retry: Boolean
    do {
        retry = false
        try {
            // SAF and WebDAV delete a folder with its content. A retry can find new children.
            if (checkEmpty && !isEmptyDirectory(path)) {
                if (transferInfo != null) {
                    transferInfo.skipFileIgnoringSize()
                    postDeleteNotification(transferInfo, path)
                }
                return false
            }
            FolderColors.duringFileOperation {
                path.delete()
                if (movedTo != null) {
                    FolderColors.finishDirectoryMove(path, movedTo, targetCreated)
                    HiddenFromView.finishDirectoryMove(path, movedTo, targetCreated)
                } else {
                    FolderColors.delete(path)
                    HiddenFromView.delete(path)
                }
                if (movedTo != null) TextMemory.moved(path, movedTo, finishingDirectory = true)
                else TextMemory.deleted(path, batched = true)
            }
            if (transferInfo != null) {
                transferInfo.incrementTransferredFileCount()
                postDeleteNotification(transferInfo, path)
            }
        } catch (e: IOException) {
            if (e is InterruptedIOException && e.isJobCancel()) throw e
            e.printStackTrace()
            // Filled up since the look above: the same as not empty there.
            if (actionAllInfo.skipDeleteError || checkEmpty && e is DirectoryNotEmptyException) {
                if (transferInfo != null) {
                    transferInfo.skipFileIgnoringSize()
                    postDeleteNotification(transferInfo, path)
                }
                return false
            }
            if (e is UserActionRequiredException) {
                val result = showUserAction(e)
                if (result) {
                    retry = true
                    continue
                }
            }
            val result = showErrorDialog(
                getString(R.string.file_job_delete_error_title),
                getString(
                    R.string.file_job_delete_error_message_format, getFileName(path), e.toUserMessage(service)
                ),
                getReadOnlyFileStore(path, e),
                true,
                getString(R.string.retry),
                getString(R.string.skip),
                getString(android.R.string.cancel)
            )
            when (result.action) {
                FileJobErrorAction.POSITIVE -> {
                    retry = true
                    continue
                }
                FileJobErrorAction.NEGATIVE -> {
                    if (result.isAll) {
                        actionAllInfo.skipDeleteError = true
                    }
                    if (transferInfo != null) {
                        transferInfo.skipFileIgnoringSize()
                        postDeleteNotification(transferInfo, path)
                    }
                    return false
                }
                FileJobErrorAction.CANCELED -> {
                    if (transferInfo != null) {
                        transferInfo.skipFileIgnoringSize()
                        postDeleteNotification(transferInfo, path)
                    }
                    return false
                }
                FileJobErrorAction.NEUTRAL -> throw InterruptedIOException()
                else -> throw AssertionError(result.action)
            }
        }
    } while (retry)
    return true
}

private fun FileJob.postDeleteNotification(transferInfo: TransferInfo, currentPath: Path) {
    postTransferCountNotification(
        transferInfo, currentPath, R.string.file_job_delete_notification_title_one_format,
        R.plurals.file_job_delete_notification_title_multiple_format
    )
}

class MoveFileJob(sources: List<Path>, private val targetDirectory: Path) : FileJob() {
    private val destination by lazy { writable(targetDirectory) }
    private val sources by lazy { ImageFileUnits.withoutCompanions(sources.map { writable(it) }, destination) }
    override val unfinishedTarget: Path?
        get() = targetDirectory

    private var transferInfo: TransferInfo? = null

    override fun summary(): String? = summaryOf(transferInfo, targetDirectory, R.plurals.file_job_done_moved_format)

    @Throws(IOException::class)
    override fun run() {
        val sourcesToMove = mutableListOf<Path>()
        for (source in sources) {
            val target = destination.resolveForeign(source.fileName)
            try {
                moveAtomically(source, target)
            } catch (e: IOException) {
                if (e is InterruptedIOException && e.isJobCancel()) throw e
                sourcesToMove.add(source)
            }
            throwIfInterrupted()
        }
        val scanInfo = scan(sourcesToMove, R.plurals.file_job_move_scan_notification_title_format)
        if (sourcesToMove.isEmpty()) return
        // A move within one SD card takes no space there either.
        val isWithinCard = destination !== targetDirectory &&
            sourcesToMove.any { it.fileSystem == destination.fileSystem }
        if (!isWithinCard) askIfSpaceIsShort(scanInfo, sourcesToMove, targetDirectory, true)
        val transferInfo = TransferInfo(scanInfo, targetDirectory)
        this.transferInfo = transferInfo
        val actionAllInfo = ActionAllInfo()
        for (source in sourcesToMove) {
            val target = destination.resolveForeign(source.fileName)
            moveRecursively(source, target, transferInfo, actionAllInfo)
            throwIfInterrupted()
        }
    }

    @Throws(IOException::class)
    private fun moveRecursively(
        source: Path,
        target: Path,
        transferInfo: TransferInfo,
        actionAllInfo: ActionAllInfo
    ) {
        val createdDirectories = mutableSetOf<String>()
        val retainedDirectories = mutableSetOf<String>()
        val directoryTargets = DirectoryTargets(source, target)
        Files.walkFileTree(source, object : SimpleFileVisitor<Path>() {
            @Throws(IOException::class)
            override fun preVisitDirectory(
                directory: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult {
                val directoryInTarget = directoryTargets.of(directory)
                try {
                    ImageFileUnits.visiting(directory, attributes) { moveAtomically(directory, directoryInTarget) }
                    throwIfInterrupted()
                    return FileVisitResult.SKIP_SUBTREE
                } catch (e: IOException) {
                    if (e is InterruptedIOException && e.isJobCancel()) throw e
                    e.printStackTrace()
                }
                if (!canVisitFolder(directory)) return FileVisitResult.SKIP_SUBTREE
                // False when the target directory already existed: the walk then merges and must not take its colour.
                val creating = !directoryInTarget.exists(LinkOption.NOFOLLOW_LINKS)
                var finalTarget = directoryInTarget
                val copied = ImageFileUnits.visiting(directory, attributes) {
                    copyForMove(directory, directoryInTarget, transferInfo, actionAllInfo) { finalTarget = it }
                }
                directoryTargets[directory] = finalTarget
                if (copied && creating) createdDirectories += directory.toString()
                if (!copied) retainDirectoryAndParents(directory, source, retainedDirectories)
                throwIfInterrupted()
                return if (copied) FileVisitResult.CONTINUE else FileVisitResult.SKIP_SUBTREE
            }

            @Throws(IOException::class)
            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                val fileInTarget = directoryTargets.of(file)
                if (ImageFileUnits.wasHandled(file) || file != source && ImageFileUnits.accompaniesPicture(file, attributes, fileInTarget)) {
                    return FileVisitResult.CONTINUE
                }
                try {
                    ImageFileUnits.visiting(file, attributes) { moveAtomically(file, fileInTarget) }
                    if (ImageFileUnits.wasRetained(file)) {
                        retainDirectoryAndParents(file.parent, source, retainedDirectories)
                        return FileVisitResult.CONTINUE
                    }
                    transferInfo.addTransferredFile(fileInTarget)
                    ++transferInfo.finishedFileCount
                    throwIfInterrupted()
                    return FileVisitResult.CONTINUE
                } catch (e: IOException) {
                    if (e is InterruptedIOException && e.isJobCancel()) throw e
                    e.printStackTrace()
                }
                val moved = ImageFileUnits.visiting(file, attributes) { moveByCopy(file, fileInTarget, transferInfo, actionAllInfo) }
                if (moved) ++transferInfo.finishedFileCount
                if (!moved) retainDirectoryAndParents(file.parent, source, retainedDirectories)
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
                val result = handleVisitFailed(
                    file, exception, this, transferInfo, actionAllInfo, CopyMoveType.MOVE
                )
                // Skipped (not moved by a retry): its folders must stay, a recursive delete would take it along.
                if (!Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
                    retainDirectoryAndParents(file, source, retainedDirectories)
                }
                return result
            }

            @Throws(IOException::class)
            override fun postVisitDirectory(
                directory: Path,
                exception: IOException?
            ): FileVisitResult? {
                if (exception != null) return visitFileFailed(directory, exception)
                if (shouldDeleteMovedDirectory(directory, retainedDirectories)) {
                    val removed = delete(
                        directory, null, actionAllInfo, directoryTargets.of(directory),
                        targetCreated = directory.toString() in createdDirectories
                    )
                    if (!removed) retainDirectoryAndParents(directory, source, retainedDirectories)
                }
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }
        })
    }
}

/** Where each folder of a walk went, so a folder renamed in the conflict dialog takes its content along. */
private class DirectoryTargets(private val source: Path, private val target: Path) {
    private val targets = mutableMapOf<Path, Path>()

    val root: Path
        get() = targets[source] ?: target

    operator fun set(directory: Path, directoryInTarget: Path) {
        targets[directory] = directoryInTarget
    }

    fun of(path: Path): Path =
        targets[path] ?: targets[path.parent]?.resolveForeign(path.fileName)
            ?: target.resolveForeign(source.relativize(path))
}

internal fun shouldDeleteMovedDirectory(directory: Path, retainedDirectories: Set<String>): Boolean =
    directory.toString() !in retainedDirectories

/** Refuses to delete a folder that is not empty, so nobody has to look first. */
private val Path.keepsFolderWithContent: Boolean
    get() = isLinuxPath || isFtpPath || isSftpPath || isSmbPath

/** False also when the folder cannot be listed: then it is kept. */
private fun isEmptyDirectory(directory: Path): Boolean =
    try {
        directory.newDirectoryStream().use { !it.iterator().hasNext() }
    } catch (e: IOException) {
        if (e is InterruptedIOException && e.isJobCancel()) throw e
        e.printStackTrace()
        false
    }

internal fun retainDirectoryAndParents(
    directory: Path,
    root: Path,
    retainedDirectories: MutableSet<String>
) {
    var current = directory
    while (true) {
        retainedDirectories += current.toString()
        if (current == root) return
        current = current.parent ?: return
    }
}

@Throws(IOException::class)
private fun FileJob.copyForMove(
    source: Path,
    target: Path,
    transferInfo: TransferInfo,
    actionAllInfo: ActionAllInfo,
    onRenamed: (Path) -> Unit = {}
): Boolean = copyOrMove(source, target, CopyMoveType.MOVE, true, true, transferInfo, actionAllInfo, onRenamed)

@Throws(IOException::class)
private fun FileJob.moveAtomically(source: Path, target: Path) {
    FolderColors.duringFileOperation {
        source.moveTo(target, LinkOption.NOFOLLOW_LINKS, StandardCopyOption.ATOMIC_MOVE)
        FolderColors.move(source, target)
        TextMemory.moved(source, target)
        HiddenFromView.move(source, target)
    }
}

@Throws(IOException::class)
private fun FileJob.moveByCopy(
    source: Path,
    target: Path,
    transferInfo: TransferInfo,
    actionAllInfo: ActionAllInfo
): Boolean =
    copyOrMove(source, target, CopyMoveType.MOVE, false, true, transferInfo, actionAllInfo)

// @see https://github.com/GNOME/nautilus/blob/master/src/nautilus-file-operations.c copy_move_file
@Throws(IOException::class)
private fun FileJob.copyOrMove(
    source: Path,
    target: Path,
    type: CopyMoveType,
    useCopy: Boolean,
    copyAttributes: Boolean,
    transferInfo: TransferInfo,
    actionAllInfo: ActionAllInfo,
    onRenamed: (Path) -> Unit = {}
): Boolean {
    val targetParent = target.parent
    if (targetParent.startsWith(source)) {
        // Don't allow copy/move into the source itself.
        if (actionAllInfo.skipCopyMoveIntoItself) {
            transferInfo.skipFile(source)
            postCopyMoveNotification(transferInfo, source, type)
            return false
        }
        val result = showErrorDialog(
            getString(
                type.getResourceId(
                    R.string.file_job_cannot_copy_into_itself_title,
                    R.string.file_job_cannot_extract_into_itself_title,
                    R.string.file_job_cannot_move_into_itself_title
                )
            ),
            getString(R.string.file_job_cannot_copy_move_into_itself_message),
            null,
            true,
            getString(R.string.skip),
            getString(android.R.string.cancel),
            null
        )
        return when (result.action) {
            FileJobErrorAction.POSITIVE -> {
                if (result.isAll) {
                    actionAllInfo.skipCopyMoveIntoItself = true
                }
                transferInfo.skipFile(source)
                postCopyMoveNotification(transferInfo, source, type)
                false
            }
            FileJobErrorAction.CANCELED -> {
                transferInfo.skipFile(source)
                postCopyMoveNotification(transferInfo, source, type)
                false
            }
            FileJobErrorAction.NEGATIVE -> throw InterruptedIOException()
            else -> throw AssertionError(result.action)
        }
    }
    if (source.startsWith(target)) {
        // Don't allow copy/move over the source itself or its ancestors.
        if (actionAllInfo.skipCopyMoveOverItself) {
            transferInfo.skipFile(source)
            postCopyMoveNotification(transferInfo, source, type)
            return false
        }
        val result = showErrorDialog(
            getString(
                type.getResourceId(
                    R.string.file_job_cannot_copy_over_itself_title,
                    R.string.file_job_cannot_extract_over_itself_title,
                    R.string.file_job_cannot_move_over_itself_title
                )
            ),
            getString(R.string.file_job_cannot_copy_move_over_itself_message),
            null,
            true,
            getString(R.string.skip),
            getString(android.R.string.cancel),
            null
        )
        return when (result.action) {
            FileJobErrorAction.POSITIVE -> {
                if (result.isAll) {
                    actionAllInfo.skipCopyMoveOverItself = true
                }
                transferInfo.skipFile(source)
                postCopyMoveNotification(transferInfo, source, type)
                false
            }
            FileJobErrorAction.CANCELED -> {
                transferInfo.skipFile(source)
                postCopyMoveNotification(transferInfo, source, type)
                false
            }
            FileJobErrorAction.NEGATIVE -> throw InterruptedIOException()
            else -> throw AssertionError(result.action)
        }
    }
    var target = target
    var isNameAdapted = false
    var approved: FileSnapshot? = null
    var replaceAll = actionAllInfo.replace
    var retry: Boolean
    do {
        retry = false
        val options = mutableListOf<CopyOption>().apply {
            this += LinkOption.NOFOLLOW_LINKS
            if (copyAttributes) {
                this += StandardCopyOption.COPY_ATTRIBUTES
            }
            this += ProgressCopyOption(PROGRESS_INTERVAL_MILLIS) {
                // A conflict after transfer started is a newly arrived file.
                replaceAll = false
                transferInfo.addToTransferredSize(it)
                postCopyMoveNotification(transferInfo, source, type)
            }
        }
        try {
            postCopyMoveNotification(transferInfo, source, type)
            // Consent belongs to the file shown, including across retries. Drop it if the check fails.
            val expected = approved
            if (expected != null) {
                approved = null
                val current = FileSnapshot.existing(target)
                if (current != null) {
                    if (!FileSnapshot.unchanged(target, expected)) throw FileAlreadyExistsException(target.toString())
                    approved = expected
                    options += StandardCopyOption.REPLACE_EXISTING
                }
            }
            if (useCopy) {
                source.copyTo(target, *options.toTypedArray())
            } else {
                FolderColors.duringFileOperation {
                    source.moveTo(target, *options.toTypedArray())
                    FolderColors.move(source, target)
                    TextMemory.moved(source, target)
                    // A picture whose edit could not follow stays where it is, and stays hidden there.
                    if (!ImageFileUnits.wasRetained(source)) HiddenFromView.move(source, target)
                }
            }
            transferInfo.incrementTransferredFileCount()
            if (isNameAdapted) ++transferInfo.adaptedNameCount
            postCopyMoveNotification(transferInfo, source, type)
        } catch (e: FileAlreadyExistsException) {
            val sourceFile = source.loadFileItem()
            val targetFile = FreshFileAttributes.read { target.loadFileItem() }
            val shown = FileSnapshot.from(target, targetFile.attributesNoFollowLinks)
            val sourceIsDirectory = sourceFile.attributesNoFollowLinks.isDirectory
            val targetIsDirectory = targetFile.attributesNoFollowLinks.isDirectory
            val isMerge = sourceIsDirectory && targetIsDirectory
            val canReplace = FileJobConflictDialogFragment.isReplaceable(
                sourceIsDirectory, targetIsDirectory
            )
            if (!isMerge && !canReplace && actionAllInfo.skipTypeMismatch) {
                transferInfo.skipFile(source)
                postCopyMoveNotification(transferInfo, source, type)
                return false
            }
            if (isMerge && actionAllInfo.merge) {
                transferInfo.addTransferredFile(target)
                postCopyMoveNotification(transferInfo, source, type)
                return true
            } else if (canReplace && replaceAll) {
                replaceAll = false
                approved = shown
                retry = true
                continue
            } else if ((isMerge && actionAllInfo.skipMerge)
                || (canReplace && actionAllInfo.skipReplace)) {
                transferInfo.skipFile(source)
                postCopyMoveNotification(transferInfo, source, type)
                return false
            }
            val result = showConflictDialog(sourceFile, targetFile, type)
            return when (result.action) {
                FileJobConflictAction.MERGE_OR_REPLACE -> {
                    if (result.isAll) {
                        if (isMerge) {
                            actionAllInfo.merge = true
                        } else if (canReplace) {
                            actionAllInfo.replace = true
                        }
                    }
                    if (isMerge) {
                        transferInfo.addTransferredFile(target)
                        postCopyMoveNotification(transferInfo, source, type)
                        true
                    } else if (canReplace) {
                        approved = shown
                        retry = true
                        continue
                    } else {
                        transferInfo.skipFile(source)
                        postCopyMoveNotification(transferInfo, source, type)
                        false
                    }
                }
                FileJobConflictAction.RENAME -> {
                    approved = null
                    replaceAll = false
                    target = target.resolveSibling(result.name)
                    onRenamed(target)
                    retry = true
                    continue
                }
                FileJobConflictAction.SKIP -> {
                    if (result.isAll) {
                        when {
                            isMerge -> actionAllInfo.skipMerge = true
                            canReplace -> actionAllInfo.skipReplace = true
                            else -> actionAllInfo.skipTypeMismatch = true
                        }
                    }
                    transferInfo.skipFile(source)
                    postCopyMoveNotification(transferInfo, source, type)
                    false
                }
                FileJobConflictAction.CANCELED -> {
                    transferInfo.skipFile(source)
                    postCopyMoveNotification(transferInfo, source, type)
                    false
                }
                FileJobConflictAction.CANCEL -> throw InterruptedIOException()
            }
        } catch (e: IOException) {
            if (e is InterruptedIOException && e.isJobCancel()) throw e
            e.printStackTrace()
            // Even before the first progress callback a failed transfer may have left time for a new file.
            replaceAll = false
            // Android 11+ refuses such a name on shared storage as if it were a missing permission.
            if (e is InvalidFileNameException || e is AccessDeniedException) {
                val name = adaptFileName(getFileName(target))
                if (name != null) {
                    approved = null
                    target = target.resolveSibling(name)
                    onRenamed(target)
                    isNameAdapted = true
                    retry = true
                    continue
                }
            }
            if (actionAllInfo.skipCopyMoveError) {
                transferInfo.skipFile(source)
                postCopyMoveNotification(transferInfo, source, type)
                return false
            }
            if (e is UserActionRequiredException) {
                val result = showUserAction(e)
                if (result) {
                    retry = true
                    continue
                }
            }
            val result = showErrorDialog(
                getString(
                    type.getResourceId(
                        R.string.file_job_copy_error_title_format,
                        R.string.file_job_extract_error_title_format,
                        R.string.file_job_move_error_title_format
                    ), getFileName(source)
                ),
                getString(
                    type.getResourceId(
                        R.string.file_job_copy_error_message_format,
                        R.string.file_job_extract_error_message_format,
                        R.string.file_job_move_error_message_format
                    ), getFileName(targetParent), e.toUserMessage(service)
                ),
                getReadOnlyFileStore(target, e),
                true,
                getString(R.string.retry),
                getString(R.string.skip),
                getString(android.R.string.cancel)
            )
            return when (result.action) {
                FileJobErrorAction.POSITIVE -> {
                    retry = true
                    continue
                }
                FileJobErrorAction.NEGATIVE -> {
                    if (result.isAll) {
                        actionAllInfo.skipCopyMoveError = true
                    }
                    transferInfo.skipFile(source)
                    postCopyMoveNotification(transferInfo, source, type)
                    false
                }
                FileJobErrorAction.CANCELED -> {
                    transferInfo.skipFile(source)
                    postCopyMoveNotification(transferInfo, source, type)
                    false
                }
                FileJobErrorAction.NEUTRAL -> throw InterruptedIOException()
            }
        }
    } while (retry)
    return !ImageFileUnits.wasRetained(source)
}

private fun FileJob.postCopyMoveNotification(
    transferInfo: TransferInfo,
    currentSource: Path,
    type: CopyMoveType
) {
    postTransferSizeNotification(
        transferInfo, currentSource, type.getResourceId(
            R.string.file_job_copy_notification_title_one_format,
            R.string.file_job_extract_notification_title_one_format,
            R.string.file_job_move_notification_title_one_format
        ), type.getResourceId(
            R.plurals.file_job_copy_notification_title_multiple_format,
            R.plurals.file_job_extract_notification_title_multiple_format,
            R.plurals.file_job_move_notification_title_multiple_format
        )
    )
}

class InstallApkJob(private val file: Path) : FileJob() {
    override fun run() {
        open(
            file, "install", R.string.file_install_apk_from_background_title_format,
            R.string.file_install_apk_from_background_text
        ) { file ->
            val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                file.fileProviderUri
            } else {
                // PackageInstaller only supports file URI before N.
                Uri.fromFile(file.toFile())
            }
            uri.createInstallPackageIntent()
        }
    }
}

class OpenFileJob(
    private val file: Path,
    private val mimeType: MimeType,
    private val withChooser: Boolean
) : FileJob() {
    override fun run() {
        open(
            file, "open", R.string.file_open_from_background_title_format,
            R.string.file_open_from_background_text
        ) { file ->
            // An entry of an archive is a copy in Ordo's own cache: it stays in Ordo's viewers whatever the setting
            // "Open with other apps" says (#497); "Open with" hands it out as before.
            val own = !withChooser
            val name = this.file.name
            file.fileProviderUri.createViewIntent(mimeType)
                .apply {
                    // The same viewers as for a file outside an archive (FileListFragment.openFileWithIntent), so an
                    // entry of a ZIP does not end in the system's "Open with" (#304).
                    if (own && mimeType.isImage) {
                        setClass(service, ImageViewerActivity::class.java)
                        ImageViewerActivity.putExtras(this, listOf(file), 0)
                    } else if (own && (mimeType.isPlayableAudio ||
                            mimeType.isVideo && file.isLocalWebm && file.hasOnlyAudioTracks())) {
                        setClass(service, AudioPlayerActivity::class.java)
                    } else if (own && mimeType.isVideo) {
                        setClass(service, VideoPlayerActivity::class.java)
                    } else if (own && mimeType.value == "application/pdf") {
                        setClass(service, PdfViewerActivity::class.java)
                        FileListOrigin.stamp(this)
                    } else if (own && mimeType.canOpenAsText(name) &&
                        (!mimeType.prefersExternalViewer || !OpenWith.hasOtherViewer(service, this))) {
                        setClass(service, TextEditorInternalActivity::class.java)
                    }
                    if (component != null) extraPath = file
                }
                .let {
                    if (withChooser) {
                        val initialIntents = mutableListOf(
                            OpenFileAsDialogActivity::class.createIntent()
                                .putArgs(OpenFileAsDialogFragment.Args(file))
                        )
                        if (mimeType.canOpenAsText(name)) {
                            initialIntents += Intent(it).apply { extraPath = file }
                                .setClass(service, TextEditorInternalActivity::class.java)
                        }
                        OpenWith.remember(file, mimeType, it.data)
                        it.withChooser(*initialIntents.toTypedArray()).withoutExportedTextEditor(service)
                    } else {
                        it
                    }
                }
        }
    }
}

// Private cache: files in the external cache are readable by other apps and outlive the job.
private val FileJob.cacheDirectory: File
    get() = service.cacheDir

internal const val OPEN_CACHE_MAX_AGE_MILLIS = 60 * 60 * 1000L

internal fun deleteStaleCacheEntries(directory: File, now: Long, maxAgeMillis: Long) {
    directory.listFiles()?.forEach {
        if (now - it.lastModified() > maxAgeMillis) {
            it.deleteRecursively()
        }
    }
}

@Throws(IOException::class)
private fun FileJob.open(
    file: Path,
    cacheKind: String,
    @StringRes notificationTitleFormatRes: Int,
    @StringRes notificationTextRes: Int,
    intentCreator: (Path) -> Intent
) {
    val targetFile = copyToOpenCache(file, newOpenCacheFolder(cacheKind)) ?: return
    val intent = intentCreator(targetFile)
    fun start(target: Intent) {
        target.putPlayerQueue(listOf(targetFile), 0)
        BackgroundActivityStarter.startActivity(
            target, getString(notificationTitleFormatRes, getTargetFileName(file)),
            getString(notificationTextRes), service
        )
    }
    // A tap on an archive entry: use the entry as the key, not the new cache copy. A delayed
    // notification must keep the private editor trampoline and never bring a task forward here.
    if (this is OpenFileJob && BackgroundActivityStarter.isInForeground &&
        Settings.OPEN_FILES_IN_OWN_WINDOW.valueCompat) {
        runBlocking { OwnWindow.launch(service, file, intent, file.name, ::start) }
    } else {
        start(intent)
    }
}

/**
 * A folder of its own in the open cache for one job: what the job hands to another app has a name nobody can guess,
 * cannot overwrite what an earlier job handed out, and ages on its own. The stale ones are swept once, here.
 */
@Throws(IOException::class)
private fun FileJob.newOpenCacheFolder(kind: String): Path {
    val openCache = File(cacheDirectory, AppPrivateStorage.OPEN_CACHE_DIRECTORY)
    deleteStaleCacheEntries(openCache, System.currentTimeMillis(), OPEN_CACHE_MAX_AGE_MILLIS)
    return Paths.get(File(openCache, "$kind-${UUID.randomUUID()}").path).also { it.createDirectories() }
}

/** Copies [file] into [cacheDirectory] (inside the open cache) and returns the copy, or null if cancelled. */
@Throws(IOException::class)
private fun FileJob.copyToOpenCache(file: Path, cacheDirectory: Path): Path? {
    val isExtract = file.isArchivePath
    val scanInfo = scan(
        file, if (isExtract) {
            R.plurals.file_job_extract_scan_notification_title_format
        } else {
            R.plurals.file_job_copy_scan_notification_title_format
        }
    )
    cacheDirectory.createDirectories()
    val targetFileName = getTargetFileName(file)
    val targetFile = cacheDirectory.resolveForeign(targetFileName)
    val transferInfo = TransferInfo(scanInfo, cacheDirectory)
    val actionAllInfo = ActionAllInfo(replace = true)
    val copied = copy(file, targetFile, isExtract, transferInfo, actionAllInfo)
    return if (copied) targetFile else null
}

/**
 * Shares files. The provider refuses archive entries, so those are copied to the open cache first and the copy is
 * shared. Each file gets its own sub folder there: entries from different archives can have the same name.
 */
class ShareFileJob(
    private val files: List<Path>,
    private val mimeTypes: List<MimeType>
) : FileJob() {
    override fun run() {
        val folder by lazy { newOpenCacheFolder("share") }
        val shared = files.mapIndexed { index, file ->
            if (file.isArchivePath) {
                copyToOpenCache(file, folder.resolve(index.toString())) ?: return
            } else {
                file
            }
        }
        val intent = shared.map { it.fileProviderUri }.createSendStreamIntent(mimeTypes).withChooser()
        BackgroundActivityStarter.startActivity(
            intent, getString(R.string.file_share_from_background_title_format, getTargetFileName(files.first())),
            getString(R.string.file_share_from_background_text), service
        )
    }
}

class RenameFileJob(private val path: Path, private val newName: String) : FileJob() {
    @Throws(IOException::class)
    override fun run() {
        if (!exactName(newName)) throw InvalidFileNameException(null)
        val path = writable(path)
        rename(path, path.resolveSibling(newName))
    }
}

@Throws(IOException::class)
private fun FileJob.rename(path: Path, newPath: Path) {
    var retry: Boolean
    do {
        retry = false
        try {
            moveAtomically(path, newPath)
        } catch (e: IOException) {
            if (e is InterruptedIOException && e.isJobCancel()) throw e
            e.printStackTrace()
            if (e is UserActionRequiredException) {
                val result = showUserAction(e)
                if (result) {
                    retry = true
                    continue
                }
            }
            val result = showErrorDialog(
                getString(R.string.file_job_rename_error_title_format, getFileName(path)),
                getString(
                    R.string.file_job_rename_error_message_format, getFileName(newPath),
                    e.toUserMessage(service)
                ),
                getReadOnlyFileStore(path, e),
                false,
                getString(R.string.retry),
                getString(android.R.string.cancel),
                null
            )
            when (result.action) {
                FileJobErrorAction.POSITIVE -> {
                    retry = true
                    continue
                }
                FileJobErrorAction.NEGATIVE, FileJobErrorAction.CANCELED ->
                    throw InterruptedIOException()
                else -> throw AssertionError(result.action)
            }
        }
    } while (retry)
}

class RestoreFileSeLinuxContextJob(
    private val path: Path,
    private val recursive: Boolean
) : FileJob() {
    @Throws(IOException::class)
    override fun run() {
        val scanInfo = scan(
            path, recursive,
            R.plurals.file_job_restore_selinux_context_scan_notification_title_format
        )
        val transferInfo = TransferInfo(scanInfo, null)
        val actionAllInfo = ActionAllInfo()
        walkFileTreeForSettingAttributes(path, recursive, object : SimpleFileVisitor<Path>() {
            @Throws(IOException::class)
            override fun preVisitDirectory(
                directory: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult = visitFile(directory, attributes)

            @Throws(IOException::class)
            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                restoreSeLinuxContext(file, !attributes.isSymbolicLink, transferInfo, actionAllInfo)
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.visitFileFailed(file, exception)
            }

            @Throws(IOException::class)
            override fun postVisitDirectory(
                directory: Path,
                exception: IOException?
            ): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.postVisitDirectory(directory, exception)
            }
        })
    }
}

@Throws(IOException::class)
private fun FileJob.restoreSeLinuxContext(
    path: Path,
    followLinks: Boolean,
    transferInfo: TransferInfo,
    actionAllInfo: ActionAllInfo
) {
    var retry: Boolean
    do {
        retry = false
        try {
            val options = if (followLinks) arrayOf() else arrayOf(LinkOption.NOFOLLOW_LINKS)
            path.restoreSeLinuxContext(*options)
            transferInfo.incrementTransferredFileCount()
            postRestoreSeLinuxContextNotification(transferInfo, path)
        } catch (e: IOException) {
            if (e is InterruptedIOException && e.isJobCancel()) throw e
            e.printStackTrace()
            if (actionAllInfo.skipRestoreSeLinuxContextError) {
                transferInfo.skipFileIgnoringSize()
                postRestoreSeLinuxContextNotification(transferInfo, path)
                return
            }
            if (e is UserActionRequiredException) {
                val result = showUserAction(e)
                if (result) {
                    retry = true
                    continue
                }
            }
            val result = showErrorDialog(
                getString(R.string.file_job_restore_selinux_context_error_title),
                getString(
                    R.string.file_job_restore_selinux_context_error_message_format,
                    getFileName(path), e.toUserMessage(service)
                ),
                getReadOnlyFileStore(path, e),
                true,
                getString(R.string.retry),
                getString(R.string.skip),
                getString(android.R.string.cancel)
            )
            when (result.action) {
                FileJobErrorAction.POSITIVE -> {
                    retry = true
                    continue
                }
                FileJobErrorAction.NEGATIVE -> {
                    if (result.isAll) {
                        actionAllInfo.skipRestoreSeLinuxContextError = true
                    }
                    transferInfo.skipFileIgnoringSize()
                    postRestoreSeLinuxContextNotification(transferInfo, path)
                    return
                }
                FileJobErrorAction.CANCELED -> {
                    transferInfo.skipFileIgnoringSize()
                    postRestoreSeLinuxContextNotification(transferInfo, path)
                    return
                }
                FileJobErrorAction.NEUTRAL -> throw InterruptedIOException()
                else -> throw AssertionError(result.action)
            }
        }
    } while (retry)
}

private fun FileJob.postRestoreSeLinuxContextNotification(
    transferInfo: TransferInfo,
    currentPath: Path
) {
    postTransferCountNotification(
        transferInfo, currentPath,
        R.string.file_job_restore_selinux_context_notification_title_one_format,
        R.plurals.file_job_restore_selinux_context_notification_title_multiple_format
    )
}

class SaveFileJob(private val source: Path, private val target: Path) : FileJob() {
    @Throws(IOException::class)
    override fun run() {
        // The source comes from another app's intent; look once more right before the copy.
        if (service.isAppPrivatePath(source)) {
            throw java8.nio.file.AccessDeniedException(source.toString())
        }
        save(source, writable(target))
    }
}

@Throws(IOException::class)
private fun FileJob.save(source: Path, target: Path) {
    val scanInfo = scan(source, R.plurals.file_job_copy_scan_notification_title_format)
    val targetParent = target.parent
    val transferInfo = TransferInfo(scanInfo, targetParent)
    val actionAllInfo = ActionAllInfo(replace = true)
    val copied = copy(source, target, false, transferInfo, actionAllInfo)
    if (!copied) {
        return
    }
    showToast(
        getString(R.string.save_as_success_format, getFileName(target), getFileName(targetParent))
    )
}

class SetFileGroupJob(
    private val path: Path,
    private val group: PosixGroup,
    private val recursive: Boolean
) : FileJob() {
    @Throws(IOException::class)
    override fun run() {
        val scanInfo = scan(
            path, recursive, R.plurals.file_job_set_group_scan_notification_title_format
        )
        val transferInfo = TransferInfo(scanInfo, null)
        val actionAllInfo = ActionAllInfo()
        walkFileTreeForSettingAttributes(path, recursive, object : SimpleFileVisitor<Path>() {
            @Throws(IOException::class)
            override fun preVisitDirectory(
                directory: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult = visitFile(directory, attributes)

            @Throws(IOException::class)
            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                setGroup(file, group, !attributes.isSymbolicLink, transferInfo, actionAllInfo)
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.visitFileFailed(file, exception)
            }

            @Throws(IOException::class)
            override fun postVisitDirectory(
                directory: Path,
                exception: IOException?
            ): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.postVisitDirectory(directory, exception)
            }
        })
    }
}

@Throws(IOException::class)
private fun FileJob.setGroup(
    path: Path,
    group: PosixGroup,
    followLinks: Boolean,
    transferInfo: TransferInfo,
    actionAllInfo: ActionAllInfo
) {
    var retry: Boolean
    do {
        retry = false
        try {
            val options = if (followLinks) arrayOf() else arrayOf(LinkOption.NOFOLLOW_LINKS)
            path.setGroup(group, *options)
            transferInfo.incrementTransferredFileCount()
            postSetGroupNotification(transferInfo, path)
        } catch (e: IOException) {
            if (e is InterruptedIOException && e.isJobCancel()) throw e
            e.printStackTrace()
            if (actionAllInfo.skipSetGroupError) {
                transferInfo.skipFileIgnoringSize()
                postSetGroupNotification(transferInfo, path)
                return
            }
            if (e is UserActionRequiredException) {
                val result = showUserAction(e)
                if (result) {
                    retry = true
                    continue
                }
            }
            val result = showErrorDialog(
                getString(R.string.file_job_set_group_error_title_format, getFileName(path)),
                getString(
                    R.string.file_job_set_group_error_message_format, getPrincipalName(group),
                    e.toUserMessage(service)
                ),
                getReadOnlyFileStore(path, e),
                true,
                getString(R.string.retry),
                getString(R.string.skip),
                getString(android.R.string.cancel)
            )
            when (result.action) {
                FileJobErrorAction.POSITIVE -> {
                    retry = true
                    continue
                }
                FileJobErrorAction.NEGATIVE -> {
                    if (result.isAll) {
                        actionAllInfo.skipSetGroupError = true
                    }
                    transferInfo.skipFileIgnoringSize()
                    postSetGroupNotification(transferInfo, path)
                    return
                }
                FileJobErrorAction.CANCELED -> {
                    transferInfo.skipFileIgnoringSize()
                    postSetGroupNotification(transferInfo, path)
                    return
                }
                FileJobErrorAction.NEUTRAL -> throw InterruptedIOException()
                else -> throw AssertionError(result.action)
            }
        }
    } while (retry)
}

private fun FileJob.postSetGroupNotification(transferInfo: TransferInfo, currentPath: Path) {
    postTransferCountNotification(
        transferInfo, currentPath, R.string.file_job_set_group_notification_title_one_format,
        R.plurals.file_job_set_group_notification_title_multiple_format
    )
}

class SetFileModeJob(
    private val path: Path,
    private val mode: Set<PosixFileModeBit>,
    private val recursive: Boolean,
    private val uppercaseX: Boolean
) : FileJob() {
    @Throws(IOException::class)
    override fun run() {
        val scanInfo = scan(
            path, recursive, R.plurals.file_job_set_mode_scan_notification_title_format
        )
        val transferInfo = TransferInfo(scanInfo, null)
        val actionAllInfo = ActionAllInfo()
        walkFileTreeForSettingAttributes(path, recursive, object : SimpleFileVisitor<Path>() {
            @Throws(IOException::class)
            override fun preVisitDirectory(
                directory: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult = visitFile(directory, attributes)

            @Throws(IOException::class)
            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                if (attributes.isSymbolicLink) {
                    // We cannot set mode on symbolic links.
                    transferInfo.skipFileIgnoringSize()
                    return FileVisitResult.CONTINUE
                }
                // The file may actually be a directory if we are not entering it.
                val mode = if (!attributes.isDirectory) getFileMode(file) else mode
                setMode(file, mode, transferInfo, actionAllInfo)
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.visitFileFailed(file, exception)
            }

            @Throws(IOException::class)
            override fun postVisitDirectory(
                directory: Path,
                exception: IOException?
            ): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.postVisitDirectory(directory, exception)
            }
        })
    }

    @Throws(IOException::class)
    private fun getFileMode(file: Path): Set<PosixFileModeBit> {
        if (file == path || !uppercaseX) {
            return mode
        }
        val mode = mode.toEnumSet()
        val currentMode = file.getMode(LinkOption.NOFOLLOW_LINKS)!!
        if (PosixFileModeBit.OWNER_EXECUTE !in currentMode) {
            mode -= PosixFileModeBit.OWNER_EXECUTE
        }
        if (PosixFileModeBit.GROUP_EXECUTE !in currentMode) {
            mode -= PosixFileModeBit.GROUP_EXECUTE
        }
        if (PosixFileModeBit.OTHERS_EXECUTE !in currentMode) {
            mode -= PosixFileModeBit.OTHERS_EXECUTE
        }
        return mode
    }
}

@Throws(IOException::class)
private fun FileJob.setMode(
    path: Path,
    mode: Set<PosixFileModeBit>,
    transferInfo: TransferInfo,
    actionAllInfo: ActionAllInfo
) {
    var retry: Boolean
    do {
        retry = false
        try {
            // This will always follow symbolic links.
            path.setMode(mode)
            transferInfo.incrementTransferredFileCount()
            postSetModeNotification(transferInfo, path)
        } catch (e: IOException) {
            if (e is InterruptedIOException && e.isJobCancel()) throw e
            e.printStackTrace()
            if (actionAllInfo.skipSetModeError) {
                transferInfo.skipFileIgnoringSize()
                postSetModeNotification(transferInfo, path)
                return
            }
            if (e is UserActionRequiredException) {
                val result = showUserAction(e)
                if (result) {
                    retry = true
                    continue
                }
            }
            val result = showErrorDialog(
                getString(R.string.file_job_set_mode_error_title_format, getFileName(path)),
                getString(
                    R.string.file_job_set_mode_error_message_format, mode.toModeString(),
                    e.toUserMessage(service)
                ),
                getReadOnlyFileStore(path, e),
                true,
                getString(R.string.retry),
                getString(R.string.skip),
                getString(android.R.string.cancel)
            )
            when (result.action) {
                FileJobErrorAction.POSITIVE -> {
                    retry = true
                    continue
                }
                FileJobErrorAction.NEGATIVE -> {
                    if (result.isAll) {
                        actionAllInfo.skipSetModeError = true
                    }
                    transferInfo.skipFileIgnoringSize()
                    postSetModeNotification(transferInfo, path)
                    return
                }
                FileJobErrorAction.CANCELED -> {
                    transferInfo.skipFileIgnoringSize()
                    postSetModeNotification(transferInfo, path)
                    return
                }
                FileJobErrorAction.NEUTRAL -> throw InterruptedIOException()
                else -> throw AssertionError(result.action)
            }
        }
    } while (retry)
}

private fun FileJob.postSetModeNotification(transferInfo: TransferInfo, currentPath: Path) {
    postTransferCountNotification(
        transferInfo, currentPath, R.string.file_job_set_mode_notification_title_one_format,
        R.plurals.file_job_set_mode_notification_title_multiple_format
    )
}

class SetFileOwnerJob(
    private val path: Path,
    private val owner: PosixUser,
    private val recursive: Boolean
) : FileJob() {
    @Throws(IOException::class)
    override fun run() {
        val scanInfo = scan(
            path, recursive, R.plurals.file_job_set_owner_scan_notification_title_format
        )
        val transferInfo = TransferInfo(scanInfo, null)
        val actionAllInfo = ActionAllInfo()
        walkFileTreeForSettingAttributes(path, recursive, object : SimpleFileVisitor<Path>() {
            @Throws(IOException::class)
            override fun preVisitDirectory(
                directory: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult = visitFile(directory, attributes)

            @Throws(IOException::class)
            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                setOwner(file, owner, !attributes.isSymbolicLink, transferInfo, actionAllInfo)
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.visitFileFailed(file, exception)
            }

            @Throws(IOException::class)
            override fun postVisitDirectory(
                directory: Path,
                exception: IOException?
            ): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.postVisitDirectory(directory, exception)
            }
        })
    }
}

@Throws(IOException::class)
private fun FileJob.setOwner(
    path: Path,
    owner: PosixUser,
    followLinks: Boolean,
    transferInfo: TransferInfo,
    actionAllInfo: ActionAllInfo
) {
    var retry: Boolean
    do {
        retry = false
        try {
            val options = if (followLinks) arrayOf() else arrayOf(LinkOption.NOFOLLOW_LINKS)
            path.setOwner(owner, *options)
            transferInfo.incrementTransferredFileCount()
            postSetOwnerNotification(transferInfo, path)
        } catch (e: IOException) {
            if (e is InterruptedIOException && e.isJobCancel()) throw e
            e.printStackTrace()
            if (actionAllInfo.skipSetOwnerError) {
                transferInfo.skipFileIgnoringSize()
                postSetOwnerNotification(transferInfo, path)
                return
            }
            if (e is UserActionRequiredException) {
                val result = showUserAction(e)
                if (result) {
                    retry = true
                    continue
                }
            }
            val result = showErrorDialog(
                getString(R.string.file_job_set_owner_error_title_format, getFileName(path)),
                getString(
                    R.string.file_job_set_owner_error_message_format, getPrincipalName(owner),
                    e.toUserMessage(service)
                ),
                getReadOnlyFileStore(path, e),
                true,
                getString(R.string.retry),
                getString(R.string.skip),
                getString(android.R.string.cancel)
            )
            when (result.action) {
                FileJobErrorAction.POSITIVE -> {
                    retry = true
                    continue
                }
                FileJobErrorAction.NEGATIVE -> {
                    if (result.isAll) {
                        actionAllInfo.skipSetOwnerError = true
                    }
                    transferInfo.skipFileIgnoringSize()
                    postSetOwnerNotification(transferInfo, path)
                    return
                }
                FileJobErrorAction.CANCELED -> {
                    transferInfo.skipFileIgnoringSize()
                    postSetOwnerNotification(transferInfo, path)
                    return
                }
                FileJobErrorAction.NEUTRAL -> throw InterruptedIOException()
                else -> throw AssertionError(result.action)
            }
        }
    } while (retry)
}

private fun FileJob.postSetOwnerNotification(transferInfo: TransferInfo, currentPath: Path) {
    postTransferCountNotification(
        transferInfo, currentPath, R.string.file_job_set_owner_notification_title_one_format,
        R.plurals.file_job_set_owner_notification_title_multiple_format
    )
}

private fun FileJob.getPrincipalName(principal: PosixPrincipal): String =
    principal.name ?: principal.id.toString()

class SetFileSeLinuxContextJob(
    private val path: Path,
    private val seLinuxContext: String,
    private val recursive: Boolean
) : FileJob() {
    @Throws(IOException::class)
    override fun run() {
        val scanInfo = scan(
            path, recursive, R.plurals.file_job_set_selinux_context_scan_notification_title_format
        )
        val transferInfo = TransferInfo(scanInfo, null)
        val actionAllInfo = ActionAllInfo()
        walkFileTreeForSettingAttributes(path, recursive, object : SimpleFileVisitor<Path>() {
            @Throws(IOException::class)
            override fun preVisitDirectory(
                directory: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult = visitFile(directory, attributes)

            @Throws(IOException::class)
            override fun visitFile(
                file: Path,
                attributes: BasicFileAttributes
            ): FileVisitResult {
                setSeLinuxContext(
                    file, seLinuxContext, !attributes.isSymbolicLink, transferInfo, actionAllInfo
                )
                throwIfInterrupted()
                return FileVisitResult.CONTINUE
            }

            @Throws(IOException::class)
            override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.visitFileFailed(file, exception)
            }

            @Throws(IOException::class)
            override fun postVisitDirectory(
                directory: Path,
                exception: IOException?
            ): FileVisitResult {
                // TODO: Prompt retry, skip, skip-all or abort.
                return super.postVisitDirectory(directory, exception)
            }
        })
    }
}

@Throws(IOException::class)
private fun FileJob.setSeLinuxContext(
    path: Path,
    seLinuxContext: String,
    followLinks: Boolean,
    transferInfo: TransferInfo,
    actionAllInfo: ActionAllInfo
) {
    var retry: Boolean
    do {
        retry = false
        try {
            val options = if (followLinks) arrayOf() else arrayOf(LinkOption.NOFOLLOW_LINKS)
            path.setSeLinuxContext(seLinuxContext.toByteString(), *options)
            transferInfo.incrementTransferredFileCount()
            postSetSeLinuxContextNotification(transferInfo, path)
        } catch (e: IOException) {
            if (e is InterruptedIOException && e.isJobCancel()) throw e
            e.printStackTrace()
            if (actionAllInfo.skipSetSeLinuxContextError) {
                transferInfo.skipFileIgnoringSize()
                postSetSeLinuxContextNotification(transferInfo, path)
                return
            }
            if (e is UserActionRequiredException) {
                val result = showUserAction(e)
                if (result) {
                    retry = true
                    continue
                }
            }
            val result = showErrorDialog(
                getString(
                    R.string.file_job_set_selinux_context_error_title_format, getFileName(path)
                ),
                getString(
                    R.string.file_job_set_selinux_context_error_message_format, seLinuxContext,
                    e.toUserMessage(service)
                ),
                getReadOnlyFileStore(path, e),
                true,
                getString(R.string.retry),
                getString(R.string.skip),
                getString(android.R.string.cancel)
            )
            when (result.action) {
                FileJobErrorAction.POSITIVE -> {
                    retry = true
                    continue
                }
                FileJobErrorAction.NEGATIVE -> {
                    if (result.isAll) {
                        actionAllInfo.skipSetSeLinuxContextError = true
                    }
                    transferInfo.skipFileIgnoringSize()
                    postSetSeLinuxContextNotification(transferInfo, path)
                    return
                }
                FileJobErrorAction.CANCELED -> {
                    transferInfo.skipFileIgnoringSize()
                    postSetSeLinuxContextNotification(transferInfo, path)
                    return
                }
                FileJobErrorAction.NEUTRAL -> throw InterruptedIOException()
                else -> throw AssertionError(result.action)
            }
        }
    } while (retry)
}

private fun FileJob.postSetSeLinuxContextNotification(
    transferInfo: TransferInfo,
    currentPath: Path
) {
    postTransferCountNotification(
        transferInfo, currentPath,
        R.string.file_job_set_selinux_context_notification_title_one_format,
        R.plurals.file_job_set_selinux_context_notification_title_multiple_format
    )
}

class WriteFileJob(
    private val file: Path,
    private val content: ByteArray,
    private val listener: ((Boolean) -> Unit)?,
    private val externalFileStorageRoots: List<String>? = null,
    /** [writeStamp] of the file when it was read; another one means it changed since. */
    private val loadedStamp: Pair<FileTime, Long>? = null,
    /** When mtime is missing or unreliable, same-length edits are caught by comparing bytes. */
    private val loadedContentDigest: ByteArray? = null,
    /** "Save as": what stood under the name when it was chosen. */
    private val chosen: WriteVersion? = null
) : FileJob() {
    override val namesVaultFiles: Boolean
        get() = VaultProvider.isVault(file)

    override fun onPreparationFailed(exception: Exception) {
        listener?.let { mainExecutor.execute { it(false) } }
    }

    @Throws(IOException::class)
    override fun run() {
        var successful = false
        try {
            val target = if (externalFileStorageRoots == null) writable(file) else file
            val version = chosen ?: WriteVersion(loadedStamp, loadedContentDigest?.toByteString())
                .takeIf { loadedStamp != null || loadedContentDigest != null }
            // The system names the time less exactly than the direct path did; the content tells a change as well.
            val expected = if (target === file || version?.digest == null) version else version.copy(stamp = null)
            successful = write(target, content, externalFileStorageRoots, expected)
        } finally {
            listener?.let { mainExecutor.execute { it(successful) } }
        }
    }
}

/** A confirmation authorizes only the version we saw. Unwind the reservation before asking. */
data class WriteVersion(
    val stamp: Pair<FileTime, Long>?, val digest: ByteString?, val missing: Boolean = false
) {
    class Changed(val current: WriteVersion) : IOException()

    companion object {
        /** The file [seen] in a list, with what it holds. Of one that is too large nothing can be told: then it is asked about again. */
        internal fun of(file: Path, seen: Pair<FileTime, Long>): WriteVersion =
            WriteVersion(seen, (if (file.writeStamp() == seen) file.newInputStream().use { it.writeDigest() } else null) ?: ByteString.EMPTY)
    }

    fun check(file: Path, allowLateMetadata: Boolean = false) {
        val current = try {
            FreshFileAttributes.read {
                val time = if (stamp != null || missing) file.readWriteStamp() else null
                val bytes = if (digest != null || missing || time != stamp) {
                    file.newInputStream().use { it.writeDigest() }
                } else null
                // If the file grew beyond the digest limit, a confirmation still needs a stamp.
                WriteVersion(if (bytes == null && time == null) file.readWriteStamp() else time, bytes)
            }
        } catch (_: NoSuchFileException) {
            WriteVersion(null, null, missing = true)
        }
        if (allowLateMetadata && digest != null && digest == current.digest) return
        if (this != current) throw Changed(current)
    }

    fun checkExternal(source: String, storageRoots: List<String>) {
        val current = try {
            openExternalTextDescriptor(source, OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW, 0).use { fd ->
                validateExternalTextDescriptor(fd, storageRoots, "source")
                // Read the timestamp and bytes from the same validated descriptor, including on API 24.
                val stat = Syscall.stat("/proc/self/fd/${fd.fd}".toByteString())
                val time = FileTime.from(Instant.ofEpochSecond(stat.st_mtim.tv_sec, stat.st_mtim.tv_nsec)) to stat.st_size
                val bytes = if (digest != null || missing || time != stamp) {
                    ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.writeDigest() }
                } else null
                WriteVersion(time.takeIf { stamp != null || missing || bytes == null }, bytes)
            }
        } catch (e: SyscallException) {
            throw e.toFileSystemException(source)
        } catch (e: IOException) {
            if ((e.cause as? ErrnoException)?.errno != OsConstants.ENOENT) throw e
            WriteVersion(null, null, missing = true)
        }
        if (this != current) throw Changed(current)
    }
}

private fun Path.readWriteStamp() =
    readAttributes(BasicFileAttributes::class.java).let { it.lastModifiedTime() to it.size() }

/** Modification time and size, to notice a file changed by another app; null when unreadable. */
internal fun Path.writeStamp(): Pair<FileTime, Long>? =
    try {
        readWriteStamp()
    } catch (e: Exception) {
        null
    }

// Do not rely on provider sizes: zero can mean unknown. Read at most one byte beyond the editor limit.
private fun InputStream.writeDigest(): ByteString? {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(8192)
    var remaining = 1024 * 1024 + 1
    while (remaining > 0) {
        if (Thread.interrupted()) throw InterruptedIOException()
        val count = read(buffer, 0, minOf(buffer.size, remaining))
        if (count < 0) return digest.digest().toByteString()
        digest.update(buffer, 0, count)
        remaining -= count
    }
    return null
}

private fun FileJob.confirmOverwriteChanged(file: Path): Boolean =
    showErrorDialog(
        getString(R.string.file_job_write_changed_title),
        getString(R.string.file_job_write_changed_message_format, getFileName(file)),
        null,
        false,
        getString(R.string.replace),
        getString(android.R.string.cancel),
        null
    ).action == FileJobErrorAction.POSITIVE

/**
 * Runs [writeTemp], then [commit] to move the finished temporary file over the original, so a
 * failed write leaves the original as it was. [cleanup] removes the temporary file on every failure.
 */
@Throws(IOException::class)
internal fun writeReplacing(writeTemp: () -> Unit, commit: () -> Unit, cleanup: () -> Unit) {
    try {
        writeTemp()
        commit()
    } catch (e: Throwable) {
        try {
            cleanup()
        } catch (suppressed: Exception) {
            e.addSuppressed(suppressed)
        }
        throw e
    }
}

/**
 * Replaces a local file through a temporary file in its folder ([writeReplacing]). A link is
 * followed, so its target gets the text and the link stays; the file keeps its mode. A folder that
 * refuses new files may still hold a writable file: that one is written in place ([inPlaceWrites]).
 */
@Throws(IOException::class)
internal fun writeLocalReplacing(
    file: Path, content: ByteArray, expected: WriteVersion? = null, writeTo: (Path) -> Unit
) {
    var target = file
    var links = 0
    // shortcut: at most 40 links, as the kernel follows; a longer chain replaces the 40th link.
    while (links++ < 40 && Files.isSymbolicLink(target)) {
        target = target.asByteStringListPath().resolveSibling(target.readSymbolicLinkByteString())
    }
    // A short fixed name: the file's own name plus a suffix can exceed the 255-byte limit.
    val temp = target.resolveSibling("${ForeignCopyMove.PART_PREFIX}${UUID.randomUUID()}")
    // A killed process leaves it behind with the text in it: the next start deletes what is recorded.
    val journalPath = temp.toJournalString()
    partFileJournal?.record(journalPath)
    try {
        inPlaceWrites.withTarget(target) {
            inPlaceWrites.recoverTarget(target)
            writeThrough(temp, target, content, expected, writeTo)
        }
    } finally {
        if (temp.exists(LinkOption.NOFOLLOW_LINKS)) partFileJournal?.release(journalPath)
        else partFileJournal?.forget(journalPath)
    }
}

private fun writeThrough(
    temp: Path, target: Path, content: ByteArray, expected: WriteVersion?, writeTo: (Path) -> Unit
) {
    val before = FileSnapshot.existing(target)
    expected?.check(target)
    try {
        temp.createFile()
    } catch (e: AccessDeniedException) {
        inPlaceWrites.write(target, content, { expected?.check(target) }, writeTo)
        return
    }
    writeReplacing(
        {
            writeTo(temp)
            // Without it f2fs may keep the rename but not the content after a power loss: a 0-byte file.
            if (temp is LinuxPath) LinuxCopyMove.syncFile(temp.toByteString()) else temp.toFile().sync()
            try {
                target.getMode()?.let { temp.setMode(it) }
            } catch (e: IOException) {
            } catch (e: UnsupportedOperationException) {
                // Best effort: a file system without modes keeps its default.
            }
        },
        {
            val options = arrayOf(StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            expected?.check(target)
            if (!FileSnapshot.unchanged(target, before)) throw FileInUseException(target.toString())
            ImageFileUnits.transfer(temp, target, true, options) {
                LinuxCopyMove.withNameLock {
                    if (!FileSnapshot.unchanged(target, before)) throw FileInUseException(target.toString())
                    temp.moveTo(target, *options)
                }
            }
            if (target is LinuxPath) LinuxCopyMove.syncDirectoryOf(target.toString())
        },
        { temp.deleteIfExists() }
    )
}

/**
 * Replaces a file on a network or SAF path through a part file ([ForeignCopyMove.copyReplacing]): a connection
 * lost mid-write leaves the original. A folder that refuses new files may still hold a writable file: that one is
 * written in place ([inPlaceWrites]).
 */
@Throws(IOException::class)
internal fun writeForeignReplacing(
    file: Path, content: ByteArray, expected: WriteVersion? = null, writeTo: (Path) -> Unit
) =
    inPlaceWrites.withTarget(file) {
        inPlaceWrites.recoverTarget(file)
        val before = FileSnapshot.existing(file)
        expected?.check(file)
        var createdPart: Path? = null
        try {
            CopyPublication(file) {
                verifyWrittenPart(checkNotNull(createdPart), content)
                CopyPublication.confirmSize(file, content.size.toLong()) { verifyWrittenPart(file, content) }
                expected?.check(file, allowLateMetadata = true)
                if (before == null || expected?.digest == null) {
                    if (!FileSnapshot.unchanged(file, before)) throw FileInUseException(file.toString())
                } else CopyPublication.confirm(before.checkWritten(file) {
                    expected.check(file, allowLateMetadata = true)
                })
            }.run {
                ForeignCopyMove.copyReplacing(file, CopyOptions(true, false, false, false, PROGRESS_INTERVAL_MILLIS, null)) {
                        part, _ ->
                    part.createFile()
                    createdPart = part
                    // The original's mode before any byte is written: a private (0600) file on SFTP must not sit readable
                    // under the server's default mode while it is written. SMB, WebDAV and SAF have no modes.
                    try {
                        file.getMode()?.let { part.setMode(it) }
                    } catch (e: IOException) {
                    } catch (e: UnsupportedOperationException) {
                    }
                    writeTo(part)
                }
            }
        } catch (e: AccessDeniedException) {
            if (createdPart != null) throw e
            inPlaceWrites.write(file, content, { expected?.check(file) }, writeTo)
        } catch (e: UnsupportedOperationException) {
            if (createdPart != null) throw e
            inPlaceWrites.write(file, content, { expected?.check(file) }, writeTo)
        }
    }

private fun verifyWrittenPart(part: Path, content: ByteArray) {
    try {
        part.newInputStream().use { input ->
            val stored = ByteArray(content.size)
            if (input.readFully(stored, 0, stored.size) != stored.size ||
                !stored.contentEquals(content) || input.read() != -1) {
                throw FileInUseException(part.toString())
            }
        }
        return
    } catch (e: IOException) {
        if (e is FileInUseException || e is InterruptedIOException && e.isJobCancel()) throw e
    } catch (_: UnsupportedOperationException) {
    }
    // Some providers only allow uploads. Use their size only when the bytes were unavailable.
    val size = FileSnapshot.read(part).state?.first ?: return
    if (size != content.size.toLong()) throw FileInUseException(part.toString())
}

@Throws(IOException::class)
private fun FileJob.write(
    file: Path,
    content: ByteArray,
    externalFileStorageRoots: List<String>?,
    expectedVersion: WriteVersion?
): Boolean {
    var expected = expectedVersion
    val scanInfo = ScanInfo().apply {
        incrementFileCount()
        addToSize(content.size.toLong())
    }
    var retry: Boolean
    do {
        retry = false
        val transferInfo = TransferInfo(scanInfo, file)
        try {
            val writeTo = { path: Path ->
                path.newOutputStream().use { outputStream ->
                    ByteArrayInputStream(content).copyTo(outputStream, PROGRESS_INTERVAL_MILLIS) {
                        transferInfo.addToTransferredSize(it)
                        postWriteNotification(transferInfo)
                    }
                    postWriteNotification(transferInfo)
                    ForeignCopyMove.syncIfLocal(outputStream)
                }
            }
            if (externalFileStorageRoots != null) {
                inPlaceWrites.withTarget(file) {
                    writeExternalTextFile(file, content, externalFileStorageRoots, transferInfo, expected)
                }
            } else if (file.isLinuxPath) {
                writeLocalReplacing(file, content, expected, writeTo)
            } else {
                writeForeignReplacing(file, content, expected, writeTo)
            }
        } catch (e: WriteVersion.Changed) {
            if (!confirmOverwriteChanged(file)) return false
            expected = e.current
            retry = true
        } catch (e: IOException) {
            if (e is InterruptedIOException && e.isJobCancel()) throw e
            logFailure(e)
            if (e is UserActionRequiredException) {
                val result = showUserAction(e)
                if (result) {
                    retry = true
                    continue
                }
            }
            val result = showErrorDialog(
                getString(R.string.file_job_write_error_title, getFileName(file)),
                getString(
                    R.string.file_job_write_error_message_format, getFileName(file), failureMessage(e)
                ),
                getReadOnlyFileStore(file, e),
                false,
                getString(R.string.retry),
                getString(android.R.string.cancel),
                null
            )
            return when (result.action) {
                FileJobErrorAction.POSITIVE -> {
                    retry = true
                    continue
                }
                FileJobErrorAction.NEGATIVE, FileJobErrorAction.CANCELED -> false
                FileJobErrorAction.NEUTRAL -> throw InterruptedIOException()
            }
        }
    } while (retry)
    return true
}

private fun FileJob.writeExternalTextFile(
    file: Path,
    content: ByteArray,
    storageRoots: List<String>,
    transferInfo: TransferInfo,
    expected: WriteVersion?
) {
    val parent = file.parent ?: throw IOException("External text file has no parent")
    val fileName = file.fileName.toString()
    if (fileName.isEmpty() || fileName == "." || fileName == ".." || '/' in fileName ||
        '\u0000' in fileName) throw IOException("Invalid external text file name")
    // Every later path goes through this one validated directory descriptor, never through the
    // original path again.
    // OsConstants has no O_DIRECTORY (its value differs per architecture): open without following a link, then
    // require a directory.
    val directory = openExternalTextDescriptor(
        parent.toString(), OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW, 0
    )
    directory.use {
        if (!OsConstants.S_ISDIR(Os.fstat(directory.fileDescriptor).st_mode)) {
            throw IOException("External text file's parent is not a directory")
        }
        validateExternalTextDescriptor(directory, storageRoots, "directory", true)
        val directoryPath = "/proc/self/fd/${directory.fd}"
        val source = "$directoryPath/$fileName"
        expected?.checkExternal(source, storageRoots)
        val tempName = "${ForeignCopyMove.PART_PREFIX}${UUID.randomUUID()}"
        val tempPath = "$directoryPath/$tempName"
        // Under its path as the next process finds it, which knows nothing of this descriptor.
        val journalPath = parent.resolve(tempName).toJournalString()
        partFileJournal?.record(journalPath)
        val temp = try {
            openExternalTextDescriptor(
                tempPath,
                OsConstants.O_CREAT or OsConstants.O_EXCL or OsConstants.O_WRONLY or
                    OsConstants.O_NOFOLLOW,
                OsConstants.S_IRUSR or OsConstants.S_IWUSR or OsConstants.S_IRGRP or
                    OsConstants.S_IWGRP
            )
        } catch (e: Exception) {
            partFileJournal?.forget(journalPath)
            throw e
        }
        var renamed = false
        try {
            temp.use {
                validateExternalTextDescriptor(temp, storageRoots, "temporary file")
                FileOutputStream(temp.fileDescriptor).use { outputStream ->
                    ByteArrayInputStream(content).copyTo(
                        outputStream, PROGRESS_INTERVAL_MILLIS
                    ) {
                        transferInfo.addToTransferredSize(it)
                        postWriteNotification(transferInfo)
                    }
                    outputStream.flush()
                    try {
                        Os.fsync(temp.fileDescriptor)
                    } catch (e: ErrnoException) {
                        throw IOException("Cannot sync external text file", e)
                    }
                }
            }
            expected?.checkExternal(source, storageRoots)
            try {
                LinuxCopyMove.withNameLock { Os.rename(tempPath, "$directoryPath/$fileName") }
            } catch (e: ErrnoException) {
                throw IOException("Cannot replace external text file", e)
            }
            renamed = true
            openExternalTextDescriptor(
                "$directoryPath/$fileName", OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW, 0
            ).use { validateExternalTextDescriptor(it, storageRoots, "saved file") }
            try {
                Os.fsync(directory.fileDescriptor)
            } catch (e: ErrnoException) {
                if (e.errno != OsConstants.EINVAL) throw IOException("Cannot sync directory", e)
            }
            postWriteNotification(transferInfo)
        } finally {
            if (!renamed) {
                try {
                    Os.remove(tempPath)
                } catch (_: ErrnoException) {
                }
            }
            partFileJournal?.forgetIfGone(journalPath)
        }
    }
}

private fun openExternalTextDescriptor(path: String, flags: Int, mode: Int): ParcelFileDescriptor {
    val descriptor = try {
        Os.open(path, flags, mode)
    } catch (e: ErrnoException) {
        throw IOException("Cannot open external text path", e)
    }
    return try {
        ParcelFileDescriptor.dup(descriptor)
    } finally {
        try {
            Os.close(descriptor)
        } catch (_: ErrnoException) {
        }
    }
}

private fun validateExternalTextDescriptor(
    descriptor: ParcelFileDescriptor,
    storageRoots: List<String>,
    description: String,
    directory: Boolean = false
) {
    val target = try {
        File("/proc/self/fd/${descriptor.fd}").canonicalPath
    } catch (e: IOException) {
        throw IOException("Cannot resolve opened external text $description", e)
    }
    val validationTarget = if (directory) "$target/.ordo-validation" else target
    if (allowExternalTextEditorTarget(
            fileUri(validationTarget), storageRoots, emptySet(), isTrash = { Trash.rootOf(it) == null },
            canonicalize = { it }
        ) == null) {
        throw IOException("Opened external text $description left shared storage")
    }
}

private fun FileJob.postWriteNotification(transferInfo: TransferInfo) {
    if (!transferInfo.shouldPostNotification()) {
        return
    }
    val target = transferInfo.target!!
    val title = if (namesVaultFiles) {
        getString(R.string.file_job_write_notification_title)
    } else {
        getString(R.string.file_job_write_notification_title_format, getFileName(target))
    }
    val size = transferInfo.size
    val sizeString = size.asFileSize().formatHumanReadable(service)
    val transferredSize = transferInfo.transferredSize
    val transferredSizeString = transferredSize.asFileSize().formatHumanReadable(service)
    val text = getString(
        R.string.file_job_transfer_size_notification_text_one_format, transferredSizeString,
        sizeString
    )
    val max = size.toInt()
    val progress = transferredSize.toInt()
    postNotification(title, text, null, null, max, progress, false, true)
}

open class RestoreTrashJob(private val entries: List<TrashEntry>) : FileJob() {
    private val renamed = mutableListOf<Pair<String, String>>()
    internal val restoredPaths = mutableListOf<Path>()

    @Throws(IOException::class)
    override fun run() {
        try {
            for (entry in entries) {
                restore(entry)
                throwIfInterrupted()
            }
        } finally {
            // A free name was picked instead of overwriting: say so, or the file seems lost. One toast for all, as
            // Android drops queued toasts beyond five.
            when (renamed.size) {
                0 -> Unit
                1 -> showToast(getString(R.string.file_job_restore_renamed_format, renamed[0].first, renamed[0].second))
                else -> showToast(
                    getQuantityString(R.plurals.file_job_restore_renamed_count, renamed.size, renamed.size)
                )
            }
        }
    }

    @Throws(IOException::class)
    private fun restore(entry: TrashEntry) {
        while (true) {
            try {
                val target = Paths.get(Trash.restoreTarget(entry.originalPath) { File(it).exists() })
                val payload = writable(Paths.get(entry.file.path))
                target.parent?.let { writable(it).createDirectories() }
                if (!Trash.withClaim(entry.file) {
                    moveAtomically(payload, writable(target))
                    if (ImageFileUnits.wasRetained(payload)) throw IOException("Trash entry retained")
                    Trash.removeInfo(entry.infoFile)
                }) throw FileInUseException(entry.file.path)
                restoredPaths.add(target)
                if (target.toString() != entry.originalPath) renamed += entry.name to target.fileName.toString()
                return
            } catch (e: IOException) {
                if (e is InterruptedIOException && e.isJobCancel()) throw e
                e.printStackTrace()
                val result = showErrorDialog(
                    getString(R.string.file_job_restore_trash_error_title),
                    getString(
                        R.string.file_job_restore_error_message_format, entry.name, e.toUserMessage(service)
                    ),
                    null,
                    false,
                    getString(R.string.retry),
                    getString(R.string.skip),
                    getString(android.R.string.cancel)
                )
                when (result.action) {
                    FileJobErrorAction.POSITIVE -> continue
                    FileJobErrorAction.NEGATIVE, FileJobErrorAction.CANCELED -> return
                    FileJobErrorAction.NEUTRAL -> throw InterruptedIOException()
                    else -> throw AssertionError(result.action)
                }
            }
        }
    }
}

/**
 * How far a job with vault files is. A notification is on the lock screen and stays in the notification history, so it
 * counts these files and never names them.
 */
private fun FileJob.vaultCountText(position: Int, count: Int): String =
    getString(R.string.file_job_transfer_count_notification_text_multiple_format, position, count)

/** The reason of an error in words; an error without such words may name the file, so nothing is said then. */
private fun FileJob.vaultErrorNotificationText(exception: IOException): String? =
    exception.userMessageRes()?.let { getString(it) }

internal class DamagedVaultNameException : IOException()

class MoveToVaultJob(paths: List<Path>) : FileJob() {
    private val paths by lazy {
        // Check the whole selection before pairing edits, asking for access or copying a single file.
        if (paths.any { !exactName(it) }) throw DamagedVaultNameException()
        // VaultTraces reads only app-accessible local edits.
        ImageFileUnits.withoutCompanions(paths) {
            it.isLinuxPath && java.nio.file.Files.isRegularFile(it.toFile().toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)
        }
    }

    override val namesVaultFiles: Boolean = true

    @Throws(IOException::class)
    override fun run() = VaultTraceBatch().use { batch ->
        // Asked before anything is copied; the traces belong to the direct path, so only the delete takes the other.
        paths.forEach { writable(it) }
        val snapshot = VaultTraceSnapshot(paths)
        val notIts = mutableSetOf<String>()
        for ((index, path) in paths.withIndex()) {
            postNotification(
                getString(R.string.file_job_vault_move_notification_title), vaultCountText(index + 1, paths.size), null,
                null, paths.size, index, false, true
            )
            moveToVault(path, snapshot, batch, notIts)
            throwIfInterrupted()
        }
    }

    @Throws(IOException::class)
    private fun moveToVault(path: Path, snapshot: VaultTraceSnapshot, batch: VaultTraceBatch, notItsForAll: MutableSet<String>) {
        var notIts = notItsForAll.toSet()
        while (true) {
            try {
                val traces = VaultTraces(path, snapshot, notIts)
                val writable = VolumeAccess.writablePath(path)
                inPlaceWrites.withTarget(writable) {
                    val journal = replaceJournal ?: throw PendingReplacementException()
                    journal.withVaultTarget(path, writable, keep = { backup ->
                        vaultFile(backup, recoveredName(path), VaultTraces(backup, notIts = notIts), batch)
                    }) {
                        // A save through the card's tree and a direct read use different journal keys.
                        if (writable != path) inPlaceWrites.recoverTarget(writable)
                        vaultFile(path, path.toString(), traces, batch)
                    }
                }
                return
            } catch (e: IOException) {
                if (e is InterruptedIOException && e.isJobCancel()) throw e
                batch.flush()
                logFailure(e)
                if (e is UnsavedTextException) {
                    // One at a time: what is said about this one says nothing of the others.
                    val draft = e.drafts.first()
                    val message = listOf(
                        getString(R.string.file_job_vault_error_message_format, getFileName(path), failureMessage(e)),
                        TextEditorActivity.describe(draft, path),
                        if (e.drafts.size > 1) getString(R.string.text_editor_drafts_left, e.drafts.size - 1) else ""
                    ).filter { it.isNotEmpty() }.joinToString("\n\n")
                    val answer = showErrorDialog(
                        getString(R.string.file_job_vault_error_title), message, null, true, getString(R.string.text_editor_draft_show),
                        getString(R.string.text_editor_draft_not_its), getString(R.string.skip), vaultErrorNotificationText(e)
                    )
                    if (answer.action == FileJobErrorAction.POSITIVE) TextEditorActivity.showUnsaved(service, path, draft)
                    if (answer.action != FileJobErrorAction.NEGATIVE) return
                    notIts = notIts + draft
                    if (answer.isAll) notItsForAll += draft
                    continue
                }
                val result = showErrorDialog(
                    getString(R.string.file_job_vault_error_title),
                    getString(
                        R.string.file_job_vault_error_message_format, getFileName(path),
                        failureMessage(e)
                    ),
                    null,
                    false,
                    getString(R.string.retry),
                    getString(R.string.skip),
                    getString(android.R.string.cancel),
                    vaultErrorNotificationText(e)
                )
                when (result.action) {
                    FileJobErrorAction.POSITIVE -> continue
                    FileJobErrorAction.NEGATIVE, FileJobErrorAction.CANCELED -> return
                    FileJobErrorAction.NEUTRAL -> throw InterruptedIOException()
                    else -> throw AssertionError(result.action)
                }
            }
        }
    }

    private fun vaultFile(path: Path, entryName: String, traces: VaultTraces, batch: VaultTraceBatch) {
        // First, so that nothing of it is left outside whenever the process ends.
        inPlaceWrites.takeKept(path, { nameOf(it) == nameOf(path) }) { Vault.store.add(recoveredName(path), it) }
        val size = path.readAttributes(BasicFileAttributes::class.java).size()
        val state = FileSnapshot.read(path)
        var entry: VaultEntry? = null
        try {
            path.newInputStream().use {
                entry = Vault.store.add(entryName, it, kept = traces.kept, beforeInfo = traces::collectEdit)
            }
            ForeignCopyMove.requireWholeFile(path, size, entry!!.size)
            batch.move(path, traces) { record ->
                LinuxCopyMove.withNameLock {
                    state.check(path)
                    traces.deleteOriginal {
                        record()
                        // Writing the record takes a moment, in which an app can write on.
                        state.check(path)
                    }
                }
            }
        } catch (e: IOException) {
            // The original stays, so the copy must go or the file would exist twice. But a server may have
            // deleted the original although its answer was lost: then this copy is the only one. A file that
            // changed meanwhile is not the one that was copied, and the old version is only here.
            if (e !is NoSuchFileException && (e !is FileInUseException || e is UnsavedTextException)
                && path.exists(LinkOption.NOFOLLOW_LINKS)) {
                entry?.let { Vault.store.delete(it) }
            }
            throw e
        }
    }
}

/** Beside [path] once it is taken out again: "note (Original).txt". */
private fun recoveredName(path: Path): String {
    val name = path.fileName.toString()
    val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
    return path.resolveSibling(name.substring(0, dot) + " (Original)" + name.substring(dot)).toString()
}

class RestoreVaultJob internal constructor(private val entries: List<VaultEntry>) : FileJob() {
    companion object {
        // Approval covers the entire job, including time in the queue and retries.
        internal fun accept(entries: List<VaultEntry>, session: Long): RestoreVaultJob? =
            if (session == VaultSession.current()) RestoreVaultJob(entries.toList()) else null
    }

    override val namesVaultFiles: Boolean = true
    private val published = mutableMapOf<String, Path>()

    @Throws(IOException::class)
    override fun run() {
        try {
            for ((index, entry) in entries.withIndex()) {
                postNotification(
                    getString(R.string.file_job_vault_restore_notification_title),
                    vaultCountText(index + 1, entries.size), null, null, entries.size, index, false, true
                )
                restore(entry)
                throwIfInterrupted()
            }
        } finally {
            restoreShortcuts(published)
        }
    }

    @Throws(IOException::class)
    private fun restore(entry: VaultEntry) {
        // A retry after the copy goes on from there instead of restoring a second one, as long as the file is untouched.
        var restored: Pair<Path, Any>? = null
        while (true) {
            var pendingPart: Pair<PartFileJournal, String>? = null
            try {
                val kept = Vault.store.kept(entry)
                val (target, state) = restored?.takeIf { fileState(it.first) == it.second }
                    ?: copyOut(entry, kept) { journal, record -> pendingPart = journal to record }
                        .also { restored = it }
                fun checkTarget() {
                    if (fileState(target) != state) throw FileInUseException(target.toString())
                }
                checkTarget()
                putBackTraces(kept, entry.originalPath, File(target.toString()), ::checkTarget)
                LinuxCopyMove.syncDirectoryOf(target.toString())
                // Until the directory is synced, a power cut can bring the old part name back.
                pendingPart?.let { (journal, record) -> journal.forget(record) }
                pendingPart = null
                LinuxCopyMove.withNameLock {
                    checkTarget()
                    published[entry.originalPath] = target
                    if (!Vault.store.delete(entry)) {
                        throw IOException("Cannot remove the restored file from the vault")
                    }
                }
                return
            } catch (e: IOException) {
                if (e is InterruptedIOException && e.isJobCancel()) throw e
                logFailure(e)
                val result = showErrorDialog(
                    getString(R.string.file_job_restore_trash_error_title),
                    getString(
                        R.string.file_job_vault_error_message_format, entry.name, failureMessage(e)
                    ),
                    null,
                    false,
                    getString(R.string.retry),
                    getString(R.string.skip),
                    getString(android.R.string.cancel),
                    vaultErrorNotificationText(e)
                )
                when (result.action) {
                    FileJobErrorAction.POSITIVE -> continue
                    FileJobErrorAction.NEGATIVE, FileJobErrorAction.CANCELED -> return
                    FileJobErrorAction.NEUTRAL -> throw InterruptedIOException()
                    else -> throw AssertionError(result.action)
                }
            } finally {
                pendingPart?.let { (journal, record) -> journal.release(record) }
            }
        }
    }

    /** What tells a file from another one under its name; null when it is gone or cannot be read. */
    private fun fileState(path: Path): Any? = try {
        path.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            .let { Triple(it.fileKey(), it.size(), it.lastModifiedTime()) }
    } catch (e: IOException) {
        null
    }

    /** Copies the file out of the vault, to its old name when that is free. */
    @Throws(IOException::class)
    private fun copyOut(
        entry: VaultEntry, kept: Map<String, String>, onRename: (PartFileJournal, String) -> Unit
    ): Pair<Path, Any> {
        var target = Paths.get(
            Trash.restoreTarget(entry.originalPath) { File(it).exists() || isEditPlaceTaken(kept, it) }
        )
        target.parent?.let { writable(it).createDirectories() }
        // A kill during the copy must not leave a half file under the real name.
        val part = writable(ForeignCopyMove.partFile(target))
        // A file or symlink already under that name is not ours: never cut, write through or delete it,
        // and never record it, or the cleanup after a kill would delete it.
        if (part.exists(LinkOption.NOFOLLOW_LINKS)) {
            throw FileAlreadyExistsException(part.toString())
        }
        Vault.store.open(entry).use { input ->
            // Do not write plaintext if a restart could not find it after an interrupted restore.
            val journal = partFileJournal ?: throw IOException("No part file journal")
            val journalPath = journal.recordVaultPart(part)
            var created = false
            var renamed = false
            try {
                part.newByteChannel(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use {
                    created = true
                    input.copyInterruptiblyTo(Channels.newOutputStream(it))
                    // The vault copy is deleted next, so the restored file must be on disk.
                    (it as? FileChannel)?.force(true)
                }
                target = Paths.get(Trash.restoreTarget(entry.originalPath) {
                    File(it).exists() || isEditPlaceTaken(kept, it, File(VolumeAccess.directPath(part).toString()))
                })
                return LinuxCopyMove.withNameLock {
                    val published = VolumeAccess.writablePath(target)
                    part.moveTo(published, StandardCopyOption.ATOMIC_MOVE)
                    created = false
                    renamed = true
                    onRename(journal, journalPath)
                    // A future timestamp on a part would protect abandoned plaintext from cleanup.
                    putBackTime(kept, published)
                    target to (fileState(target) ?: throw NoSuchFileException(target.toString()))
                }
            } catch (e: Throwable) {
                if (created) LinuxCopyMove.duringCleanup {
                    try {
                        part.deleteIfExists()
                        LinuxCopyMove.syncDirectoryOf(VolumeAccess.directPath(part).toString())
                        created = false
                    } catch (e2: Exception) {
                        e.addSuppressed(e2)
                    }
                }
                throw e
            } finally {
                // After a rename the caller owns the record until the directory is synced.
                if (!renamed) {
                    if (created) journal.release(journalPath) else journal.forget(journalPath)
                }
            }
        }
    }
}

/** Checks every byte before confirmation, so an invalid archive cannot leave restored files. */
class RestorePreviewJob(
    private val source: Uri,
    private val password: String?
) : FileJob() {
    override fun onPreparationFailed(exception: Exception) {
        postIfStillChecking(BackupStatus.RestoreFailed(source, false, exception.toUserMessage(service)))
    }

    @Throws(IOException::class)
    override fun run() {
        try {
            postNotification(
                getString(R.string.restore_checking_title), null, null, null, 0, 0, true, true
            )
            val result = inspectArchive()
            throwIfInterrupted()
            postIfStillChecking(
                if (result.needsPassword) {
                    BackupStatus.RestoreNeedsPassword(source)
                } else {
                    BackupStatus.RestorePreview(
                        source, password, result.fileCount, result.size, result.vaultFileCount
                    )
                }
            )
        } catch (e: Exception) {
            if (e.isInterruptedFileJob()) {
                postIdleIfCurrent()
                return
            }
            e.printStackTrace()
            val passwordError = e.isArchivePasswordError()
            if (password == null && passwordError) {
                postIfStillChecking(BackupStatus.RestoreNeedsPassword(source))
            } else {
                postIfStillChecking(
                    BackupStatus.RestoreFailed(
                        source,
                        passwordError,
                        getString(
                            when {
                                passwordError -> R.string.restore_error_wrong_password
                                e is EmptyRestoreArchiveException -> R.string.restore_error_empty
                                e is UnsafeRestoreArchiveException || e is IllegalArgumentException ||
                                    e is ArithmeticException -> R.string.restore_error_unsafe_archive
                                e is ArchiveException && e.cause is IOException ->
                                    R.string.restore_error_read_archive
                                e is ArchiveException || e is CorruptRestoreArchiveException ->
                                    R.string.restore_error_corrupt_archive
                                else -> R.string.restore_error_read_archive
                            }
                        )
                    )
                )
            }
        }
    }

    @Throws(IOException::class)
    private fun inspectArchive(): RestoreArchiveInfo {
        openRestoreChannel(source).use {
            ReadArchive(it, listOfNotNull(password)).use { archive ->
                var fileCount = 0
                var size = 0L
                var vaultFileCount = 0
                var vaultIndex: Map<String, String>? = null
                var sawEntry = false
                var isLegacyBackup = true
                while (true) {
                    throwIfInterrupted()
                    val entry = archive.readEntry(StandardCharsets.UTF_8) ?: break
                    if (!sawEntry) {
                        isLegacyBackup =
                            !isBackupFormatMarker(entry.name, entry.type == PosixFileType.DIRECTORY)
                    }
                    sawEntry = true
                    val entryPath = checkedRestoreEntryPath(entry, isLegacyBackup)
                    if (password == null && entry.isEncrypted) {
                        return RestoreArchiveInfo(0, 0, 0, true)
                    }
                    if (entry.type == PosixFileType.DIRECTORY) {
                        continue
                    }
                    if (entry.type != PosixFileType.REGULAR_FILE || entry.size < 0) {
                        throw UnsafeRestoreArchiveException()
                    }
                    if (entryPath.isVault) {
                        if (entry.isVaultIndex) {
                            val (_, index) = readVaultIndex(archive, entry)
                            if (index != null) {
                                vaultIndex = index
                            } else {
                                vaultFileRestorePath(entryPath.relativePath, null)
                                vaultFileCount = incrementRestoreCount(vaultFileCount)
                            }
                            continue
                        }
                        // Checked here too, so a vault file with an unsafe path is refused before anything is written.
                        vaultFileRestorePath(entryPath.relativePath, vaultIndex)
                        vaultFileCount = incrementRestoreCount(vaultFileCount)
                    } else {
                        fileCount = incrementRestoreCount(fileCount)
                        size = addRestoreSize(size, entry.size)
                    }
                    readAndVerifyEntry(archive, entry.size)
                }
                if (!sawEntry || fileCount == 0 && vaultFileCount == 0) {
                    throw EmptyRestoreArchiveException()
                }
                return RestoreArchiveInfo(fileCount, size, vaultFileCount, false)
            }
        }
    }

    private fun postIfStillChecking(status: BackupStatus) {
        val currentJobId = (BackupStatusLiveData.value as? BackupStatus.RestoreChecking)?.jobId
        if (screenStillShowsJob(currentJobId, id)) {
            BackupStatusLiveData.postValue(status)
        }
    }

    private fun postIdleIfCurrent() {
        val currentJobId = (BackupStatusLiveData.value as? BackupStatus.RestoreChecking)?.jobId
        if (currentJobId == null || screenStillShowsJob(currentJobId, id)) {
            BackupStatusLiveData.postValue(BackupStatus.Idle)
        }
    }
}

/**
 * Restores an archive that [RestorePreviewJob] already validated: normal files to shared storage, and with
 * [restoreVault] (the user unlocked the vault) the vault files back into the vault. Without it they are left out.
 */
class RestoreBackupJob(
    private val source: Uri,
    private val password: String?,
    private val expectedFileCount: Int,
    private val expectedSize: Long,
    private val vaultFileCount: Int,
    private val restoreVault: Boolean = false
) : FileJob() {
    override fun onPreparationFailed(exception: Exception) {
        postRestoreIfCurrent(BackupStatus.RestoreFailed(source, false, exception.toUserMessage(service)))
    }

    private var restored = 0
    private var skipped = 0
    private var failed = 0
    private var vaultRestored = 0
    private var vaultEntries: MutableList<VaultEntry>? = null
    private val heldEdits = mutableListOf<HeldEdit>()
    private val pendingEdits = mutableListOf<Triple<ReadArchive.Entry, String, File>>()
    private val restoredFolders = mutableSetOf<File>()
    private val restoredFiles = mutableMapOf<String, String>()
    private val identicalEdits = mutableSetOf<String>()
    private val backupEdits = mutableMapOf<String, MutableMap<String, String>>()
    private val vaultSkipped: Int
        get() = if (restoreVault) 0 else vaultFileCount
    private var processedSize = 0L
    private var normalFileCount = 0
    private var seenVaultFileCount = 0
    private var lastProgressMillis = -NOTIFICATION_INTERVAL_MILLIS

    @Throws(IOException::class)
    override fun run() {
        try {
            postProgress(0, null)
            openRestoreChannel(source).use {
                ReadArchive(it, listOfNotNull(password)).use { archive ->
                    var isFirstEntry = true
                    var isLegacyBackup = true
                    var vaultIndex: Map<String, String>? = null
                    var next: ReadArchive.Entry? = null
                    var exhausted = false
                    while (!exhausted) {
                        throwIfInterrupted()
                        val entry = next ?: archive.readEntry(StandardCharsets.UTF_8) ?: break
                        next = null
                        if (isFirstEntry) {
                            isFirstEntry = false
                            isLegacyBackup =
                                !isBackupFormatMarker(entry.name, entry.type == PosixFileType.DIRECTORY)
                        }
                        val entryPath = checkedRestoreEntryPath(entry, isLegacyBackup)
                        if (entry.type == PosixFileType.DIRECTORY) {
                            continue
                        }
                        if (entry.type != PosixFileType.REGULAR_FILE || entry.size < 0) {
                            throw UnsafeRestoreArchiveException()
                        }
                        if (entryPath.isVault) {
                            if (entry.isVaultIndex) {
                                val (bytes, index) = readVaultIndex(archive, entry)
                                if (index != null) {
                                    vaultIndex = index
                                } else {
                                    seenVaultFileCount = incrementRestoreCount(seenVaultFileCount)
                                    if (seenVaultFileCount > vaultFileCount) throw ChangedRestoreArchiveException()
                                    val path = vaultFileRestorePath(entryPath.relativePath, null)
                                    if (restoreVault) {
                                        restoreHeldEdits()
                                        restoreVaultEntry(
                                            path, entry.size, entry.lastModifiedTime?.toMillis() ?: System.currentTimeMillis()
                                        ) { bytes.inputStream() }
                                    }
                                }
                                continue
                            }
                            seenVaultFileCount = incrementRestoreCount(seenVaultFileCount)
                            if (seenVaultFileCount > vaultFileCount) {
                                throw ChangedRestoreArchiveException()
                            }
                            val path = vaultFileRestorePath(entryPath.relativePath, vaultIndex)
                            if (restoreVault) {
                                restoreVaultFile(archive, entry, path)
                            } else {
                                readAndVerifyEntry(archive, entry.size)
                            }
                            continue
                        }
                        normalFileCount = incrementRestoreCount(normalFileCount)
                        if (normalFileCount > expectedFileCount) {
                            throw ChangedRestoreArchiveException()
                        }
                        val path = entryPath.relativePath
                        val ending = ImageFileUnits.endings.firstOrNull { path.endsWith(it) }
                        if (ending != null && path.removeSuffix(ending) !in restoredFiles) {
                            deferEdit(archive, entry, path, ending)
                        } else {
                            restoreEntry(archive.newDataInputStream(), entry, path) {
                                // Only an equal picture needs a look ahead at the recipes BackupJob writes next.
                                while (true) {
                                    throwIfInterrupted()
                                    val following = archive.readEntry(StandardCharsets.UTF_8)
                                    if (following == null) {
                                        exhausted = true
                                        break
                                    }
                                    val suffix = ImageFileUnits.endings.firstOrNull { following.name == path + it }
                                    if (suffix == null) {
                                        next = following
                                        break
                                    }
                                    val edit = checkedRestoreEntryPath(following, isLegacyBackup)
                                    if (edit.isVault || following.type != PosixFileType.REGULAR_FILE || following.size < 0) {
                                        throw UnsafeRestoreArchiveException()
                                    }
                                    normalFileCount = incrementRestoreCount(normalFileCount)
                                    if (normalFileCount > expectedFileCount) throw ChangedRestoreArchiveException()
                                    deferEdit(archive, following, edit.relativePath, suffix)
                                }
                            }
                        }
                    }
                    restoreHeldEdits()
                    for ((entry, path, part) in pendingEdits) {
                        if (identicalEdits.remove(path)) {
                            processedSize = addRestoreSize(processedSize, entry.size)
                            ++skipped
                        } else FileInputStream(part).use { input -> restoreEntry(input, entry, path) }
                    }
                }
            }
            // The backup may be deleted next: a power cut could give the files back their part names, and the next start
            // deletes such files. Once for each folder, not for each file, and a folder before the one it is in.
            for (folder in restoredFolders.sortedByDescending { it.path.length }) {
                throwIfInterrupted()
                LinuxCopyMove.syncDirectoryOf("$folder/")
            }
            if (normalFileCount != expectedFileCount || processedSize != expectedSize ||
                seenVaultFileCount != vaultFileCount) {
                throw ChangedRestoreArchiveException()
            }
            throwIfInterrupted()
            val runningJobId = (BackupStatusLiveData.value as? BackupStatus.RestoreRunning)?.jobId
            if (screenStillShowsJob(runningJobId, id)) {
                BackupStatusLiveData.postValue(
                    BackupStatus.RestoreDone(restored, skipped, failed, vaultSkipped, vaultRestored)
                )
                showToast(R.string.restore_done_title)
            }
        } catch (e: Exception) {
            if (e.isInterruptedFileJob()) {
                if (service.isTimedOut) {
                    postRestoreIfCurrent(
                        BackupStatus.RestoreFailed(
                            source, false, getString(R.string.file_job_timeout_message), restored,
                            skipped, failed, vaultSkipped
                        )
                    )
                    return
                }
                postRestoreIfCurrent(
                    BackupStatus.RestoreFailed(
                        source, false, getString(R.string.restore_error_cancelled), restored,
                        skipped, failed, vaultSkipped
                    )
                )
                return
            }
            e.printStackTrace()
            postRestoreIfCurrent(
                BackupStatus.RestoreFailed(
                    source,
                    e.isArchivePasswordError(),
                    getString(
                        when {
                            e.isArchivePasswordError() -> R.string.restore_error_wrong_password
                            e is UnsafeRestoreArchiveException || e is IllegalArgumentException ||
                                e is ArithmeticException -> R.string.restore_error_unsafe_archive
                            e is ChangedRestoreArchiveException ->
                                R.string.restore_error_changed_archive
                            e is ArchiveException && e.cause is IOException ->
                                R.string.restore_error_read_archive
                            e is ArchiveException || e is CorruptRestoreArchiveException ->
                                R.string.restore_error_corrupt_archive
                            else -> R.string.restore_error_write
                        }
                    ),
                    restored, skipped, failed, vaultSkipped
                )
            )
        } finally {
            for ((_, _, part) in pendingEdits) {
                if (part.delete() || !part.exists()) partFileJournal?.forget(part.path)
                else {
                    partFileJournal?.release(part.path)
                    ImageFileUnits.report(Paths.get(part.path), IOException("Cannot remove $part"))
                }
            }
            pendingEdits.clear()
        }
    }

    /** The edit of a picture in the backup, until the picture it lies before is read. */
    private class HeldEdit(
        val picture: String, val key: String, val path: String, val bytes: ByteArray, val addedAt: Long
    )

    /** The edits of a picture go into the vault with it again; one that finds no picture stays a file of its own. */
    @Throws(IOException::class)
    private fun restoreVaultFile(archive: ReadArchive, entry: ReadArchive.Entry, path: String) {
        val addedAt = entry.lastModifiedTime?.toMillis() ?: System.currentTimeMillis()
        val (key, ending) = VAULT_EDIT_ENDINGS.entries.firstOrNull { path.endsWith(it.value) }
            ?.takeIf { entry.size <= MAX_RECIPE_FILE_BYTES }?.toPair() ?: (null to "")
        val picture = path.removeSuffix(ending)
        if (heldEdits.any { it.picture != picture || it.key == key }) restoreHeldEdits()
        if (key == null) {
            restoreVaultEntry(path, entry.size, addedAt, vaultEditValues(heldEdits.associate { it.key to it.bytes })) {
                archive.newDataInputStream()
            }
            // Those the picture did not take.
            restoreHeldEdits()
        } else {
            val bytes = ByteArrayOutputStream().also { readAndVerifyEntry(archive, entry.size, it) }.toByteArray()
            val edit = HeldEdit(picture, key, path, bytes, addedAt)
            heldEdits += edit
        }
    }

    @Throws(IOException::class)
    private fun restoreHeldEdits() {
        val edits = heldEdits.toList()
        heldEdits.clear()
        for (edit in edits) {
            restoreVaultEntry(edit.path, edit.bytes.size.toLong(), edit.addedAt) { edit.bytes.inputStream() }
        }
    }

    /**
     * Encrypts one vault file from the backup with this device's vault key, the way "Move to vault" does. The
     * plain bytes go from the archive straight into the vault and never touch shared storage. The [heldEdits] in
     * [edits] go with it.
     */
    @Throws(IOException::class)
    private fun restoreVaultEntry(
        relativePath: String,
        size: Long,
        addedAt: Long,
        edits: Map<String, String> = emptyMap(),
        open: () -> InputStream
    ) {
        postProgressIfNeeded(
            relativePath.substringAfterLast('/'), vaultCountText(seenVaultFileCount, vaultFileCount)
        )
        try {
            val entries = vaultEntries ?: Vault.store.entries().toMutableList().also { vaultEntries = it }
            val originalPath = File(Environment.getExternalStorageDirectory(), relativePath).path
            // A file already in the vault under this path stays, and the restored one gets a name of its own.
            val twins = mutableListOf<VaultEntry>()
            val destination = freeRestorePath(originalPath) { candidate ->
                val taken = entries.filter { it.originalPath == candidate }
                twins += taken.filter { it.size == size }
                taken.isNotEmpty()
            }
            val digest = MessageDigest.getInstance("SHA-256")
            // The vault gives an item its name only once all of it is written: a wrong password, a damaged entry
            // or a cancel in the middle leaves nothing behind.
            val added = Vault.store.add(
                destination,
                DigestInputStream(SizeCheckedInputStream(open(), size), digest),
                addedAt,
                edits
            )
            val hash = digest.digest()
            // Restoring the same backup twice adds no second copy: only a file with other content is kept as well.
            val same = twins.filter { twin -> hasContent(hash) { Vault.store.open(twin) } }
            if (same.isNotEmpty()) {
                Vault.store.delete(added)
                if (edits.isNotEmpty() && same.any { Vault.store.kept(it).entries.containsAll(edits.entries) }) {
                    skipped += edits.size
                    heldEdits.clear()
                }
                ++skipped
            } else {
                entries += added
                restored += 1 + edits.size
                vaultRestored += 1 + edits.size
                if (edits.isNotEmpty()) heldEdits.clear()
            }
        } catch (e: Exception) {
            // What is wrong with the backup stops the restore; a vault that cannot take the file counts as failed.
            if (e !is IOException || e is ArchiveException || e is CorruptRestoreArchiveException ||
                (e is InterruptedIOException && e.isJobCancel())) {
                throw e
            }
            e.printStackTrace()
            ++failed
        }
    }

    @Throws(InterruptedIOException::class)
    private fun hasContent(hash: ByteArray, open: () -> InputStream): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
        return try {
            open().use { input ->
                val buffer = ByteArray(RESTORE_BUFFER_SIZE)
                while (true) {
                    throwIfInterrupted()
                    val length = input.read(buffer)
                    if (length < 0) {
                        break
                    }
                    digest.update(buffer, 0, length)
                }
            }
            digest.digest().contentEquals(hash)
        } catch (e: IOException) {
            if (e is InterruptedIOException && e.isJobCancel()) throw e
            // A vault file that cannot be read is no reason to drop the one from the backup.
            e.printStackTrace()
            false
        }
    }

    @Throws(IOException::class)
    private fun restoreEntry(
        input: InputStream,
        entry: ReadArchive.Entry,
        relativePath: String,
        readCompanions: () -> Unit = {}
    ) {
        val storageRoot = Environment.getExternalStorageDirectory()
        val editEnding = ImageFileUnits.endings.firstOrNull { relativePath.endsWith(it) }
        val picture = editEnding?.let { relativePath.removeSuffix(it) }
        val restoredPicture = picture?.let { restoredFiles[it] }
        if (editEnding == null) restoredFiles.remove(relativePath)
        // Restoring the same backup twice adds no second copy: only a file with other content is kept as well.
        val twins = mutableListOf<File>()
        fun isTaken(candidate: String): Boolean {
            val state = restoreDestinationState(storageRoot, candidate)
            if (state is RestoreDestinationState.ExistingFile && state.size == entry.size) {
                twins += File(storageRoot, candidate)
            }
            return state !is RestoreDestinationState.Missing
        }
        var sinkRoot = storageRoot
        val destination = if (editEnding != null && restoredPicture != null) {
            val pictureFile = File(storageRoot, restoredPicture)
            val recipeFile = ImageFileUnits.destination(Paths.get(pictureFile.path), editEnding).toFile()
            if (!recipeFile.toPath().startsWith(storageRoot.toPath())) sinkRoot = service.noBackupFilesDir
            val candidate = recipeFile.relativeTo(sinkRoot).path
            val state = restoreDestinationState(sinkRoot, candidate)
            if (state is RestoreDestinationState.ExistingFile && state.size == entry.size) twins += recipeFile
            candidate
        } else if (editEnding != null) {
            freeRestorePath(relativePath) { it == relativePath || isTaken(it) }
        } else {
            freeRestorePath(relativePath, ::isTaken)
        }
        val digest = if (twins.isEmpty()) null else MessageDigest.getInstance("SHA-256")
        var sink = try {
            destination?.let { RestoreEntrySink.create(sinkRoot, it) }
        } catch (e: Exception) {
            if (e is InterruptedIOException && e.isJobCancel()) throw e
            e.printStackTrace()
            null
        }
        try {
            val buffer = ByteArray(RESTORE_BUFFER_SIZE)
            var entrySize = 0L
            while (true) {
                throwIfInterrupted()
                val length = input.read(buffer)
                if (length < 0) {
                    break
                }
                entrySize = addRestoreSize(entrySize, length.toLong())
                digest?.update(buffer, 0, length)
                if (sink != null) {
                    try {
                        sink.output.write(buffer, 0, length)
                    } catch (e: IOException) {
                        e.printStackTrace()
                        sink.abort()
                        sink = null
                    }
                }
                processedSize = addRestoreSize(processedSize, length.toLong())
                postProgressIfNeeded(relativePath.substringAfterLast('/'))
            }
            if (entrySize != entry.size) {
                throw CorruptRestoreArchiveException()
            }
            val hash = digest?.digest()
            val isPicture = editEnding == null && ImageFileUnits.isPicture(relativePath)
            var checkedEdits = false
            val identical = if (hash == null) null else twins.firstOrNull { twin ->
                if (!hasContent(hash) { FileInputStream(twin) }) return@firstOrNull false
                if (!isPicture) return@firstOrNull true
                if (!checkedEdits) {
                    readCompanions()
                    checkedEdits = true
                }
                relativePath !in backupEdits || samePictureEdits(twin, relativePath)
            }
            if (identical != null) {
                if (isPicture) {
                    backupEdits[relativePath]?.keys?.forEach { identicalEdits.add(relativePath + it) }
                }
                if (editEnding == null) restoredFiles[relativePath] = identical.relativeTo(storageRoot).path
                ++skipped
            } else if (sink == null) {
                ++failed
            } else {
                try {
                    sink.finish(entry.lastModifiedTime?.toMillis())
                    restoredFolders += sink.folders
                    if (editEnding == null) restoredFiles[relativePath] = checkNotNull(destination)
                    ++restored
                } catch (e: IOException) {
                    e.printStackTrace()
                    ++failed
                }
            }
        } finally {
            sink?.abort()
        }
    }

    private fun deferEdit(archive: ReadArchive, entry: ReadArchive.Entry, path: String, ending: String) {
        val part = File(service.cacheDir, "${ForeignCopyMove.PART_PREFIX}${UUID.randomUUID()}")
        if (part.exists()) throw FileAlreadyExistsException(part.path)
        partFileJournal?.record(part.path)
        val created = try {
            part.createNewFile()
        } catch (e: IOException) {
            partFileJournal?.release(part.path)
            throw e
        }
        if (!created) {
            partFileJournal?.forget(part.path)
            throw FileAlreadyExistsException(part.path)
        }
        pendingEdits += Triple(entry, path, part)
        val digest = MessageDigest.getInstance("SHA-256")
        java.security.DigestOutputStream(FileOutputStream(part), digest).use { output ->
            readAndVerifyEntry(archive, entry.size, output)
        }
        val edits = backupEdits.getOrPut(path.removeSuffix(ending)) { mutableMapOf() }
        if (ending in edits) throw UnsafeRestoreArchiveException()
        edits[ending] = digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun samePictureEdits(picture: File, path: String): Boolean = try {
        ImageFileUnits.editHashes(picture) == backupEdits[path].orEmpty()
    } catch (e: IOException) {
        if (e is InterruptedIOException && e.isJobCancel()) throw e
        // Without proof that both edits match, restore a separate picture.
        e.printStackTrace()
        false
    }

    private fun postProgressIfNeeded(fileName: String, notificationText: String = fileName) {
        val currentTimeMillis = SystemClock.elapsedRealtime()
        if (currentTimeMillis >= lastProgressMillis + NOTIFICATION_INTERVAL_MILLIS) {
            lastProgressMillis = currentTimeMillis
            val progress = if (expectedSize == 0L) {
                100
            } else {
                (processedSize.toDouble() * 100 / expectedSize).toInt().coerceIn(0, 100)
            }
            postProgress(progress, fileName, notificationText)
        }
    }

    private fun postProgress(progress: Int, fileName: String?, notificationText: String? = fileName) {
        BackupStatusLiveData.postValue(BackupStatus.RestoreRunning(id, progress, fileName))
        postNotification(
            getString(R.string.restore_notification_title), notificationText, null, null, 100, progress,
            false, true
        )
    }

    private fun postRestoreIfCurrent(status: BackupStatus) {
        val currentJobId = (BackupStatusLiveData.value as? BackupStatus.RestoreRunning)?.jobId
        if (currentJobId == null || screenStillShowsJob(currentJobId, id)) {
            BackupStatusLiveData.postValue(status)
        }
    }
}

private fun checkedRestoreEntryPath(entry: ReadArchive.Entry, isLegacyBackup: Boolean) =
    try {
        val name = if (entry.type == PosixFileType.DIRECTORY) {
            entry.name.removeSuffix("/")
        } else {
            entry.name
        }
        restoreEntryPath(name, isLegacyBackup)
    } catch (e: IllegalArgumentException) {
        throw UnsafeRestoreArchiveException(e)
    }

private data class RestoreArchiveInfo(
    val fileCount: Int,
    val size: Long,
    val vaultFileCount: Int,
    val needsPassword: Boolean
)

private class UnsafeRestoreArchiveException(cause: Throwable? = null) : IOException(cause)
private class CorruptRestoreArchiveException : IOException()
private class ChangedRestoreArchiveException : IOException()
private class EmptyRestoreArchiveException : IOException()

private fun Exception.isArchivePasswordError(): Boolean =
    this is ArchiveException && (
        message == "Incorrect passphrase" || message == "Passphrase required for this entry"
    )

/**
 * Ordo's backups store each size after the entry's data (streamed ZIP), so a ZIP read as a stream reports size 0
 * and every entry looks cut short. Read with seeking: libarchive then takes the sizes from the central directory.
 */
@Throws(IOException::class)
private fun FileJob.openRestoreChannel(source: Uri): FileChannel {
    val descriptor = service.contentResolver.openFileDescriptor(source, "r")
        ?: throw IOException("Cannot open $source")
    return FileChannel::class.open(descriptor, "r")
}

private val ReadArchive.Entry.isVaultIndex: Boolean
    get() = name == BACKUP_VAULT_INDEX && size <= BACKUP_VAULT_INDEX_MAX_SIZE

@Throws(IOException::class)
private fun FileJob.readVaultIndex(
    archive: ReadArchive, entry: ReadArchive.Entry
): Pair<ByteArray, Map<String, String>?> {
    val bytes = ByteArrayOutputStream().also { readAndVerifyEntry(archive, entry.size, it) }.toByteArray()
    val index = try {
        parseVaultIndex(bytes.decodeToString()).takeIf { it.isNotEmpty() }
    } catch (_: IllegalArgumentException) {
        null
    }
    return bytes to index
}

/** Ends with an error when the entry's data is not as long as announced, so nobody takes a cut file for a whole one. */
private class SizeCheckedInputStream(input: InputStream, private val expectedSize: Long) : FilterInputStream(input) {
    private var size = 0L

    override fun read(): Int {
        val buffer = ByteArray(1)
        return if (read(buffer, 0, 1) < 0) -1 else buffer[0].toInt() and 0xFF
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val read = super.read(buffer, offset, length)
        if (read >= 0) {
            size = addRestoreSize(size, read.toLong())
        }
        if (if (read < 0) size != expectedSize else size > expectedSize) {
            throw CorruptRestoreArchiveException()
        }
        return read
    }
}

@Throws(IOException::class)
private fun FileJob.readAndVerifyEntry(archive: ReadArchive, expectedSize: Long, output: OutputStream? = null) {
    var size = 0L
    val input = archive.newDataInputStream()
    val buffer = ByteArray(RESTORE_BUFFER_SIZE)
    while (true) {
        throwIfInterrupted()
        val length = input.read(buffer)
        if (length < 0) {
            break
        }
        size = addRestoreSize(size, length.toLong())
        // Stops here, so an entry that claims to be small is never collected beyond that size.
        if (size > expectedSize) {
            throw CorruptRestoreArchiveException()
        }
        output?.write(buffer, 0, length)
    }
    if (size != expectedSize) {
        throw CorruptRestoreArchiveException()
    }
}

private fun restoreDestinationState(root: File, relativePath: String): RestoreDestinationState {
    val canonicalRoot = root.canonicalFile
    resolveRestoreFile(canonicalRoot, relativePath)
    // Inspect the lexical final component so even a dangling symlink counts as existing.
    val path = Paths.get(File(canonicalRoot, relativePath).path)
    return when {
        !Files.exists(path, LinkOption.NOFOLLOW_LINKS) -> RestoreDestinationState.Missing
        Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) ->
            RestoreDestinationState.ExistingFile(Files.size(path))
        else -> RestoreDestinationState.ExistingOther
    }
}

private class RestoreEntrySink private constructor(
    val output: FileOutputStream,
    private val temporary: File,
    private val target: File,
    private val storageRoot: File,
    private val relativePath: String
) {
    private var finished = false

    /** The folder of the file and all above it up to the storage root: the restore may have made them. */
    val folders: Sequence<File>
        get() {
            // [target] is canonical, see resolveRestoreFile().
            val root = storageRoot.canonicalFile
            return generateSequence(target.parentFile) { it.parentFile }.takeWhile { it.startsWith(root) }
        }

    @Throws(IOException::class)
    fun finish(lastModifiedMillis: Long?) {
        output.flush()
        output.fd.sync()
        output.close()
        val verifiedTarget = resolveRestoreFile(storageRoot, relativePath)
        if (verifiedTarget != target || !isCanonicallyInsideStorage(temporary, storageRoot)) {
            throw IOException("Restore path changed while writing")
        }
        val targetPath = Paths.get(target.path)
        if (Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS)) {
            throw FileAlreadyExistsException(target.path)
        }
        if (lastModifiedMillis != null) temporary.setLastModified(lastModifiedMillis)
        ImageFileUnits.publishRestored(Paths.get(temporary.path), targetPath)
        finished = true
        partFileJournal?.forget(temporary.path)
    }

    fun abort() {
        if (finished) {
            return
        }
        try {
            output.close()
        } catch (e: IOException) {
            e.printStackTrace()
        }
        // This is an Ordo-created partial file, never an existing user file.
        if (!temporary.delete() && temporary.exists()) {
            partFileJournal?.release(temporary.path)
            IOException("Could not remove partial restore file $temporary").printStackTrace()
        } else {
            partFileJournal?.forget(temporary.path)
        }
    }

    companion object {
        @Throws(IOException::class)
        fun create(storageRoot: File, relativePath: String): RestoreEntrySink {
            var target = resolveRestoreFile(storageRoot, relativePath)
            val parent = target.parentFile ?: throw IOException("Missing parent for $target")
            if (!parent.isDirectory && !parent.mkdirs()) {
                throw IOException("Cannot create $parent")
            }
            // Existing symlinks in the parent chain are resolved only now that all parents exist.
            target = resolveRestoreFile(storageRoot, relativePath)
            if (restoreDestinationState(storageRoot, relativePath) !is
                RestoreDestinationState.Missing) {
                throw FileAlreadyExistsException(target.path)
            }
            val temporary = File(
                target.parentFile,
                ForeignCopyMove.RESTORE_PART_PREFIX + UUID.randomUUID() + ForeignCopyMove.RESTORE_PART_SUFFIX
            )
            // Recorded before it exists, so the next start can remove it if the process is killed meanwhile.
            partFileJournal?.record(temporary.path)
            return try {
                if (!temporary.createNewFile() || !isCanonicallyInsideStorage(temporary, storageRoot)) {
                    throw IOException("Temporary file left shared storage")
                }
                RestoreEntrySink(
                    FileOutputStream(temporary), temporary, target, storageRoot, relativePath
                )
            } catch (e: IOException) {
                temporary.delete()
                partFileJournal?.forget(temporary.path)
                throw e
            }
        }
    }
}

internal fun isCanonicallyInsideStorage(file: File, storageRoot: File): Boolean {
    val canonicalRoot = storageRoot.canonicalFile
    return file.canonicalFile.path.startsWith("${canonicalRoot.path}${File.separator}")
}

internal fun incrementRestoreCount(count: Int): Int {
    if (count == Int.MAX_VALUE) {
        throw ArithmeticException("Too many files in backup")
    }
    return count + 1
}

internal fun addRestoreSize(size: Long, addedSize: Long): Long {
    if (addedSize < 0 || size > Long.MAX_VALUE - addedSize) {
        throw ArithmeticException("Backup size is too large")
    }
    return size + addedSize
}

private const val RESTORE_BUFFER_SIZE = 64 * 1024

/** A cloud provider may start with a pipe or an anonymous temporary file. */
internal fun backupTargetLost(opened: StructStat?, written: StructStat?, local: Boolean): Boolean =
    opened != null && OsConstants.S_ISREG(opened.st_mode) && opened.st_nlink > 0L &&
        written != null && OsConstants.S_ISREG(written.st_mode) &&
        (written.st_nlink == 0L || (local && written.st_size == 0L))

private fun backupStat(fd: java.io.FileDescriptor): StructStat? =
    try {
        Os.fstat(fd)
    } catch (e: ErrnoException) {
        // Some providers cannot report attributes. A failed sync or close still fails the job.
        e.printStackTrace()
        null
    }

/**
 * Ordo: writes the chosen folders and the vault into one ZIP at [target], a document the user
 * picked on a USB drive or in a cloud app. Files that cannot be opened are skipped and reported
 * instead of failing the whole backup; a file that fails while it is read stops the backup.
 */
class BackupJob(
    private val folders: List<Path>,
    private val includeVault: Boolean,
    private val target: Uri,
    private val password: String?
) : FileJob() {
    override fun onPreparationFailed(exception: Exception) {
        postIfCurrent(BackupStatus.Failed(null, false, exception.toUserMessage(service)))
    }

    private val skipped = mutableListOf<String>()
    private var isTargetCut = false

    @Throws(IOException::class)
    override fun run() {
        var writtenSize = 0L
        // Counts toward the progress only: these files are not in the ZIP, so not in the size it reports.
        var skippedSize = 0L
        try {
            postProgress(-1, null)
            val sources = collectSources()
            if (sources.isEmpty()) {
                throwIfInterrupted()
                deleteTarget()
                // Not "no files" when there are some that could not be read.
                val message = skipped.takeIf { it.isNotEmpty() }?.let { skippedFilesText(service, it) }
                postIfCurrent(BackupStatus.Failed(null, false, message))
                return
            }
            val totalSize = sources.sumOf { it.size }.coerceAtLeast(1)
            var fileCount = 0
            var lastProgressMillis = -NOTIFICATION_INTERVAL_MILLIS
            // The system picker can hand out an older backup: it is cut only once the new one
            // surely fits. Providers without "rw", like cloud apps, cut it at once, as before.
            val existingPfd = try {
                service.contentResolver.openFileDescriptor(target, "rw")
            } catch (e: Exception) {
                null
            }
            val existingStat = existingPfd?.let { backupStat(it.fileDescriptor) }
            val existingDataSize = if (existingPfd == null) documentSize() else existingStat?.st_size ?: UNKNOWN_SIZE
            // An unknown size must not count as empty: the old backup would be cut.
            if (existingDataSize != 0L) {
                existingPfd?.close()
                throwIfInterrupted()
                postIfCurrent(
                    BackupStatus.Failed(null, false, getString(R.string.backup_failed_name_taken))
                )
                return
            }
            val mode = if (existingPfd != null) "rw" else "wt"
            val pfd = existingPfd ?: service.contentResolver.openFileDescriptor(target, "wt")
                ?: throw IOException("Cannot open $target")
            isTargetCut = existingPfd == null
            if (isTargetCut) {
                markBackupUnfinished(target)
            }
            val fileDescriptor = pfd.fileDescriptor
            val channel = FileChannel::class.open(pfd, mode)
            val openedStat = existingStat ?: backupStat(fileDescriptor)
            val writtenStat = channel.use {
                val existingSize = openedStat?.st_size ?: 0L
                // Minutes of copying should not end with a full drive. Cloud providers hand out a
                // pipe, which reports no blocks.
                val stat = Os.fstatvfs(fileDescriptor)
                val freeSize = stat.f_bavail * stat.f_frsize + existingSize
                if (stat.f_blocks > 0 && freeSize < totalSize) {
                    throwIfInterrupted()
                    deleteTarget()
                    postIfCurrent(
                        BackupStatus.Failed(
                            null, false,
                            getString(
                                R.string.backup_failed_space_format,
                                totalSize.asFileSize().formatHumanReadable(service),
                                freeSize.asFileSize().formatHumanReadable(service)
                            )
                        )
                    )
                    return
                }
                if (!isTargetCut) {
                    try {
                        Os.ftruncate(fileDescriptor, 0)
                    } catch (e: ErrnoException) {
                        throw IOException(e)
                    }
                    isTargetCut = true
                    markBackupUnfinished(target)
                }
                ArchiveWriter(channel, Archive.FORMAT_ZIP, Archive.FILTER_NONE, password).useWhole {
                    writer ->
                    // Comes first, so the restore knows how vault files are named before it reads one.
                    writer.writeDirectory(
                        BACKUP_VAULT_FOLDER, FileTime.fromMillis(System.currentTimeMillis())
                    )
                    for (source in sources) {
                        throwIfInterrupted()
                        val (inputStream, sourceSize) = try {
                            source.open()
                        } catch (e: IOException) {
                            if (e is InterruptedIOException && e.isJobCancel()) throw e
                            e.printStackTrace()
                            skipped += source.name
                            skippedSize += source.size
                            continue
                        }
                        // A read error here stops the backup: the entry is started and cannot be taken back.
                        BackupSourceStream(inputStream, sourceSize, source.name).use {
                            writer.write(
                                it, source.name, sourceSize, source.lastModifiedTime,
                                PROGRESS_INTERVAL_MILLIS
                            ) { size ->
                                writtenSize += size
                                val currentTimeMillis = SystemClock.elapsedRealtime()
                                if (currentTimeMillis >=
                                    lastProgressMillis + NOTIFICATION_INTERVAL_MILLIS) {
                                    lastProgressMillis = currentTimeMillis
                                    postProgress(
                                        ((writtenSize + skippedSize) * 100 / totalSize).toInt().coerceAtMost(100),
                                        source.name.substringAfterLast('/')
                                    )
                                }
                            }
                            try {
                                if (inputStream.read() != -1) throw FileInUseException(source.name)
                            } catch (e: IOException) {
                                if (e is InterruptedIOException && e.isJobCancel()) throw e
                                throw BackupSourceException(source.name, e)
                            }
                        }
                        if (source.name != BACKUP_VAULT_INDEX) {
                            ++fileCount
                        }
                    }
                }
                // People unplug the drive right after "done", so the data must be on it by then.
                // A full drive also only shows up here: writes land in the cache first, and
                // closing a ParcelFileDescriptor swallows errors.
                try {
                    Os.fsync(fileDescriptor)
                } catch (e: ErrnoException) {
                    // EINVAL is a pipe of a cloud provider, which cannot be synced.
                    if (e.errno != OsConstants.EINVAL) {
                        throw IOException(e)
                    }
                }
                backupStat(fileDescriptor)
            }
            val local = target.scheme == "file" || target.authority == EXTERNAL_STORAGE_AUTHORITY
            if (backupTargetLost(openedStat, writtenStat, local) || targetLostAfterClose(writtenStat)) {
                // The name might already belong to another file. Forget the cleanup record without deleting it.
                markBackupFinished(target)
                postIfCurrent(BackupStatus.Failed(null, false, getString(R.string.backup_failed_target_gone)))
                return
            }
            // Not after the mark: a whole backup is not taken away any more.
            throwIfInterrupted()
            if (fileCount == 0 && skipped.isNotEmpty()) {
                deleteTarget()
                postIfCurrent(BackupStatus.Failed(null, false, skippedFilesText(service, skipped)))
                return
            }
            markBackupFinished(target)
            if (postIfCurrent(BackupStatus.Done(fileCount, writtenSize, skipped.toList()))) {
                showToast(R.string.backup_done_toast)
            }
        } catch (e: Exception) {
            // A blocked write that gets cancelled fails with the interrupt flag still set.
            val isCancelled =
                (e is InterruptedIOException && e.isJobCancel()) || Thread.interrupted()
            deleteTarget()
            if (isCancelled && service.isTimedOut) {
                postIfCurrent(
                    BackupStatus.Failed(null, false, getString(R.string.file_job_timeout_message))
                )
                return
            }
            if (isCancelled) {
                // Also replaces a progress update of this job that is still on its way.
                val runningJobId = (BackupStatusLiveData.value as? BackupStatus.Running)?.jobId
                if (runningJobId == null || screenStillShowsJob(runningJobId, id)) {
                    BackupStatusLiveData.postValue(BackupStatus.Idle)
                }
                return
            }
            e.printStackTrace()
            postIfCurrent(
                BackupStatus.Failed(
                    e.toString(), writtenSize >= FAT32_FILE_SIZE_HINT,
                    (e as? BackupSourceException)?.let {
                        getString(R.string.backup_failed_read_format, it.fileName)
                    }
                )
            )
        }
    }

    @Throws(IOException::class)
    private fun collectSources(): List<BackupSource> {
        val storageRoot = Environment.getExternalStorageDirectory().path
        val usedNames = mutableSetOf<String>()
        val sources = mutableListOf<BackupSource>()
        val recipeDirectory = File(service.noBackupFilesDir, "image-edit-recipes").toPath()
        val recipes = EditRecipeStore(recipeDirectory)
        // The target may lie in a folder that is backed up (A15: the ZIP held an entry for itself).
        val targetPaths = targetPaths(storageRoot)
        val targetNames = targetPaths.map { it.substringAfterLast('/') }.toSet()
        fun isTarget(file: Path): Boolean {
            val path = file.toString()
            if (path in targetPaths) return true
            // Spelled another way (a symlink such as /sdcard on the way): only same-named files are resolved.
            if (path.substringAfterLast('/') !in targetNames) return false
            return try {
                File(path).canonicalPath in targetPaths
            } catch (e: IOException) {
                false
            }
        }
        for (folder in withoutNestedFolders(folders.map { it.toString() })) {
            Files.walkFileTree(Paths.get(folder), object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(
                    directory: Path,
                    attributes: BasicFileAttributes
                ): FileVisitResult =
                    // App data the restore must not write back; on Android 6 to 10 it is readable.
                    if (isProtectedAndroidPath(backupEntryName(directory.toString(), storageRoot))) {
                        FileVisitResult.SKIP_SUBTREE
                    } else {
                        FileVisitResult.CONTINUE
                    }

                override fun visitFile(
                    file: Path,
                    attributes: BasicFileAttributes
                ): FileVisitResult {
                    throwIfInterrupted()
                    if (attributes.isRegularFile && !isTarget(file)) {
                        val entryName = backupEntryName(file.toString(), storageRoot)
                        // One entry the restore refuses would make the whole backup unrestorable.
                        if (!isRestorableBackupEntry(entryName)) {
                            skipped += entryName
                            return FileVisitResult.CONTINUE
                        }
                        if (ImageFileUnits.accompaniesPicture(file, attributes)) return FileVisitResult.CONTINUE
                        val name = uniqueEntryName(entryName, usedNames)
                        sources += BackupSource(
                            name, attributes.size(), attributes.lastModifiedTime()
                        ) {
                            val channel = file.newByteChannel(StandardOpenOption.READ)
                            try {
                                Channels.newInputStream(channel) to channel.size()
                            } catch (e: Throwable) {
                                try { channel.close() } catch (close: Throwable) { e.addSuppressed(close) }
                                throw e
                            }
                        }
                        if (ImageFileUnits.isPicture(file)) {
                            try {
                                for ((ending, recipe) in recipes.filesFor(file.toFile().toPath())) {
                                    val recipeName = name + EditRecipeStore.SUFFIX + ending
                                    if (!usedNames.add(recipeName)) throw IOException("Duplicate recipe entry: $recipeName")
                                    val saved = recipe.toFile()
                                    sources += BackupSource(
                                        recipeName, saved.length(), FileTime.fromMillis(saved.lastModified())
                                    ) {
                                        val input = FileInputStream(saved)
                                        try { input to input.channel.size() } catch (e: Throwable) {
                                            try { input.close() } catch (close: Throwable) { e.addSuppressed(close) }
                                            throw e
                                        }
                                    }
                                }
                            } catch (e: IOException) {
                                if (e is InterruptedIOException && e.isJobCancel()) throw e
                                e.printStackTrace()
                                skipped += name + EditRecipeStore.SUFFIX
                            }
                        }
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exception: IOException): FileVisitResult {
                    if (exception is InterruptedIOException && exception.isJobCancel()) {
                        throw exception
                    }
                    exception.printStackTrace()
                    skipped += backupEntryName(file.toString(), storageRoot)
                    return FileVisitResult.CONTINUE
                }
            })
        }
        if (includeVault) {
            // Only the password keeps the vault's files and their names secret once they leave the device.
            if (password == null) {
                throw IOException("The vault is only backed up with a password")
            }
            // Entry names are not encrypted: the files get numbers, their paths go into the encrypted index.
            val vaultPaths = mutableListOf<String>()
            val vaultSources = mutableListOf<BackupSource>()
            var indexSize = 0L
            val unreadableIds = mutableListOf<String>()
            val entries = Vault.store.entries(unreadableIds)
            // A damaged entry has no readable name; the user must still learn that it is not in the backup.
            unreadableIds.mapTo(skipped) { "$BACKUP_VAULT_FOLDER/$it" }
            // The edit of a picture is in its info, not in its content: in the backup it is a file of its own, right
            // before the picture, so that the restore has it when the picture comes. An older Ordo restores both.
            val files = entries.flatMap { entry ->
                val kept = Vault.store.kept(entry)
                VAULT_EDIT_ENDINGS.filterKeys { keptEditBytes(kept, it) != null }.map { (key, ending) ->
                    val bytes = checkNotNull(keptEditBytes(kept, key))
                    BackupSource(
                        entry.originalPath + ending, bytes.size.toLong(), FileTime.fromMillis(entry.addedAt)
                    ) { bytes.inputStream() to bytes.size.toLong() }
                } + BackupSource(entry.originalPath, entry.size, FileTime.fromMillis(entry.addedAt)) {
                    Vault.store.open(entry) to entry.size
                }
            }
            for (file in files) {
                val path = backupEntryName(file.name, storageRoot)
                val lineSize = vaultIndexLine(vaultPaths.size + 1, path).toByteArray().size
                // The restore does not read a larger index, and every vault file would lose its name.
                if (!isRestorableBackupEntry("$BACKUP_VAULT_FOLDER/$path", isVault = true) ||
                    indexSize + lineSize > BACKUP_VAULT_INDEX_MAX_SIZE) {
                    skipped += "$BACKUP_VAULT_FOLDER/$path"
                    continue
                }
                indexSize += lineSize
                vaultPaths += path
                vaultSources += BackupSource(
                    "$BACKUP_VAULT_FOLDER/${vaultPaths.size}", file.size, file.lastModifiedTime, open = file.open
                )
            }
            if (vaultSources.isNotEmpty()) {
                val index = vaultIndexText(vaultPaths).toByteArray()
                sources += BackupSource(
                    BACKUP_VAULT_INDEX, index.size.toLong(), FileTime.fromMillis(System.currentTimeMillis())
                ) { index.inputStream() to index.size.toLong() }
                sources += vaultSources
            }
        }
        return sources
    }

    /** Where the target document lies, canonical too (backupTargetPaths), or nothing for a cloud provider. */
    private fun targetPaths(storageRoot: String): Set<String> {
        val documentId = try {
            DocumentsContract.getDocumentId(target)
        } catch (e: Exception) {
            null
        }
        val fdPath = try {
            service.contentResolver.openFileDescriptor(target, "r")?.use { Os.readlink("/proc/self/fd/${it.fd}") }
        } catch (e: Exception) {
            null
        }
        val paths = backupTargetPaths(target.authority, documentId, fdPath, storageRoot)
        return paths + paths.mapNotNull {
            try {
                File(it).canonicalPath
            } catch (e: IOException) {
                null
            }
        }
    }

    private fun postProgress(progress: Int, fileName: String?) {
        BackupStatusLiveData.postValue(BackupStatus.Running(id, progress, fileName))
        postNotification(
            getString(R.string.backup_notification_title), fileName, null, null, 100,
            progress.coerceAtLeast(0), progress < 0, true
        )
    }

    private fun postIfCurrent(status: BackupStatus): Boolean {
        val runningJobId = (BackupStatusLiveData.value as? BackupStatus.Running)?.jobId
        if (!screenStillShowsJob(runningJobId, id)) {
            return false
        }
        BackupStatusLiveData.postValue(status)
        return true
    }

    private fun targetLostAfterClose(written: StructStat?): Boolean {
        val writtenSize = written?.takeIf { OsConstants.S_ISREG(it.st_mode) }?.st_size
        fun lost(size: Long) = size == 0L || (writtenSize != null && size != writtenSize)
        if (target.scheme == "file") return lost(File(requireNotNull(target.path)).length())
        // Cloud providers may publish asynchronously or only allow writes. Android's
        // storage provider exposes the actual file on internal storage or USB.
        if (target.authority != EXTERNAL_STORAGE_AUTHORITY || (written != null && writtenSize == null)) return false
        return try {
            service.contentResolver.openFileDescriptor(target, "r")?.use {
                val current = backupStat(it.fileDescriptor) ?: return@use false
                // A read through FUSE can have a different device and inode from the writer.
                OsConstants.S_ISREG(current.st_mode) && lost(current.st_size)
            } ?: true
        } catch (e: IOException) {
            e.printStackTrace()
            true
        } catch (e: SecurityException) {
            e.printStackTrace()
            true
        }
    }

    private fun documentSize(): Long =
        try {
            service.contentResolver.query(
                target, arrayOf(OpenableColumns.SIZE), null, null, null
            )?.use {
                if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else UNKNOWN_SIZE
            } ?: UNKNOWN_SIZE
        } catch (e: Exception) {
            UNKNOWN_SIZE
        }

    // A half-written backup looks like a real one, so it must not stay on the drive. A file the
    // picker handed out that still holds data, such as an older backup, is not ours to delete.
    private fun deleteTarget() {
        if (!isTargetCut) {
            deleteDocumentIfEmpty(target)
            return
        }
        try {
            if (!DocumentsContract.deleteDocument(service.contentResolver, target)) {
                throw IOException("Cannot delete $target")
            }
        } catch (e: Exception) {
            // The stick was pulled out, for one: the record stays, and a later start deletes the half ZIP.
            e.printStackTrace()
            return
        }
        markBackupFinished(target)
    }

    private class BackupSource(
        val name: String,
        val size: Long,
        val lastModifiedTime: FileTime,
        val open: () -> Pair<InputStream, Long>
    )

    companion object {
        // FAT32 drives cannot hold a file of 4 GB or more.
        private const val FAT32_FILE_SIZE_HINT = 3_900_000_000L
        private const val UNKNOWN_SIZE = -1L
    }
}

/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.smb

import com.hierynomus.msdtyp.FileTime
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.msfscc.fileinformation.FileBasicInformation
import com.hierynomus.protocol.commons.EnumWithValue
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.FileSystemException
import java8.nio.file.NoSuchFileException
import java8.nio.file.StandardCopyOption
import me.zhanghai.android.files.provider.common.CopyOptions
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.FileSnapshot
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.FreshFileAttributes
import me.zhanghai.android.files.provider.smb.client.Client
import me.zhanghai.android.files.provider.smb.client.ClientException
import me.zhanghai.android.files.provider.smb.client.FileInformation
import me.zhanghai.android.files.util.enumSetOf
import me.zhanghai.android.files.util.hasBits
import java.io.IOException
import java.io.InterruptedIOException

internal object SmbCopyMove {
    @Throws(IOException::class)
    fun copy(source: SmbPath, target: SmbPath, copyOptions: CopyOptions, isPart: Boolean = false) {
        if (copyOptions.atomicMove) {
            throw UnsupportedOperationException(StandardCopyOption.ATOMIC_MOVE.toString())
        }
        val sourceInformation = try {
            Client.getPathInformation(source, copyOptions.noFollowLinks)
        } catch (e: ClientException) {
            throw e.toFileSystemException(source.toString())
        }
        sourceInformation as? FileInformation
            ?: throw FileSystemException(source.toString(), null, "Cannot copy shares")
        val targetInformation = try {
            Client.getPathInformation(target, true)
        } catch (e: ClientException) {
            val exception = e.toFileSystemException(target.toString())
            if (exception !is NoSuchFileException) {
                throw exception
            }
            // Ignored.
            null
        }
        if (targetInformation != null) {
            targetInformation as? FileInformation
                ?: throw FileSystemException(target.toString(), null, "Cannot copy shares")
            if (SmbFileKey(source, sourceInformation.fileId)
                == SmbFileKey(target, targetInformation.fileId)) {
                copyOptions.progressListener?.invoke(sourceInformation.endOfFile)
                return
            }
            if (!copyOptions.replaceExisting) {
                throw FileAlreadyExistsException(source.toString(), target.toString(), null)
            }
            // Symbolic links may not be supported so we cannot simply delete the target here.
        }
        val sourceIsReparsePoint = sourceInformation.fileAttributes
            .hasBits(FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT.value)
        val sourceIsDirectory = !sourceIsReparsePoint &&
            sourceInformation.fileAttributes.hasBits(FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value)
        val sourceIsRegularFile = !sourceIsDirectory && !sourceIsReparsePoint
        if (targetInformation != null && !sourceIsDirectory) {
            // Keeps the target until the new copy is complete.
            ForeignCopyMove.copyReplacing(target, copyOptions) { part, options ->
                copy(source, part as SmbPath, options, true)
            }
            return
        }
        // A lost connection leaves half a file that cannot be removed: it must not have the final name.
        if (sourceIsRegularFile && !isPart) {
            ForeignCopyMove.createThroughPart(target) { part ->
                copy(source, part as SmbPath, ForeignCopyMove.partOptions(copyOptions), true)
            }
            return
        }
        val attributesToCopy = if (copyOptions.copyAttributes) {
            EnumWithValue.EnumUtils.toEnumSet(
                sourceInformation.fileAttributes, FileAttributes::class.java
            )
        } else {
            enumSetOf(FileAttributes.FILE_ATTRIBUTE_NORMAL)
        }
        if (sourceIsRegularFile) {
            if (targetInformation != null) {
                try {
                    Client.delete(target)
                } catch (e: ClientException) {
                    val exception = e.toFileSystemException(target.toString())
                    if (exception !is NoSuchFileException) {
                        throw exception
                    }
                }
            }
            try {
                Client.copyFile(
                    source, target, copyOptions.copyAttributes, copyOptions.noFollowLinks,
                    copyOptions.progressIntervalMillis, copyOptions.progressListener
                )
            } catch (e: ClientException) {
                (e.cause as? InterruptedIOException)?.let { throw it }
                e.maybeThrowInvalidFileNameException(target.toString())
                throw e.toFileSystemException(target.toString())
            }
        } else if (sourceIsDirectory) {
            if (targetInformation != null) {
                try {
                    Client.delete(target)
                } catch (e: ClientException) {
                    val exception = e.toFileSystemException(target.toString())
                    if (exception !is NoSuchFileException) {
                        throw exception
                    }
                }
            }
            try {
                Client.createDirectory(target, attributesToCopy)
            } catch (e: ClientException) {
                e.maybeThrowInvalidFileNameException(target.toString())
                throw e.toFileSystemException(target.toString())
            }
            copyOptions.progressListener?.invoke(sourceInformation.endOfFile)
        } else if (sourceIsReparsePoint) {
            val sourceReparseData = try {
                Client.readSymbolicLink(source)
            } catch (e: ClientException) {
                throw e.toFileSystemException(source.toString())
            }
            try {
                Client.createSymbolicLink(target, sourceReparseData, attributesToCopy)
            } catch (e: ClientException) {
                val exception = e.toFileSystemException(target.toString())
                if (exception is FileAlreadyExistsException && copyOptions.replaceExisting) {
                    try {
                        Client.delete(target)
                    } catch (e2: ClientException) {
                        if (e2.toFileSystemException(target.toString()) !is NoSuchFileException) {
                            e2.addSuppressed(exception)
                            throw e2.toFileSystemException(target.toString())
                        }
                    }
                    try {
                        Client.createSymbolicLink(target, sourceReparseData, attributesToCopy)
                    } catch (e2: ClientException) {
                        e2.addSuppressed(exception)
                        throw e2.toFileSystemException(target.toString())
                    }
                } else {
                    e.maybeThrowInvalidFileNameException(target.toString())
                    throw exception
                }
            }
            copyOptions.progressListener?.invoke(sourceInformation.endOfFile)
        } else {
            throw AssertionError()
        }
        // We don't take error when copying attribute fatal, so errors will only be logged from now
        // on.
        // TODO: Copy SecurityDescriptor.
        // TODO: Change modified time last?
        try {
            val fileInformation = FileBasicInformation(
                if (copyOptions.copyAttributes) sourceInformation.creationTime else FileTime(0),
                if (copyOptions.copyAttributes) sourceInformation.lastAccessTime else FileTime(0),
                sourceInformation.lastWriteTime,
                if (copyOptions.copyAttributes) sourceInformation.changeTime else FileTime(0), 0
            )
            Client.setFileInformation(target, true, fileInformation)
        } catch (e: ClientException) {
            e.printStackTrace()
        }
        // TODO: Copy FileFullEaInformation.
    }

    @Throws(IOException::class)
    fun move(source: SmbPath, target: SmbPath, copyOptions: CopyOptions) {
        val sourceInformation = try {
            Client.getPathInformation(source, true)
        } catch (e: ClientException) {
            throw e.toFileSystemException(source.toString())
        }
        sourceInformation as? FileInformation
            ?: throw FileSystemException(source.toString(), null, "Cannot move shares")
        val targetInformation = try {
            Client.getPathInformation(target, true)
        } catch (e: ClientException) {
            val exception = e.toFileSystemException(target.toString())
            if (exception !is NoSuchFileException) {
                throw exception
            }
            // Ignored.
            null
        }
        if (targetInformation != null) {
            targetInformation as? FileInformation
                ?: throw FileSystemException(target.toString(), null, "Cannot move shares")
            if (SmbFileKey(source, sourceInformation.fileId)
                == SmbFileKey(target, targetInformation.fileId)) {
                // The same file under a name that differs in upper and lower case only: the server finds the source
                // under the new name too, but the name has not changed yet.
                val oldName = source.toString()
                val newName = target.toString()
                if (oldName != newName && oldName.equals(newName, ignoreCase = true)) {
                    try {
                        Client.rename(source, target, true)
                    } catch (e: ClientException) {
                        throw e.toFileSystemException(oldName, newName)
                    }
                }
                copyOptions.progressListener?.invoke(sourceInformation.endOfFile)
                return
            }
            if (!copyOptions.replaceExisting) {
                throw FileAlreadyExistsException(source.toString(), target.toString(), null)
            }
            val targetAttributes = targetInformation.fileAttributes
            if (targetAttributes.hasBits(FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT.value)
                || !targetAttributes.hasBits(FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value)) {
                // Keeps the target until the source is in its place.
                ForeignCopyMove.moveReplacing(
                    source, target, sourceInformation.endOfFile, copyOptions
                )
                return
            }
            try {
                Client.delete(target)
            } catch (e: ClientException) {
                throw e.toFileSystemException(target.toString())
            }
        }
        var renameSuccessful = false
        try {
            Client.rename(source, target)
            renameSuccessful = true
        } catch (e: ClientException) {
            if (copyOptions.atomicMove) {
                e.maybeThrowAtomicMoveNotSupportedException(source.toString(), target.toString())
                e.maybeThrowInvalidFileNameException(target.toString())
                throw e.toFileSystemException(source.toString(), target.toString())
            }
            // Ignored.
        }
        if (renameSuccessful) {
            copyOptions.progressListener?.invoke(sourceInformation.endOfFile)
            return
        }
        if (copyOptions.atomicMove) {
            throw AssertionError()
        }
        var copyOptions = copyOptions
        // The rename was attempted at a free name. A later arrival is not ours to replace.
        if (copyOptions.replaceExisting || !copyOptions.copyAttributes || !copyOptions.noFollowLinks) {
            copyOptions = CopyOptions(
                false, true, false, true, copyOptions.progressIntervalMillis,
                copyOptions.progressListener
            )
        }
        val sourceState = if (!sourceInformation.fileAttributes.hasBits(FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) &&
            !sourceInformation.fileAttributes.hasBits(FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT.value)) {
            FreshFileAttributes.read { FileSnapshot.from(source, SmbFileAttributeView(source, true).readAttributes()) }
        } else null
        copy(source, target, copyOptions)
        val id = (sourceState?.key as? SmbFileKey)?.takeIf { it.hasFileId }
        val rollback = ForeignCopyMove.rollbackFor(source, target, sourceState?.state?.first, {
            id == null || id == SmbFileAttributeView(source, true).readAttributes().fileKey()
        }) {
            SmbFileAttributeView(target, true).readAttributes()
        }
        if (sourceState != null) {
            val current = FreshFileAttributes.read { SmbFileAttributeView(source, true).readAttributes() }
            if (id != null && id != current.fileKey()) throw FileInUseException(source.toString())
            ForeignCopyMove.requireUnchanged(source, sourceState.state, rollback) { current }
        }
        try {
            Client.delete(source)
        } catch (e: ClientException) {
            val exception = e.toFileSystemException(source.toString())
            rollback(exception)
            throw exception
        }
    }
}

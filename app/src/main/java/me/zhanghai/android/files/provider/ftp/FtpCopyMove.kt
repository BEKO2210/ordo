/*
 * Copyright (c) 2022 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.ftp

import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.StandardCopyOption
import me.zhanghai.android.files.provider.common.CopyOptions
import me.zhanghai.android.files.provider.common.CopyPublication
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.ftp.client.Client
import java.io.IOException

internal object FtpCopyMove {
    @Throws(IOException::class)
    fun copy(source: FtpPath, target: FtpPath, copyOptions: CopyOptions, publishAs: FtpPath? = null) {
        if (copyOptions.atomicMove) {
            throw UnsupportedOperationException(StandardCopyOption.ATOMIC_MOVE.toString())
        }
        val sourceFile = try {
            Client.listFile(source, copyOptions.noFollowLinks)
        } catch (e: IOException) {
            throw e.toFileSystemExceptionForFtp(source.toString())
        }
        val targetFile = try {
            Client.listFileOrNull(target, true)
        } catch (e: IOException) {
            throw e.toFileSystemExceptionForFtp(target.toString())
        }
        val sourceSize = sourceFile.size
        if (targetFile != null) {
            if (source == target) {
                copyOptions.progressListener?.invoke(sourceSize)
                return
            }
            if (!copyOptions.replaceExisting) {
                throw FileAlreadyExistsException(source.toString(), target.toString(), null)
            }
            if (!sourceFile.isDirectory) {
                // Keeps the target until the new copy is complete.
                ForeignCopyMove.copyReplacing(target, copyOptions) { part, options ->
                    copy(source, part as FtpPath, options, target)
                }
                return
            }
            try {
                Client.delete(target, targetFile.isDirectory)
            } catch (e: IOException) {
                throw e.toFileSystemExceptionForFtp(target.toString())
            }
        }
        // A lost connection leaves half a file that cannot be removed: it must not have the final name.
        if (!sourceFile.isDirectory && !sourceFile.isSymbolicLink && publishAs == null) {
            ForeignCopyMove.createThroughPart(target) { part ->
                copy(source, part as FtpPath, ForeignCopyMove.partOptions(copyOptions), target)
            }
            return
        }
        when {
            sourceFile.isDirectory -> {
                try {
                    Client.createDirectory(target)
                } catch (e: IOException) {
                    throw e.toFileSystemExceptionForFtp(target.toString())
                }
                copyOptions.progressListener?.invoke(sourceSize)
            }
            sourceFile.isSymbolicLink ->
                throw UnsupportedOperationException("Cannot copy symbolic links")
            else -> {
                val sourceInputStream = try {
                    Client.retrieveFile(source)
                } catch (e: IOException) {
                    throw e.toFileSystemExceptionForFtp(source.toString())
                }
                try {
                    val targetOutputStream = try {
                        Client.storeFile(target)
                    } catch (e: IOException) {
                        throw e.toFileSystemExceptionForFtp(target.toString())
                    }
                    var successful = false
                    try {
                        try {
                            val copiedSize = sourceInputStream.copyTo(
                                targetOutputStream, copyOptions.progressIntervalMillis,
                                copyOptions.progressListener
                            )
                            ForeignCopyMove.requireWholeFile(source, sourceSize, copiedSize)
                            CopyPublication.confirmSize(publishAs ?: target, copiedSize)
                        } finally {
                            try {
                                targetOutputStream.close()
                            } catch (e: IOException) {
                                throw e.toFileSystemExceptionForFtp(target.toString())
                            }
                        }
                        try {
                            sourceInputStream.close()
                        } catch (e: IOException) {
                            throw e.toFileSystemExceptionForFtp(source.toString())
                        }
                        // Only after both are closed: the server reports a failed transfer there.
                        successful = true
                    } finally {
                        if (!successful) {
                            try {
                                Client.delete(target, sourceFile.isDirectory)
                            } catch (e: IOException) {
                                e.printStackTrace()
                            }
                        }
                    }
                } finally {
                    try {
                        sourceInputStream.close()
                    } catch (e: IOException) {
                        throw e.toFileSystemExceptionForFtp(source.toString())
                    }
                }
            }
        }
        // We don't take error when copying attribute fatal, so errors will only be logged from now
        // on.
        if (!sourceFile.isSymbolicLink) {
            val timestamp = sourceFile.timestamp
            if (timestamp != null) {
                try {
                    Client.setLastModifiedTime(target, timestamp.toInstant())
                } catch (e: IOException) {
                    e.printStackTrace()
                }
            }
        }
    }

    @Throws(IOException::class)
    fun move(source: FtpPath, target: FtpPath, copyOptions: CopyOptions) {
        val sourceFile = try {
            Client.listFile(source, copyOptions.noFollowLinks)
        } catch (e: IOException) {
            throw e.toFileSystemExceptionForFtp(source.toString())
        }
        val targetFile = try {
            Client.listFileOrNull(target, true)
        } catch (e: IOException) {
            throw e.toFileSystemExceptionForFtp(target.toString())
        }
        val sourceSize = sourceFile.size
        if (targetFile != null) {
            if (source == target || ForeignCopyMove.renameInOtherCase(source, target)) {
                copyOptions.progressListener?.invoke(sourceSize)
                return
            }
            if (!copyOptions.replaceExisting) {
                throw FileAlreadyExistsException(source.toString(), target.toString(), null)
            }
            if (!targetFile.isDirectory) {
                // Keeps the target until the source is in its place.
                ForeignCopyMove.moveReplacing(source, target, sourceSize, copyOptions)
                return
            }
            try {
                Client.delete(target, targetFile.isDirectory)
            } catch (e: IOException) {
                throw e.toFileSystemExceptionForFtp(target.toString())
            }
        }
        var renameSuccessful = false
        try {
            Client.renameFile(source, target)
            renameSuccessful = true
        } catch (e: IOException) {
            if (copyOptions.atomicMove) {
                throw e.toFileSystemExceptionForFtp(source.toString(), target.toString())
            }
            // Ignored.
        }
        if (renameSuccessful) {
            copyOptions.progressListener?.invoke(sourceSize)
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
        val sourceState = if (sourceFile.isFile) {
            ForeignCopyMove.movedFileState(source) { FtpFileAttributeView(source, true).readAttributes() }
        } else null
        copy(source, target, copyOptions)
        val rollback = ForeignCopyMove.rollbackFor(source, target, sourceState?.first) {
            FtpFileAttributeView(target, true).readAttributes()
        }
        ForeignCopyMove.requireUnchanged(source, sourceState, rollback) {
            FtpFileAttributeView(source, true).readAttributes()
        }
        try {
            Client.delete(source, sourceFile.isDirectory)
        } catch (e: IOException) {
            val exception = e.toFileSystemExceptionForFtp(source.toString())
            rollback(exception)
            throw exception
        }
    }
}

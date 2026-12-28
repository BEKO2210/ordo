/*
 * Copyright (c) 2024 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.webdav

import at.bitfire.dav4jvm.exception.DavException
import java8.nio.file.DirectoryNotEmptyException
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.StandardCopyOption
import java8.nio.file.attribute.FileTime
import me.zhanghai.android.files.provider.common.CopyOptions
import me.zhanghai.android.files.provider.common.FreshFileAttributes
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.webdav.client.Client
import me.zhanghai.android.files.provider.webdav.client.isDirectory
import me.zhanghai.android.files.provider.webdav.client.isSymbolicLink
import me.zhanghai.android.files.provider.webdav.client.lastModifiedTime
import me.zhanghai.android.files.provider.webdav.client.size
import java.io.IOException

internal object WebDavCopyMove {
    @Throws(IOException::class)
    fun copy(source: WebDavPath, target: WebDavPath, copyOptions: CopyOptions, isPart: Boolean = false) {
        if (copyOptions.atomicMove) {
            throw UnsupportedOperationException(StandardCopyOption.ATOMIC_MOVE.toString())
        }
        val sourceResponse = try {
            Client.findProperties(source, copyOptions.noFollowLinks)
        } catch (e: DavException) {
            throw e.toFileSystemException(source.toString())
        }
        val targetFile = try {
            Client.findPropertiesOrNull(target, true)
        } catch (e: DavException) {
            throw e.toFileSystemException(target.toString())
        }
        val sourceSize = sourceResponse.size
        if (targetFile != null) {
            if (source == target) {
                copyOptions.progressListener?.invoke(sourceSize)
                return
            }
            if (!copyOptions.replaceExisting) {
                throw FileAlreadyExistsException(source.toString(), target.toString(), null)
            }
            if (!sourceResponse.isDirectory) {
                // Keeps the target until the new copy is complete.
                ForeignCopyMove.copyReplacing(target, copyOptions) { part, options ->
                    copy(source, part as WebDavPath, options, true)
                }
                return
            }
            if (targetFile.isDirectory) requireEmpty(target)
            try {
                Client.delete(target)
            } catch (e: DavException) {
                throw e.toFileSystemException(target.toString())
            }
        }
        // A lost connection leaves half a file that cannot be removed: it must not have the final name.
        if (!sourceResponse.isDirectory && !sourceResponse.isSymbolicLink && !isPart) {
            ForeignCopyMove.createThroughPart(target) { part ->
                copy(source, part as WebDavPath, ForeignCopyMove.partOptions(copyOptions), true)
            }
            return
        }
        when {
            sourceResponse.isDirectory -> {
                try {
                    Client.makeCollection(target)
                } catch (e: DavException) {
                    throw e.toFileSystemException(target.toString())
                }
                copyOptions.progressListener?.invoke(sourceSize)
            }
            sourceResponse.isSymbolicLink ->
                throw UnsupportedOperationException("Cannot copy symbolic links")
            else -> {
                val sourceInputStream = try {
                    Client.get(source)
                } catch (e: DavException) {
                    throw e.toFileSystemException(source.toString())
                }
                try {
                    val targetOutputStream = try {
                        Client.put(target)
                    } catch (e: DavException) {
                        throw e.toFileSystemException(target.toString())
                    }
                    var successful = false
                    try {
                        try {
                            val copiedSize = sourceInputStream.copyTo(
                                targetOutputStream, copyOptions.progressIntervalMillis,
                                copyOptions.progressListener
                            )
                            ForeignCopyMove.requireWholeFile(source, sourceSize, copiedSize)
                        } finally {
                            targetOutputStream.close()
                        }
                        // Only after close: the server reports a failed upload there.
                        successful = true
                    } finally {
                        if (!successful) {
                            try {
                                Client.delete(target)
                            } catch (e: DavException) {
                                e.printStackTrace()
                            }
                        }
                    }
                } finally {
                    try {
                        sourceInputStream.close()
                    } catch (e: DavException) {
                        throw e.toFileSystemException(source.toString())
                    }
                }
            }
        }
        // We don't take error when copying attribute fatal, so errors will only be logged from now
        // on.
        if (!sourceResponse.isSymbolicLink) {
            val lastModifiedTime = sourceResponse.lastModifiedTime
            if (lastModifiedTime != null) {
                try {
                    Client.setLastModifiedTime(target, lastModifiedTime)
                } catch (e: DavException) {
                    e.printStackTrace()
                }
            }
        }
    }

    @Throws(IOException::class)
    fun move(source: WebDavPath, target: WebDavPath, copyOptions: CopyOptions) {
        val sourceResponse = try {
            Client.findProperties(source, copyOptions.noFollowLinks)
        } catch (e: DavException) {
            throw e.toFileSystemException(source.toString())
        }
        val targetResponse = try {
            Client.findPropertiesOrNull(target, true)
        } catch (e: DavException) {
            throw e.toFileSystemException(target.toString())
        }
        val sourceSize = sourceResponse.size
        if (targetResponse != null) {
            if (source == target || ForeignCopyMove.renameInOtherCase(source, target)) {
                copyOptions.progressListener?.invoke(sourceSize)
                return
            }
            if (!copyOptions.replaceExisting) {
                throw FileAlreadyExistsException(source.toString(), target.toString(), null)
            }
            if (!targetResponse.isDirectory) {
                // Keeps the target until the source is in its place.
                ForeignCopyMove.moveReplacing(source, target, sourceSize, copyOptions)
                return
            }
            requireEmpty(target)
            try {
                Client.delete(target)
            } catch (e: DavException) {
                throw e.toFileSystemException(target.toString())
            }
        }
        var renameSuccessful = false
        try {
            Client.move(source, target)
            renameSuccessful = true
        } catch (e: DavException) {
            if (copyOptions.atomicMove) {
                throw e.toFileSystemException(source.toString(), target.toString())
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
        // Only the folder itself would arrive.
        if (sourceResponse.isDirectory) requireEmpty(source)
        var copyOptions = copyOptions
        if (!copyOptions.copyAttributes || !copyOptions.noFollowLinks) {
            copyOptions = CopyOptions(
                copyOptions.replaceExisting, true, false, true, copyOptions.progressIntervalMillis,
                copyOptions.progressListener
            )
        }
        val sourceState = if (!sourceResponse.isDirectory && !sourceResponse.isSymbolicLink) {
            sourceResponse.size to sourceResponse.lastModifiedTime?.let { FileTime.from(it) }
        } else null
        copy(source, target, copyOptions)
        if (sourceState != null) {
            val current = try {
                FreshFileAttributes.read { Client.findProperties(source, true) }
            } catch (e: DavException) {
                throw e.toFileSystemException(source.toString())
            }
            val currentState = if (!current.isDirectory && !current.isSymbolicLink) {
                current.size to current.lastModifiedTime?.let { FileTime.from(it) }
            } else null
            ForeignCopyMove.requireUnchanged(source, sourceState, currentState)
        }
        try {
            Client.delete(source)
        } catch (e: DavException) {
            val exception = e.toFileSystemException(source.toString())
            ForeignCopyMove.removeCopyIfSafe(source, target, true, exception)
            throw exception
        }
    }

    /** WebDAV deletes a folder with everything in it. */
    @Throws(IOException::class)
    private fun requireEmpty(directory: WebDavPath) {
        val members = try {
            Client.findCollectionMembers(directory)
        } catch (e: DavException) {
            throw e.toFileSystemException(directory.toString())
        }
        if (members.isNotEmpty()) throw DirectoryNotEmptyException(directory.toString())
    }
}

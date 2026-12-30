/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.provider.document

import android.net.Uri
import java8.nio.file.AtomicMoveNotSupportedException
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.FileSystemException
import java8.nio.file.StandardCopyOption
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.provider.common.CopyOptions
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.content.resolver.ResolverException
import me.zhanghai.android.files.provider.document.resolver.DocumentResolver
import java.io.IOException
import java.io.InterruptedIOException

internal object DocumentCopyMove {
    @Throws(IOException::class)
    fun copy(source: DocumentPath, target: DocumentPath, copyOptions: CopyOptions): Uri {
        if (copyOptions.atomicMove) {
            throw UnsupportedOperationException(StandardCopyOption.ATOMIC_MOVE.toString())
        }
        if (source == target) {
            val targetUri = try {
                DocumentResolver.getDocumentUri(target)
            } catch (e: ResolverException) {
                throw e.toFileSystemException(target.toString())
            }
            copyOptions.progressListener?.invokeWithSize(targetUri)
            return targetUri
        }
        val targetExists = exists(target)
        if (targetExists && !copyOptions.replaceExisting) {
            throw FileAlreadyExistsException(target.toString())
        }
        // Never written under the real name: a process that ends halfway leaves the old file or none, not a half one.
        if (DocumentResolver.isStorage(target) && !ForeignCopyMove.isPartFileName(target.displayName!!) &&
            !isDirectory(source)) {
            if (targetExists) {
                refuseFileFolderReplace(source, target)
                ForeignCopyMove.copyReplacing(target, copyOptions) { part, options ->
                    copyToFreeName(source, part as DocumentPath, options)
                }
            } else ForeignCopyMove.createThroughPart(target) { copyToFreeName(source, it as DocumentPath, copyOptions) }
            return target.documentUri
        }
        if (targetExists) {
            refuseFileFolderReplace(source, target)
            // Keeps the target until the new copy is complete.
            return ForeignCopyMove.replaceAside(null, target) { copyToFreeName(source, target, copyOptions) }
        }
        return copyToFreeName(source, target, copyOptions)
    }

    @Throws(IOException::class)
    private fun copyToFreeName(source: DocumentPath, target: DocumentPath, copyOptions: CopyOptions): Uri =
        try {
            DocumentResolver.copy(
                source, target, copyOptions.progressIntervalMillis, copyOptions.progressListener
            )
        } catch (e: ResolverException) {
            (e.cause as? InterruptedIOException)?.let { throw it }
            throw e.toFileSystemException(source.toString(), target.toString())
        }

    @Throws(IOException::class)
    fun move(source: DocumentPath, target: DocumentPath, copyOptions: CopyOptions): Uri {
        if (source == target) {
            val targetUri = try {
                DocumentResolver.getDocumentUri(target)
            } catch (e: ResolverException) {
                throw e.toFileSystemException(target.toString())
            }
            copyOptions.progressListener?.invokeWithSize(targetUri)
            return targetUri
        }
        // "a.jpg" to "A.jpg": on a card both are the same file, and the system would make it "A (1).jpg".
        if (exists(source) && ForeignCopyMove.renameInOtherCase(source, target)) return target.documentUri
        val targetExists = exists(target)
        if (targetExists) {
            if (!copyOptions.replaceExisting) {
                throw FileAlreadyExistsException(target.toString())
            }
            refuseFileFolderReplace(source, target)
            // Keeps the target until the source is in its place.
            return ForeignCopyMove.replaceAside(source, target) { moveToFreeName(source, target, copyOptions) }
        }
        return moveToFreeName(source, target, copyOptions)
    }

    @Throws(IOException::class)
    private fun moveToFreeName(source: DocumentPath, target: DocumentPath, copyOptions: CopyOptions): Uri =
        try {
            DocumentResolver.move(
                source, target, copyOptions.atomicMove, copyOptions.progressIntervalMillis,
                copyOptions.progressListener
            )
        } catch (e: ResolverException) {
            (e.cause as? InterruptedIOException)?.let { throw it }
            if (copyOptions.atomicMove && e.cause is UnsupportedOperationException) {
                throw AtomicMoveNotSupportedException(source.toString(), target.toString(), e.message)
            }
            throw e.toFileSystemException(source.toString(), target.toString())
        }

    @Throws(IOException::class)
    private fun exists(path: DocumentPath): Boolean =
        try {
            DocumentResolver.exists(path)
        } catch (e: ResolverException) {
            throw e.toFileSystemException(path.toString())
        }

    @Throws(IOException::class)
    private fun isDirectory(path: DocumentPath): Boolean =
        try {
            DocumentResolver.getMimeType(path) == MimeType.DIRECTORY.value
        } catch (e: ResolverException) {
            throw e.toFileSystemException(path.toString())
        }

    private fun refuseFileFolderReplace(source: DocumentPath, target: DocumentPath) {
        if (isDirectory(source) != isDirectory(target)) {
            throw FileSystemException(
                source.toString(), target.toString(),
                "Cannot replace a directory with a file"
            )
        }
    }

    private fun ((Long) -> Unit).invokeWithSize(uri: Uri) {
        val size = try {
            DocumentResolver.getSize(uri)
        } catch (e: ResolverException) {
            e.printStackTrace()
            return
        } ?: return
        this(size)
    }
}

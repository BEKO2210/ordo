/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.coil

import coil.disk.DiskCache
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.io.IOException

/** Includes both the file revision and the requested rendering; no disk access on the UI thread. */
internal fun thumbnailKey(uri: String, size: Long, modifiedMs: Long, rendering: String): String =
    "thumbnail-v2:${uri.length}:$uri:$size:$modifiedMs:$rendering"

/**
 * Only ordinary public files may leave a thumbnail on disk. Resolve symlinks before checking: an external alias
 * of vault-open is still private. Provider/remote/archive paths never become a File at the call site.
 */
internal fun canPersistVideoThumbnail(file: File?, publicRoots: List<File>): Boolean = try {
    val path = file?.canonicalFile
    path != null && publicRoots.any { path.path.startsWith(it.canonicalPath.trimEnd('/') + "/") } &&
        path.path.split('/').none { it in setOf("Android", "vault", "vault-open") }
} catch (e: IOException) {
    false
} catch (e: SecurityException) {
    false
}

/** MediaStore records only whole seconds; a fractional mtime cannot prove its thumbnail is current. */
internal fun isCurrentVideoThumbnail(indexSize: Long, indexSeconds: Long, size: Long, modifiedMs: Long): Boolean =
    indexSize == size && indexSeconds >= 0 && modifiedMs >= 0 &&
        modifiedMs % 1000 == 0L && indexSeconds == modifiedMs / 1000

/** Separate from Coil's source cache: custom DrawableResult fetchers are not saved there automatically. */
@OptIn(coil.annotation.ExperimentalCoilApi::class)
internal class VideoThumbnailCache(
    directory: File, maxBytes: Long = MAX_BYTES, cleanupDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val cache = DiskCache.Builder().directory(directory).maxSizeBytes(maxBytes)
        .cleanupDispatcher(cleanupDispatcher).build()

    fun read(key: String, allowed: Boolean): ByteArray? {
        if (!allowed) return null
        return try {
            cache.openSnapshot(key)?.use { it.data.toFile().readBytes() }
        } catch (e: IOException) {
            null
        }
    }

    fun write(key: String, allowed: Boolean, bytes: ByteArray) {
        if (!allowed) return
        try {
            val editor = cache.openEditor(key) ?: return
            try {
                editor.metadata.toFile().writeBytes(byteArrayOf())
                editor.data.toFile().writeBytes(bytes)
                editor.commit()
            } catch (e: Exception) {
                editor.abort()
                throw e
            }
        } catch (e: IOException) {
            // A full or cleared cache must never prevent displaying a thumbnail.
        }
    }

    companion object {
        const val MAX_BYTES = 64L * 1024 * 1024
    }
}

/** A cancelled native decode keeps its permit until it actually returns; queued rows do no work. */
internal class VideoThumbnailWork(parallelism: Int = 2) {
    private val permits = Semaphore(parallelism)

    suspend fun <T> run(block: suspend () -> T): T = permits.withPermit {
        currentCoroutineContext().ensureActive()
        block().also { currentCoroutineContext().ensureActive() }
    }
}

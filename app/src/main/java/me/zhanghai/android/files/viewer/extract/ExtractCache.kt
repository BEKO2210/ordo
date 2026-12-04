/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.extract

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

internal sealed class CopyResult {
    class Done(val bytes: Long) : CopyResult()
    object Cancelled : CopyResult()
    object NoSpace : CopyResult()
}

internal object ExtractCache {
    const val DIRECTORY = "extract_open"
    private const val BUFFER = 64 * 1024
    private const val UNKNOWN_MARGIN = 1024 * 1024

    fun hasRoom(usableSpace: Long, bytes: Long?): Boolean = when {
        usableSpace <= 0L -> false
        bytes == null || bytes <= 0L -> true
        else -> usableSpace >= bytes
    }

    /**
     * Copies [input] into [target]. [bytes] is the source size when the provider knows it.
     * [spaceLeft] is read before the copy and, when the size is unknown, after each megabyte.
     */
    fun copy(
        input: InputStream,
        target: File,
        bytes: Long?,
        spaceLeft: () -> Long,
        onProgress: (copied: Long, total: Long?) -> Unit,
        isCancelled: () -> Boolean
    ): CopyResult {
        if (!hasRoom(spaceLeft(), bytes)) return CopyResult.NoSpace
        val total = bytes?.takeIf { it > 0L }
        try {
            target.outputStream().use { out ->
                val buffer = ByteArray(BUFFER)
                var copied = 0L
                var nextCheck = UNKNOWN_MARGIN.toLong()
                while (true) {
                    if (isCancelled()) return CopyResult.Cancelled
                    val n = try {
                        input.read(buffer)
                    } catch (e: IOException) {
                        if (isCancelled()) return CopyResult.Cancelled
                        throw e
                    }
                    if (n < 0) break
                    if (total == null && copied >= nextCheck) {
                        if (spaceLeft() < UNKNOWN_MARGIN) return CopyResult.NoSpace
                        nextCheck = copied + UNKNOWN_MARGIN
                    }
                    try {
                        out.write(buffer, 0, n)
                    } catch (e: IOException) {
                        if (isCancelled()) return CopyResult.Cancelled
                        if (spaceLeft() < n) return CopyResult.NoSpace
                        throw e
                    }
                    copied += n
                    onProgress(copied, total)
                }
                return CopyResult.Done(copied)
            }
        } catch (e: IOException) {
            if (isCancelled()) return CopyResult.Cancelled
            if (spaceLeft() < BUFFER) return CopyResult.NoSpace
            throw e
        }
    }

    /** Keeps [file] only when the copy wrote bytes. Otherwise deletes it and drops the hold. */
    fun retain(result: CopyResult, file: File): Boolean {
        val keep = result is CopyResult.Done && result.bytes > 0L
        if (!keep) ExtractCopies.drop(file)
        return keep
    }
}

/** Cache files a running copy or extract job still needs. Anything else is stale at the next start. */
internal object ExtractCopies {
    private val inUse = ConcurrentHashMap.newKeySet<String>()

    fun hold(file: File) {
        inUse.add(file.absolutePath)
    }

    fun drop(file: File) {
        inUse.remove(file.absolutePath)
        file.delete()
    }

    fun heldNames(): Set<String> = inUse.mapTo(mutableSetOf()) { File(it).name }

    fun deleteStale(directory: File) {
        val keep = heldNames()
        directory.listFiles()?.forEach { child ->
            if (child.name !in keep) child.delete()
        }
    }
}

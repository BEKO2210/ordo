/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.MemoryFile
import android.os.ParcelFileDescriptor
import android.os.SharedMemory
import java.io.FileDescriptor
import java.nio.ByteBuffer

internal object PdfNative {
    init { System.loadLibrary("pdfguard") }
    external fun limit(bytes: Long, install: Boolean): Boolean
    external fun map(fd: Int, bytes: Int, write: Boolean): ByteBuffer?
    external fun unmap(buffer: ByteBuffer)
}

internal const val PDF_MAX_PIXELS = 16_000_000L

// Validate the allocation on both sides. A renderer result is never trusted as a byte count.
internal fun pixelBytes(width: Int, height: Int): Int {
    require(width > 0 && height > 0 && width.toLong() * height <= PDF_MAX_PIXELS)
    return width * height * 4
}

internal fun readPixels(width: Int, height: Int, draw: (Bundle) -> Unit): Bitmap =
    readShared(pixelBytes(width, height), draw) { buffer ->
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(buffer) }
    }

/** Lets [write] fill [bytes] of memory that the app has made, and reads them. */
internal fun <T> readShared(bytes: Int, write: (Bundle) -> Unit, read: (ByteBuffer) -> T): T {
    if (Build.VERSION.SDK_INT >= 27) {
        return SharedMemory.create(null, bytes).use { memory ->
            write(Bundle().apply { putParcelable("memory", memory) })
            val buffer = memory.mapReadOnly()
            try { read(buffer) } finally { SharedMemory.unmap(buffer) }
        }
    }
    val memory = MemoryFile(null, bytes)
    try {
        // Only on 24-26, before hidden API restrictions. Fail closed if this device lacks the method.
        val raw = MemoryFile::class.java.getMethod("getFileDescriptor").invoke(memory) as FileDescriptor
        return ParcelFileDescriptor.dup(raw).use {
            write(Bundle().apply { putParcelable("fd", it) })
            mapped(it, bytes, false, read)
        }
    } finally {
        memory.close()
    }
}

/** The other side of [readShared]. */
@Suppress("DEPRECATION")
internal fun <T> writeShared(shared: Bundle, bytes: Int, write: (ByteBuffer) -> T): T {
    if (Build.VERSION.SDK_INT >= 27) {
        return checkNotNull(shared.getParcelable<SharedMemory>("memory")).use {
            check(it.size == bytes)
            val buffer = it.mapReadWrite()
            try { write(buffer) } finally { SharedMemory.unmap(buffer) }
        }
    }
    return checkNotNull(shared.getParcelable<ParcelFileDescriptor>("fd")).use { mapped(it, bytes, true, write) }
}

private fun <T> mapped(fd: ParcelFileDescriptor, bytes: Int, write: Boolean, block: (ByteBuffer) -> T): T {
    val buffer = checkNotNull(PdfNative.map(fd.fd, bytes, write))
    return try { block(buffer) } finally { PdfNative.unmap(buffer) }
}

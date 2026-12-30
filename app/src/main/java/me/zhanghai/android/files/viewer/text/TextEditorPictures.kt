/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import android.graphics.BitmapFactory
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.File
import java.io.InputStream
import java8.nio.file.Path
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.isAppPrivatePath
import me.zhanghai.android.files.provider.linux.isLinuxPath
import okio.buffer
import okio.source

/**
 * The picture [name] in the folder of [file] or below it, for the preview; null for any other. What counts is where the file that was opened
 * truly lies, as when a text of another app is read: a link on the way, or one put there meanwhile, leads nowhere else.
 */
internal fun pictureBeside(file: Path, name: String): InputStream? = try {
    if (file.isLinuxPath && !application.isAppPrivatePath(file)) File(file.toString()).parentFile?.let { pictureIn(it, name) } else null
} catch (e: Exception) {
    Log.w("TextEditorPictures", "No picture beside the text", e)
    null
}

internal fun pictureIn(folder: File, name: String): InputStream? {
    val picture = File(folder, name)
    // Opening anything else could wait forever.
    if (!picture.isFile) return null
    val descriptor = ParcelFileDescriptor.open(picture, ParcelFileDescriptor.MODE_READ_ONLY)
    return descriptor.use {
        val opened = File("/proc/self/fd/${descriptor.fd}").canonicalFile
        if (!opened.startsWith(folder.canonicalFile)) return null
        if (descriptor.statSize !in 1..MAX_PICTURE_SIZE) return null
        val bytes = ParcelFileDescriptor.AutoCloseInputStream(descriptor).source().buffer().use { source ->
            // It can still grow.
            source.request(MAX_PICTURE_SIZE + 1)
            if (source.buffer.size > MAX_PICTURE_SIZE) return null
            source.readByteArray()
        }
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
        if (!mayDecode(size.outWidth, size.outHeight)) null else bytes.inputStream()
    }
}

/** A small file can unpack to a picture that fills the memory; one that the phone cannot read has no size. */
internal fun mayDecode(width: Int, height: Int): Boolean = width > 0 && height > 0 && width.toLong() * height <= MAX_PICTURE_PIXELS

private const val MAX_PICTURE_SIZE = 32L * 1024 * 1024
private const val MAX_PICTURE_PIXELS = 64_000_000L

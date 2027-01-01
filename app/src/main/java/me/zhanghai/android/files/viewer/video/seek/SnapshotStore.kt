/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.video.seek

import android.content.ContentResolver
import android.content.ContentValues
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import java.io.File
import java.io.OutputStream
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.provider.linux.media.MediaScanner

/** A public JPEG. On old Android the file is usable before the media scanner calls back. */
internal data class SavedFrame(val uri: Uri, val file: Path? = null)

internal object SnapshotStore {
    fun needsGrant(api: Int, legacy: Boolean) = api < 29 || (api == 29 && legacy)

    fun write(resolver: ContentResolver, bitmap: Bitmap, name: String, current: () -> Boolean): SavedFrame? {
        if (!current()) return null
        fun encode(out: OutputStream) = bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out) && current()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return publish(resolver, name, ::encode)?.let { SavedFrame(it) }
        }
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Ordo")
        val file = writeFile(dir, name, ::encode) ?: return null
        val path = Paths.get(file.path)
        runCatching { MediaScanner.scanPaths(listOf(file.path)) }
        return SavedFrame(path.fileProviderUri, path)
    }

    /** Inserting a new row asks MediaStore to allocate a unique name, also on repeated saves. */
    @RequiresApi(29)
    internal fun publish(resolver: ContentResolver, name: String, encode: (OutputStream) -> Boolean): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Ordo")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: return null
        var published = false
        try {
            if (resolver.openOutputStream(uri)?.use(encode) != true) return null
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            published = resolver.update(uri, values, null, null) == 1
            return uri.takeIf { published }
        } finally {
            if (!published) runCatching { resolver.delete(uri, null, null) }
        }
    }

    internal fun writeFile(dir: File, name: String, encode: (OutputStream) -> Boolean): File? {
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) return null
        val file = VideoSeekPro.uniqueJpegFile(dir, name)
        var written = false
        try {
            written = file.outputStream().use(encode)
            return file.takeIf { written }
        } finally {
            if (!written) file.delete()
        }
    }
}

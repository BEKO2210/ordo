/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.coil

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.core.graphics.drawable.toDrawable
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.key.Keyer
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.Options
import coil.size.pxOrElse
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.design.FolderDrawable

/** The pictures that peek out of a folder: up to three of [files], in their order, on one bitmap. */
class FolderPeek(
    val folder: Path, val modified: Long, val hidden: Boolean, val files: List<Pair<Path, BasicFileAttributes>>
)

class FolderPeekKeyer : Keyer<FolderPeek> {
    override fun key(data: FolderPeek, options: Options): String =
        "peek:${data.folder.toUri()}:${data.modified}:${data.hidden}:${options.size}"
}

/**
 * The size of the request is that of the folder. Every picture comes through the loader itself, so it is Android's thumbnail,
 * an edited picture's own look or a song's cover as everywhere else, and it stops with this request.
 */
class FolderPeekFetcher(
    private val data: FolderPeek, private val options: Options, private val imageLoader: ImageLoader
) : Fetcher {
    override suspend fun fetch(): FetchResult {
        val folderWidth = options.size.width.pxOrElse { 1 }
        val size = FolderDrawable.peekPictureSize(folderWidth)
        val count = FolderDrawable.peekCount(folderWidth, options.context.resources.displayMetrics.density)
        val pictures = mutableListOf<Bitmap>()
        for (file in data.files) {
            if (pictures.size == count) break
            val request = ImageRequest.Builder(options.context)
                .data(file)
                .size(size)
                .tag(RecipeThumbnailRequestTag::class.java, RecipeThumbnailRequestTag)
                .allowHardware(false)
                // Only the finished bitmap is worth keeping.
                .memoryCachePolicy(CachePolicy.DISABLED)
                .build()
            (imageLoader.execute(request).drawable as? BitmapDrawable)?.bitmap?.let { pictures += it }
        }
        // One empty pixel remembers that there is nothing to show.
        val bitmap = if (pictures.isEmpty()) {
            Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        } else {
            FolderDrawable.drawPeek(pictures, FolderDrawable.peekWidth(folderWidth))
        }
        return DrawableResult(bitmap.toDrawable(options.context.resources), true, DataSource.DISK)
    }

    class Factory : Fetcher.Factory<FolderPeek> {
        override fun create(data: FolderPeek, options: Options, imageLoader: ImageLoader): Fetcher =
            FolderPeekFetcher(data, options, imageLoader)
    }
}

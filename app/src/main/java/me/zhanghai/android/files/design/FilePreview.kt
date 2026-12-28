/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.widget.ImageView
import coil.imageLoader
import coil.load
import coil.request.Disposable
import coil.request.ImageRequest
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.shape.ShapeAppearanceModel
import me.zhanghai.android.files.R
import me.zhanghai.android.files.coil.FolderPeek
import me.zhanghai.android.files.coil.RecipeThumbnailRequestTag
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.file.bindFolderIcon
import me.zhanghai.android.files.file.formatShort
import me.zhanghai.android.files.file.icon
import me.zhanghai.android.files.filelist.FolderContents
import me.zhanghai.android.files.filelist.supportsThumbnail
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/** Size and date of a file; of a folder the date and, once its row has found out, how much is in it. */
fun FileItem.shortDescription(context: Context): String {
    val date = attributes.lastModifiedTime().toInstant().formatShort(context)
    if (attributes.isDirectory && contentSize == null) {
        val count = FolderContents.cached(this)?.count ?: return date
        return context.resources.getQuantityString(R.plurals.file_list_item_count, count, count) + " · " + date
    }
    return size.asFileSize().formatHumanReadable(context) + " · " + date
}

/** The picture of [file], or its folder with what peeks out of it, or the page of its kind. */
fun ImageView.bindFilePreview(file: FileItem) {
    bindFolderIcon(file.path, file.attributes.isDirectory, tile = file.mimeType.icon)
    // A folder that stands for one app shows its sign.
    if (file.attributes.isDirectory && file.contentSize == null) {
        // Round corners are for pictures; they would cut those of the folder.
        (this as? ShapeableImageView)?.shapeAppearanceModel = ShapeAppearanceModel()
        // The row this was opened from knows them already.
        FolderContents.cached(file)?.peek?.let { showPeek(it, context.dpToDimensionPixelSize(89), false) }
        return
    }
    if (!file.supportsThumbnail) return
    load(file.path to file.attributes) {
        tag(RecipeThumbnailRequestTag::class.java, RecipeThumbnailRequestTag)
        listener { _, _ -> scaleType = ImageView.ScaleType.CENTER_CROP }
    }
}

/** Loads [peek] for a folder [width] px wide and lets it out of the [FolderDrawable] this view shows. */
fun ImageView.showPeek(peek: FolderPeek, width: Int, animate: Boolean): Disposable = context.imageLoader.enqueue(
    ImageRequest.Builder(context).data(peek).size(width).target { drawable ->
        val bitmap = (drawable as BitmapDrawable).bitmap
        // A single pixel: nothing in there has a picture.
        if (bitmap.width > 1) (this.drawable as? FolderDrawable)?.setPeek(bitmap, animate)
    }.build()
)

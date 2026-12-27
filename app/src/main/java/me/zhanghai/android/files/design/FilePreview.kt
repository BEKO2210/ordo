/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.content.Context
import android.widget.ImageView
import coil.load
import me.zhanghai.android.files.R
import me.zhanghai.android.files.coil.RecipeThumbnailRequestTag
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.file.bindFolderIcon
import me.zhanghai.android.files.file.formatShort
import me.zhanghai.android.files.file.icon
import me.zhanghai.android.files.filelist.supportsThumbnail

/** Size and date of a file, only the date of a folder. */
fun FileItem.shortDescription(context: Context): String {
    val date = attributes.lastModifiedTime().toInstant().formatShort(context)
    if (attributes.isDirectory && contentSize == null) return date
    return size.asFileSize().formatHumanReadable(context) +
        context.getString(R.string.file_item_description_separator) + date
}

/** The picture of [file], or its icon on the colour of its kind. */
fun ImageView.bindFilePreview(file: FileItem) {
    bindFolderIcon(file.path, file.attributes.isDirectory, tile = file.mimeType.icon)
    if (!file.supportsThumbnail) return
    load(file.path to file.attributes) {
        tag(RecipeThumbnailRequestTag::class.java, RecipeThumbnailRequestTag)
        listener { _, _ -> scaleType = ImageView.ScaleType.CENTER_CROP }
    }
}

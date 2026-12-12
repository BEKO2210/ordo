/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.provider.MediaStore

class GalleryRepository(private val context: Context) {
    fun load(): List<GalleryImage> {
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val projection = buildList {
            add(MediaStore.Images.Media._ID)
            add(MediaStore.Images.Media.DISPLAY_NAME)
            add(MediaStore.Images.Media.MIME_TYPE)
            add(MediaStore.Images.Media.DATE_TAKEN)
            add(MediaStore.Images.Media.DATE_MODIFIED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) add(MediaStore.MediaColumns.VOLUME_NAME)
        }.toTypedArray()
        val stableOrder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.MediaColumns.VOLUME_NAME} ASC, ${MediaStore.Images.Media._ID} DESC"
        } else {
            "${MediaStore.Images.Media._ID} DESC"
        }
        return buildList {
            context.contentResolver.query(
                collection, projection, null, null, stableOrder
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
                val takenColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
                val modifiedColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
                val volumeColumn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.VOLUME_NAME)
                } else {
                    -1
                }
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idColumn)
                    val imageCollection = if (volumeColumn >= 0) {
                        cursor.getString(volumeColumn)?.let { MediaStore.Images.Media.getContentUri(it) }
                            ?: collection
                    } else {
                        collection
                    }
                    add(
                        GalleryImage(
                            ContentUris.withAppendedId(imageCollection, id).toString(),
                            cursor.getString(nameColumn).orEmpty(),
                            cursor.getString(mimeColumn) ?: "image/*",
                            cursor.getLong(takenColumn),
                            cursor.getLong(modifiedColumn)
                        )
                    )
                }
            }
        }
    }
}

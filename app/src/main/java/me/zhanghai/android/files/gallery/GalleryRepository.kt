/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.coil.RecipeThumbnailInfo
import me.zhanghai.android.files.coil.readRecipeThumbnail
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.provider.common.exactName
import me.zhanghai.android.files.editor.image.ImageSize
import me.zhanghai.android.files.editor.image.RecipeRenderer
import me.zhanghai.android.files.editor.image.UnknownOperation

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
            add(MediaStore.Images.Media.BUCKET_ID)
            add(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
            add(MediaStore.Images.Media.DATA)
            add(MediaStore.Images.Media.SIZE)
            add(MediaStore.Images.Media.WIDTH)
            add(MediaStore.Images.Media.HEIGHT)
            add(MediaStore.Images.Media.ORIENTATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.MediaColumns.RELATIVE_PATH)
                add(MediaStore.MediaColumns.VOLUME_NAME)
            }
        }.toTypedArray()
        val projectionWithoutData = projection.filterNot { it == MediaStore.Images.Media.DATA }.toTypedArray()
        val selection = galleryRowsSelection(Build.VERSION.SDK_INT)
        val stableOrder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.MediaColumns.VOLUME_NAME} ASC, ${MediaStore.Images.Media._ID} DESC"
        } else {
            "${MediaStore.Images.Media._ID} DESC"
        }
        val cursor = try {
            context.contentResolver.query(collection, projection, selection, null, stableOrder)
        } catch (_: IllegalArgumentException) {
            context.contentResolver.query(collection, projectionWithoutData, selection, null, stableOrder)
        }
        // "no_backup" as a path, like the thumbnail loader: one listing tells whether any private recipe exists.
        val folders = GalleryFolderIndex(
            !File(context.applicationInfo.dataDir, "no_backup/image-edit-recipes").list().isNullOrEmpty()
        )
        val missingPaths = mutableListOf<String>()
        val missingIds = mutableListOf<Long>()
        val images = buildList {
            cursor?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
                val takenColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
                val modifiedColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_MODIFIED)
                val bucketIdColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_ID)
                val bucketNameColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                val dataColumn = cursor.getColumnIndex(MediaStore.Images.Media.DATA)
                val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val relativePathColumn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
                } else {
                    -1
                }
                val volumeColumn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.VOLUME_NAME)
                } else {
                    -1
                }
                val widthColumn = cursor.getColumnIndex(MediaStore.Images.Media.WIDTH)
                val heightColumn = cursor.getColumnIndex(MediaStore.Images.Media.HEIGHT)
                val orientationColumn = cursor.getColumnIndex(MediaStore.Images.Media.ORIENTATION)
                fun dimension(column: Int) = if (column >= 0 && !cursor.isNull(column)) cursor.getInt(column) else 0
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idColumn)
                    val imageCollection = if (volumeColumn >= 0) {
                        cursor.getString(volumeColumn)?.let { MediaStore.Images.Media.getContentUri(it) }
                            ?: collection
                    } else {
                        collection
                    }
                    val data = if (dataColumn >= 0) cursor.getString(dataColumn) else null
                    val row = folders.row(data)
                    // MediaStore keeps rows of files moved to the trash or deleted by another app for a while: skip
                    // them like the home screen does, and ask for a rescan.
                    if (row.missing) {
                        missingPaths += data!!
                        missingIds += id
                        continue
                    }
                    val filePath = row.filePath
                    val thumbnailRecipe = row.recipe
                    val shape = galleryImageSize(
                        dimension(widthColumn), dimension(heightColumn), dimension(orientationColumn), thumbnailRecipe
                    )
                    add(
                        GalleryImage(
                            ContentUris.withAppendedId(imageCollection, id).toString(),
                            cursor.getString(nameColumn).orEmpty(),
                            cursor.getString(mimeColumn) ?: "image/*",
                            cursor.getLong(takenColumn),
                            cursor.getLong(modifiedColumn),
                            cursor.getString(bucketIdColumn).orEmpty(),
                            cursor.getString(bucketNameColumn).orEmpty(),
                            if (relativePathColumn >= 0) cursor.getString(relativePathColumn).orEmpty() else "",
                            if (volumeColumn >= 0) cursor.getString(volumeColumn).orEmpty() else "",
                            thumbnailRecipe,
                            filePath,
                            cursor.getLong(sizeColumn),
                            shape.width,
                            shape.height
                        )
                    )
                }
            }
        }
        if (missingPaths.isNotEmpty()) me.zhanghai.android.files.home.StaleMedia.forget(missingPaths, missingIds)
        return images
    }
}

/** Pending and trashed rows are not pictures to show; the columns exist from Android 10 and 11. */
internal fun galleryRowsSelection(sdk: Int): String? = when {
    sdk >= Build.VERSION_CODES.R ->
        "${MediaStore.MediaColumns.IS_PENDING} = 0 AND ${MediaStore.MediaColumns.IS_TRASHED} = 0"
    sdk >= Build.VERSION_CODES.Q -> "${MediaStore.MediaColumns.IS_PENDING} = 0"
    else -> null
}

/** What one MediaStore row needs from the disk: [missing] rows are left out. */
internal class GalleryRowFile(val filePath: String?, val missing: Boolean, val recipe: RecipeThumbnailInfo?)

/**
 * Answers per row what used to cost about ten file checks each (#411): every folder is listed once per load, and the
 * listing tells whether the picture is still there and whether an edit recipe lies beside it. Only a row the listing
 * does not settle (folder not listable, name not in it) is checked on the disk as before.
 */
internal class GalleryFolderIndex(
    private val hasPrivateRecipes: Boolean,
    private val isShared: (String) -> Boolean = ::isSharedStoragePath,
    private val readRecipe: (Path) -> RecipeThumbnailInfo? = ::readRecipeThumbnail,
    private val isMounted: (File) -> Boolean = { Environment.getExternalStorageState(it) == Environment.MEDIA_MOUNTED }
) {
    /** [names] is null when the folder could not be read. */
    private class Folder(val sharedPath: String?, val names: Set<String>?, val writable: Boolean)

    private val folders = HashMap<String, Folder>()

    fun row(data: String?): GalleryRowFile {
        if (data.isNullOrBlank() || !exactName(data)) return GalleryRowFile(null, false, null)
        val file = File(data)
        val folder = file.parent?.let { folders.getOrPut(it) { readFolder(File(it)) } }
        val listed = folder != null && folder.names != null && file.name in folder.names
        val filePath = if (listed) folder!!.sharedPath?.let { "$it/${file.name}" } else sharedStoragePath(data)
        // The listing compares names exactly, shared storage ignores case: a name not found is asked for on the disk.
        if (filePath == null && !listed && folder?.names != null && !file.exists()) return GalleryRowFile(null, true, null)
        // As readRecipeThumbnail looks: the file beside the picture, else a private one when none can lie there.
        val mayHaveRecipe = folder == null || folder.names == null ||
            !listed || file.name + EditRecipeStore.SUFFIX in folder.names ||
            hasPrivateRecipes && !(folder.writable && EditRecipeStore.fitsBeside(file.name))
        val recipe = if (filePath != null && mayHaveRecipe) {
            runCatching { Paths.get(filePath) }.getOrNull()?.let(readRecipe)
        } else {
            null
        }
        return GalleryRowFile(filePath, false, recipe)
    }

    private fun readFolder(folder: File): Folder {
        // Canonical once per folder, not per picture: shared storage has no links to files.
        val canonical = runCatching { folder.canonicalPath }.getOrNull()
        // A deleted folder has no files. One on a card that is out, or that cannot be read now, says nothing about them.
        val names = folder.list()?.toHashSet() ?: emptySet<String>().takeIf { isMounted(folder) && !folder.exists() }
        return Folder(canonical?.takeIf(isShared), names, folder.canWrite())
    }
}

/**
 * The MediaStore DATA column is written by other apps on older Android versions and may point anywhere, also into
 * Ordo's own private storage. Only a canonical, readable regular file in shared storage is used; anything else keeps
 * the content URI.
 */
internal fun sharedStoragePath(data: String?): String? {
    if (data.isNullOrBlank() || !exactName(data)) return null
    val file = runCatching { java.io.File(data).canonicalFile }.getOrNull() ?: return null
    if (!isSharedStoragePath(file.path)) return null
    return file.path.takeIf { file.isFile && file.canRead() }
}

// Shared storage is case-insensitive (FUSE), so "/ANDROID/DATA/" reaches the same app folders: compare folded.
internal fun isSharedStoragePath(canonicalPath: String): Boolean {
    val folded = canonicalPath.lowercase(java.util.Locale.ROOT)
    return folded.startsWith("/storage/") && !folded.contains("/android/data/") && !folded.contains("/android/obb/")
}

internal fun galleryImageSize(width: Int, height: Int, orientation: Int, thumbnailRecipe: RecipeThumbnailInfo?): ImageSize {
    val unknown = ImageSize(0, 0)
    if (width <= 0 || height <= 0) return unknown
    val original = if (orientation == 90 || orientation == 270) ImageSize(height, width) else ImageSize(width, height)
    if (thumbnailRecipe == null) return original
    val recipe = thumbnailRecipe.recipe ?: return unknown
    if (recipe.operations.any { it is UnknownOperation }) return unknown
    return try {
        RecipeRenderer.outputSize(original, recipe)
    } catch (_: IllegalArgumentException) {
        // Metadata can describe geometry the renderer cannot safely represent.
        unknown
    }
}

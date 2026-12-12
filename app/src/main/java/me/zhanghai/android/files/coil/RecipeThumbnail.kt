/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.coil

import android.graphics.Bitmap
import coil.size.Size
import coil.transform.Transformation
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java8.nio.file.Files
import java8.nio.file.Path
import me.zhanghai.android.files.editor.image.BitmapRecipeRenderer
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.LutResolver
import me.zhanghai.android.files.editor.image.readRecipeFile

internal object RecipeThumbnailRequestTag

data class RecipeThumbnailRevision(val jsonHash: String, val sidecarModifiedMs: Long)

data class RecipeThumbnailInfo(
    val recipe: EditRecipe?,
    val revision: RecipeThumbnailRevision
) {
    val isEdited: Boolean
        get() = recipe?.operations?.isNotEmpty() == true
}

internal fun recipeThumbnailRevision(json: String, sidecarModifiedMs: Long): RecipeThumbnailRevision {
    val hash = MessageDigest.getInstance("SHA-256")
        .digest(json.toByteArray(StandardCharsets.UTF_8))
        .joinToString("") { "%02x".format(it) }
    return RecipeThumbnailRevision(hash, sidecarModifiedMs)
}

internal fun recipeThumbnailCacheKey(baseKey: String, revision: RecipeThumbnailRevision?): String =
    revision?.let { "$baseKey:edit-recipe:${it.jsonHash}:${it.sidecarModifiedMs}" } ?: baseKey

/** Reads only the adjacent sidecar; a missing one costs a single existence check. */
internal fun readRecipeThumbnail(path: Path): RecipeThumbnailInfo? {
    val sidecar = path.resolveSibling(path.fileName.toString() + EditRecipeStore.SUFFIX)
    if (!try { Files.isRegularFile(sidecar) } catch (_: Exception) { false }) return null
    return try {
        val json = readRecipeFile(java.io.File(sidecar.toString()).toPath())
        val revision = recipeThumbnailRevision(json, Files.getLastModifiedTime(sidecar).toMillis())
        val recipe = try {
            EditRecipe.parse(json).recipe
        } catch (_: Exception) {
            null
        }
        RecipeThumbnailInfo(recipe, revision)
    } catch (_: Exception) {
        null
    }
}

internal class RecipeThumbnailTransformation(
    private val recipe: EditRecipe,
    private val revision: RecipeThumbnailRevision,
    private val lutResolver: LutResolver
) : Transformation {
    override val cacheKey: String = "edit-recipe:${revision.jsonHash}:${revision.sidecarModifiedMs}"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap = try {
        BitmapRecipeRenderer.render(input, recipe, lutResolver = lutResolver)
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        input
    }
}

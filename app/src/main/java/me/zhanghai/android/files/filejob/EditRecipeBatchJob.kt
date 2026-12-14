/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.annotation.SuppressLint
import android.graphics.BitmapFactory
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.io.File
import java.io.IOException
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.NotificationIds
import me.zhanghai.android.files.editor.image.BitmapRecipeRenderer
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.LutStore
import me.zhanghai.android.files.editor.image.ImageExportFormat
import me.zhanghai.android.files.editor.image.ImageRecipeChanges
import me.zhanghai.android.files.editor.image.RecipeBatchStore
import me.zhanghai.android.files.editor.image.applyRecipeBatch
import me.zhanghai.android.files.editor.image.ImageSize
import me.zhanghai.android.files.editor.image.pasteOnto
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.compat.mainExecutorCompat
import java.util.concurrent.CancellationException

data class RecipeBatchTarget(val name: String, val file: File?)

class EditRecipeBatchJob(
    private val targets: List<RecipeBatchTarget>,
    private val recipe: EditRecipe,
    private val includeCropAndRotation: Boolean,
    private val exportCopies: Boolean
) : FileJob() {
    override fun run() {
        val privateDirectory = File(service.noBackupFilesDir, "image-edit-recipes").toPath()
        val store = EditRecipeStore(privateDirectory)
        var lastNotificationTime = android.os.SystemClock.elapsedRealtime()
        var completed = 0
        fun postProgress(processed: Int, total: Int, fraction: Float? = null, force: Boolean = false) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (!force && now - lastNotificationTime < NOTIFICATION_INTERVAL_MILLIS) return
            lastNotificationTime = now
            val overallProgress = if (total == 0) 0 else
                (((processed + (fraction ?: 0f)) / total) * PROGRESS_MAX).toInt().coerceIn(0, PROGRESS_MAX)
            val displayedCount = processed + if (fraction != null && processed < total) 1 else 0
            postNotification(
                getString(R.string.image_recipe_batch_progress_title),
                getString(R.string.image_recipe_batch_progress_format, displayedCount, total),
                null, null, PROGRESS_MAX, overallProgress, total == 0, true
            )
        }
        postProgress(0, targets.size, force = true)
        val result = try {
            applyRecipeBatch(
                targets,
                RecipeBatchStore { target ->
                    applyToTarget(target, store) { fraction ->
                        postProgress(completed, targets.size, fraction)
                    }
                },
                isCancelled = { Thread.currentThread().isInterrupted },
                onProgress = { processed, total ->
                    completed = processed
                    postProgress(processed, total, force = processed == total)
                }
            )
        } catch (_: CancellationException) {
            ImageRecipeChanges.notifyChanged()
            return
        }
        ImageRecipeChanges.notifyChanged()
        postResultNotification(result.done, result.skipped, result.failed.map { failure ->
            "${failure.target.name}: ${failure.message}"
        })
    }

    private fun applyToTarget(
        target: RecipeBatchTarget,
        store: EditRecipeStore,
        onExportProgress: (Float) -> Unit
    ): Boolean {
        val file = target.file ?: return false
        if (!file.isFile) return false
        if (!file.canRead()) throw IOException(getString(R.string.image_recipe_read_error))
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outMimeType !in SUPPORTED_IMAGE_MIME_TYPES) {
            return false
        }
        // The picture's own crop, rotation, heal and the steps the paste does not carry stay.
        val own = try {
            store.load(file.toPath())?.recipe
        } catch (e: Exception) {
            // Never replace a recipe this version cannot read (a newer app's, or damaged).
            throw IOException(getString(R.string.image_recipe_saved_unreadable), e)
        } ?: EditRecipe(emptyList())
        val merged = recipe.pasteOnto(own, includeCropAndRotation, ImageSize(bounds.outWidth, bounds.outHeight))
        store.save(file.toPath(), merged)
        if (exportCopies) {
            val bitmap = requireNotNull(BitmapFactory.decodeFile(file.path)) {
                getString(R.string.image_recipe_decode_error)
            }
            val format = if (bounds.outMimeType == "image/png") ImageExportFormat.PNG else ImageExportFormat.JPEG
            val extension = if (format == ImageExportFormat.PNG) "png" else "jpg"
            val output = me.zhanghai.android.files.editor.image.freeExportFile(file.parentFile!!, file.nameWithoutExtension, extension)
            try {
                BitmapRecipeRenderer.export(
                    bitmap, merged, file, output, format,
                    shouldCancel = { Thread.currentThread().isInterrupted },
                    onProgress = onExportProgress,
                    // A pasted look must reach the exported copy too.
                    lutResolver = LutStore(File(service.noBackupFilesDir, "image-edit-luts"))
                )
            } catch (e: Throwable) {
                output.delete() // no half-written copy
                throw e
            } finally {
                bitmap.recycle()
            }
            // Other galleries learn of the copy now, not at the next system scan.
            me.zhanghai.android.files.provider.linux.media.MediaScanner.scanPaths(listOf(output.path))
        }
        return true
    }

    @SuppressLint("MissingPermission")
    private fun postResultNotification(done: Int, skipped: Int, failures: List<String>) {
        val title = getString(R.string.image_recipe_batch_result_title)
        val summary = getString(R.string.image_recipe_batch_result_summary, done, skipped, failures.size)
        val details = if (failures.isEmpty()) summary else "$summary\n\n${failures.joinToString("\n")}"
        val notification = fileJobNotificationTemplate.createBuilder(service)
            .setOngoing(false)
            .setAutoCancel(true)
            .setContentTitle(title)
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(details))
            .setProgress(0, 0, false)
            .build()
        NotificationManagerCompat.from(service).notify(NotificationIds.IMAGE_RECIPE_BATCH_RESULT, notification)
        service.mainExecutorCompat.execute { service.showToast(summary) }
    }

    companion object {
        private const val NOTIFICATION_INTERVAL_MILLIS = 500L
        private const val PROGRESS_MAX = 1000
        private val SUPPORTED_IMAGE_MIME_TYPES = setOf("image/jpeg", "image/png", "image/webp")
    }
}

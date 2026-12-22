/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.app.Notification
import android.app.NotificationManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.CRC32
import me.zhanghai.android.files.R
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ContrastOperation
import me.zhanghai.android.files.editor.image.ExposureOperation
import me.zhanghai.android.files.editor.image.FlipOperation
import me.zhanghai.android.files.editor.image.ImageExportFormat
import me.zhanghai.android.files.editor.image.ImageExportOptions
import me.zhanghai.android.files.editor.image.ImageExportSize
import me.zhanghai.android.files.editor.image.RotateOperation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

/** The batch paste writes recipes beside supported pictures only, keeps crop/rotation out unless asked, never stops early. */
// Real decoding, so BitmapFactory reports the PNG's size and type as on a device.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditRecipeBatchJobTest : FileJobTestBase() {
    private fun png(name: String): File = File(folder.root, name).apply {
        // A 1×1 PNG: enough for BitmapFactory to report bounds and the image/png type.
        writeBytes(Base64.decode(ONE_PIXEL_PNG, Base64.DEFAULT))
    }

    private val recipe = EditRecipe(listOf(RotateOperation(quarterTurns = 1), ExposureOperation(1f)))

    private fun store() = EditRecipeStore(File(folder.root, "private").toPath())

    @Test
    fun pastesOntoPicturesAndSkipsTheRest() {
        val picture = png("a.png")
        val text = file("notes.txt", "not a picture")
        val targets = listOf(
            RecipeBatchTarget("a.png", picture),
            RecipeBatchTarget("notes.txt", text),
            RecipeBatchTarget("gone.png", File(folder.root, "gone.png")),
            RecipeBatchTarget("remote.png", null)
        )

        EditRecipeBatchJob(targets, recipe, includeCropAndRotation = false, exportCopies = false).runJobOk()

        val saved = store().load(picture.toPath())!!.recipe
        assertEquals(listOf(ExposureOperation(1f)), saved.operations)
        assertFalse(File(folder.root, "notes.txt.ordo-edit.json").exists())
        assertEquals("not a picture", text.readText())
    }

    @Test
    fun keepsCropAndRotationWhenAsked() {
        val picture = png("b.png")

        EditRecipeBatchJob(listOf(RecipeBatchTarget("b.png", picture)), recipe, true, false).runJobOk()

        assertEquals(recipe.operations, store().load(picture.toPath())!!.recipe.operations)
    }

    @Test
    fun pasteKeepsThePicturesOwnGeometryAndSteps() {
        val picture = png("own.png")
        store().save(picture.toPath(), EditRecipe(listOf(FlipOperation(horizontal = true), ContrastOperation(1.2f))))

        EditRecipeBatchJob(listOf(RecipeBatchTarget("own.png", picture)), recipe, false, false).runJobOk()

        assertEquals(
            listOf(FlipOperation(horizontal = true), ContrastOperation(1.2f), ExposureOperation(1f)),
            store().load(picture.toPath())!!.recipe.operations
        )
    }

    @Test
    fun anUnreadableSavedEditIsNeverReplaced() {
        val picture = png("newer.png")
        // A recipe from a newer Ordo: one version past what this build reads (version 2 is readable since #356).
        val newer = "{\"version\":${EditRecipe.CURRENT_VERSION + 1},\"operations\":[]}"
        val sidecar = File(folder.root, "newer.png.ordo-edit.json").apply { writeText(newer) }

        EditRecipeBatchJob(listOf(RecipeBatchTarget("newer.png", picture)), recipe, false, false).runJobOk()

        assertEquals(newer, sidecar.readText())
    }

    @Test
    fun exportsCopiesBesideTheOriginals() {
        val picture = png("c.png")
        val original = picture.readBytes()

        EditRecipeBatchJob(listOf(RecipeBatchTarget("c.png", picture)), recipe, false, true).runJobOk()

        assertTrue(File(folder.root, "c-bearbeitet.png").isFile)
        assertTrue(original.contentEquals(picture.readBytes()))
    }

    @Test
    fun batchUsesTheSelectedExportFormat() {
        val picture = png("webp.png")

        EditRecipeBatchJob(
            listOf(RecipeBatchTarget("webp.png", picture)), recipe, false, true,
            ImageExportOptions(ImageExportFormat.WEBP, ImageExportSize.ORIGINAL, true)
        ).runJobOk()

        assertTrue(File(folder.root, "webp-bearbeitet.webp").isFile)
        assertFalse(File(folder.root, "webp-bearbeitet.png").exists())
    }

    @Test
    fun aReadOnlyFolderExportsItsCopyToPictures() {
        val directory = File(folder.root, "readonly").apply { mkdirs() }
        val picture = png("d.png").let { it.copyTo(File(directory, "d.png")).also { _ -> it.delete() } }
        directory.setWritable(false)
        try {
            EditRecipeBatchJob(listOf(RecipeBatchTarget("d.png", picture)), recipe, false, true).runJobOk()
        } finally {
            directory.setWritable(true)
        }

        val pictures = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES)
        assertTrue(File(pictures, "d-bearbeitet.png").isFile)
        assertEquals(listOf("d.png"), directory.list()!!.toList())
    }

    @Test
    fun aSmallerExportDecodesOnlyWhatItNeeds() {
        val picture = File(folder.root, "big.png").apply {
            outputStream().use { Bitmap.createBitmap(2400, 1600, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
        }

        EditRecipeBatchJob(
            listOf(RecipeBatchTarget("big.png", picture)), EditRecipe(listOf(ExposureOperation(1f))), false, true,
            ImageExportOptions(ImageExportFormat.PNG, ImageExportSize.EDGE_1080, true)
        ).runJobOk()

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(File(folder.root, "big-bearbeitet.png").path, bounds)
        assertEquals(1080 to 720, bounds.outWidth to bounds.outHeight)
    }

    @Test
    fun aFullSizeExportOfAHugePictureIsRefusedWithoutAFile() {
        // The 1×1 PNG claiming 12000 × 9000 (108 MP): only its size is read before the refusal.
        val picture = png("huge.png").apply {
            val bytes = readBytes()
            ByteBuffer.wrap(bytes).putInt(16, 12000).putInt(20, 9000)
                .putInt(29, CRC32().apply { update(bytes, 12, 17) }.value.toInt())
            writeBytes(bytes)
        }

        EditRecipeBatchJob(
            listOf(RecipeBatchTarget("huge.png", picture)), recipe, false, true,
            ImageExportOptions(ImageExportFormat.PNG, ImageExportSize.ORIGINAL, true)
        ).runJobOk()

        assertEquals(emptyList<String>(), folder.root.list()!!.filter { it.startsWith("huge-") })
        val result = shadowOf(controller.get().getSystemService(NotificationManager::class.java)).allNotifications
            .single { it.extras.getCharSequence(Notification.EXTRA_TITLE) == string(R.string.image_recipe_batch_result_title) }
        val details = result.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString()
        assertTrue(details, details.contains(string(R.string.image_export_too_large)))
    }

    private companion object {
        const val ONE_PIXEL_PNG =
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
    }
}

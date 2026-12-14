/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Full-size renders bake leading turns and flips into the bitmap; the pixels must stay those of the per-pixel path. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BitmapRecipeRendererTest {
    @get:Rule val folder = TemporaryFolder()

    private fun bitmap(width: Int, height: Int): Bitmap {
        val colors = IntArray(width * height) { index ->
            (0xff shl 24) or ((index * 37 % 256) shl 16) or ((index * 91 % 256) shl 8) or (255 - index * 13 % 256)
        }
        return Bitmap.createBitmap(colors, width, height, Bitmap.Config.ARGB_8888)
            .copy(Bitmap.Config.ARGB_8888, true)
    }

    private fun pixels(bitmap: Bitmap): IntArray =
        IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }

    /** The same recipe through the pure renderer, which turns every pixel on the fly as before the change. */
    private fun reference(bitmap: Bitmap, recipe: EditRecipe): IntArray {
        val source = pixels(bitmap)
        val linear = FloatArray(source.size * 4)
        source.forEachIndexed { index, color ->
            linear[index * 4] = srgbByteToLinear((color ushr 16) and 0xff)
            linear[index * 4 + 1] = srgbByteToLinear((color ushr 8) and 0xff)
            linear[index * 4 + 2] = srgbByteToLinear(color and 0xff)
            linear[index * 4 + 3] = ((color ushr 24) and 0xff) / 255f
        }
        val output = RecipeRenderer.render(PixelBuffer(bitmap.width, bitmap.height, linear), recipe)
        return IntArray(output.width * output.height) { index ->
            val offset = index * 4
            ((output.pixels[offset + 3].coerceIn(0f, 1f) * 255f + .5f).toInt() shl 24) or
                (linearToSrgbByte(output.pixels[offset]) shl 16) or
                (linearToSrgbByte(output.pixels[offset + 1]) shl 8) or linearToSrgbByte(output.pixels[offset + 2])
        }
    }

    @Test fun quarterTurnIsClockwiseAndExact() {
        val source = bitmap(3, 2)
        val input = pixels(source)
        val rendered = BitmapRecipeRenderer.render(source, EditRecipe(listOf(RotateOperation(quarterTurns = 1))))
        assertEquals(2, rendered.width)
        assertEquals(3, rendered.height)
        // Clockwise: output (x, y) shows source (y, height - 1 - x).
        val expected = IntArray(6) { index -> val x = index % 2; val y = index / 2; input[(1 - x) * 3 + y] }
        assertArrayEquals(expected, pixels(rendered))
        assertFalse(source.isRecycled)
    }

    @Test fun bakedGeometryMatchesThePerPixelPath() {
        val source = bitmap(9, 6)
        listOf(
            listOf(FlipOperation(horizontal = true), RotateOperation(quarterTurns = 3)),
            listOf(RotateOperation(quarterTurns = 1, angleDegrees = 7f), CropOperation(.1f, .2f, .8f, .9f)),
            listOf(FlipOperation(vertical = true), RotateOperation(2), ExposureOperation(.3f), RotateOperation(1))
        ).forEach { operations ->
            val recipe = EditRecipe(operations)
            assertArrayEquals(operations.toString(), reference(source, recipe),
                pixels(BitmapRecipeRenderer.render(source, recipe)))
        }
        assertFalse(source.isRecycled)
    }

    @Test fun exportBakesExifOrientationLikeThePerPixelPath() {
        val source = bitmap(5, 3)
        listOf(
            ExifInterface.ORIENTATION_ROTATE_90 to listOf(RotateOperation(quarterTurns = 1)),
            // ExifInterface reports TRANSPOSE as flipped and turned by 270 degrees.
            ExifInterface.ORIENTATION_TRANSPOSE to listOf(FlipOperation(horizontal = true), RotateOperation(3))
        ).forEach { (orientation, operations) ->
            val sourceFile = File(folder.root, "source-$orientation.jpg")
            sourceFile.outputStream().use { source.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            ExifInterface(sourceFile).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
                saveAttributes()
            }
            val outputFile = File(folder.root, "output-$orientation.png")
            val recipe = EditRecipe(listOf(ExposureOperation(.2f)))
            BitmapRecipeRenderer.export(source, recipe, sourceFile, outputFile, ImageExportFormat.PNG)
            val exported = BitmapFactory.decodeFile(outputFile.path)
            assertEquals(3, exported.width)
            assertEquals(5, exported.height)
            assertArrayEquals(reference(source, EditRecipe(operations + recipe.operations)), pixels(exported))
        }
        assertFalse(source.isRecycled)
    }
}

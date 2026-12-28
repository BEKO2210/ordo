/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import coil.Coil
import coil.ImageLoader
import coil.decode.DecodeResult
import coil.decode.Decoder
import coil.fetch.SourceResult
import coil.request.Options
import java.io.File
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.ExposureOperation
import me.zhanghai.android.files.editor.image.ImageExportFormat
import me.zhanghai.android.files.editor.image.ImageExportOptions
import me.zhanghai.android.files.editor.image.ImageExportSize
import me.zhanghai.android.files.file.AppPrivateStorage
import me.zhanghai.android.files.file.isAppPrivateFile
import me.zhanghai.android.files.testing.idleMainUntil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Share in the viewer: which pictures ask for the version, and the cache file the edited one is written to. */
@RunWith(RobolectricTestRunner::class)
class EditedShareTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun aSavedEditAsksAndNoneSharesTheOriginalDirectly() {
        assertTrue(shareAsksForVersion(EditRecipe(listOf(ExposureOperation(1f)))))
        assertFalse(shareAsksForVersion(EditRecipe(emptyList())))
        assertFalse(shareAsksForVersion(null))
    }

    @Test
    fun aCancelledShareDropsTheFileAndDoesNotBecomeReady() {
        val file = folder.newFile("done.jpg").apply { writeText("x") }
        assertEquals(null, readyShareState(file, active = false))
        assertFalse(file.exists())
        val kept = folder.newFile("kept.jpg").apply { writeText("y") }
        assertEquals(EditedShareViewModel.State.Ready(kept), readyShareState(kept, active = true))
        assertTrue(kept.exists())
    }

    @Test
    fun theCacheFileKeepsTheExportNameAndEmptiesTheFolderFirst() {
        val directory = File(folder.root, AppPrivateStorage.SHARED_EDITS_DIRECTORY)
        val first = sharedEditFile(directory, "a", "jpg").apply { writeText("old") }
        File(directory, "sub").mkdirs()
        val second = sharedEditFile(directory, "b", "png")
        assertEquals("b-bearbeitet.png", second.name)
        assertEquals(directory, second.parentFile!!.parentFile)
        assertFalse(first.exists())
        // Only the new share's own folder is left, and it is still empty.
        assertEquals(listOf(second.parentFile!!.name), directory.list()!!.toList())
        assertEquals(0, second.parentFile!!.list()!!.size)
    }

    @Test
    fun theSameNameGetsANewFolderSoAnEarlierGrantCannotReadIt() {
        val directory = File(folder.root, "shared-edits")
        val first = sharedEditFile(directory, "a", "jpg").apply { writeText("old") }
        val again = sharedEditFile(directory, "a", "jpg")
        assertEquals("a-bearbeitet.jpg", again.name)
        assertFalse(again.exists())
        assertFalse(first.exists())
        assertTrue(first.parentFile != again.parentFile)
    }

    @Test
    fun theProviderHandsOutTheSharedEditsFolderAndNothingElseOfTheCache() {
        val context = RuntimeEnvironment.getApplication()
        val cache = File(context.applicationInfo.dataDir, "cache")
        val shared = File(cache, "${AppPrivateStorage.SHARED_EDITS_DIRECTORY}/a-bearbeitet.jpg").path
        assertFalse(context.isAppPrivateFile(shared, allowShared = true))
        assertTrue(context.isAppPrivateFile(shared, allowShared = false))
        assertTrue(context.isAppPrivateFile(File(cache, "other.jpg").path, allowShared = true))
    }

    @Test
    fun renderingAnOversizedFallbackPictureReportsItAsTooLarge() {
        val application = RuntimeEnvironment.getApplication()
        val source = folder.newFile("huge.jxl").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0x0A, 0x01))
        }
        val decoded = Bitmap.createBitmap(4096, 1, Bitmap.Config.ARGB_8888)
        Coil.setImageLoader(
            ImageLoader.Builder(application).allowHardware(false).components {
                add(object : Decoder.Factory {
                    override fun create(
                        result: SourceResult,
                        options: Options,
                        imageLoader: ImageLoader
                    ): Decoder = object : Decoder {
                        override suspend fun decode(): DecodeResult =
                            DecodeResult(BitmapDrawable(options.context.resources, decoded), true)
                    }
                })
            }.build()
        )
        val viewModel = EditedShareViewModel(application)
        try {
            viewModel.render(
                source, EditRecipe(emptyList()),
                ImageExportOptions(ImageExportFormat.PNG, ImageExportSize.ORIGINAL, true)
            )

            idleMainUntil { viewModel.state.value != null && viewModel.state.value !is EditedShareViewModel.State.Rendering }

            assertEquals(EditedShareViewModel.State.TooLarge, viewModel.state.value)
        } finally {
            viewModel.cancel()
        }
    }
}

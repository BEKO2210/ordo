/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Looper
import coil.Coil
import coil.ImageLoader
import io.mockk.coEvery
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.File
import java8.nio.file.Paths
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.editor.image.CropOperation
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ExposureOperation
import me.zhanghai.android.files.editor.image.ImageExportFormat
import me.zhanghai.android.files.editor.image.ImageExportOptions
import me.zhanghai.android.files.editor.image.LutOperation
import me.zhanghai.android.files.provider.archive.ArchiveFileSystemProvider
import me.zhanghai.android.files.provider.archive.createArchiveRootPath
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.editor.image.exportEditedPicture
import me.zhanghai.android.files.file.AppPrivateStorage
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.file.isAppPrivateFile
import me.zhanghai.android.files.testing.NoJournal
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditedShareTest {
    @get:Rule val folder = TemporaryFolder()
    @get:Rule val noJournal = NoJournal()
    private val app get() = RuntimeEnvironment.getApplication()
    private val cache get() = File(app.cacheDir, AppPrivateStorage.SHARED_EDITS_DIRECTORY)
    private val models = mutableListOf<EditedShareViewModel>()
    private val recipe = EditRecipe(listOf(CropOperation(0f, 0f, .5f, 1f)))

    @Before fun setUp() {
        useRobolectricApplication()
        Coil.setImageLoader(ImageLoader.Builder(app).allowHardware(false).build())
        cache.deleteRecursively()
    }

    @After fun tearDown() {
        models.forEach { model ->
            model.cancel()
            val job = EditedShareViewModel::class.java.getDeclaredField("job").apply { isAccessible = true }.get(model) as Job?
            idleMainUntil { job == null || job.isCompleted }
        }
        unmockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
    }

    private fun model() = EditedShareViewModel(app).also { models += it }

    private fun picture(name: String, edited: Boolean = true): EditedShareViewModel.Item {
        val file = File(folder.root, name).apply { parentFile!!.mkdirs() }
        val bitmap = Bitmap.createBitmap(20, 10, Bitmap.Config.ARGB_8888)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        if (edited) EditRecipeStore(File(app.noBackupFilesDir, "image-edit-recipes").toPath()).save(file.toPath(), recipe)
        return EditedShareViewModel.Item(Paths.get(file.path), MimeType("image/png"))
    }

    private fun awaitState(model: EditedShareViewModel, predicate: (EditedShareViewModel.State?) -> Boolean) {
        idleMainUntil { predicate(model.state.value) || model.state.value == EditedShareViewModel.State.Failed }
        assertTrue("Unexpected state: ${model.state.value}", predicate(model.state.value))
    }

    private fun render(model: EditedShareViewModel) {
        awaitState(model) { it == EditedShareViewModel.State.Choice }
        assertTrue(model.edited)
        model.chooseVersion()
        awaitState(model) { it == EditedShareViewModel.State.Options }
        model.render(ImageExportOptions(ImageExportFormat.PNG))
    }

    private fun ready(model: EditedShareViewModel): EditedShareViewModel.State.Ready {
        awaitState(model) { it is EditedShareViewModel.State.Ready }
        return model.state.value as EditedShareViewModel.State.Ready
    }

    private fun uris(ready: EditedShareViewModel.State.Ready): List<Uri> = ready.intent!!.clipData!!.let { clip ->
        (0 until clip.itemCount).map { clip.getItemAt(it).uri }
    }

    @Test fun aSavedEditAsksAndNoneSharesTheOriginalDirectly() {
        assertTrue(shareAsksForVersion(EditRecipe(listOf(ExposureOperation(1f)))))
        assertFalse(shareAsksForVersion(EditRecipe(emptyList())))
        assertFalse(shareAsksForVersion(null))
        val model = model()
        val plain = picture("plain.png", false)
        model.share(listOf(plain))
        assertEquals(listOf(plain.path.fileProviderUri), uris(ready(model)))
        model.consume()
        File(plain.path.toString() + EditRecipeStore.SUFFIX).writeText(EditRecipe(emptyList()).toJson())
        model.share(listOf(plain))
        assertEquals(listOf(plain.path.fileProviderUri), uris(ready(model)))
        model.consume()
        val edited = picture("edited.png")
        model.share(listOf(edited))
        awaitState(model) { it == EditedShareViewModel.State.Choice }
        model.edited = false
        model.chooseVersion()
        assertEquals(listOf(edited.path.fileProviderUri), uris(ready(model)))
        model.consume()
    }

    @Test fun startupCleansOldSharesWithoutBreakingARecentGrant() {
        cache.mkdirs()
        val old = File(cache, "old").apply { mkdir(); File(this, "private.jpg").writeText("pixels") }
        val fresh = File(cache, "current").apply { mkdir() }
        assertTrue(old.setLastModified(1))
        EditedShareViewModel.cleanUp(app.cacheDir)
        assertFalse(old.exists())
        assertTrue(fresh.exists())
    }

    @Test fun removingOneSourceKeepsTheOtherSharedCopyWithTheSameName() {
        val first = picture("first/same.png")
        val second = picture("second/same.png")
        val model = model()
        model.share(listOf(first, second))
        render(model)
        val copies = ready(model).items.map { it.path.toFile() }
        model.consume()
        EditedShareViewModel.forget(app.cacheDir, first.path.toFile())
        assertFalse(copies[0].exists())
        assertTrue(copies[1].isFile)
    }

    @Test fun mixedSelectionKeepsOrderAndSameNamesHaveSeparateRenderedFiles() {
        val first = picture("first/same.png")
        val plain = picture("plain.png", false)
        val second = picture("second/same.png")
        val text = EditedShareViewModel.Item(Paths.get(folder.newFile("notes.txt").path), MimeType.TEXT_PLAIN)
        val model = model()
        model.share(listOf(first, text, plain, second))
        render(model)
        val result = ready(model)
        val files = result.items.map { it.path.toFile() }
        assertEquals(text, result.items[1])
        assertEquals(plain, result.items[2])
        for (index in listOf(0, 3)) {
            assertEquals("same-bearbeitet.png", files[index].name)
            val bitmap = BitmapFactory.decodeFile(files[index].path)
            assertEquals(10, bitmap.width)
            assertEquals(10, bitmap.height)
            bitmap.recycle()
        }
        assertNotEquals(files[0], files[3])
        assertEquals(result.items.map { it.path.fileProviderUri }, uris(result))
        assertFalse(uris(result).contains(first.path.fileProviderUri))
        assertFalse(uris(result).contains(second.path.fileProviderUri))
        assertEquals(setOf(files[0], files[3]), cache.walkTopDown().filter { it.isFile }.toSet())
        model.consume()
    }

    @Test fun theCacheFileKeepsTheExportNameAndEmptiesTheFolderFirst() {
        val first = model()
        first.share(listOf(picture("a.png")))
        render(first)
        val old = ready(first).items.single().path.toFile()
        first.consume()
        File(cache, "sub").mkdirs()
        val second = model()
        second.share(listOf(picture("b.png")))
        render(second)
        val newer = ready(second).items.single().path.toFile()
        assertEquals("b-bearbeitet.png", newer.name)
        assertFalse(old.exists())
        assertEquals(listOf(newer), cache.walkTopDown().filter { it.isFile }.toList())
        assertEquals(1, cache.listFiles()!!.size)
        second.consume()
    }

    @Test fun theSameNameGetsANewFolderSoAnEarlierGrantCannotReadIt() {
        val model = model()
        val item = picture("a.png")
        model.share(listOf(item))
        render(model)
        val first = ready(model).items.single().path.toFile()
        model.consume()
        model.share(listOf(item))
        render(model)
        val again = ready(model).items.single().path.toFile()
        assertEquals("a-bearbeitet.png", again.name)
        assertNotEquals(first.parentFile, again.parentFile)
        assertFalse(first.exists())
        assertTrue(again.isFile)
        model.consume()
    }

    @Test fun unreadableRecipesNeverReachReady() {
        for (content in listOf("broken", "{\"version\":99,\"operations\":[]}",
            "{\"version\":1,\"operations\":[{\"type\":\"unknown-crop\"}]}")) {
            val image = picture("unreadable.png")
            File(image.path.toString() + EditRecipeStore.SUFFIX).writeText(content)
            val model = model()
            model.share(listOf(picture("plain.png", false), image))
            awaitState(model) { it == EditedShareViewModel.State.Failed }
            assertFalse(cache.walkTopDown().any { it.isFile })
        }
    }

    @Test fun failedSecondRenderSharesNothingAndDeletesTheFirstRender() {
        val first = picture("first.png")
        val broken = picture("broken.png")
        broken.path.toFile().writeText("not a picture")
        val model = model()
        model.share(listOf(first, broken))
        render(model)
        awaitState(model) { it == EditedShareViewModel.State.Failed }
        assertFalse(cache.walkTopDown().any { it.isFile })
        assertTrue(first.path.toFile().isFile)
        assertEquals("not a picture", broken.path.toFile().readText())
    }

    @Test fun aCancelledShareDropsTheFileAndDoesNotBecomeReady() {
        val entered = CompletableDeferred<File>()
        val release = CompletableDeferred<Unit>()
        mockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
        coEvery { exportEditedPicture(any(), any(), any(), any(), any(), any(), any(), any()) } coAnswers {
            assertNotEquals(Looper.getMainLooper(), Looper.myLooper())
            val output = arg<(String) -> Sequence<File>>(5)("png").first().apply { writeText("finished") }
            entered.complete(output)
            withContext(NonCancellable) { release.await() }
            output
        }
        val model = model()
        model.share(listOf(picture("cancel.png")))
        render(model)
        try {
            idleMainUntil { entered.isCompleted }
            model.cancel()
            assertNull(model.state.value)
        } finally {
            release.complete(Unit)
        }
        idleMainUntil { cache.listFiles().isNullOrEmpty() }
        assertNull(model.state.value)
    }

    @Test fun aSecondShareCannotBeOverwrittenOrErasedByTheCancelledFirstRender() {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        mockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
        coEvery { exportEditedPicture(any(), any(), any(), any(), any(), any(), any(), any()) } coAnswers {
            val source = arg<File>(1)
            val output = arg<(String) -> Sequence<File>>(5)("png").first().apply { writeText(source.name) }
            if (source.name == "old.png") {
                entered.complete(Unit)
                withContext(NonCancellable) { release.await() }
            }
            output
        }
        val first = model()
        first.share(listOf(picture("old.png")))
        render(first)
        val second = model()
        try {
            idleMainUntil { entered.isCompleted }
            second.share(listOf(picture("new.png")))
            render(second)
            assertNull(first.state.value)
        } finally {
            release.complete(Unit)
        }
        val result = ready(second).items.single().path.toFile()
        assertEquals("new.png", result.readText())
        assertEquals(listOf(result), cache.walkTopDown().filter { it.isFile }.toList())
        assertNull(first.state.value)
        second.consume()
    }

    @Test fun anArchiveInTheSelectionDoesNotBypassTheLocalPicturesChoice() {
        runCatching { FileSystemProvider.installProvider(ArchiveFileSystemProvider) }
        val archive = Paths.get(folder.newFile("photos.zip").path).createArchiveRootPath().resolve("photo.png")
        val entry = EditedShareViewModel.Item(archive, MimeType("image/png"))
        val image = picture("local.png")
        val model = model()
        model.share(listOf(entry, image))
        render(model)
        val result = ready(model)
        assertNull(result.intent)
        assertEquals(entry, result.items[0])
        assertNotEquals(image.path, result.items[1].path)
        assertTrue(result.items[1].path.toFile().isFile)
        model.consume()
    }

    @Test fun missingLooksFailInsteadOfSharingAnIncompleteEdit() {
        val image = picture("missing-look.png")
        File(image.path.toString() + EditRecipeStore.SUFFIX).writeText(
            EditRecipe(listOf(LutOperation("0".repeat(64), 1f))).toJson()
        )
        val model = model()
        model.share(listOf(image))
        render(model)
        awaitState(model) { it == EditedShareViewModel.State.Failed }
        assertFalse(cache.walkTopDown().any { it.isFile })
    }

    @Test fun privatePicturesAreNotRenderedOrInspectedForRecipes() {
        val file = File(app.filesDir, "private.png").apply { writeText("private") }
        File(file.path + EditRecipeStore.SUFFIX).writeText("unreadable private recipe")
        val item = EditedShareViewModel.Item(Paths.get(file.path), MimeType("image/png"))
        val model = model()
        model.share(listOf(item))
        assertEquals(listOf(item), ready(model).items)
        model.consume()
    }

    @Test fun cancellingAReadyShareAlsoRemovesItsFiles() {
        val model = model()
        model.share(listOf(picture("ready.png")))
        render(model)
        val result = ready(model).items.single().path.toFile()
        model.cancel()
        idleMainUntil { !result.exists() }
        assertNull(model.state.value)
    }

    @Test fun aNewModelNeverResumesAnOldShare() {
        val old = model()
        old.share(listOf(picture("pending.png")))
        render(old)
        ready(old)
        assertNull(model().state.value)
        old.cancel()
    }

    @Test fun theProviderHandsOutTheSharedEditsFolderAndNothingElseOfTheCache() {
        val shared = File(cache, "a-bearbeitet.jpg").path
        assertFalse(app.isAppPrivateFile(shared, allowShared = true))
        assertTrue(app.isAppPrivateFile(shared, allowShared = false))
        assertTrue(app.isAppPrivateFile(File(app.cacheDir, "other.jpg").path, allowShared = true))
    }
}

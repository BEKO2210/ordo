/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.graphics.Bitmap
import android.os.Looper
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import io.mockk.every
import io.mockk.spyk
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java8.nio.file.Paths
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ImageSaveRegressionTest {
    @get:Rule val folder = TemporaryFolder()

    @Before fun setUp() {
        useRobolectricApplication()
        org.robolectric.shadows.ShadowToast.reset()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
    }

    @Test fun overlappingSaveRequestsWriteEachRevisionOnceAndFinishWithTheLatest() {
        val file = picture()
        val scheduler = TestCoroutineScheduler()
        val model = ImageEditorViewModel(RuntimeEnvironment.getApplication(), StandardTestDispatcher(scheduler))
        val owner = ViewModelStore().apply { put("editor", model) }
        try {
            model.initialize(file, 64)
            await { !model.uiState.value.loading }
            val store = store(model)
            val writes = mutableListOf<EditRecipe>()
            every { store.save(any(), any(), any()) } answers {
                writes += secondArg<EditRecipe>()
                callOriginal()
            }
            val first = ExposureOperation(.5f)
            val last = ExposureOperation(1f)
            model.set(first)
            model.save()
            shadowOf(Looper.getMainLooper()).idle()
            model.set(last)
            model.save()
            await {
                scheduler.runCurrent()
                model.uiState.value.saveResult != null
            }
            scheduler.runCurrent()
            assertEquals(listOf(EditRecipe(listOf(first)), EditRecipe(listOf(last))), writes)
            assertEquals(listOf(last), store.load(file.toPath())!!.recipe.operations)
            assertFalse(model.uiState.value.dirty)
        } finally { owner.clear() }
    }

    @Test fun saveResultReachesTheRotatedEditorAndMarksTheWrittenRevisionSaved() {
        val file = picture()
        val intent = ImageEditorActivity.createIntent(RuntimeEnvironment.getApplication(), Paths.get(file.path))
        val controller = Robolectric.buildActivity(ImageEditorActivity::class.java, intent).setup()
        val fragment = controller.get().supportFragmentManager.fragments.single()
        val model = ViewModelProvider(fragment)[ImageEditorViewModel::class.java]
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        try {
            await { !model.uiState.value.loading }
            val store = store(model)
            every { store.save(any(), any(), any()) } answers {
                entered.countDown()
                check(release.await(10, TimeUnit.SECONDS))
                callOriginal()
            }
            model.set(ExposureOperation(.5f))
            controller.get().findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.action_save, 0)
            assertTrue(entered.await(10, TimeUnit.SECONDS))
            controller.recreate()
            release.countDown()
            await { controller.get().isFinishing }
            assertEquals(android.app.Activity.RESULT_OK, shadowOf(controller.get()).resultCode)
            assertFalse(model.uiState.value.dirty)
            assertNull(model.draftJson())
        } finally {
            release.countDown()
            controller.pause().stop().destroy()
        }
    }

    @Test fun failedSaveIsDeliveredAfterRotationAndKeepsTheDraft() {
        val file = picture()
        val controller = Robolectric.buildActivity(ImageEditorActivity::class.java,
            ImageEditorActivity.createIntent(RuntimeEnvironment.getApplication(), Paths.get(file.path))).setup()
        val model = ViewModelProvider(controller.get().supportFragmentManager.fragments.single())[ImageEditorViewModel::class.java]
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        try {
            await { !model.uiState.value.loading }
            val store = store(model)
            every { store.save(any(), any(), any()) } answers {
                entered.countDown()
                check(release.await(10, TimeUnit.SECONDS))
                throw java.io.IOException("full")
            }
            model.set(ExposureOperation(.5f))
            model.save()
            assertTrue(entered.await(10, TimeUnit.SECONDS))
            controller.recreate()
            release.countDown()
            await { org.robolectric.shadows.ShadowToast.getTextOfLatestToast() == controller.get().getString(R.string.image_editor_error) }
            assertFalse(controller.get().isFinishing)
            assertNotNull(model.draftJson())
        } finally {
            release.countDown()
            controller.pause().stop().destroy()
        }
    }

    private fun store(model: ImageEditorViewModel): EditRecipeStore {
        val field = ImageEditorViewModel::class.java.getDeclaredField("store").apply { isAccessible = true }
        return spyk(field.get(model) as EditRecipeStore).also { field.set(model, it) }
    }

    private fun picture(): File = folder.newFile("photo.png").also { file ->
        file.outputStream().use {
            Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
        while (!condition()) {
            check(System.nanoTime() < deadline) { "State did not arrive" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }
}

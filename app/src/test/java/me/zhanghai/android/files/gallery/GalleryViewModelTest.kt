/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.app.Application
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import io.mockk.every
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import me.zhanghai.android.files.filejob.PendingDeletes
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class GalleryViewModelTest {
    private val store = ViewModelStore()
    private val jobs = mutableListOf<Any>()
    private val first = GalleryImage("content://media/external/images/media/1", "a.jpg", "image/jpeg", 2000, 0,
        filePath = "/storage/emulated/0/Pictures/a.jpg")
    private val second = first.copy(uri = "content://media/external/images/media/2", name = "b.jpg",
        dateTakenMillis = 1000, filePath = "/storage/emulated/0/Pictures/b.jpg")
    @Volatile private var library = listOf(first, second)
    private lateinit var model: GalleryViewModel

    @Before
    fun setUp() {
        useRobolectricApplication()
        mockkConstructor(GalleryRepository::class)
        every { anyConstructed<GalleryRepository>().load() } answers { library }
        model = GalleryViewModel(RuntimeEnvironment.getApplication())
        store.put("gallery", model)
        idleMainUntil { model.state.value?.isLoading == false }
    }

    @After
    fun tearDown() {
        store.clear()
        jobs.forEach(PendingDeletes::finish)
        shadowOf(Looper.getMainLooper()).idle()
        unmockkConstructor(GalleryRepository::class)
    }

    @Test
    fun confirmedDeleteImmediatelyUpdatesGridAndAlbumThenRestoreReloadsWithoutMediaNotification() {
        val job = startDelete()
        assertEquals(listOf(second), model.state.value!!.images)
        assertEquals(second, model.state.value!!.albums.single().cover)
        library = listOf(second)
        PendingDeletes.finish(job)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(model.state.value!!.images.contains(first))
        // A restore is a different file job, not a pending delete, and need not notify MediaStore.
        library = listOf(first, second)
        PendingDeletes.finish(Any())
        idleMainUntil { model.state.value!!.images == library }
        assertEquals(first, model.state.value!!.albums.single().cover)
    }

    @Test
    fun failedOrCancelledDeleteReturnsTheImagesOnReload() {
        val job = startDelete()
        assertEquals(listOf(second), model.state.value!!.images)
        PendingDeletes.finish(job)
        idleMainUntil { model.state.value!!.images == library }
        assertEquals(listOf(first, second), model.state.value!!.sections.flatMap { it.images })
    }

    @Test
    fun reloadDuringDeleteCannotBringBackPendingImages() {
        startDelete()
        model.reload()
        // Wait for this read by putting a sentinel in the library; the pending picture must still be excluded.
        val third = second.copy(uri = "content://media/external/images/media/3",
            filePath = "/storage/emulated/0/Pictures/c.jpg")
        library = listOf(first, second, third)
        model.reload()
        idleMainUntil { model.state.value!!.images.contains(third) }
        assertEquals(listOf(second, third), model.state.value!!.images)
    }

    private fun startDelete(): Any = Any().also {
        jobs += it
        PendingDeletes.start(it, listOf(first.path))
    }
}

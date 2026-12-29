/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.content.Intent
import android.net.Uri
import java.time.LocalDate
import java.time.ZoneOffset
import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.provider.content.ContentFileSystemProvider
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.*
import org.robolectric.RuntimeEnvironment
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.viewer.image.EditedShareViewModel
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GallerySelectionTest {
    @Before
    fun setUp() {
        useRobolectricApplication()
        runCatching { FileSystemProvider.installProvider(ContentFileSystemProvider) }
    }

    private fun image(id: Int, path: String? = null, mime: String = "image/jpeg", bucket: String = "Camera") =
        GalleryImage("content://media/external/images/media/$id", "$id.jpg", mime, id * 1000L, 0,
            bucketId = bucket, filePath = path)

    @Test
    fun emptySelectionDoesNotLaunchSharing() {
        assertNull(emptyList<GalleryImage>().createGalleryShareIntent())
    }

    @Test
    fun singleLocalImageUsesFileListProviderAndSingleSend() {
        val image = image(1, "/storage/emulated/0/Pictures/a.jpg")
        val chooser = listOf(image).createGalleryShareIntent()!!
        val uri = image.path.fileProviderUri
        val send = assertShare(chooser, Intent.ACTION_SEND, listOf(uri))
        assertEquals("image/jpeg", send.type)
        @Suppress("DEPRECATION")
        assertEquals(uri, send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
    }

    @Test
    fun mixedSelectionSharesEveryImageInOrderIncludingUriOnlyImages() {
        val local = image(1, "/storage/emulated/0/Pictures/a.jpg")
        val uriOnly = image(2, mime = "image/png")
        val uris = listOf(local.path.fileProviderUri, Uri.parse(uriOnly.uri))
        val send = assertShare(listOf(local, uriOnly).createGalleryShareIntent()!!, Intent.ACTION_SEND_MULTIPLE, uris)
        assertEquals("image/*", send.type)
        @Suppress("DEPRECATION")
        assertEquals(uris, send.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM))
    }

    @Test
    fun uriOnlyImageAlsoSupportsSingleSend() {
        val image = image(1)
        assertShare(listOf(image).createGalleryShareIntent()!!, Intent.ACTION_SEND, listOf(Uri.parse(image.uri)))
    }

    @Test
    fun deleteTargetsUseLocalPathsOrTheViewersContentPathWithoutDroppingImages() {
        val images = listOf(image(1, "/storage/emulated/0/Pictures/a.jpg"), image(2))
        val targets = images.map { it.path }
        assertEquals(Paths.get(images[0].filePath!!), targets[0])
        assertEquals(images[1].uri, targets[1].toUri().toString())
    }

    @Test
    fun pendingImagesLeaveTimelineAlbumCountAndCoverTogether() {
        val older = image(1)
        val cover = image(2)
        val otherAlbum = image(3, bucket = "Screenshots")
        val images = listOf(otherAlbum, cover, older)
        val state = GalleryState(images, groupGalleryImages(images, LocalDate.of(1970, 1, 1), ZoneOffset.UTC),
            groupGalleryAlbums(images), isLoading = false)
        assertSame(state, state.withVisibleImages(images))
        val visible = state.withVisibleImages(listOf(older))
        assertEquals(listOf(older), visible.images)
        assertEquals(listOf(older), visible.sections.flatMap { it.images })
        assertEquals(1, visible.albums.size)
        assertEquals(older, visible.albums.single().cover)
        assertEquals(listOf(older), visible.albums.single().images)
        val empty = state.withVisibleImages(emptyList())
        assertTrue(empty.sections.isEmpty())
        assertTrue(empty.albums.isEmpty())
    }

    private fun Collection<GalleryImage>.createGalleryShareIntent(): Intent? {
        val model = EditedShareViewModel(RuntimeEnvironment.getApplication())
        shareGalleryImages(model)
        if (isEmpty()) {
            assertNull(model.state.value)
            return null
        }
        idleMainUntil { model.state.value is EditedShareViewModel.State.Ready || model.state.value == EditedShareViewModel.State.Failed }
        val ready = model.state.value as EditedShareViewModel.State.Ready
        model.consume()
        return ready.intent
    }

    private fun assertShare(chooser: Intent, action: String, uris: List<Uri>): Intent {
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(action, send.action)
        for (intent in listOf(send, chooser)) {
            assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertEquals(uris, (0 until intent.clipData!!.itemCount).map { intent.clipData!!.getItemAt(it).uri })
        }
        return send
    }
}

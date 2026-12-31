/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.video.seek

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.ByteArrayOutputStream
import java.io.IOException
import me.zhanghai.android.files.viewer.image.ImageViewerActivity
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class SnapshotTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun onlyDoubleTapsOnTheSameFrameAreIgnored() {
        val taps = SnapshotRequests()
        assertTrue(taps.start(108, 25))
        assertFalse(taps.start(108, 26))
        assertTrue(taps.start(141, 27))
        assertTrue(taps.finish(141))
        assertFalse(taps.finish(108))
        assertFalse(taps.start(108, 1024))
        assertTrue(taps.start(108, 1025))
        assertFalse(taps.start(108, 3000))
        taps.failed(108)
        assertTrue(taps.start(108, 3001))
    }

    @Test
    fun onlyOldStorageNeedsAWriteGrant() {
        for (api in 24..37) {
            assertEquals(api < 29, SnapshotStore.needsGrant(api, legacy = false))
            assertEquals(api <= 29, SnapshotStore.needsGrant(api, legacy = true))
        }
    }

    @Test
    fun partialLegacyJpegsAreRemovedButOtherFilesSurvive() {
        val dir = temp.newFolder()
        val name = "frame.jpg"
        val first = SnapshotStore.writeFile(dir, name) { it.write(42); true }!!
        assertNull(SnapshotStore.writeFile(dir, name) { false })
        assertThrows(IOException::class.java) {
            SnapshotStore.writeFile(dir, name) { it.write(11); throw IOException() }
        }
        assertEquals(listOf(first), dir.listFiles()?.toList())
        assertArrayEquals(byteArrayOf(42), first.readBytes())
    }

    @Test
    fun failedPublishDeletesOnlyThePendingRow() {
        val resolver = mockk<ContentResolver>()
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = Uri.withAppendedPath(collection, "31")
        every { resolver.insert(collection, any()) } answers {
            val values = secondArg<ContentValues>()
            assertEquals(1, values.getAsInteger(MediaStore.Images.Media.IS_PENDING))
            assertEquals("Pictures/Ordo", values.getAsString(MediaStore.Images.Media.RELATIVE_PATH))
            uri
        }
        every { resolver.openOutputStream(uri) } returns ByteArrayOutputStream()
        every { resolver.update(uri, any(), null, null) } throws SecurityException()
        every { resolver.delete(uri, null, null) } returns 1
        assertThrows(SecurityException::class.java) { SnapshotStore.publish(resolver, "time.jpg") { true } }
        verify(exactly = 1) { resolver.delete(uri, null, null) }
    }

    @Test
    @Suppress("DEPRECATION")
    fun openStaysInOrdoAndShareGrantsReadAccessToThisJpegOnly() {
        val uri = Uri.parse("content://media/external_primary/images/media/17")
        val view = SnapshotControls.viewIntent(RuntimeEnvironment.getApplication(), SavedFrame(uri))
        assertEquals(ImageViewerActivity::class.java.name, view.component?.className)
        assertEquals(uri, view.data)
        val chooser = SnapshotControls.shareIntent(uri)
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("image/jpeg", send.type)
        assertEquals(uri, send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
        assertEquals(uri, send.clipData!!.getItemAt(0).uri)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, send.flags)
    }
}

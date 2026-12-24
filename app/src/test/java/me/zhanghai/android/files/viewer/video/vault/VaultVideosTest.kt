/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.video.vault

import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A Tresor video's player item carries no trace of its file name: the MediaSession shows only "Vault video". */
@RunWith(RobolectricTestRunner::class)
class VaultVideosTest {
    private val id = "1763590000000-ab12cd34"

    @Before
    fun setUp() = useRobolectricApplication()

    @Test
    fun opaqueUri() {
        assertEquals("ordo-vault:///$id", VaultVideos.uri(id))
        assertTrue(VaultVideos.isVault(VaultVideos.uri(id)))
        assertFalse(VaultVideos.isVault("file:///storage/emulated/0/Movies/a.mp4"))
    }

    private class FakeChannel : java.io.Closeable {
        var closed = false
        override fun close() {
            closed = true
        }
    }

    @Test
    fun revokeClosesOpenChannelsAndOnesOpenedDuringIt() {
        val channels = OpenChannels()
        val a = FakeChannel()
        val b = FakeChannel()
        val done = FakeChannel()
        assertTrue(channels.add(a, channels.generation()))
        assertTrue(channels.add(b, channels.generation()))
        assertTrue(channels.add(done, channels.generation()))
        channels.remove(done)
        // An open that read the generation before the revoke but registers after it.
        val late = FakeChannel()
        val lateGeneration = channels.generation()
        channels.revoke()
        assertTrue(a.closed && b.closed)
        assertFalse(done.closed)
        assertEquals(0, channels.count())
        assertFalse(channels.add(late, lateGeneration))
        assertTrue(late.closed)
        // A new grant after the revoke reads again.
        val next = FakeChannel()
        assertTrue(channels.add(next, channels.generation()))
        assertFalse(next.closed)
    }

    @Test
    fun itemHasOnlyIdAndGenericTitle() {
        val item = VaultVideos.item(id, "video/mp4", "Tresor-Video").build()
        assertEquals("ordo-vault:///$id", item.mediaId)
        val m = item.mediaMetadata
        assertEquals("Tresor-Video", m.title.toString())
        assertEquals("Tresor-Video", m.displayTitle.toString())
        // Every other field a session, lock screen, notification listener or AVRCP could read stays empty.
        listOf(
            m.artist, m.albumTitle, m.albumArtist, m.subtitle, m.description, m.writer, m.composer, m.conductor,
            m.genre, m.compilation, m.station, m.artworkData, m.artworkUri, m.extras, m.trackNumber, m.recordingYear
        ).forEach { assertNull(it) }
    }

    @Test
    fun factoryRoutesOrdinaryUrisToTheUpstreamAndClearsItOnClose() {
        class FakeSource : DataSource {
            var closed = false
            var opened: Uri? = null
            val bytes = byteArrayOf(4, 5, 6)
            var position = 0
            override fun addTransferListener(transferListener: TransferListener) = Unit
            override fun open(dataSpec: DataSpec): Long {
                opened = dataSpec.uri
                return bytes.size.toLong()
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (position == bytes.size) return -1
                val count = minOf(length, bytes.size - position)
                bytes.copyInto(buffer, offset, position, position + count)
                position += count
                return count
            }
            override fun getUri(): Uri? = opened
            override fun getResponseHeaders() = mapOf("X-Test" to listOf("yes"))
            override fun close() { closed = true }
        }
        val upstream = FakeSource()
        val routed = VaultVideos.Factory(DataSource.Factory { upstream }).createDataSource()
        assertThrows(IllegalStateException::class.java) { routed.read(ByteArray(1), 0, 1) }
        val uri = Uri.parse("https://example.test/film.mp4")
        assertEquals(3L, routed.open(DataSpec(uri)))
        val buffer = ByteArray(4)
        assertEquals(3, routed.read(buffer, 0, buffer.size))
        assertEquals(listOf<Byte>(4, 5, 6), buffer.take(3))
        assertEquals(uri, routed.uri)
        assertEquals(listOf("yes"), routed.responseHeaders["X-Test"])
        routed.close()
        assertTrue(upstream.closed)
        assertNull(routed.uri)
        assertTrue(routed.responseHeaders.isEmpty())
    }

    @Test
    fun aVaultUriWithoutAGrantIsRejectedBeforeOpeningStorage() {
        VaultVideos.revokeAll()
        val source = VaultVideos.Factory(DataSource.Factory { error("upstream must not be used") }).createDataSource()
        val failure = assertThrows(DataSourceException::class.java) {
            source.open(DataSpec(Uri.parse(VaultVideos.uri("not-granted"))))
        }
        assertEquals(androidx.media3.common.PlaybackException.ERROR_CODE_IO_NO_PERMISSION, failure.reason)
        source.close()
        assertNull(source.uri)
    }
}

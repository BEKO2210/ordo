/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.player.cast

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import java.io.File
import java.io.RandomAccessFile
import java.net.ServerSocket
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.testing.idleMainUntil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast

/** Choosing a cast device: a TV that does not answer leaves the phone playing, and a familiar name on a new device stands out. */
@RunWith(RobolectricTestRunner::class)
class CastManagerTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val context = RuntimeEnvironment.getApplication()
    private val player = ExoPlayer.Builder(context).build()
    private val session = MediaSession.Builder(context, player).setId("cast.test").build()
    private val phases = mutableListOf<CastManager.Phase>()
    private val listener: () -> Unit = { phases += CastManager.phase }

    @Before
    fun setUp() {
        CastManager.attach(context, session)
        CastManager.addListener(listener)
    }

    @After
    fun tearDown() {
        CastManager.removeListener(listener)
        CastManager.detach()
        session.release()
        player.release()
    }

    private fun device(id: String, name: String, port: Int = 8009) = CastDevice(id, name, null, "127.0.0.1", port, true)

    @Test
    fun aDeviceThatDoesNotAnswerLeavesThePhonePlaying() {
        val port = ServerSocket(0).use { it.localPort }
        CastManager.connect(device("id-1", "Living room", port))
        assertEquals(CastManager.Phase.CONNECTING, CastManager.phase)
        assertEquals("Living room", CastManager.device?.name)
        val end = System.currentTimeMillis() + 10_000
        while (CastManager.phase != CastManager.Phase.IDLE) {
            check(System.currentTimeMillis() < end) { "timed out\n${busyWorkers()}" }
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals(listOf(CastManager.Phase.CONNECTING, CastManager.Phase.IDLE), phases)
        assertNull(CastManager.device)
        assertNull(CastManager.confirmation)
        assertTrue(session.player === player)
        assertEquals(context.getString(R.string.cast_error_connect, "Living room"), ShadowToast.getTextOfLatestToast())
        // Nothing to end: back to the phone changes nothing.
        CastManager.disconnect()
        assertEquals(2, phases.size)
    }

    @Test
    fun aKnownNameOnAnotherDeviceIsMarked() {
        context.getSharedPreferences("cast_device_pins", Context.MODE_PRIVATE).edit()
            .putString("Living room", CastDeviceAuth.record("id-1", "pin")).commit()
        assertFalse(CastManager.isUnfamiliar(device("id-1", "Living room")))
        assertTrue(CastManager.isUnfamiliar(device("id-2", "Living room")))
        assertFalse(CastManager.isUnfamiliar(device("id-3", "Kitchen")))
        CastManager.dismissConfirmation()
        assertEquals(listOf(CastManager.Phase.IDLE), phases)
    }

    @Test
    fun aHugeFolderCoverIsNotReadIntoTheCastHeap() {
        val folder = temp.newFolder()
        val song = File(folder, "song.mp3").apply { writeText("song") }
        RandomAccessFile(File(folder, "cover.jpg"), "rw").use { it.setLength(9L * 1024 * 1024) }
        val item = MediaItem.fromUri(Uri.fromFile(song))
        val method = CastManager::class.java.getDeclaredMethod("folderCover", MediaItem::class.java)
            .apply { isAccessible = true }

        assertNull(method.invoke(CastManager, item))
    }

    @Test
    fun castingAContentUriWithUnknownSizeUsesItsFileDescriptorSizeWithoutSpooling() {
        val song = temp.newFile("cast-unknown.mp3").apply { writeBytes(ByteArray(4096) { it.toByte() }) }
        UnknownSizeProvider.song = song
        Robolectric.setupContentProvider(UnknownSizeProvider::class.java, UNKNOWN_AUTHORITY)
        val uri = Uri.parse("content://$UNKNOWN_AUTHORITY/song.mp3")
        val item = MediaItem.fromUri(uri)
        val server = CastFileServer(java.net.InetAddress.getByName("127.0.0.1"), null)
        val castDirectory = File(context.cacheDir, "cast")
        val before = castDirectory.listFiles().orEmpty().filter { it.name.endsWith(".spool") }.toSet()
        try {
            val method = CastManager::class.java.getDeclaredMethod(
                "prepare", MediaItem::class.java, CastFileServer::class.java
            ).apply { isAccessible = true }
            val prepared = method.invoke(CastManager, item, server) as CastPlayer.Prepared
            assertTrue(prepared.track.url.startsWith("http://127.0.0.1:"))
            val spooled = castDirectory.listFiles().orEmpty().filter { it.name.endsWith(".spool") }.toSet() - before
            assertTrue(spooled.isEmpty())
        } finally {
            server.close()
        }
    }

    @Test
    fun attachingSweepsSpoolFilesLeftByAnEndedProcess() {
        val directory = File(context.cacheDir, "cast").apply { mkdirs() }
        val stale = File(directory, "track-left.spool").apply { writeText("left") }

        CastManager.attach(context, session)

        idleMainUntil { !stale.exists() }
        assertFalse(stale.exists())
    }

    class UnknownSizeProvider : ContentProvider() {
        override fun onCreate() = true
        override fun query(
            uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
            return MatrixCursor(columns).apply {
                addRow(columns.map { if (it == OpenableColumns.DISPLAY_NAME) "song.mp3" else null })
            }
        }
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
            ParcelFileDescriptor.open(song, ParcelFileDescriptor.MODE_READ_ONLY)
        override fun openAssetFile(uri: Uri, mode: String) = android.content.res.AssetFileDescriptor(
            openFile(uri, mode), 0, android.content.res.AssetFileDescriptor.UNKNOWN_LENGTH
        )
        override fun getType(uri: Uri): String? = "audio/mpeg"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

        companion object {
            lateinit var song: File
        }
    }

    private companion object {
        const val UNKNOWN_AUTHORITY = "ordo.test.cast-unknown"
    }
}

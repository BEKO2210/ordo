/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.text

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java8.nio.file.Paths
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** On the kind of path a file of the phone has, not on that of the other tests: there the pictures were never found (29.12.2026). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextEditorPicturesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var notes: File
    private lateinit var picture: ByteArray

    @Before
    fun setUp() {
        useRobolectricApplication()
        notes = temp.newFolder("notes")
        picture = ByteArrayOutputStream().also { Bitmap.createBitmap(3, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }
            .toByteArray()
    }

    private fun put(name: String, bytes: ByteArray = picture) = File(temp.root, name).apply { parentFile!!.mkdirs(); writeBytes(bytes) }

    private fun beside(name: String): ByteArray? = pictureBeside(Paths.get(File(notes, "a.md").path), name)?.use { it.readBytes() }

    @Test
    fun aPictureBesideTheTextOrBelowIsShown() {
        put("notes/bild 1.png")
        put("notes/unter/b.png")
        assertArrayEquals(picture, beside("bild 1.png"))
        assertArrayEquals(picture, beside("unter/b.png"))
    }

    @Test
    fun noOtherFileIsOpened() {
        put("geheim.png")
        put("notes-evil/geheim.png")
        put("notes/a.md", "x".toByteArray())
        put("notes/text.png", "kein Bild".toByteArray())
        put("notes/leer.png", ByteArray(0))
        for ((link, target) in listOf("link.png" to "geheim.png", "nachbar.png" to "notes-evil/geheim.png", "ordner" to "notes-evil")) {
            Files.createSymbolicLink(File(notes, link).toPath(), File(temp.root, target).toPath())
        }
        java.io.RandomAccessFile(File(notes, "large.png"), "rw").use { it.setLength(33L shl 20) }
        for (name in listOf("../geheim.png", "../notes-evil/geheim.png", "unter/../../geheim.png", File(temp.root, "geheim.png").path, "link.png",
            "nachbar.png", "ordner/geheim.png", "text.png", "leer.png", "large.png", "ordner", "", ".", "..", "fehlt.png")) {
            assertNull(name, beside(name))
        }
    }

    @Test
    fun aPictureThatWouldFillTheMemoryIsNotGiven() {
        assertTrue(mayDecode(8000, 8000))
        for ((width, height) in listOf(8001 to 8000, 100_000 to 100_000, Int.MAX_VALUE to Int.MAX_VALUE, 0 to 5, -1 to -1)) {
            assertFalse("$width x $height", mayDecode(width, height))
        }
        // The header of a picture says how large it gets, long before its end.
        val huge = picture.copyOf().also { java.nio.ByteBuffer.wrap(it).putInt(16, 60_000).putInt(20, 60_000) }
        val crc = java.util.zip.CRC32().apply { update(huge, 12, 17) }.value.toInt()
        java.nio.ByteBuffer.wrap(huge).putInt(29, crc)
        put("notes/huge.png", huge)
        assertNull(beside("huge.png"))
    }

    @Test
    fun aTextElsewhereHasNoPictures() {
        assertNull(pictureBeside(Paths.get(java.net.URI("nio-test:///a.md".replace("nio-test", "file"))), "x.png"))
        assertEquals(null, pictureBeside(Paths.get("a.md"), "x.png"))
    }
}

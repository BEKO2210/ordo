/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import java.io.File
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FolderColor
import me.zhanghai.android.files.file.MimeTypeIcon
import me.zhanghai.android.files.testing.screenshotFolder
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h915dp-420dpi")
class FolderDrawableTest {
    @Before
    fun setUp() = useRobolectricApplication()

    private val context get() = androidx.appcompat.view.ContextThemeWrapper(
        RuntimeEnvironment.getApplication(), R.style.Theme_MaterialFiles
    )

    private fun draw(drawable: Drawable, width: Int, height: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            drawable.setBounds(0, 0, width, height)
            drawable.draw(Canvas(it))
        }

    private fun Bitmap.touchesItsRim(): Boolean =
        (0 until width).any { Color.alpha(getPixel(it, 0)) > 8 || Color.alpha(getPixel(it, height - 1)) > 8 }

    /** A shadow that is cut by the view reads as a box around the folder. */
    @Test
    fun theShadowStaysInsideAtEverySize() {
        for (dp in listOf(24, 34, 40, 56, 120)) for (color in listOf(null) + FolderColor.entries.map { it.tint(false) }) {
            val size = (dp * context.resources.displayMetrics.density).toInt()
            val folder = FolderDrawable(context, FolderLook.of(context, color), folderSign("Download"))
            val bitmap = draw(folder, size, size)
            assertTrue("$dp dp", !bitmap.touchesItsRim())
            assertTrue("$dp dp is filled", Color.alpha(bitmap.getPixel(size / 2, size / 2)) == 255)
        }
    }

    @Test
    fun picturesPeekOutAboveTheFrontLeaf() {
        val folder = FolderDrawable(context, FolderLook.of(context, null), null)
        val closed = draw(folder, 200, 172)
        val red = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        folder.setPeek(FolderDrawable.drawPeek(listOf(red, red, red), FolderDrawable.peekWidth(200)), false)
        val open = draw(folder, 200, 172)
        assertEquals(Color.RED, open.getPixel(100, 30))
        assertEquals("the front leaf covers the rest", Color.alpha(closed.getPixel(100, 130)), Color.alpha(open.getPixel(100, 130)))
        assertNotEquals(Color.RED, open.getPixel(100, 130))
        folder.setPeek(null, false)
        assertTrue(draw(folder, 200, 172).sameAs(closed))
    }

    @Test
    fun onlyFoldersOfThePhoneCarryASign() {
        assertEquals(R.drawable.download_icon_white_24dp, folderSign("Download"))
        assertEquals(R.drawable.camera_icon_white_24dp, folderSign("DCIM"))
        assertNull(folderSign("Urlaub"))
        assertNull(folderSign(null))
    }

    @Test
    fun aPageSaysItsEndingWhenThatIsShort() {
        assertEquals("PDF", FilePageDrawable.pageLabel("Vertrag.pdf"))
        assertEquals("GZ", FilePageDrawable.pageLabel("backup.tar.gz"))
        assertNull(FilePageDrawable.pageLabel("README"))
        assertNull(FilePageDrawable.pageLabel(".nomedia"))
        assertNull(FilePageDrawable.pageLabel("film.torrent"))
    }

    /** All sizes and colours beside each other, to look at. */
    @Test
    fun sheetByDay() = sheet("ordner-hell", 0xFFF7F8FA.toInt())

    @Test
    @Config(qualifiers = "w412dp-h915dp-night-420dpi")
    fun sheetByNight() = sheet("ordner-dunkel", 0xFF0E0F11.toInt())

    private fun sheet(name: String, background: Int) {
        val shots = screenshotFolder ?: return
        val photos = File(shots, "photos").listFiles()!!.sorted().take(6).map { BitmapFactory.decodeFile(it.path) }
        val density = context.resources.displayMetrics.density
        val bitmap = Bitmap.createBitmap(1500, 1560, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(background)
        var y = 30
        fun row(vararg pictures: Pair<Drawable, Int>) {
            var x = 30
            for ((picture, dp) in pictures) {
                val size = (dp * density).toInt()
                picture.setBounds(x, y, x + size, y + size)
                picture.draw(canvas)
                x += size + 30
            }
            y += (pictures.maxOf { it.second } * density).toInt() + 24
        }
        fun folder(color: Int? = null, sign: String? = null, peek: Int? = null, dp: Int = 56) =
            FolderDrawable(context, FolderLook.of(context, color), folderSign(sign)).also { folder ->
                if (peek != null) folder.setPeek(
                    FolderDrawable.drawPeek(photos.take(peek), FolderDrawable.peekWidth((dp * density).toInt())), false
                )
            } to dp
        row(folder(dp = 24), folder(dp = 40), folder(dp = 56), folder(dp = 120), folder(sign = "Download", dp = 120))
        row(*listOf(24, 40, 56, 120, 120).mapIndexed { i, dp -> folder(peek = if (i == 4) 1 else 3, sign = if (i == 4) "DCIM" else null, dp = dp) }.toTypedArray())
        val night = background == 0xFF0E0F11.toInt()
        row(*FolderColor.entries.map { folder(it.tint(night), "Music", dp = 48) }.toTypedArray())
        row(*listOf("Download", "DCIM", "Music", "Movies", "Pictures", "Documents", "Screenshots", "WhatsApp", "Android")
            .map { folder(sign = it, dp = 48) }.toTypedArray())
        val names = listOf(
            "a.pdf" to MimeTypeIcon.PDF, "a.docx" to MimeTypeIcon.WORD, "a.xlsx" to MimeTypeIcon.EXCEL, "a.pptx" to MimeTypeIcon.POWERPOINT,
            "a.zip" to MimeTypeIcon.ARCHIVE, "a.txt" to MimeTypeIcon.TEXT, "a.html" to MimeTypeIcon.CODE, "a.mp3" to MimeTypeIcon.AUDIO,
            "a" to MimeTypeIcon.GENERIC
        )
        for (dp in listOf(48, 34)) row(*names.map { (n, icon) -> FilePageDrawable.of(context, n, icon) to dp }.toTypedArray())
        row(*names.take(4).map { (n, icon) -> FilePageDrawable.of(context, n, icon) to 100 }.toTypedArray())
        File(shots, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.coil

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import kotlin.random.Random
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FallbackReadTest {
    @Test
    fun aFileForTheNativeDecoderIsHeldOnceNotTwice() {
        // Bytes Android cannot decode: they go to the native decoder, and the source's buffered copy is let go (#411).
        val file = Random(3).nextBytes(300_000)
        val source = Buffer().write(file)

        assertArrayEquals(file, source.readForNativeDecode())
        assertEquals(0L, source.buffer.size)
    }

    @Test
    fun aFileAndroidCanDecodeIsLeftWholeForCoilsDecoder() {
        // The file is consumed, not peeked, to hold it once; Coil's own decoder must still read all of it (#411).
        val png = ByteArrayOutputStream().also {
            Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val source = Buffer().write(png)

        assertNull(source.readForNativeDecode())
        assertArrayEquals(png, source.readByteArray())
    }
}

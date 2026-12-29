/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.coil

import android.graphics.Bitmap
import java.io.ByteArrayOutputStream
import kotlin.random.Random
import kotlinx.coroutines.launch
import okio.Buffer
import okio.buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FallbackReadTest {
    @org.junit.Before
    fun forgetProbes() = PLATFORM_DECODES.clear()

    private val png by lazy {
        ByteArrayOutputStream().also {
            Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
    }

    @Test
    fun aFormatAndroidDecodedOnceIsDecodedWithoutTheProbe() = kotlinx.coroutines.runBlocking {
        assertNull(Buffer().write(png).readForNativeDecode("HEIF:heic"))
        val file = Random(5).nextBytes(10_000)

        val result = Buffer().write(file).decodePlatformFirst(
            "HEIF:heic", { "platform:" + it.readByteArray().size }, { "native" }
        )

        assertEquals("platform:10000", result)
    }

    @Test
    fun aKeptYesStillFallsBackWhenAndroidFailsOnThisFile() = kotlinx.coroutines.runBlocking {
        // A 10-bit AVIF has the brand "avif" like the 8-bit one Android decoded before.
        assertNull(Buffer().write(png).readForNativeDecode("AVIF:avif"))
        val file = Random(5).nextBytes(10_000)
        var nativeInput: ByteArray? = null

        val result = Buffer().write(file).decodePlatformFirst(
            "AVIF:avif",
            { it.readByteArray(4_000); throw IllegalStateException("BitmapFactory returned a null bitmap") },
            { nativeInput = it; "native" }
        )

        assertEquals("native", result)
        // The whole file, also the part the failed decode had read.
        assertArrayEquals(file, nativeInput)
    }

    @Test
    fun aCancelledProviderReadNeverRequestsTheNextSegment() = kotlinx.coroutines.runBlocking {
        for (known in listOf(false, true)) {
            if (known) PLATFORM_DECODES += "AVIF"
            var reads = 0
            val request = launch {
                val job = checkNotNull(coroutineContext[kotlinx.coroutines.Job])
                val source = object : okio.Source {
                    override fun read(sink: Buffer, byteCount: Long): Long {
                        if (++reads == 1) {
                            job.cancel()
                            Thread.interrupted() // A blocking provider consumed the interrupt.
                        }
                        if (reads > 3) return -1
                        sink.writeByte(0)
                        return 1
                    }
                    override fun timeout() = okio.Timeout.NONE
                    override fun close() {}
                }
                source.buffer().use {
                    it.decodePlatformFirst<String>("AVIF", { error("platform") }, { error("native") })
                }
            }
            request.join()
            assertTrue(request.isCancelled)
            assertEquals(1, reads)
        }
    }

    @Test
    fun aKeptYesStillRefusesAnEndlessSource() = kotlinx.coroutines.runBlocking {
        assertNull(Buffer().write(png).readForNativeDecode("HEIF:heic"))
        // Never ends: without the cap the platform decode would buffer it until the heap is gone.
        val endless = object : okio.Source {
            override fun read(sink: Buffer, byteCount: Long): Long {
                val count = minOf(byteCount, 8192L)
                sink.write(ByteArray(count.toInt()))
                return count
            }
            override fun timeout() = okio.Timeout.NONE
            override fun close() {}
        }
        var platformCalled = false

        val failure = runCatching {
            endless.buffer().decodePlatformFirst("HEIF:heic", { platformCalled = true; "platform" }, { "native" })
        }.exceptionOrNull()

        assertTrue(failure is java.io.IOException)
        assertFalse(platformCalled)
    }

    @Test
    fun anUnknownFormatIsProbedAndLeftToCoilWhenAndroidDecodesIt() = kotlinx.coroutines.runBlocking {
        val source = Buffer().write(png)

        assertNull(source.decodePlatformFirst<String>("HEIF:mif1", { error("not known yet") }, { error("decodable") }))
        assertArrayEquals(png, source.readByteArray())
        assertEquals("native", Buffer().write(Random(5).nextBytes(100)).decodePlatformFirst(
            "HEIF:heix", { error("not known yet") }, { "native" }
        ))
    }

    @Test
    fun aFileAndroidCannotDecodeDoesNotCondemnItsFormat() {
        assertArrayEquals(byteArrayOf(1, 2, 3), Buffer().write(byteArrayOf(1, 2, 3)).readForNativeDecode("AVIF:avif"))

        assertNull(Buffer().write(png).readForNativeDecode("AVIF:avif"))
    }

    @Test
    fun theProbeKeyTellsBrandsApart() {
        fun header(brand: String) = byteArrayOf(0, 0, 0, 24) + "ftyp${brand}".toByteArray() + ByteArray(12)
        assertEquals("HEIF:heic", platformProbeKey(FallbackImageFormat.HEIF, header("heic")))
        assertEquals("HEIF:heix", platformProbeKey(FallbackImageFormat.HEIF, header("heix")))
        assertEquals("AVIF:avif", platformProbeKey(FallbackImageFormat.AVIF, header("avif")))
        assertEquals("JPEG_XL", platformProbeKey(FallbackImageFormat.JPEG_XL, byteArrayOf(0xFF.toByte(), 0x0A)))
    }
    @Test
    fun aFileForTheNativeDecoderIsHeldOnceNotTwice() {
        // Bytes Android cannot decode: they go to the native decoder, and the source's buffered copy is let go (#411).
        val file = Random(3).nextBytes(300_000)
        val source = Buffer().write(file)

        assertArrayEquals(file, source.readForNativeDecode("TEST"))
        assertEquals(0L, source.buffer.size)
    }

    @Test
    fun aFileAndroidCanDecodeIsLeftWholeForCoilsDecoder() {
        // The file is consumed, not peeked, to hold it once; Coil's own decoder must still read all of it (#411).
        val png = ByteArrayOutputStream().also {
            Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val source = Buffer().write(png)

        assertNull(source.readForNativeDecode("TEST"))
        assertArrayEquals(png, source.readByteArray())
    }
}

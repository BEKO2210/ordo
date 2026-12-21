/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CharsetDecoder
import java.nio.charset.CharsetEncoder
import java.nio.charset.CoderResult
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TextEditorEncodingTest {
    @Test
    fun validTextIsNotLossy() {
        val (text, lossy) = decodeText("Grüße\n".toByteArray(), StandardCharsets.UTF_8)
        assertEquals("Grüße\n", text)
        assertFalse(lossy)
    }

    @Test
    fun binaryOrOtherEncodingIsLossy() {
        // Latin-1 "ü" and a UTF-16 byte order mark are not UTF-8: they would be saved as U+FFFD.
        assertTrue(decodeText(byteArrayOf(0x61, 0xFC.toByte()), StandardCharsets.UTF_8).second)
        assertTrue(decodeText(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x61, 0), StandardCharsets.UTF_8).second)
        // The same bytes read as Latin-1 round-trip.
        assertFalse(decodeText(byteArrayOf(0x61, 0xFC.toByte()), StandardCharsets.ISO_8859_1).second)
    }

    @Test
    fun narrowerEncodingCannotStoreEveryCharacter() {
        assertTrue(encodes(StandardCharsets.UTF_8, "€ 😀"))
        assertTrue(encodes(StandardCharsets.ISO_8859_1, "Grüße"))
        assertFalse(encodes(StandardCharsets.ISO_8859_1, "10 €"))
        assertFalse(encodes(StandardCharsets.US_ASCII, "ü"))
        assertFalse(encodes(Charset.forName("windows-1252"), "😀"))
    }

    /** Android 16 ICU decoders throw from decodeLoop on some input; CharsetDecoder turns that into an Error. */
    @Test
    fun malfunctioningCoderIsAnOrdinaryFailureNotAnError() {
        val broken = object : Charset("x-ordo-broken", null) {
            override fun contains(charset: Charset) = false
            override fun newDecoder(): CharsetDecoder = object : CharsetDecoder(this, 1f, 1f) {
                override fun decodeLoop(input: ByteBuffer, output: CharBuffer): CoderResult =
                    throw IllegalArgumentException("Non-positive length")
            }
            override fun newEncoder(): CharsetEncoder = object : CharsetEncoder(this, 1f, 1f) {
                override fun encodeLoop(input: CharBuffer, output: ByteBuffer): CoderResult =
                    throw IllegalArgumentException("Non-positive length")
            }
        }
        assertThrows(CharacterCodingException::class.java) { decodeText(byteArrayOf(0x61), broken) }
        assertFalse(encodes(broken, "a"))
    }
}

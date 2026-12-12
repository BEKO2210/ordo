/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.coil

/** Image formats for which Ordo has a native fallback when Android's decoder rejects the file. */
enum class FallbackImageFormat {
    HEIF,
    AVIF,
    JPEG_XL
}

/** Detects the container from bytes, independently of a possibly missing or incorrect MIME type. */
fun probeFallbackImageFormat(bytes: ByteArray): FallbackImageFormat? {
    if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0x0A.toByte()) {
        return FallbackImageFormat.JPEG_XL
    }
    if (bytes.size >= JXL_CONTAINER_MAGIC.size
        && bytes.regionMatches(0, JXL_CONTAINER_MAGIC)) {
        return FallbackImageFormat.JPEG_XL
    }
    if (bytes.size < 12 || !bytes.regionMatches(4, FTYP)) return null

    // ISO BMFF: major_brand at byte 8, then compatible brands from byte 16.
    val boxSize = bytes.readUInt32(0).coerceAtMost(bytes.size.toLong()).toInt()
    if (boxSize < 12) return null
    val brands = sequence {
        yield(bytes.ascii4(8))
        var offset = 16
        while (offset + 4 <= boxSize) {
            yield(bytes.ascii4(offset))
            offset += 4
        }
    }
    var heif = false
    for (brand in brands) {
        if (brand in AVIF_BRANDS) return FallbackImageFormat.AVIF
        if (brand in HEIF_BRANDS) heif = true
    }
    return if (heif) FallbackImageFormat.HEIF else null
}

private fun ByteArray.regionMatches(offset: Int, expected: ByteArray): Boolean =
    offset >= 0 && offset + expected.size <= size
        && expected.indices.all { this[offset + it] == expected[it] }

private fun ByteArray.readUInt32(offset: Int): Long =
    ((this[offset].toLong() and 0xFF) shl 24) or
        ((this[offset + 1].toLong() and 0xFF) shl 16) or
        ((this[offset + 2].toLong() and 0xFF) shl 8) or
        (this[offset + 3].toLong() and 0xFF)

private fun ByteArray.ascii4(offset: Int): String =
    CharArray(4) { (this[offset + it].toInt() and 0xFF).toChar() }.concatToString()

private val FTYP = byteArrayOf(0x66, 0x74, 0x79, 0x70)
private val JXL_CONTAINER_MAGIC = byteArrayOf(
    0x00, 0x00, 0x00, 0x0C, 0x4A, 0x58, 0x4C, 0x20, 0x0D, 0x0A, 0x87.toByte(), 0x0A
)
private val HEIF_BRANDS = setOf("heic", "heix", "hevc", "hevx", "mif1", "msf1")
private val AVIF_BRANDS = setOf("avif", "avis")

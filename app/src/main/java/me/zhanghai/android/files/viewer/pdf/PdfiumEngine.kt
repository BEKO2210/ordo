/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.os.ParcelFileDescriptor
import java.nio.ByteBuffer

/** app/src/main/jni/ordopdf.c. Touched by the isolated process only: loading it into the app would load PDFium there. */
internal object PdfiumNative {
    init { System.loadLibrary("ordopdf") }
    external fun open(fd: Int): Long
    external fun pageCount(document: Long): Int
    external fun openPage(document: Long, index: Int): Long
    external fun draw(document: Long, pixels: ByteBuffer, width: Int, height: Int, color: Int): Boolean
    external fun text(document: Long, index: Int, out: ByteBuffer, room: Int): Int
    external fun close(document: Long)
}

internal class PdfiumEngine : PdfEngine {
    private var file: ParcelFileDescriptor? = null
    private var document = 0L

    override fun open(file: ParcelFileDescriptor): Int {
        this.file = file
        document = PdfiumNative.open(file.fd)
        require(document != 0L)
        return PdfiumNative.pageCount(document).also { require(it > 0) }
    }

    override fun pageSize(index: Int): Pair<Int, Int> {
        check(document != 0L)
        val size = PdfiumNative.openPage(document, index)
        require(size != 0L)
        return (size ushr 32).toInt() to size.toInt()
    }

    override fun draw(pixels: ByteBuffer, width: Int, height: Int, color: Int) {
        check(document != 0L && PdfiumNative.draw(document, pixels, width, height, color))
    }

    override fun text(index: Int, out: ByteBuffer): Int {
        check(document != 0L)
        return PdfiumNative.text(document, index, out, PDF_MAX_CHARS).also { require(it >= 0) }
    }

    override fun close() {
        if (document != 0L) PdfiumNative.close(document)
        document = 0L
        file?.close()
        file = null
    }
}

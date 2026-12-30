/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.os.ParcelFileDescriptor
import java.nio.ByteBuffer

/** app/src/main/jni/ordopdf.c. Touched by the isolated process only: loading it into the app would load PDFium there. */
internal object PdfiumNative {
    init { System.loadLibrary("ordopdf") }
    external fun open(fd: Int, password: ByteArray?): Long
    external fun pageCount(document: Long): Int
    external fun openPage(document: Long, index: Int): Long
    external fun draw(document: Long, pixels: ByteBuffer, width: Int, height: Int, x: Int, y: Int, fullWidth: Int, fullHeight: Int, color: Int): Boolean
    external fun links(document: Long, out: ByteBuffer): Int
    external fun sizes(document: Long, out: ByteBuffer, count: Int): Boolean
    external fun outline(document: Long, out: ByteBuffer): Int
    external fun text(document: Long, index: Int, out: ByteBuffer, room: Int): Int
    external fun close(document: Long)
}

internal class PdfiumEngine : PdfEngine {
    private var file: ParcelFileDescriptor? = null
    private var document = 0L
    override var count = 0
        private set

    override fun open(file: ParcelFileDescriptor, password: ByteArray?): Int {
        this.file = file
        document = PdfiumNative.open(file.fd, password)
        if (document == -1L) {
            document = 0
            throw PdfPasswordNeeded()
        }
        require(document != 0L)
        val total = PdfiumNative.pageCount(document)
        require(total > 0)
        count = minOf(total, PDF_MAX_PAGES)
        // Signal a longer document without propagating an unbounded page count over Binder.
        return minOf(total, PDF_MAX_PAGES + 1)
    }

    override fun pageSize(index: Int): Pair<Int, Int> {
        check(document != 0L)
        val size = PdfiumNative.openPage(document, index)
        require(size != 0L)
        return (size ushr 32).toInt() to size.toInt()
    }

    override fun links(out: ByteBuffer): Int {
        check(document != 0L)
        return PdfiumNative.links(document, out)
    }

    override fun draw(pixels: ByteBuffer, part: PdfPart, color: Int) {
        check(document != 0L && part.run { PdfiumNative.draw(document, pixels, width, height, x, y, fullWidth, fullHeight, color) })
    }

    override fun sizes(out: ByteBuffer) = check(document != 0L && PdfiumNative.sizes(document, out, count))

    override fun outline(out: ByteBuffer): Int {
        check(document != 0L)
        return PdfiumNative.outline(document, out)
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

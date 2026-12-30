/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import java.nio.ByteBuffer

/** app/src/main/jni/ordopdf.c. Touched by the isolated process only: loading it into the app would load PDFium there. */
internal object PdfiumNative {
    init { System.loadLibrary("ordopdf") }
    external fun open(fd: Int): Long
    external fun pageCount(document: Long): Int
    external fun openPage(document: Long, index: Int): Long
    external fun draw(document: Long, pixels: ByteBuffer, width: Int, height: Int, color: Int): Boolean
    external fun close(document: Long)
}

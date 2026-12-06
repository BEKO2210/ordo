/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filelist

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileListOriginTest {
    @Test fun aNonceWorksOnce() {
        val nonce = FileListOrigin.newNonce()
        assertTrue(FileListOrigin.consume(nonce))
        assertFalse(FileListOrigin.consume(nonce))
    }

    // A forwarded result names Ordo as the caller; an intent of another app has no valid nonce.
    @Test fun forgedAndMissingValuesAreNoNonce() {
        assertFalse(FileListOrigin.consume(null))
        assertFalse(FileListOrigin.consume(""))
        assertFalse(FileListOrigin.consume("not-made-here"))
        assertFalse(FileListOrigin.consume("com.beko2210.ordo"))
    }

    @Test fun onlyTheNewestNoncesStayValid() {
        val first = FileListOrigin.newNonce()
        val last = (1..100).map { FileListOrigin.newNonce() }.last()
        assertFalse(FileListOrigin.consume(first))
        assertTrue(FileListOrigin.consume(last))
    }
}

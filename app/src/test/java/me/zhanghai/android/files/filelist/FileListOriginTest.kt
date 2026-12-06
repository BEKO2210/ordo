/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filelist

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileListOriginTest {
    @Test fun onlyTheProcessTokenIsOwn() {
        assertTrue(FileListOrigin.isOwn(FileListOrigin.token))
    }

    // A forwarded result names Ordo as the caller; the intent of another app still has no token.
    @Test fun noTokenAForgedTokenAndAnEmptyOneAreForeign() {
        assertFalse(FileListOrigin.isOwn(null as String?))
        assertFalse(FileListOrigin.isOwn(""))
        assertFalse(FileListOrigin.isOwn("com.beko2210.ordo"))
        assertFalse(FileListOrigin.isOwn(FileListOrigin.token + "x"))
    }

    @Test fun aNonceWorksOnce() {
        val nonce = FileListOrigin.newNonce()
        assertTrue(FileListOrigin.consume(nonce))
        assertFalse(FileListOrigin.consume(nonce))
    }

    // The process token is what the fragment sees, never something an intent can bring in.
    @Test fun forgedMissingAndTokenValuesAreNoNonce() {
        assertFalse(FileListOrigin.consume(null))
        assertFalse(FileListOrigin.consume(""))
        assertFalse(FileListOrigin.consume("not-made-here"))
        assertFalse(FileListOrigin.consume(FileListOrigin.token))
    }

    @Test fun onlyTheNewestNoncesStayValid() {
        val first = FileListOrigin.newNonce()
        val last = (1..100).map { FileListOrigin.newNonce() }.last()
        assertFalse(FileListOrigin.consume(first))
        assertTrue(FileListOrigin.consume(last))
    }
}

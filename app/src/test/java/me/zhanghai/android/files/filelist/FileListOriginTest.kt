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
}

/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.remote

import org.junit.Assert.assertEquals
import org.junit.Test

class RemoteTransactionChunkTest {
    @Test
    fun capsEachBinderTransaction() {
        assertEquals(100, RemoteSeekableByteChannel.binderTransactionLength(100))
        assertEquals(128 * 1024, RemoteSeekableByteChannel.binderTransactionLength(5 * 1024 * 1024))
    }
}

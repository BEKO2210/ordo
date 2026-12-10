/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class ByteBufferExtensionsTest {
    @Test fun emptyBufferIsSharedAndHasNoRemainingBytes() {
        assertSame(ByteBuffer::class.EMPTY, ByteBuffer::class.EMPTY)
        assertEquals(0, ByteBuffer::class.EMPTY.remaining())
    }
}

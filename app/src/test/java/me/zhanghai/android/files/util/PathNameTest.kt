/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.util

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PathNameTest {
    @Test
    fun fileNameIsLimitedTo255Utf8Bytes() {
        assertNotNull("a".repeat(255).asFileNameOrNull())
        assertNull("a".repeat(256).asFileNameOrNull())
        assertNotNull(("ä".repeat(127) + "a").asFileNameOrNull())
        assertNull("ä".repeat(128).asFileNameOrNull())
    }
}

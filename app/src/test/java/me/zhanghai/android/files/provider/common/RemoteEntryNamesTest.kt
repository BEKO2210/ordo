/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteEntryNamesTest {
    @Test
    fun rejectsPathClimbingAndEmptyNames() {
        assertTrue(isSafeRemoteEntryName("a.txt"))
        assertTrue(isSafeRemoteEntryName("folder"))
        assertFalse(isSafeRemoteEntryName(""))
        assertFalse(isSafeRemoteEntryName("."))
        assertFalse(isSafeRemoteEntryName(".."))
        assertFalse(isSafeRemoteEntryName("x/.."))
        assertFalse(isSafeRemoteEntryName("../b"))
        assertFalse(isSafeRemoteEntryName("/etc"))
        assertFalse(isSafeRemoteEntryName("a\u0000b"))
    }
}

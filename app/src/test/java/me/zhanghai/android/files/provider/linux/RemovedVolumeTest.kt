/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.linux

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemovedVolumeTest {
    private val mounted = listOf("/storage/emulated/0", "/storage/1A2B-3C4D")

    /** Asking root for it ended in "This folder belongs to Android itself". */
    @Test
    fun aCardThatWasPulledOutIsRecognised() {
        assertTrue(isOnRemovedVolume("/storage/9C33-6BBD", mounted))
        assertTrue(isOnRemovedVolume("/storage/9C33-6BBD/DCIM/a.jpg", mounted))
        assertTrue(isOnRemovedVolume("/storage/0123456789ABCDEF/film.mkv", mounted))
    }

    @Test
    fun everythingElseIsLeftToTheRootCheck() {
        for (path in listOf(
            "/storage/1A2B-3C4D/DCIM", "/storage/1a2b-3c4d/DCIM", "/storage/emulated/0/a", "/storage/emulated/10/a",
            "/storage", "/storage/self/primary", "/data/9C33-6BBD", "/storage/9C33-6BBD-x/a", "/system/etc"
        )) {
            assertFalse(path, isOnRemovedVolume(path, mounted))
        }
    }
}

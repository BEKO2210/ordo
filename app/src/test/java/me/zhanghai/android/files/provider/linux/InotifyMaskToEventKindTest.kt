/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.linux

import java8.nio.file.StandardWatchEventKinds
import me.zhanghai.android.files.provider.linux.syscall.Constants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class InotifyMaskToEventKindTest {
    @Test
    fun unmountIsDeleteSoWatchersLearnTheFolderIsGone() {
        assertSame(
            StandardWatchEventKinds.ENTRY_DELETE,
            inotifyMaskToEventKind(Constants.IN_UNMOUNT)
        )
    }

    @Test
    fun knownMasksMapAndUnknownMasksAreSkippedNotThrown() {
        assertEquals(
            StandardWatchEventKinds.ENTRY_CREATE,
            inotifyMaskToEventKind(Constants.IN_CREATE)
        )
        assertEquals(
            StandardWatchEventKinds.ENTRY_MODIFY,
            inotifyMaskToEventKind(Constants.IN_MODIFY)
        )
        assertNull(inotifyMaskToEventKind(0))
        assertNull(inotifyMaskToEventKind(Constants.IN_IGNORED))
    }
}

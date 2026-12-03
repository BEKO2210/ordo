/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MiniPlayerTest {
    @Test
    fun listLeavesRoomForTheBarOnlyWhileItShows() {
        assertEquals(0, miniPlayerSpace(false, 168, 13, 21))
        assertEquals(168 + 13 + 21, miniPlayerSpace(true, 168, 13, 21))
    }

    @Test
    fun barStandsAboveTheSelectionBarWhileItShows() {
        assertEquals(48, miniPlayerLift(48, 300, false))
        assertEquals(300, miniPlayerLift(48, 300, true))
        // A selection bar not laid out yet (height 0) never sinks the bar below the system bar.
        assertEquals(48, miniPlayerLift(48, 0, true))
    }

    @Test
    fun onlyLocalFilesGetTheirCoverReadFromThePath() {
        assertEquals("/storage/emulated/0/Music/a b.mp3", filePath("file:///storage/emulated/0/Music/a%20b.mp3"))
        assertNull(filePath("content://media/external/audio/media/1"))
        assertNull(filePath("sftp://host/a.mp3"))
        assertNull(filePath(null))
    }
}

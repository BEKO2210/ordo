/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerDeleteTest {
    @Test
    fun theTrashIsOfferedOnlyWhenItIsOnAndTheFileCanGoThere() {
        assertTrue(offersTrash(trashEnabled = true, canTrash = true))
        assertFalse(offersTrash(trashEnabled = false, canTrash = true))
        assertFalse(offersTrash(trashEnabled = true, canTrash = false))
        assertFalse(offersTrash(trashEnabled = false, canTrash = false))
    }

    @Test
    fun whatHasNoPathOfOrdosOwnIsNeverDeletable() {
        assertNull(deletablePath(null))
        assertNull(deletablePath("content://media/external/video/media/1"))
        assertNull(deletablePath("https://example.com/a.mp4"))
        assertNull(deletablePath("not a uri"))
    }
}

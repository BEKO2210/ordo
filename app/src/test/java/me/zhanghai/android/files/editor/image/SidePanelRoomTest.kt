/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import me.zhanghai.android.files.editor.image.studio.looksInSightPicture
import me.zhanghai.android.files.editor.image.studio.looksLowPicture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// Robolectric: the editor file's top level builds colours through android.graphics.Color.
@RunWith(RobolectricTestRunner::class)
class SidePanelRoomTest {
    // A15 in landscape: 1080 px at 2.625 = ~411 dp. Title, three chip lines and the upright wheel left the wheel 0 px.
    @Test fun landscapePhoneKeepsTheFlatWheel() {
        assertFalse(sidePanelHasRoom(411))
        assertFalse(sidePanelHasRoom(384))
    }

    @Test fun landscapeTabletGetsTheDesktopPanel() {
        assertTrue(sidePanelHasRoom(800))
        assertTrue(sidePanelHasRoom(680))
    }

    /** A looks panel with no height (split-screen collapse) must not divide by zero. */
    @Test fun looksPictureWithNoRoomKeepsTheNaturalHeight() {
        assertEquals(84, looksInSightPicture(0, 20, 84, 64, 4))
        assertEquals(84, looksInSightPicture(-1, 20, 84, 64, 4))
    }

    /** Low windows size look pictures for exactly two whole landscape rows. */
    @Test fun looksPictureOnALowWindowFitsTwoWholeRows() {
        val picture = looksLowPicture(room = 200, rest = 30, cardWidth = 112, minPicture = 40)
        assertTrue("$picture", picture in 40..84)
        assertTrue("landscape", picture <= 112 * 3 / 4)
        assertEquals("two whole rows fill the room", 200, 2 * (picture + 30))
    }
}

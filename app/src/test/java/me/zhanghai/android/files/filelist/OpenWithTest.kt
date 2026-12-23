/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import me.zhanghai.android.files.file.asMimeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenWithTest {
    @Test
    fun everyKindWithAViewerOfItsOwnHasAName() {
        assertEquals("IMAGES", OpenWith.kindOf("image/jpeg".asMimeType()))
        assertEquals("AUDIO", OpenWith.kindOf("audio/mpeg".asMimeType()))
        assertEquals("VIDEO", OpenWith.kindOf("video/mp4".asMimeType()))
        assertEquals("PDF", OpenWith.kindOf("application/pdf".asMimeType()))
        assertEquals("TEXT", OpenWith.kindOf("text/plain".asMimeType()))
        // Ordo has no viewer for these: they went to other apps all along.
        assertNull(OpenWith.kindOf("application/zip".asMimeType()))
        assertNull(OpenWith.kindOf("application/vnd.android.package-archive".asMimeType()))
    }

    @Test
    fun onlyTheTickedKindsGoToOtherApps() {
        val music = "audio/mpeg".asMimeType()
        val picture = "image/png".asMimeType()
        // Nothing ticked: Ordo opens everything itself, as before the setting existed.
        assertFalse(OpenWith.isHandedToOtherApps(music, emptySet()))
        assertTrue(OpenWith.isHandedToOtherApps(music, setOf("AUDIO")))
        assertFalse(OpenWith.isHandedToOtherApps(picture, setOf("AUDIO")))
        // A type without a viewer in Ordo is never "handed over": there is nothing to choose.
        assertFalse(OpenWith.isHandedToOtherApps("application/zip".asMimeType(), setOf("AUDIO", "IMAGES")))
    }
}

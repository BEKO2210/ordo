/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import androidx.core.os.bundleOf
import me.zhanghai.android.files.player.AudioPlayerCommands
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** #485: the session extras are read by every connected app, so they name the continued track by a key. */
@RunWith(RobolectricTestRunner::class)
class ResumeNoticeTest {
    private val book = "smb://anna@nas/Hoerbuch/Kapitel 1.mp3"

    @Test
    fun theKeyNamesTheTrackThatPlaysAndNoOther() {
        val extras = bundleOf(AudioPlayerCommands.EXTRA_RESUMED_KEY to AudioPlayerCommands.resumeKey(book))

        assertEquals(book, resumedMediaId(extras, book))
        assertNull(resumedMediaId(extras, "smb://anna@nas/Hoerbuch/Kapitel 2.mp3"))
        assertNull(resumedMediaId(extras, null))
        assertNull(resumedMediaId(bundleOf(), book))
    }

    @Test
    fun theKeyDoesNotHoldThePath() {
        val key = AudioPlayerCommands.resumeKey(book)

        assertEquals(64, key.length)
        assertFalse(key.contains("nas") || key.contains("anna"))
        // Not the plain hash of the path: an app that guesses the path cannot confirm it.
        val plain = java.security.MessageDigest.getInstance("SHA-256").digest(book.toByteArray())
            .joinToString("") { "%02x".format(it) }
        assertFalse(key == plain)
    }
}

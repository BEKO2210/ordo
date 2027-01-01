/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.testing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawsTest {
    /** A time limit that struck started 12 minutes of search until the memory was full (CI, 01.01.2027). */
    @Test
    fun aFailureThatDoesNotRepeatIsReportedWithoutSearching() {
        var runs = 0
        val cause = IllegalStateException("interrupted")
        val error = assertThrows(AssertionError::class.java) {
            draws(1, count = 1, generate = { ByteArray(64) }) { if (runs++ == 0) throw cause }
        }
        assertEquals(2, runs)
        assertEquals(cause, error.cause)
    }

    @Test
    fun aFailureOfTheInputIsStillMinimized() {
        val error = assertThrows(AssertionError::class.java) {
            draws(1, count = 1, generate = { ByteArray(64).also { it[40] = 7 } }) { check(7 !in it) }
        }
        assertTrue(error.message, error.message!!.contains("hex=[07]"))
    }
}

/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.saveas

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SaveAsActivityTest {
    @Test fun onlyGrantedContentUrisAreAccepted() {
        assertTrue(saveAsSourceAccepted(listOf("content://other.app/document/1"), readGranted = true))
        assertFalse(saveAsSourceAccepted(listOf("content://other.app/document/1"), readGranted = false))
        assertFalse(saveAsSourceAccepted(listOf("file:///storage/emulated/0/a.txt"), readGranted = true))
        assertFalse(saveAsSourceAccepted(listOf("/storage/emulated/0/a.txt"), readGranted = true))
        assertFalse(
            saveAsSourceAccepted(
                listOf("content://other.app/document/1", "file:///storage/emulated/0/a.txt"), readGranted = true
            )
        )
        assertFalse(saveAsSourceAccepted(emptyList(), readGranted = true))
    }
}

/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import java.io.IOException
import me.zhanghai.android.files.util.ActionState
import me.zhanghai.android.files.util.DataState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextEditorSaveTest {
    @Test
    fun typingDuringSaveStaysDirty() {
        assertTrue(savedTextIsCurrent("abc", "abc"))
        assertFalse(savedTextIsCurrent("abcd", "abc"))
        assertFalse(savedTextIsCurrent("ab", "abc"))
    }

    @Test
    fun saveOnlyAfterTheTextWasRead() {
        val ready = ActionState.Ready<Unit, Unit>()
        assertTrue(canSave(false, DataState.Success("a"), ready))
        // A file over 16 MB or a failed read shows an error: saving the empty field would empty the file.
        assertFalse(canSave(false, DataState.Error(null, IOException("File size 20000000 is too large")), ready))
        assertFalse(canSave(false, DataState.Loading(), ready))
        assertFalse(canSave(false, DataState.Loading("old"), ready))
        assertFalse(canSave(true, DataState.Success("a"), ready))
        assertFalse(canSave(false, DataState.Success("a"), ActionState.Running<Unit, Unit>(Unit)))
    }

    @Test
    fun recoveredTextCanBeSavedAsAfterTheFileBecameUnreadable() {
        val ready = ActionState.Ready<Unit, Unit>()
        val error = DataState.Error<String>(null, IOException("File is gone"))
        assertTrue(canSaveAs(false, error, ready, textChanged = true))
        assertFalse(canSaveAs(true, error, ready, textChanged = true))
        assertFalse(canSaveAs(false, error, ready, textChanged = false))
        assertFalse(canSaveAs(false, DataState.Success("a"), ready, textChanged = true))
        assertFalse(
            canSaveAs(
                false, error, ActionState.Running<Unit, Unit>(Unit), textChanged = true
            )
        )
    }
}

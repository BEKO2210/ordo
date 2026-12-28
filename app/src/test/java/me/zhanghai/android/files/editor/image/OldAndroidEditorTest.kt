/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import androidx.appcompat.view.ContextThemeWrapper
import androidx.core.view.ViewCompat
import me.zhanghai.android.files.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The value ruler on an Android without View.setStateDescription (API 30): the editor could not even open there. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class OldAndroidEditorTest {
    @Test
    fun theRulerOpensAndSaysItsValue() {
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_MaterialFiles)
        val ruler = ValueRulerView(context)
        assertEquals(ruler.valueLabel(ruler.value).toString(), ViewCompat.getStateDescription(ruler).toString())
    }
}

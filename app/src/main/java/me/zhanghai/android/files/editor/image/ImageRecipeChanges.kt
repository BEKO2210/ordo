/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

object ImageRecipeChanges {
    private val mutableUpdates = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 1)
    val updates = mutableUpdates.asSharedFlow()

    fun notifyChanged() {
        mutableUpdates.tryEmit(Unit)
    }
}

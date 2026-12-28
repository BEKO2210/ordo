/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.content.Context
import android.view.View
import androidx.activity.ComponentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import me.zhanghai.android.files.ui.glideSheetHeight
import me.zhanghai.android.files.util.activity

/** Shows [view] in [dialog] at its full height, and takes it away with the screen it belongs to. */
internal fun BottomSheetDialog.showSheet(context: Context, view: View) {
    setContentView(view)
    glideSheetHeight()
    // Half a list would hide what the popup of the classic design showed at once.
    behavior.skipCollapsed = true
    behavior.state = BottomSheetBehavior.STATE_EXPANDED
    val lifecycle = (context.activity as? ComponentActivity)?.lifecycle
    val observer = object : DefaultLifecycleObserver {
        override fun onDestroy(owner: LifecycleOwner) = dismiss()
    }
    lifecycle?.addObserver(observer)
    setOnDismissListener { lifecycle?.removeObserver(observer) }
    show()
}

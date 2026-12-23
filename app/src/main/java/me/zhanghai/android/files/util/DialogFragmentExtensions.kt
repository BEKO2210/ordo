/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.util

import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment

fun DialogFragment.show(fragment: Fragment) {
    show(fragment.childFragmentManager, null)
}

/** As [show], unless this dialog is there already: a double tap must not open two. */
fun DialogFragment.showOnce(fragment: Fragment) {
    val manager = fragment.childFragmentManager
    // At once, not queued: a second call must find the first.
    if (manager.findFragmentByTag(javaClass.name) == null) showNow(manager, javaClass.name)
}

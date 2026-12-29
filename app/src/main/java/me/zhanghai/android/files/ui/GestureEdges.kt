/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat

/** Where the system's back gesture starts at both sides, inside of the bars that lie there: what is touched keeps out of it. */
fun WindowInsetsCompat.gestureEdges(): Insets = Insets.max(Insets.NONE, Insets.subtract(
    getInsets(WindowInsetsCompat.Type.systemGestures()),
    getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
))

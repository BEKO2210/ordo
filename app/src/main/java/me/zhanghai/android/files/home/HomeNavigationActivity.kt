/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.os.Bundle
import me.zhanghai.android.files.app.AppActivity

class HomeNavigationActivity : AppActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // REORDER_TO_FRONT must run inside the main task to keep its other screens intact.
        goHome(this)
        finish()
    }
}

/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text.home

import android.os.Bundle
import android.view.View
import androidx.fragment.app.add
import androidx.fragment.app.commit
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.design.PageActivity

/** Ordo Text as its own app on the home screen, like Ordo Music, Video and Images: the launcher aliases point here. */
class TextLauncherActivity : AppActivity(), PageActivity {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Calls ensureSubDecor().
        findViewById<View>(android.R.id.content)
        if (savedInstanceState == null) supportFragmentManager.commit { add<TextHomeFragment>(android.R.id.content) }
    }
}

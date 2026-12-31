/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.os.Bundle
import android.view.View
import androidx.fragment.app.add
import androidx.fragment.app.commit
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.theme.custom.AppAccentActivity

open class GalleryActivity : AppActivity(), AppAccentActivity {
    override val appAccent get() = Settings.GALLERY_ACCENT

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        findViewById<View>(android.R.id.content)
        if (savedInstanceState == null) {
            supportFragmentManager.commit { add<GalleryFragment>(android.R.id.content) }
        }
    }
}

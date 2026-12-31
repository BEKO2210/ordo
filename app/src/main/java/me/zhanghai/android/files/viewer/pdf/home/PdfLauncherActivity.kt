/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.pdf.home

import android.os.Bundle
import android.view.View
import androidx.fragment.app.add
import androidx.fragment.app.commit
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.design.PageActivity
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.theme.custom.AppAccentActivity
import me.zhanghai.android.files.viewer.pdf.PdfDialogSecrecy

/** Ordo PDF as its own app on the home screen, like Ordo Music, Video and Images: the launcher aliases point here. */
class PdfLauncherActivity : AppActivity(), PageActivity, AppAccentActivity {
    override val appAccent get() = Settings.PDF_ACCENT

    override fun onCreate(savedInstanceState: Bundle?) {
        supportFragmentManager.registerFragmentLifecycleCallbacks(PdfDialogSecrecy(), true)
        super.onCreate(savedInstanceState)
        // Calls ensureSubDecor().
        findViewById<View>(android.R.id.content)
        if (savedInstanceState == null) supportFragmentManager.commit { add<PdfHomeFragment>(android.R.id.content) }
    }
}

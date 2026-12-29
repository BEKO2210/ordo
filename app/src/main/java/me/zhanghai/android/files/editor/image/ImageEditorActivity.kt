/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatDelegate
import androidx.fragment.app.commit
import java8.nio.file.Path
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.util.extraPath

class ImageEditorActivity : AppActivity(), NightModeHelper.OnNightModeChangedListener {
    // Both designs lie on the picture's own dark ground at any time of day: by day the accent was the deep one of a light
    // screen, hard to see on it.
    override fun getDelegate(): AppCompatDelegate = super.getDelegate().also {
        if (it.localNightMode != AppCompatDelegate.MODE_NIGHT_YES) it.localNightMode = AppCompatDelegate.MODE_NIGHT_YES
    }

    override fun onNightModeChangedFromHelper(nightMode: Int) = Unit

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val path = intent.extraPath
        if (path == null || !path.isLinuxPath || me.zhanghai.android.files.vault.VaultProvider.isVault(path)) { finish(); return }
        if (savedInstanceState == null) supportFragmentManager.commit {
            add(android.R.id.content, ImageEditorFragment.newInstance(path.toFile().path))
        }
    }

    companion object {
        internal const val RETURN_TO_LIST = "return_to_list"
        internal const val SAVED_COPY = "saved_copy"
        fun createIntent(context: Context, path: Path) = Intent(context, ImageEditorActivity::class.java).apply { extraPath = path }
    }
}

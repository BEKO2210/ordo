/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.util.extraPath

/**
 * Not exported. Launcher shortcuts and PendingIntents that open a folder point here, so they carry no stamp for
 * FileListActivity (which is exported); the stamp is made here, in the running process, and works once.
 * Only the system or Ordo itself can start this activity, another app cannot.
 */
class FileListLaunchActivity : AppActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val path = intent.extraPath
        if (path == null) {
            finish()
            return
        }
        lifecycleScope.launch {
            ShortcutTasks.open(this@FileListLaunchActivity, "folder:${path.toUri()}") {
                FileListActivity.createViewIntent(path)
            }
            finish()
        }
    }
}

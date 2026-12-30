/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.os.Bundle
import android.view.View
import androidx.fragment.app.commitNow
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.putArgs

class VolumeAccessDialogActivity : AppActivity() {
    private val args by args<VolumeAccessDialogFragment.Args>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Calls ensureSubDecor().
        findViewById<View>(android.R.id.content)
        if (savedInstanceState == null) {
            supportFragmentManager.commitNow { add(VolumeAccessDialogFragment().putArgs(args), TAG) }
        }
    }

    override fun onDestroy() {
        super.onDestroy()

        if (isFinishing) {
            (supportFragmentManager.findFragmentByTag(TAG) as VolumeAccessDialogFragment?)?.notifyListenerOnce(false)
        }
    }

    companion object {
        private val TAG = VolumeAccessDialogFragment::class.java.name
    }
}

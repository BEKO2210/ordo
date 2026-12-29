/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.app.Activity
import android.app.ActivityManager
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.util.startActivitySafe

internal object ShortcutTasks {
    const val EXTRA_KEY = "me.zhanghai.android.files.extra.SHORTCUT_WINDOW"
    private val launchMutex = Mutex()

    /** The window of [key] comes back as it was; with [fresh] what was asked for is opened on top of it. */
    suspend fun open(activity: Activity, key: String, fresh: Boolean = false, createIntent: () -> Intent) {
        launchMutex.withLock {
            if (!resume(activity, key, if (fresh) createIntent().putExtra(EXTRA_KEY, key) else null)) {
                activity.startActivitySafe(createIntent().apply {
                    putExtra(EXTRA_KEY, key)
                    if (data == null) setDataAndType(Uri.fromParts("ordo-shortcut", key, null), type)
                    flags = flags and (Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or
                        Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_RETAIN_IN_RECENTS).inv()
                    addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
                })
            }
        }
    }

    suspend fun resume(activity: Activity, key: String, onTop: Intent? = null): Boolean = withContext(Dispatchers.IO) {
        try {
            val existing = activity.getSystemService(ActivityManager::class.java).appTasks.firstOrNull {
                val info = it.taskInfo ?: return@firstOrNull false
                info.numActivities > 0 && info.baseIntent.getStringExtra(EXTRA_KEY) == key
            } ?: return@withContext false
            // Bringing the task forward keeps editors and selections above its root intact.
            if (onTop == null) existing.moveToFront() else existing.startActivity(activity, onTop, null)
            true
        } catch (e: IllegalArgumentException) {
            // Its window closed meanwhile: opened anew.
            e.printStackTrace()
            false
        } catch (e: SecurityException) {
            e.printStackTrace()
            false
        }
    }
}

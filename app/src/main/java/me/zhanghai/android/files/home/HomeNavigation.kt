/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.util.activity
import me.zhanghai.android.files.util.startActivitySafe

/** What a screen ends before it is left for Home, such as a selection or the vault. True where there is no way home: a picker. */
interface HomeNavigationGuard {
    fun onHomeNavigation(): Boolean
}

fun goHome(context: Context) {
    val activity = context.activity as? FragmentActivity
    if ((activity as? HomeNavigationGuard)?.onHomeNavigation() == true) return
    if (activity?.supportFragmentManager?.fragments?.asReversed()?.any {
            it.isVisible && (it as? HomeNavigationGuard)?.onHomeNavigation() == true
        } == true) return
    val intent = Intent(context, HomeActivity::class.java).setAction(HomeActivity.ACTION_HOME)
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
    if (activity is HomeNavigationActivity) {
        activity.startActivitySafe(intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        return
    }
    if (activity == null) {
        context.startActivitySafe(Intent(context, HomeNavigationActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return
    }
    val homes = HomeActivity.instances.toList()
    activity.lifecycleScope.launch {
        val homeInTask = try {
            withContext(Dispatchers.IO) {
                val taskId = activity.taskId
                homes.any { !it.isFinishing && it.taskId == taskId } ||
                    activity.getSystemService(ActivityManager::class.java).appTasks.any {
                        val info = it.taskInfo ?: return@any false
                        val names = listOfNotNull(info.baseActivity?.className, info.baseIntent?.component?.className)
                        val id = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) info.taskId else info.id
                        id == taskId && names.any { name -> name == HomeActivity::class.java.name ||
                            name == HomeNavigationActivity::class.java.name ||
                            name.startsWith("me.zhanghai.android.files.launcher.Home") }
                    }
            }
        } catch (e: IllegalArgumentException) {
            // A window closed meanwhile: the way over the main task always works.
            e.printStackTrace()
            false
        } catch (e: SecurityException) {
            e.printStackTrace()
            false
        }
        if (homeInTask) {
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            activity.lifecycle.withStarted { activity.startActivitySafe(intent) }
        } else {
            activity.lifecycle.withStarted {
                activity.startActivitySafe(Intent(context, HomeNavigationActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }
}

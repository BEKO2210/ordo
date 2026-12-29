/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.content.Intent
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.commit
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withStarted
import androidx.lifecycle.withResumed
import kotlinx.coroutines.launch
import java.util.Collections
import java.util.WeakHashMap
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat

class HomeActivity : AppActivity() {
    private var waitingForOnboarding = false
    private var explicitHome = false
    private var homeRequested = false
    private val onboarding = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        waitingForOnboarding = false
        showHome()
    }
    private val defaultFolder = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        lifecycleScope.launch {
            lifecycle.withResumed { if (!explicitHome) finish() }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && !isTaskRoot && intent.action == Intent.ACTION_MAIN) {
            // The app icon over a window that did not start with it (Home from a shortcut's folder): only brought to the front.
            finish()
            return
        }
        instances.add(this)
        explicitHome = savedInstanceState?.getBoolean(STATE_EXPLICIT_HOME) ?: (intent.action == ACTION_HOME)
        if (!explicitHome && !Settings.SHOW_HOME_ON_START.valueCompat) {
            if (savedInstanceState == null) defaultFolder.launch(Intent(this, FileListActivity::class.java))
            return
        }
        waitingForOnboarding = savedInstanceState?.getBoolean(STATE_ONBOARDING) == true
        ensureHome()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_HOME) {
            setIntent(intent)
            explicitHome = true
            ensureHome()
        }
    }

    private fun ensureHome() {
        if (!homeRequested && !waitingForOnboarding && supportFragmentManager.findFragmentById(android.R.id.content) == null) {
            homeRequested = true
            lifecycleScope.launch {
                val done = OnboardingActivity.isDone(applicationContext)
                lifecycle.withStarted {
                    if (done) {
                        showHome()
                    } else {
                        waitingForOnboarding = true
                        onboarding.launch(Intent(this@HomeActivity, OnboardingActivity::class.java))
                    }
                }
            }
        }
    }

    private fun showHome() {
        homeRequested = true
        if (supportFragmentManager.findFragmentById(android.R.id.content) == null) {
            supportFragmentManager.commit { add(android.R.id.content, HomeFragment()) }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_ONBOARDING, waitingForOnboarding)
        outState.putBoolean(STATE_EXPLICIT_HOME, explicitHome)
    }

    override fun onDestroy() {
        instances.remove(this)
        super.onDestroy()
    }

    companion object {
        internal val instances: MutableSet<HomeActivity> = Collections.newSetFromMap(WeakHashMap<HomeActivity, Boolean>())
        private const val STATE_ONBOARDING = "onboarding"
        private const val STATE_EXPLICIT_HOME = "explicit_home"
        const val ACTION_HOME = "me.zhanghai.android.files.intent.action.HOME"
    }
}

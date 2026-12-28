/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.vault

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import java.io.FileNotFoundException
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.viewer.video.vault.VaultVideos

internal object VaultSession {
    private val worker = Handler(HandlerThread("VaultSession").apply { start() }.looper)
    private val main = Handler(Looper.getMainLooper())
    private var deadline = 0L
    private var generation = 0L
    private var onLocked: (() -> Unit)? = null
    // Accessed only on worker; registration belongs to the current session.
    private var receiverContext: Context? = null
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) lock()
        }
    }
    private val timeout = Runnable { isValid() }

    @Synchronized
    fun unlock(onLocked: () -> Unit) {
        lock()
        deadline = Long.MAX_VALUE
        this.onLocked = onLocked
        val current = ++generation
        worker.post {
            synchronized(this) {
                if (current != generation) return@post
            }
            val context = application
            // SCREEN_OFF is a protected system broadcast. Platform registration works on
            // older Android too, without AndroidX's extra application permission.
            context.registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_OFF), null, worker)
            receiverContext = context
            val locked = context.getSystemService(KeyguardManager::class.java).isDeviceLocked
            synchronized(this) {
                if (current == generation && locked) lock()
            }
        }
    }

    @Synchronized
    fun viewerStarted() {
        if (!isValid()) return
        deadline = SystemClock.elapsedRealtime() + VIEWER_TIMEOUT_MILLIS
        worker.removeCallbacks(timeout)
        worker.postDelayed(timeout, VIEWER_TIMEOUT_MILLIS)
    }

    @Synchronized
    fun returnedToVault() {
        if (!isValid()) return
        deadline = Long.MAX_VALUE
        worker.removeCallbacks(timeout)
    }

    @Synchronized
    fun isValid(): Boolean {
        if (deadline == 0L) return false
        if (SystemClock.elapsedRealtime() < deadline) return true
        lock()
        return false
    }

    fun requireAccess() {
        if (!isValid()) throw FileNotFoundException("Vault session ended")
        if (application.getSystemService(KeyguardManager::class.java).isDeviceLocked) lock()
        if (!isValid()) throw FileNotFoundException("Vault session ended")
    }

    @Synchronized
    fun lock() {
        deadline = 0L
        val current = ++generation
        worker.removeCallbacks(timeout)
        worker.post {
            receiverContext?.let { context ->
                try {
                    context.unregisterReceiver(receiver)
                } catch (_: IllegalArgumentException) {
                    // The context may already have disposed its receivers.
                }
                receiverContext = null
            }
        }
        VaultProvider.revokeAll(deferClose = true)
        VaultVideos.revokeAll(deferClose = true)
        val callback = onLocked
        onLocked = null
        if (callback != null) main.post {
            synchronized(this) {
                if (generation == current) callback()
            }
        }
    }

    fun closeLater(close: () -> Unit) {
        worker.post(close)
    }

    private const val VIEWER_TIMEOUT_MILLIS = 2 * 60 * 1000L
}

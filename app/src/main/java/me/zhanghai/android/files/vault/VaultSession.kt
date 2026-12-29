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
import android.view.View
import androidx.activity.ComponentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import java.io.FileNotFoundException
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.viewer.video.vault.VaultVideos

internal object VaultSession {
    private val worker = Handler(HandlerThread("VaultSession").apply { start() }.looper)
    private val main = Handler(Looper.getMainLooper())
    private var unlocked = false
    private var generation = 0L
    private val listeners = mutableSetOf<() -> Unit>()
    // Accessed only on worker; registration belongs to the current session.
    private var receiverContext: Context? = null
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) lock()
        }
    }

    @Synchronized
    fun unlock(onLocked: () -> Unit): Long {
        lock()
        unlocked = true
        listeners.add(onLocked)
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
        return current
    }

    @Synchronized
    fun current(): Long? = generation.takeIf { unlocked }

    @Synchronized
    fun watch(close: () -> Unit): Long? = current()?.also { listeners.add(close) }

    @Synchronized
    fun unwatch(close: () -> Unit) {
        listeners.remove(close)
    }

    @Synchronized
    fun lockIfCurrent(session: Long?) {
        if (session == generation) lock()
    }

    @Synchronized
    fun isValid(): Boolean = unlocked

    fun requireAccess() {
        if (!isValid()) throw FileNotFoundException("Vault session ended")
        if (application.getSystemService(KeyguardManager::class.java).isDeviceLocked) lock()
        if (!isValid()) throw FileNotFoundException("Vault session ended")
    }

    @Synchronized
    fun lock() {
        val wasUnlocked = unlocked
        unlocked = false
        ++generation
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
        // A later unlock cannot cancel the notification for the windows of this session.
        val expired = listeners.toList()
        listeners.clear()
        if (expired.isNotEmpty()) main.post { expired.forEach { it() } }
        if (wasUnlocked) clearDecodedImages()
    }

    fun closeLater(close: () -> Unit) {
        worker.post(close)
    }

}

/** A decoded page can still be on screen after the provider has revoked its descriptor. */
internal fun ComponentActivity.closeOnVaultLock() {
    val close = {
        if (!isDestroyed) {
            window.decorView.visibility = View.INVISIBLE
            finish()
        }
    }
    val session = VaultSession.watch(close)
    lifecycle.addObserver(object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            if (session == null || session != VaultSession.current()) close()
        }

        override fun onDestroy(owner: LifecycleOwner) {
            VaultSession.unwatch(close)
        }
    })
}

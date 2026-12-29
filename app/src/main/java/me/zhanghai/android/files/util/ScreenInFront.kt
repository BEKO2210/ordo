/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.util

import android.app.Activity
import android.os.Handler
import android.os.Looper
import com.google.android.material.snackbar.Snackbar
import me.zhanghai.android.files.app.application

internal const val UNDO_MILLIS = 8_000

/**
 * Ordo's screens in front from now on, for a result that is ready when [origin] has turned or was left. For as long
 * as Undo is offered, a screen that takes over (turned again, another one opened) shows it too.
 */
internal class ScreenInFront(
    origin: Activity, private var onEnd: (() -> Unit)? = null
) : SimpleActivityLifecycleCallbacks {
    // Two in split screen.
    private val inFront = mutableListOf(origin)
    private var result: ((Activity) -> Snackbar)? = null
    private var shownOn: Activity? = null
    // Material holds one that waits for another to go only weakly: a garbage collection meanwhile, and it never shows.
    private var snackbar: Snackbar? = null

    init {
        application.registerActivityLifecycleCallbacks(this)
    }

    /** Shows it there at once, or on the next screen when Ordo is in the background. */
    fun show(result: (Activity) -> Snackbar) {
        this.result = result
        inFront.lastOrNull()?.let(::deliver)
    }

    override fun onActivityResumed(activity: Activity) {
        if (activity !in inFront) inFront += activity
        deliver(activity)
    }

    override fun onActivityPaused(activity: Activity) {
        inFront -= activity
    }

    private fun deliver(activity: Activity) {
        val result = result ?: return
        if (activity === shownOn) return
        if (shownOn == null) Handler(Looper.getMainLooper()).postDelayed(::end, UNDO_MILLIS.toLong())
        shownOn = activity
        snackbar = result(activity).addCallback(object : Snackbar.Callback() {
            override fun onDismissed(snackbar: Snackbar, event: Int) {
                // Manual is also what the end of its screen counts as.
                if (event != DISMISS_EVENT_MANUAL && activity === shownOn) end()
            }
        })
    }

    fun end() {
        result = null
        shownOn = null
        snackbar?.dismiss()
        snackbar = null
        inFront.clear()
        application.unregisterActivityLifecycleCallbacks(this)
        onEnd?.invoke()
        onEnd = null
    }
}

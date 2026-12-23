/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.about

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.view.View
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.createViewAppInMarket
import me.zhanghai.android.files.util.createViewIntent
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.util.withChooser

/**
 * Rating, sharing and feedback without any Play library (Ordo stays free of proprietary code): a store link, the
 * system share sheet and the public issue tracker. Plus one gentle rating hint, shown at most once ever.
 */
object RateOrdo {
    /** The released app's id; the dev build has its own id that is not in the store. */
    private const val PACKAGE = "com.beko2210.ordo"
    const val WEB_URL = "https://play.google.com/store/apps/details?id=$PACKAGE"
    private const val ISSUES_URL = "https://github.com/BEKO2210/ordo/issues/new"

    const val MIN_DAYS = 7
    const val MIN_SUCCESSES = 20
    private const val DAY_MS = 24L * 60 * 60 * 1000
    // Long enough to read the sentence and decide; the stock long snackbar is gone after under three seconds.
    internal const val HINT_DURATION_MS = 10_000
    // How long the hint has to stand on the screen uncovered before it counts as seen.
    internal const val HINT_SEEN_MS = 3_000L

    internal const val PREFS = "rate_hint"
    internal const val KEY_FIRST = "first"
    internal const val KEY_SUCCESSES = "successes"
    private const val KEY_SHOWN = "shown"

    /** Due once: a week after the first counted use (see [recordSuccess]) and at the 20th one. */
    fun isDue(now: Long, firstUse: Long, successes: Int, shown: Boolean): Boolean =
        !shown && firstUse > 0 && successes >= MIN_SUCCESSES && now - firstUse >= MIN_DAYS * DAY_MS

    /**
     * One use of Ordo that worked: a file operation that finished without an error, a picture shown in the image
     * viewer, a song or a video that started to play. Only counts, never shows anything. Reads the preferences, so
     * not for the main thread.
     */
    @Synchronized
    fun recordSuccess(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_SHOWN, false)) return
        prefs.edit().apply {
            if (!prefs.contains(KEY_FIRST)) putLong(KEY_FIRST, System.currentTimeMillis())
            putInt(KEY_SUCCESSES, prefs.getInt(KEY_SUCCESSES, 0) + 1)
        }.apply()
    }

    /** Whether the hint is due now; marks nothing, so a hint that could not be shown stays due. */
    fun isDueNow(context: Context): Boolean = isDueNow(PrefsStore(context))

    /** Called once the hint was seen: it never comes back. */
    fun markShown(context: Context) = markShown(PrefsStore(context))

    internal fun isDueNow(store: Store): Boolean = isDue(
        System.currentTimeMillis(), store.getLong(KEY_FIRST), store.getInt(KEY_SUCCESSES), store.getBoolean(KEY_SHOWN)
    )

    internal fun markShown(store: Store) = store.putBoolean(KEY_SHOWN, true)

    /** Where the preferences are read and written off the main thread. Test seam: the app never changes it. */
    internal var io: CoroutineDispatcher = Dispatchers.IO

    /**
     * Shows the hint in [view] of [fragment] if it is due: once ever, and never on top of a dialog or sheet (players
     * are their own activities, so their callers are not resumed). The snackbar stays above [anchor], if there is one.
     *
     * The hint is spent only once it was seen: it stood on the resumed screen for [HINT_SEEN_MS] with no dialog over
     * it, or the user swiped it away or tapped its action before that. Anything else leaves it due.
     */
    fun showHintIfDue(fragment: Fragment, view: View, anchor: () -> View?) {
        // One hint per screen at a time, from the check until it is known whether it was seen. The job is kept on the
        // view and ends with it. Not a flag in this object: if its release ever fails to run, it stays set and no
        // screen can show the hint again.
        if ((view.getTag(R.id.rate_hint_job) as? Job)?.isActive == true) return
        val appContext = view.context.applicationContext
        val job = fragment.viewLifecycleOwner.lifecycleScope.launch {
            // The preferences are read off the main thread; the screen may have been left meanwhile.
            if (!withContext(io) { isDueNow(appContext) } || !fragment.isInFront()) return@launch
            val dismissed = CompletableDeferred<Int>()
            val snackbar = Snackbar.make(view, R.string.rate_hint_text, HINT_DURATION_MS)
                .apply { anchor()?.let { anchorView = it } }
                .setAction(R.string.rate_hint_action) {
                    openStore(it.context)
                    // Whoever taps it has seen it, also after the three seconds below have passed without a mark
                    // (a dialog was in front then).
                    markShown(appContext)
                }
                .addCallback(object : Snackbar.Callback() {
                    override fun onDismissed(transientBottomBar: Snackbar, event: Int) {
                        dismissed.complete(event)
                    }
                })
            snackbar.show()
            val event = withTimeoutOrNull(HINT_SEEN_MS) { dismissed.await() }
            val seen = if (event == null) {
                snackbar.isShown && fragment.isInFront()
            } else {
                // Another snackbar or a screen that closed took it away; only the user's own hand counts.
                event == Snackbar.Callback.DISMISS_EVENT_SWIPE || event == Snackbar.Callback.DISMISS_EVENT_ACTION
            }
            // Written only now: if the app dies in between, the hint is shown again rather than lost.
            if (seen) withContext(io + NonCancellable) { markShown(appContext) }
        }
        view.setTag(R.id.rate_hint_job, job)
    }

    /**
     * Resumed, and no dialog or sheet of this screen is open. The fragment's own state, not its view lifecycle's:
     * that one is still STARTED inside onResume, where this is asked when the preferences answer at once.
     */
    private fun Fragment.isInFront(): Boolean =
        isResumed && (parentFragmentManager.fragments + childFragmentManager.fragments)
            .none { it is DialogFragment && it.isAdded }

    internal interface Store {
        fun getLong(key: String): Long
        fun getInt(key: String): Int
        fun getBoolean(key: String): Boolean
        fun putBoolean(key: String, value: Boolean)
    }

    private class PrefsStore(context: Context) : Store {
        private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        override fun getLong(key: String) = prefs.getLong(key, 0)
        override fun getInt(key: String) = prefs.getInt(key, 0)
        override fun getBoolean(key: String) = prefs.getBoolean(key, false)
        override fun putBoolean(key: String, value: Boolean) = prefs.edit().putBoolean(key, value).apply()
    }

    /** The store app if one is installed, otherwise the store page in the browser. */
    fun openStore(context: Context) {
        try {
            context.startActivity(Intent::class.createViewAppInMarket(PACKAGE))
        } catch (e: ActivityNotFoundException) {
            context.startActivitySafe(Uri.parse(WEB_URL).createViewIntent())
        }
    }

    /** The share sheet with a short text the receiving app lets the user edit before sending. */
    fun share(context: Context) {
        val intent = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, context.getString(R.string.settings_share_text, WEB_URL))
        context.startActivitySafe(intent.withChooser(context.getString(R.string.settings_share_title)))
    }

    /** A new public issue, prefilled with version and device type only: no names, files or accounts. */
    fun reportIssue(context: Context) {
        val body = context.getString(
            R.string.settings_feedback_body, BuildConfig.VERSION_NAME, "${Build.MANUFACTURER} ${Build.MODEL}",
            Build.VERSION.RELEASE
        )
        val uri = Uri.parse(ISSUES_URL).buildUpon().appendQueryParameter("body", body).build()
        context.startActivitySafe(uri.createViewIntent())
    }
}

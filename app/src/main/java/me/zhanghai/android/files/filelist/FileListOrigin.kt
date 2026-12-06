/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.content.Intent
import java.util.UUID

/**
 * Tells the intents Ordo starts its own file list with from those of other apps (FileListActivity is exported).
 * An own start carries a one-time nonce made in this process; [admit] consumes it when the activity starts and the
 * fragment then sees the process token, which is only ever kept inside the process (the activity's arguments).
 * So no intent that leaves the process (launcher shortcut, PendingIntent) holds anything that works twice or
 * after a restart: those point at the not exported [FileListLaunchActivity], which makes the nonce when it runs.
 * `callingPackage` cannot tell: FLAG_ACTIVITY_FORWARD_RESULT lets another app pass on a result as if Ordo asked.
 */
internal object FileListOrigin {
    const val EXTRA = "me.zhanghai.android.files.extra.OWN_START"

    private const val MAX_PENDING = 64

    internal val token = UUID.randomUUID().toString()

    private val pending = LinkedHashSet<String>()

    fun stamp(intent: Intent): Intent = intent.putExtra(EXTRA, newNonce())

    internal fun newNonce(): String = UUID.randomUUID().toString().also {
        synchronized(pending) {
            pending.add(it)
            // Nonces of intents that never started stay few: drop the oldest.
            while (pending.size > MAX_PENDING) {
                pending.remove(pending.first())
            }
        }
    }

    /** True once for a nonce [newNonce] made; a forged, repeated or missing value is false. */
    internal fun consume(nonce: String?): Boolean =
        nonce != null && synchronized(pending) { pending.remove(nonce) }

    /**
     * What the activity hands its fragment: a copy that holds the process token if the intent's nonce was valid, and
     * no stamp at all otherwise (including a forged token).
     */
    fun admit(intent: Intent): Intent {
        val own = consume(intent.getStringExtra(EXTRA))
        return Intent(intent).apply {
            removeExtra(EXTRA)
            if (own) putExtra(EXTRA, token)
        }
    }

    fun isOwn(intent: Intent): Boolean = isOwn(intent.getStringExtra(EXTRA))

    fun isOwn(value: String?): Boolean = value != null && value == token
}

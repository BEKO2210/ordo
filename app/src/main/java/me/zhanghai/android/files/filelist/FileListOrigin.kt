/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.content.Intent
import java.util.UUID

/**
 * Tells the intents Ordo starts its own file list with from those of other apps (FileListActivity is exported).
 * The stamp is a random value made when the process starts and never leaves it, so another app cannot forge it.
 * `callingPackage` cannot tell: FLAG_ACTIVITY_FORWARD_RESULT lets another app pass on a result as if Ordo asked.
 */
internal object FileListOrigin {
    const val EXTRA = "me.zhanghai.android.files.extra.OWN_START"

    internal val token = UUID.randomUUID().toString()

    fun stamp(intent: Intent): Intent = intent.putExtra(EXTRA, token)

    fun isOwn(intent: Intent): Boolean = isOwn(intent.getStringExtra(EXTRA))

    fun isOwn(value: String?): Boolean = value != null && value == token
}

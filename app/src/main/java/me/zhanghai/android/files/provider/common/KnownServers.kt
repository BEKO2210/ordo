/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import androidx.core.util.AtomicFile
import java.io.File
import java.io.IOException
import java.util.Properties
import me.zhanghai.android.files.app.application

/** The keys or certificates remembered per server (trust on first use). Kept outside backups, next to the vault keyset. */
internal class KnownServers(private val fileName: String) {
    private val file: File
        get() = File(application.noBackupFilesDir, fileName)

    /**
     * Throws when there is a record that cannot be read. It must not look like an empty one: every server would count
     * as new, and a changed key would be accepted and remembered.
     */
    @Throws(IOException::class)
    fun load(): Properties {
        val known = Properties()
        // AtomicFile of older versions kept the last good record as ".bak" while it wrote; openRead() brings it back.
        if (!file.exists() && !File(file.path + ".bak").exists()) return known
        try {
            AtomicFile(file).openRead().use { known.load(it) }
        } catch (e: IllegalArgumentException) {
            throw IOException("Damaged record of known servers", e)
        }
        return known
    }

    /** A failed write is only logged: the server is asked for again next time, the connection itself is first use. */
    fun save(known: Properties) {
        val atomic = AtomicFile(file)
        val stream = try {
            atomic.startWrite()
        } catch (e: IOException) {
            e.printStackTrace()
            return
        }
        try {
            known.store(stream, null)
            atomic.finishWrite(stream)
        } catch (e: IOException) {
            atomic.failWrite(stream)
            e.printStackTrace()
        }
    }
}

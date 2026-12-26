/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.util

import android.os.StrictMode
import android.util.Log
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import me.zhanghai.android.files.app.application

/**
 * Unsaved input too large for the saved state (about 1 MB for everything), as files in the app's cache. The saved state
 * holds the file's name. It is deleted when the screen is left; one nobody came back for goes after a week.
 */
internal class LargeDrafts(private val directoryName: String) {
    /** Returns the name to keep. For onSaveInstanceState: written at once, since the process may end right after. */
    fun write(text: String, previousName: String?): String? = StrictMode::class.withDiskAccessAllowed {
        var output: File? = null
        try {
            val directory = File(application.cacheDir, directoryName)
            if (!directory.exists() && !directory.mkdirs()) throw IOException("Cannot create $directory")
            val cutoff = System.currentTimeMillis() - MAX_AGE_MILLIS
            directory.listFiles()?.filter { it.isFile && it.lastModified() < cutoff }?.forEach { it.delete() }
            val file = File(directory, "${UUID.randomUUID()}.draft")
            output = file
            file.writeText(text)
            delete(previousName)
            file.name
        } catch (e: Exception) {
            output?.delete()
            Log.w("LargeDrafts", "Could not keep unsaved input", e)
            // The draft written before is better than none.
            previousName
        }
    }

    fun read(name: String?): String? {
        val file = file(name) ?: return null
        return StrictMode::class.withDiskAccessAllowed {
            try {
                file.readText()
            } catch (e: Exception) {
                Log.w("LargeDrafts", "Could not read unsaved input", e)
                null
            }
        }
    }

    fun delete(name: String?) {
        val file = file(name) ?: return
        StrictMode::class.withDiskAccessAllowed { file.delete() }
    }

    private fun file(name: String?): File? =
        if (name != null && NAME.matches(name)) File(File(application.cacheDir, directoryName), name) else null

    private companion object {
        private val NAME = Regex("[0-9a-f-]+\\.draft")
        private val MAX_AGE_MILLIS = TimeUnit.DAYS.toMillis(7)
    }
}

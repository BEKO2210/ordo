/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import android.util.Base64
import java.io.File
import java.io.IOException
import me.zhanghai.android.files.provider.linux.LinuxCopyMove

// A full volume can still allow directory entries. Store short recovery records in names alone.
internal object NameRecord {
    private const val FLAGS = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING

    fun create(directory: File, text: String) {
        if (!directory.mkdir()) throw IOException("Cannot create $directory")
        try {
            val parts = Base64.encodeToString(text.toByteArray(), FLAGS).chunked(220)
            for ((index, part) in parts.withIndex()) {
                if (!File(directory, "$index-${parts.size}-$part").createNewFile()) throw IOException("Record exists")
            }
            LinuxCopyMove.syncDirectoryOf("$directory/")
            LinuxCopyMove.syncDirectoryOf(directory.path)
        } catch (e: IOException) {
            if (!remove(directory)) e.addSuppressed(IOException("Cannot remove $directory"))
            throw e
        }
    }

    fun read(directory: File): String {
        val names = directory.list() ?: throw IOException("Cannot read $directory")
        if (names.isEmpty() || names.size > 256) throw IOException("Invalid record")
        val ordered = names.sortedBy { it.substringBefore('-').toIntOrNull() }
        val text = ordered.mapIndexed { index, name ->
            val prefix = "$index-${names.size}-"
            if (!name.startsWith(prefix)) throw IOException("Incomplete record")
            name.removePrefix(prefix)
        }.joinToString("")
        return try {
            Base64.decode(text, FLAGS).decodeToString()
        } catch (e: IllegalArgumentException) {
            throw IOException("Invalid record", e)
        }
    }

    fun remove(directory: File): Boolean {
        if (java.nio.file.Files.isSymbolicLink(directory.toPath())) return false
        val parts = directory.listFiles() ?: return false
        val name = Regex("[0-9]+-[0-9]+-[A-Za-z0-9_-]+")
        if (parts.any { !name.matches(it.name) || java.nio.file.Files.isSymbolicLink(it.toPath()) ||
                it.length() != 0L || !it.isFile }) return false
        for (file in parts) if (!file.delete()) return false
        return directory.delete()
    }
}

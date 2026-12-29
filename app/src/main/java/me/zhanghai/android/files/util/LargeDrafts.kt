/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.util

import android.os.StrictMode
import android.util.Log
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.TimeUnit
import me.zhanghai.android.files.app.application

/**
 * Unsaved input too large for the saved state (about 1 MB for everything), as files in the app's cache. The saved state
 * holds the file's name. It is deleted when the screen is left; one nobody came back for goes after [maxAgeMillis], a week
 * unless said otherwise (null: never).
 */
internal class LargeDrafts(
    private val directoryName: String, private val maxAgeMillis: Long? = TimeUnit.DAYS.toMillis(7),
    private val parent: () -> File = { application.cacheDir }
) {
    /** Returns the name to keep. For onSaveInstanceState: written at once, since the process may end right after. */
    fun write(text: String, previousName: String?): String? = StrictMode::class.withDiskAccessAllowed {
        var output: File? = null
        try {
            val directory = File(parent(), directoryName)
            if (!directory.exists() && !directory.mkdirs()) throw IOException("Cannot create $directory")
            val cutoff = maxAgeMillis?.let { System.currentTimeMillis() - it } ?: Long.MIN_VALUE
            directory.listFiles()?.filter { it.isFile && it.lastModified() < cutoff }?.forEach { it.delete() }
            val file = File(directory, "${UUID.randomUUID()}.draft")
            output = file
            file.writeBytes(encode(text))
            delete(previousName)
            file.name
        } catch (e: Exception) {
            output?.delete()
            Log.w("LargeDrafts", "Could not keep unsaved input", e)
            // The draft written before is better than none.
            previousName
        }
    }

    fun newName(): String = "${UUID.randomUUID()}.draft"

    fun replace(name: String, text: String) {
        val file = requireNotNull(file(name))
        val directory = file.parentFile!!
        java.nio.file.Files.createDirectories(directory.toPath())
        val cutoff = maxAgeMillis?.let { System.currentTimeMillis() - it } ?: Long.MIN_VALUE
        directory.listFiles()?.filter { it != file && it.isFile && it.lastModified() < cutoff }?.forEach { it.delete() }
        me.zhanghai.android.files.provider.common.withPartFile(directory) { part ->
            part.outputStream().use { output ->
                output.write(encode(text))
                output.fd.sync()
            }
            java.nio.file.Files.move(part.toPath(), file.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
    }

    fun readRequired(name: String): String = decode(requireNotNull(file(name)).readBytes())

    fun read(name: String?): String? {
        val file = file(name) ?: return null
        return StrictMode::class.withDiskAccessAllowed {
            try {
                decode(file.readBytes())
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

    // Android looks at the disk to name the cache.
    private fun file(name: String?): File? = StrictMode::class.withDiskAccessAllowed {
        if (name != null && NAME.matches(name)) File(File(parent(), directoryName), name) else null
    }

    fun names(): List<String> = File(parent(), directoryName).list().orEmpty().filter(NAME::matches)

    private companion object {
        // No UTF-8 begins with it. What follows are the characters as they are: half of an emoji has no UTF-8.
        private const val RAW: Byte = -1

        private fun encode(text: String): ByteArray {
            if (Charsets.UTF_8.newEncoder().canEncode(text)) return text.toByteArray(Charsets.UTF_8)
            return ByteBuffer.allocate(1 + 2 * text.length).put(RAW).apply { asCharBuffer().put(text) }.array()
        }

        private fun decode(bytes: ByteArray): String =
            if (bytes.firstOrNull() != RAW) bytes.toString(Charsets.UTF_8)
            else ByteBuffer.wrap(bytes, 1, bytes.size - 1).asCharBuffer().toString()

        private val NAME = Regex("[0-9a-f-]+\\.draft")
    }
}

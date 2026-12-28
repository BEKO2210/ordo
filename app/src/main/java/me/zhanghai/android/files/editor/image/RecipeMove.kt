/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import java.io.File
import java.io.IOException
import java.util.UUID
import java8.nio.file.Files
import java8.nio.file.LinkOption
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.StandardCopyOption
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.NameRecord
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import org.json.JSONArray
import org.json.JSONException

internal class RecipeMove(private val picture: Path, private val destination: Path) {
    private class Published(val from: Path, val to: Path, val record: File?, val oldKey: Any?, val newKey: Any?)
    private val published = mutableListOf<Published>()

    fun copied(from: Path, to: Path, oldKey: Any?) {
        published.add(Published(from, to, null, oldKey, key(to)))
    }

    fun withoutSpace(from: Path, to: Path) {
        val oldKey = key(from)
        try {
            Files.createLink(to, from)
            published.add(Published(from, to, null, oldKey, oldKey))
            return
        } catch (e: IOException) {
            if (e is java.io.InterruptedIOException || !Files.notExists(to, LinkOption.NOFOLLOW_LINKS)) throw e
        } catch (_: UnsupportedOperationException) {
            // Shared Android storage usually refuses hard links.
        }
        val record = File(application.noBackupFilesDir, PREFIX + UUID.randomUUID())
        NameRecord.create(record, JSONArray(listOf(
            picture.toString(), destination.toString(), from.toString(), to.toString(), oldKey.toString(), key(picture).toString()
        )).toString())
        try {
            from.moveTo(to, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: IOException) {
            if (Files.exists(from, LinkOption.NOFOLLOW_LINKS) && !NameRecord.remove(record)) {
                e.addSuppressed(IOException("Cannot remove $record"))
            }
            throw e
        }
        published.add(Published(from, to, record, oldKey, oldKey))
    }

    fun rollback(error: Exception): Boolean {
        var complete = true
        for (file in published.asReversed()) {
            try {
                if (file.newKey == null || key(file.to) != file.newKey) throw FileInUseException(file.to.toString())
                if (file.record == null) {
                    if (file.oldKey == null || key(file.from) != file.oldKey) throw FileInUseException(file.from.toString())
                    file.to.delete()
                } else {
                    file.to.moveTo(file.from, StandardCopyOption.ATOMIC_MOVE)
                    LinuxCopyMove.syncDirectoryOf(file.from.toString())
                    forget(file.record)
                }
            } catch (e: IOException) {
                complete = false
                error.addSuppressed(e)
                ImageFileUnits.report(picture, e)
            }
        }
        return complete
    }

    fun finish() {
        for (file in published) {
            try {
                if (file.newKey == null || key(file.to) != file.newKey) throw FileInUseException(file.to.toString())
                if (file.record == null) {
                    if (file.oldKey == null || key(file.from) != file.oldKey) throw FileInUseException(file.from.toString())
                    file.from.delete()
                } else forget(file.record)
            } catch (e: IOException) {
                ImageFileUnits.report(destination, e)
            }
        }
        EditRecipeStore.invalidateLookup()
    }

    companion object {
        private const val PREFIX = "pending-recipe-"

        fun key(path: Path) =
            path.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS).fileKey()

        private fun forget(record: File) {
            if (!NameRecord.remove(record)) throw IOException("Cannot remove $record")
        }

        fun recover() {
            for (record in application.noBackupFilesDir.listFiles().orEmpty()) {
                if (!record.name.startsWith(PREFIX)) continue
                try {
                    val data = try { JSONArray(NameRecord.read(record)) } catch (e: JSONException) {
                        throw IOException("Invalid recipe move", e)
                    }
                    if (data.length() != 6) throw IOException("Incomplete recipe move")
                    val picture = Paths.get(data.getString(0))
                    val target = Paths.get(data.getString(1))
                    val from = Paths.get(data.getString(2))
                    val to = Paths.get(data.getString(3))
                    if (Files.notExists(target, LinkOption.NOFOLLOW_LINKS)) {
                        if (key(picture).toString() != data.getString(5)) throw FileInUseException(picture.toString())
                        if (Files.notExists(from, LinkOption.NOFOLLOW_LINKS)) {
                            if (key(to).toString() != data.getString(4)) throw FileInUseException(to.toString())
                            to.moveTo(from, StandardCopyOption.ATOMIC_MOVE)
                            LinuxCopyMove.syncDirectoryOf(from.toString())
                        }
                    } else if (key(target).toString() != data.getString(5)) {
                        throw FileInUseException(target.toString())
                    }
                    forget(record)
                } catch (e: IOException) {
                    ImageFileUnits.report(Paths.get(record.path), e)
                }
            }
        }
    }
}

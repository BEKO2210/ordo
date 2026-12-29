/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import android.content.Context
import android.util.Log
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.isAppPrivatePath
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.LargeDrafts
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.FilePlaceStore
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import org.json.JSONObject

/**
 * Whether Ordo may remember anything about this text once its editor is left. Not one in the vault, a hidden one, one on a server or
 * in an archive, nor one that another app handed over ([externalRoots]).
 */
internal fun mayRemember(file: Path, externalRoots: List<String>?): Boolean =
    externalRoots == null && file.isLinuxPath && "/." !in file.toString() && !application.isAppPrivatePath(file)

/** The line (from 0) each text was left at after something was written into it: "Last edited" of Ordo Text. */
internal class TextPlaceStore(context: Context) : FilePlaceStore(context, PREFERENCES_NAME, keepsStart = true) {
    companion object {
        const val PREFERENCES_NAME = "text_places"

        /** Notes that [file] was left at [line]; as a new entry only once it was [edited]. */
        fun leave(file: Path, line: Int, edited: Boolean) {
            val store = TextPlaceStore(application)
            val uri = file.toUri().toString()
            if (edited && Settings.TEXT_REMEMBER_EDITED.valueCompat) store.scheduleSave(uri, line) else store.scheduleMove(uri, line)
        }
    }
}

/** A text as it was left without being saved, and what the file was then: saving it asks if the file is another one by now. */
internal class TextDraft(
    val text: String, val encoding: String, val line: Int, val stampMillis: Long?, val stampSize: Long, val digest: ByteArray?
)

/**
 * The unsaved text of each file whose editor was left without saving, also when its card was swiped away: Ordo Text lists them, and
 * the file opens with it. One goes when it is saved or thrown away in the editor, never by itself. Everything runs on one worker, so
 * that a draft that is thrown away does not come back.
 */
internal object TextDrafts {
    private val files = LargeDrafts("text-drafts", maxAgeMillis = null) { application.noBackupFilesDir }
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "text-drafts").apply { isDaemon = true } }

    class Entry(val file: Path, val line: Int, val savedAtMs: Long)

    private fun key(file: Path) = file.toUri().toString().encodeUtf8().sha256().hex()
    private fun textName(key: String) = "$key.draft"
    // What is said about the text. Written after it: without this file there is no draft.
    private fun aboutName(key: String) = "$key-a.draft"

    fun keep(file: Path, draft: TextDraft, nowMs: Long = System.currentTimeMillis()) = worker.execute {
        val about = JSONObject().put("path", file.toString()).put("time", nowMs).put("encoding", draft.encoding).put("line", draft.line)
            .put("stampMillis", draft.stampMillis).put("stampSize", draft.stampSize)
            .put("digest", draft.digest?.toByteString()?.base64())
        try {
            files.replace(textName(key(file)), draft.text)
            files.replace(aboutName(key(file)), about.toString())
        } catch (e: IOException) {
            Log.w("TextDrafts", "Could not keep unsaved text", e)
        }
    }

    fun forget(file: Path) = worker.execute {
        files.delete(aboutName(key(file)))
        files.delete(textName(key(file)))
    }

    /** Not on the main thread, like all below. */
    fun read(file: Path): TextDraft? = onWorker {
        val about = about(aboutName(key(file))) ?: return@onWorker null
        val text = files.read(textName(key(file))) ?: return@onWorker null
        TextDraft(
            text, about.getString("encoding"), about.getInt("line"), if (about.has("stampMillis")) about.getLong("stampMillis") else null,
            about.getLong("stampSize"), if (about.has("digest")) about.getString("digest").decodeBase64()?.toByteArray() else null
        )
    }

    fun holds(file: Path): Boolean = onWorker { about(aboutName(key(file))) != null }

    fun list(): List<Entry> = onWorker {
        files.names().filter { it.endsWith("-a.draft") }.mapNotNull(::about)
            .map { Entry(Paths.get(it.getString("path")), it.getInt("line"), it.getLong("time")) }.sortedByDescending { it.savedAtMs }
    }

    private fun about(name: String): JSONObject? = files.read(name)?.let { text ->
        runCatching { JSONObject(text) }.getOrNull()
    }

    private fun <T> onWorker(block: () -> T): T = worker.submit(Callable(block)).get()

    /** For tests: whatever was asked for has been done. */
    fun drain() = onWorker { }
}

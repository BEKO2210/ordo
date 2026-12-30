/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.analysis.DuplicateStamp
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.isAppPrivatePath
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.settings.FolderColors
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.LargeDrafts
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.FilePlaceStore
import me.zhanghai.android.files.viewer.Renamed
import okio.buffer
import okio.source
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

/** What is remembered of texts goes with them when Ordo moves or deletes them, also with a folder they are in. */
internal object TextMemory {
    fun moved(source: Path, target: Path) {
        if (!source.isLinuxPath) return
        // On a server nothing is remembered of it; unsaved text stays where it was found last.
        val to = target.takeIf { it.isLinuxPath }?.toString()
        TextPlaceStore(application).scheduleRename { Renamed.of(it, source.toString(), to) }
        if (to != null) TextDrafts.rename { Renamed.of(it, source.toString(), to) }
    }

    /** For good. Who deletes a text does not want to keep what was written in it either. */
    fun deleted(path: Path) {
        if (!path.isLinuxPath) return
        TextPlaceStore(application).scheduleRename { Renamed.of(it, path.toString(), null) }
        TextDrafts.rename { Renamed.of(it, path.toString(), null) }
    }
}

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

    private fun key(file: Path) = (FolderColors.key(file) ?: file.toUri().toString()).encodeUtf8().sha256().hex()
    private fun textName(key: String) = "$key.draft"
    // What is said about the text. Written after it: without this file there is no draft.
    private fun aboutName(key: String) = "$key-a.draft"

    // Files on their way into the vault, with what was to be kept of them meanwhile.
    private val leaving = HashMap<String, TextDraft?>()

    /**
     * [file] is about to move into the vault, and no copy of its text may stay behind. What was asked for before is written by the time [holds]
     * answers; what comes from now on waits in memory, and [holds] says so too.
     */
    fun stopKeeping(file: Path) = synchronized(leaving) { leaving[key(file)] = null }

    /** The end of that. If the file stays after all, so does its text. */
    fun resumeKeeping(file: Path, hasMoved: Boolean) = synchronized(leaving) {
        leaving.remove(key(file))?.let { if (!hasMoved) keep(file, it) }
    }

    fun keep(file: Path, draft: TextDraft, nowMs: Long = System.currentTimeMillis()) = synchronized(leaving) {
        if (key(file) in leaving) leaving[key(file)] = draft else worker.execute { write(file, draft, nowMs) }
    }

    private fun write(file: Path, draft: TextDraft, nowMs: Long) {
        val about = JSONObject().put("path", file.toString()).put("time", nowMs).put("encoding", draft.encoding).put("line", draft.line)
            .put("stampMillis", draft.stampMillis).put("stampSize", draft.stampSize)
            .put("digest", draft.digest?.toByteString()?.base64()).put("node", nodeOf(file))
        try {
            files.replace(textName(key(file)), draft.text)
            files.replace(aboutName(key(file)), about.toString())
        } catch (e: IOException) {
            Log.w("TextDrafts", "Could not keep unsaved text", e)
        }
    }

    fun forget(file: Path) = worker.execute { remove(file) }

    private fun remove(file: Path) {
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

    /**
     * Whether there is unsaved text of this very file, also when it was renamed outside of Ordo since: then it is still the same file on the
     * disk, or it holds what a file that is gone did.
     */
    fun holds(file: Path): Boolean = onWorker {
        if (about(aboutName(key(file))) != null || synchronized(leaving) { leaving[key(file)] } != null) return@onWorker true
        if (!file.isLinuxPath) return@onWorker false
        val local = File(file.toString())
        val node = nodeOf(file)
        // Read only when the size says that it could be it.
        val digest = lazy {
            try {
                local.source().buffer().use { it.readByteString().sha256().base64() }
            } catch (e: IOException) {
                // In doubt it is this file: then it only stays where it is.
                Log.w("TextDrafts", "Cannot tell whose unsaved text it is", e)
                null
            }
        }
        abouts().any { about ->
            node != null && about.optString("node") == node ||
                about.has("digest") && about.getLong("stampSize") == local.length() && !File(about.getString("path")).exists() &&
                (digest.value ?: return@onWorker true) == about.getString("digest")
        }
    }

    /** Device and number of a file: they stay when it is renamed. */
    private fun nodeOf(file: Path): String? =
        if (file.isLinuxPath) DuplicateStamp.read(File(file.toString()))?.key?.let { (device, node) -> "$device:$node" } else null

    fun rename(renamed: (path: String) -> Renamed) = worker.execute {
        for (about in abouts()) {
            val from = Paths.get(about.getString("path"))
            when (val to = renamed(from.toString())) {
                Renamed.Same -> {}
                Renamed.Gone -> remove(from)
                is Renamed.To -> {
                    val target = Paths.get(to.path)
                    // Unsaved text of a file that was replaced is not thrown away for this one: both stay listed.
                    if (about(aboutName(key(target))) != null) continue
                    try {
                        files.replace(textName(key(target)), files.read(textName(key(from))) ?: continue)
                        files.replace(aboutName(key(target)), about.put("path", to.path).toString())
                        remove(from)
                    } catch (e: IOException) {
                        Log.w("TextDrafts", "Could not move unsaved text", e)
                    }
                }
            }
        }
    }

    fun list(): List<Entry> = onWorker {
        abouts().map { Entry(Paths.get(it.getString("path")), it.getInt("line"), it.getLong("time")) }.sortedByDescending { it.savedAtMs }
    }

    private fun abouts(): List<JSONObject> = files.names().filter { it.endsWith("-a.draft") }.mapNotNull(::about)

    private fun about(name: String): JSONObject? = files.read(name)?.let { text ->
        runCatching { JSONObject(text) }.getOrNull()
    }

    private fun <T> onWorker(block: () -> T): T = worker.submit(Callable(block)).get()

    /** For tests: whatever was asked for has been done. */
    fun drain() = onWorker { }
}

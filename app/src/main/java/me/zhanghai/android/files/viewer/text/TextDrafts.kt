/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import android.net.Uri
import android.os.Environment
import android.util.Log
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.URI
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.attribute.FileTime
import me.zhanghai.android.files.R
import me.zhanghai.android.files.analysis.DuplicateStamp
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.mainExecutor
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.file.isAudio
import me.zhanghai.android.files.file.isImage
import me.zhanghai.android.files.file.isVideo
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.settings.FolderColors
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.viewer.Renamed
import okio.ByteString
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.encodeUtf8
import okio.buffer
import okio.source
import org.json.JSONException
import org.json.JSONObject

/** The one name of a file, whichever way led to it. */
internal fun nameOf(file: Path): String = (FolderColors.key(file)?.let { Paths.get(it) } ?: file).toUri().toString()

/** A file that is asked about. It is looked at only as far as the answer needs it, so not on the main thread. */
internal class TextPlace(file: Path) {
    val name = nameOf(file)
    val local = if (file.isLinuxPath) File(file.toString()) else null
    val size by lazy { local?.length() ?: 0 }

    /** Device and number: they stay when a file is renamed. */
    val node by lazy { local?.let { DuplicateStamp.read(it) }?.key?.let { (device, node) -> "$device:$node" } }

    /** Null also when it cannot be read. */
    val digest by lazy {
        try {
            local?.source()?.buffer()?.use { it.readByteString().sha256() }
        } catch (e: IOException) {
            null
        }
    }
}

/** What a file was when its text was read. */
internal class TextOrigin(
    val name: String, val node: String?, val stamp: Pair<FileTime, Long>?, val size: Long, val digest: ByteString?
) {
    fun named(name: String) = TextOrigin(name, node, stamp, size, digest)

    /** Nothing lies any more where it was, or nobody can look there. */
    val isGone: Boolean
        get() = Paths.get(URI(name)).let { !it.isLinuxPath || !File(it.toString()).exists() }

    /** Another name, but the same number on the disk or the same content. Copies hold the same and numbers are given anew: no proof, only a reason to ask. */
    private fun resembles(place: TextPlace): Boolean = place.local != null && (node != null && node == place.node ||
        // One that cannot be read may well be it.
        size > 0 && digest != null && size == place.size && (place.digest ?: digest) == digest)

    /** Worth a question when [place] is opened. */
    fun couldBe(place: TextPlace): Boolean = name == place.name || resembles(place) && isGone

    /** Worth a question before [place] goes into the vault: rather one too many. An address of another app or a server may lead to a file of the phone. */
    fun mayBe(place: TextPlace): Boolean = name == place.name || resembles(place) ||
        !name.startsWith("file:") && Uri.decode(name).substringBefore('?').split('/', ':').last() == place.local?.name
}

internal class TextDraft(val origin: TextOrigin, val encoding: String, val line: Int, val text: String)

/**
 * Text that was typed and not saved. A draft is one file: a line that says whose text it is, then the text, put in place in one step. It
 * belongs to one window at a time ([TextEditorViewModel.ownDraft]), which alone writes and deletes it. What a window left behind
 * can be deleted in the list, or taken over by another window under the same name.
 *
 * Everything runs on one worker, in the order it was asked for. What the lines say is kept in memory: only Ordo writes here.
 */
internal object TextDrafts {
    /** A draft for a list. [file] is where it belongs, for one from the trash where it was before. */
    class Entry(val id: String, val file: Path, val line: Int, val savedAtMs: Long, val origin: TextOrigin, val preview: String?)

    private class Head(
        val origin: TextOrigin, val encoding: String, val line: Int, val savedAtMs: Long, val trashedFrom: String? = null,
        /** Nobody knows any more which file it was typed into. */
        val isNameless: Boolean = false
    ) {
        fun couldBe(place: TextPlace) = !isNameless && (origin.couldBe(place) || trashedFrom == place.name && origin.isGone)

        fun mayBe(place: TextPlace, isMedia: Boolean) = origin.mayBe(place) || trashedFrom == place.name || isNameless && !isMedia
    }

    /** A text that is not on the disk yet, or could not be written; [done] hears of it. */
    private class Unwritten(val text: String, val done: (Boolean) -> Unit)

    private var workerThread: Thread? = null
    private val worker = Executors.newSingleThreadExecutor {
        Thread(it, "text-drafts").apply { isDaemon = true }.also { thread -> workerThread = thread }
    }

    // A test has another folder each time.
    private var directory: File? = null
    private var isRead = false
    private val heads = HashMap<String, Head>()
    private val unwritten = HashMap<String, Unwritten>()

    // Files on their way into the vault, and the drafts that are said to belong elsewhere.
    private val leaving = HashMap<String, Set<String>>()

    private fun isTrash(name: String) = "/${Trash.DIRECTORY_NAME}/" in name

    private fun later(block: () -> Unit) = if (Thread.currentThread() === workerThread) block() else worker.execute(block)

    internal fun <T> onWorker(block: () -> T): T = if (Thread.currentThread() === workerThread) block() else try {
        worker.submit(Callable(block)).get()
    } catch (e: InterruptedException) {
        throw InterruptedIOException().apply { initCause(e) }
    }

    private val cache get() = File(application.cacheDir, "text-editor-drafts")

    /** Reads what is there, once; tried again next time if the folder cannot be read. */
    private fun heads(): Map<String, Head> {
        val folder = File(application.noBackupFilesDir, "text-drafts")
        if (folder != directory) {
            directory = folder
            isRead = false
            heads.clear()
            unwritten.clear()
        }
        if (isRead) return heads
        folder.mkdirs()
        // Large texts of Ordo 1.4.0. Which file they belong to stood only in the state of their window. One that cannot be moved is used where it is.
        cache.listFiles()?.forEach { if (it.name.endsWith(ENDING) && !it.renameTo(File(folder, it.name))) know(it) }
        val files = folder.listFiles() ?: return heads
        for (file in files) when {
            file.name.endsWith(OLD_ENDING) -> {}
            // Half a draft of a process that ended: the one before is still there.
            !file.name.endsWith(ENDING) || file.length() == 0L -> file.delete()
            else -> know(file)
        }
        files.filter { it.name.endsWith(OLD_ENDING) }.forEach(::takeOldPair)
        isRead = true
        return heads
    }

    private fun know(file: File) {
        val id = file.name.removeSuffix(ENDING)
        if (id !in heads) heads[id] = readHead(file)
    }

    /** From 29. to 30.12.2026 what is said about a text lay in a file of its own. */
    private fun takeOldPair(about: File) {
        val id = about.name.removeSuffix(OLD_ENDING)
        try {
            val head = JSONObject(about.readText()).run {
                val size = getLong("stampSize")
                Head(
                    TextOrigin(
                        nameOf(Paths.get(getString("path"))), optString("node").ifEmpty { null },
                        if (has("stampMillis")) FileTime.fromMillis(getLong("stampMillis")) to size else null, size, optString("digest").decodeBase64()
                    ), getString("encoding"), getInt("line"), getLong("time")
                )
            }
            write(id, head, readText(id) ?: return)
            heads[id] = head
            about.delete()
        } catch (e: IOException) {
            Log.w(TAG, "An older draft cannot be taken over: ${e.javaClass}")
        } catch (e: JSONException) {
            Log.w(TAG, "An older draft cannot be taken over: ${e.javaClass}")
        }
    }

    private fun file(id: String) = File(directory, id + ENDING)

    private fun readHead(file: File): Head {
        try {
            file.source().buffer().use { source ->
                if (source.rangeEquals(0, MARK)) JSONObject(source.readUtf8Line()!!.removePrefix(MARK.utf8())).run {
                    val size = getLong("size")
                    return Head(
                        TextOrigin(
                            getString("file"), optString("node").ifEmpty { null },
                            if (has("time")) FileTime.fromMillis(getLong("time")) to size else null, size, optString("digest").decodeBase64()
                                ?.takeIf { it.size > 0 }
                        ),
                        getString("encoding"), getInt("line"), getLong("savedAt"), optString("trashedFrom").ifEmpty { null }
                    )
                }
            }
        } catch (e: IOException) {
            Log.w(TAG, "A draft cannot be read: ${e.javaClass}")
        } catch (e: JSONException) {
            Log.w(TAG, "A draft cannot be read: ${e.javaClass}")
        }
        @Suppress("DEPRECATION")
        val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        val name = nameOf(Paths.get(File(folder, application.getString(R.string.text_editor_unsaved) + ".txt").path))
        return Head(TextOrigin(name, null, null, 0, null), "UTF-8", 0, file.lastModified(), isNameless = true)
    }

    private fun readText(id: String): String? = unwritten[id]?.text ?: try {
        val bytes = (file(id).takeIf { it.exists() } ?: File(cache, id + ENDING)).readBytes()
        val mark = MARK.toByteArray()
        val start = if (bytes.size > mark.size && mark.indices.all { bytes[it] == mark[it] }) bytes.indexOf('\n'.code.toByte()) + 1 else 0
        if (bytes.getOrNull(start) != RAW) String(bytes, start, bytes.size - start, Charsets.UTF_8)
        else ByteBuffer.wrap(bytes, start + 1, bytes.size - start - 1).slice().asCharBuffer().toString()
    } catch (e: IOException) {
        Log.w(TAG, "A draft cannot be read: ${e.javaClass}")
        null
    }

    /** Written beside the one before and put in its place: whenever the process ends, the old or the new one is there, whole. */
    private fun write(id: String, head: Head, text: String) {
        directory!!.mkdirs()
        val line = JSONObject().put("file", head.origin.name).put("node", head.origin.node).put("time", head.origin.stamp?.first?.toMillis())
            .put("size", head.origin.size).put("digest", head.origin.digest?.base64()).put("encoding", head.encoding)
            .put("line", head.line).put("savedAt", head.savedAtMs).put("trashedFrom", head.trashedFrom)
        val new = File(directory, "$id.new")
        try {
            FileOutputStream(new).use { output ->
                output.write(MARK.toByteArray() + "$line\n".toByteArray() + encode(text))
                output.fd.sync()
            }
            if (!new.renameTo(file(id))) throw IOException("Cannot put the draft in its place")
        } catch (e: IOException) {
            new.delete()
            throw e
        }
        LinuxCopyMove.syncDirectoryOf(file(id).path)
        File(cache, id + ENDING).delete()
    }

    // Half of an emoji has no UTF-8: then the characters as they are, behind a sign that no UTF-8 begins with.
    private fun encode(text: String): ByteArray =
        if (Charsets.UTF_8.newEncoder().canEncode(text)) text.toByteArray()
        else ByteBuffer.allocate(1 + 2 * text.length).put(RAW).apply { asCharBuffer().put(text) }.array()

    /**
     * [draft] is asked for on the worker; [done] hears on the main thread whether it is on the disk. Until then the one before stays there, and
     * the new one is known here.
     */
    fun keep(id: String, done: (Boolean) -> Unit = {}, askedAtMs: Long = System.currentTimeMillis(), draft: () -> TextDraft) = later {
        draft().run { put(id, Head(origin, encoding, line, askedAtMs), text, done) }
    }

    private fun put(id: String, head: Head, text: String, done: (Boolean) -> Unit) {
        heads()
        heads[id] = head
        unwritten[id] = Unwritten(text, done)
        if (id in (leaving[head.origin.name] ?: setOf(id))) flush(id)
    }

    private fun flush(id: String) {
        val (text, done) = unwritten[id]?.run { text to done } ?: return
        val isWritten = try {
            write(id, heads.getValue(id), text)
            unwritten.remove(id)
            true
        } catch (e: IOException) {
            Log.w(TAG, "Could not keep unsaved text: ${e.javaClass}")
            false
        }
        mainExecutor.execute { done(isWritten) }
    }

    /** Whether the draft [id] would be there after the end of the process as it is known now. */
    fun isWritten(id: String): Boolean = onWorker { id !in unwritten }

    /** With [askedAtMs] only if it is still the one that was kept then. */
    fun forget(id: String, askedAtMs: Long? = null) = later {
        if (askedAtMs != null && heads()[id]?.savedAtMs != askedAtMs) return@later
        heads()
        unwritten.remove(id)
        val files = listOf(file(id), File(cache, id + ENDING))
        files.forEach { it.delete() }
        // As long as it is there it is listed, and in the way of the vault.
        if (files.none { it.exists() }) heads.remove(id)
        else mainExecutor.execute { application.showToast(R.string.text_editor_draft_undeleted, Toast.LENGTH_LONG) }
    }

    /** The drafts that could be of [file] and the one called [wanted], that one first, then the latest. */
    fun find(file: Path, wanted: String? = null): List<Entry> = onWorker {
        val place = TextPlace(file)
        heads().filter { (id, head) -> id == wanted || head.couldBe(place) }.map { entry(it) }
            .sortedWith(compareBy({ it.id != wanted }, { -it.savedAtMs }))
    }

    /** All of them but those of files that lie in the trash. */
    fun list(): List<Entry> = onWorker {
        heads().filter { (_, head) -> !isTrash(head.origin.name) || head.origin.isGone }
            .map { entry(it, if (it.value.isNameless) preview(it.key) else null) }.sortedByDescending { it.savedAtMs }
    }

    private fun entry(draft: Map.Entry<String, Head>, preview: String? = null) = draft.value.run {
        Entry(draft.key, Paths.get(URI(trashedFrom ?: origin.name)), line, savedAtMs, origin, preview)
    }

    /** Only legacy drafts without a file have a placeholder name. Read a bounded prefix for the list. */
    private fun preview(id: String): String? {
        val prefix = unwritten[id]?.text?.take(160) ?: try {
            (file(id).takeIf { it.exists() } ?: File(cache, id + ENDING)).bufferedReader().use { reader ->
                val chars = CharArray(160)
                val count = reader.read(chars)
                if (count <= 0 || chars[0] == '\u0000') return null
                String(chars, 0, count)
            }
        } catch (_: IOException) {
            return null
        }
        return prefix.trim().replace(Regex("""[\s\p{Z}]+"""), " ").takeIf { it.isNotEmpty() }
    }

    /** Read-only access for one visible cover. Never fall back to the file when its draft has gone. */
    fun prefix(id: String, path: Path, limit: Int, read: (java.io.InputStream, Boolean) -> String?): String? = onWorker {
        val head = heads()[id] ?: return@onWorker null
        if (head.origin.name != nameOf(path) || head.origin.name in leaving || isTrash(head.origin.name)) return@onWorker null
        unwritten[id]?.let { return@onWorker it.text.take(limit / 4) }
        val source = file(id).takeIf { it.exists() } ?: File(cache, id + ENDING)
        if (source.length() > TextEditorViewModel.MAX_FILE_SIZE + limit) return@onWorker null
        try {
            source.inputStream().use { read(it, !head.isNameless) }
        } catch (_: IOException) {
            null
        }
    }

    fun read(id: String): TextDraft? = onWorker {
        heads()[id]?.let { head -> readText(id)?.let { TextDraft(head.origin, head.encoding, head.line, it) } }
    }

    /** What Ordo 1.4.0 left in the state of a window, its [text] or the [name] of the file with it. Returns what the draft is called now, written or not. */
    fun adopt(name: String?, text: String?, draft: (text: String) -> TextDraft): String? = onWorker {
        val id = name?.removeSuffix(ENDING)?.takeIf { it in heads() }
        val content = text ?: id?.let(::readText) ?: return@onWorker null
        (id ?: UUID.randomUUID().toString()).also { keep(it) { draft(content) } }
    }

    /**
     * The drafts that are of [file], or may be; [UNKNOWN] with them if there may be more than can be told. Those in [notIts] are said to belong
     * elsewhere.
     */
    fun holds(file: Path, notIts: Set<String> = emptySet()): Set<String> = onWorker {
        val place = TextPlace(file)
        val isMedia = MimeType.guessFromPath(file.toString()).run { isImage || isVideo || isAudio }
        // Its own first, then those that only look like it.
        val found = heads().entries.filter { it.value.mayBe(place, isMedia) }.sortedBy { it.value.origin.name != place.name }
            .mapTo(LinkedHashSet()) { it.key }
        // Read again: something that could not be read, or deleted.
        val names = if (isRead) directory!!.list() else null
        if (names == null || names.any { !it.endsWith(ENDING) || it.removeSuffix(ENDING) !in heads }) found += UNKNOWN
        found - notIts
    }

    /**
     * [file] is about to move into the vault, and no copy of its text may stay behind. What was asked for before is written by the time [holds]
     * answers; what comes from now on waits in memory, and [holds] says so too.
     */
    fun stopKeeping(file: Path, notIts: Set<String> = emptySet()) = onWorker { leaving[nameOf(file)] = notIts }

    /** The end of that. If the file stays after all, so does its text. */
    fun resumeKeeping(file: Path, hasMoved: Boolean) = later {
        val name = nameOf(file)
        val notIts = leaving.remove(name) ?: return@later
        for (id in unwritten.keys.filter { it !in notIts && heads.getValue(it).origin.name == name }) {
            if (!hasMoved) flush(id) else {
                unwritten.remove(id)
                heads.remove(id)
            }
        }
    }

    /** Takes the drafts along with what was moved. Those of a file that was deleted stay: what was typed was not deleted with it. */
    fun rename(renamed: (name: String) -> Renamed) = later {
        val moved = heads().mapNotNull { (id, head) -> (renamed(head.origin.name) as? Renamed.To)?.let { Triple(id, head, it.name) } }
        for ((id, head, to) in moved) readText(id)?.let { text ->
            val from = (head.trashedFrom ?: head.origin.name).takeIf { isTrash(to) }
            put(id, head.run { Head(origin.named(to), encoding, line, savedAtMs, from, isNameless) }, text, unwritten[id]?.done ?: {})
        }
    }

    /** For tests: whatever was asked for has been done. */
    fun drain() = onWorker { }

    /** For tests: a new process knows only what is on the disk. */
    fun startAgain() = onWorker { directory = null }

    /** Stands for drafts that cannot be told. */
    const val UNKNOWN = "?"

    private const val TAG = "TextDrafts"
    private const val ENDING = ".draft"
    private const val OLD_ENDING = "-a.draft"
    private const val RAW: Byte = -1

    // Nothing that a text of Ordo 1.4.0 would begin with.
    private val MARK = "\u0000ordo-draft ".encodeUtf8()
}

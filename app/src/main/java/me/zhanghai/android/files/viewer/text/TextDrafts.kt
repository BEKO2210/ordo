/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import android.os.Environment
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.URI
import java.nio.ByteBuffer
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
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.settings.FolderColors
import me.zhanghai.android.files.trash.Trash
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

/** What a file was when its text was read. By this it is known again under another name. */
internal class TextOrigin(
    val name: String, val node: String?, val stamp: Pair<FileTime, Long>?, val size: Long, val digest: ByteString?
) {
    fun named(name: String) = TextOrigin(name, node, stamp, size, digest)

    /**
     * Whether [place] is this file, or could be: called the same, still the same file on the disk, or holding what the file did that is no longer as it was.
     * A copy beside a file that is there is another one.
     */
    fun isOf(place: TextPlace): Boolean = name == place.name || place.local != null &&
        (holdsTheSame(place) && last().let { it.local != null && !holdsTheSame(it) } || isSameFile(place) && !isStillThere())

    /** [isOf] for certain: nothing else could be meant. */
    fun isSurely(place: TextPlace): Boolean = name == place.name || isSameFile(place) || last().local?.exists() == false

    /** What is where it was known to be. */
    private fun last() = TextPlace(Paths.get(URI(name)))

    private fun isSameFile(place: TextPlace) = node != null && node == place.node

    /** An empty file is no evidence. One that cannot be read may well be it. */
    private fun holdsTheSame(place: TextPlace) = size > 0 && digest != null && size == place.size && (place.digest ?: digest) == digest

    /** Nobody can tell this of a file on a server. */
    fun isStillThere(): Boolean = last().let {
        it.local == null || it.local.exists() && (node == null && digest == null || isSameFile(it) || holdsTheSame(it))
    }
}

internal class TextDraft(val origin: TextOrigin, val encoding: String, val line: Int, val text: String)

/**
 * Text that was typed and not saved. A draft is one file: a line that says whose text it is, then the text, put in place in one step. It
 * belongs to the window it was typed in and has its name ([TextEditorViewModel.draftId]); only that window writes it, and it goes only
 * when it is saved or thrown away. What another window left behind can be taken over ([claim]).
 *
 * Everything runs on one worker, so a draft that is thrown away does not come back. What the lines say is kept in memory: only Ordo writes here.
 */
internal object TextDrafts {
    /** A draft for a list. [file] is where it belongs, for one from the trash where it was before. */
    class Entry(
        val id: String, val file: Path, val line: Int, val savedAtMs: Long, val origin: TextOrigin,
        /** It could also belong to another file ([TextOrigin.isSurely]). */
        val isDoubtful: Boolean = false
    )

    private class Head(
        val origin: TextOrigin, val encoding: String, val line: Int, val savedAtMs: Long, val trashedFrom: String? = null,
        /** Nobody knows any more which file it was typed into. */
        val isNameless: Boolean = false
    ) {
        val isInTrash get() = isTrash(origin.name)

        fun isOf(place: TextPlace) = !isNameless && (origin.isOf(place) || trashedFrom == place.name && !origin.isStillThere())

        fun isSurely(place: TextPlace) = trashedFrom == place.name || origin.isSurely(place)
    }

    private var workerThread: Thread? = null
    private val worker = Executors.newSingleThreadExecutor {
        Thread(it, "text-drafts").apply { isDaemon = true }.also { thread -> workerThread = thread }
    }

    // Read once. A test has another folder each time.
    private var directory: File? = null
    private val heads = HashMap<String, Head>()

    // Files on their way into the vault, with what was to be kept of them meanwhile.
    private val leaving = HashMap<TextPlace, HashMap<String, TextDraft>>()

    private fun isTrash(name: String) = "/${Trash.DIRECTORY_NAME}/" in name

    private fun later(block: () -> Unit) = if (Thread.currentThread() === workerThread) block() else worker.execute(block)

    internal fun <T> onWorker(block: () -> T): T = if (Thread.currentThread() === workerThread) block() else try {
        worker.submit(Callable(block)).get()
    } catch (e: InterruptedException) {
        throw InterruptedIOException().apply { initCause(e) }
    }

    private fun heads(): MutableMap<String, Head> {
        val folder = File(application.noBackupFilesDir, "text-drafts")
        if (folder == directory) return heads
        heads.clear()
        folder.mkdirs()
        // Large texts of Ordo 1.4.0. Which file they belong to stood only in the state of their window.
        File(application.cacheDir, "text-editor-drafts").listFiles()?.forEach { it.renameTo(File(folder, it.name)) }
        for (file in folder.listFiles().orEmpty()) {
            // Half a draft of a process that ended: the one before is still there.
            if (!file.name.endsWith(ENDING) || file.length() == 0L) file.delete()
            else heads[file.name.removeSuffix(ENDING)] = readHead(file)
        }
        directory = folder
        return heads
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

    private fun readText(id: String): String? = try {
        val bytes = file(id).readBytes()
        val start = if (heads().getValue(id).isNameless) 0 else bytes.indexOf('\n'.code.toByte()) + 1
        if (bytes.getOrNull(start) != RAW) String(bytes, start, bytes.size - start, Charsets.UTF_8)
        else ByteBuffer.wrap(bytes, start + 1, bytes.size - start - 1).slice().asCharBuffer().toString()
    } catch (e: IOException) {
        Log.w(TAG, "A draft cannot be read: ${e.javaClass}")
        null
    }

    /** Written beside the one before and put in its place: whenever the process ends, the old or the new one is there, whole. */
    private fun write(id: String, head: Head, text: String) {
        heads()
        directory!!.mkdirs()
        val line = JSONObject().put("file", head.origin.name).put("node", head.origin.node).put("time", head.origin.stamp?.first?.toMillis())
            .put("size", head.origin.size).put("digest", head.origin.digest?.base64()).put("encoding", head.encoding)
            .put("line", head.line).put("savedAt", head.savedAtMs).put("trashedFrom", head.trashedFrom)
        val new = File(directory, "$id.new")
        try {
            FileOutputStream(new).use { output ->
                output.write(MARK.utf8().toByteArray() + "$line\n".toByteArray() + encode(text))
                output.fd.sync()
            }
            if (!new.renameTo(file(id))) throw IOException("Cannot put the draft in its place")
        } catch (e: IOException) {
            new.delete()
            throw e
        }
        heads[id] = head
        LinuxCopyMove.syncDirectoryOf(file(id).path)
    }

    // Half of an emoji has no UTF-8: then the characters as they are, behind a sign that no UTF-8 begins with.
    private fun encode(text: String): ByteArray =
        if (Charsets.UTF_8.newEncoder().canEncode(text)) text.toByteArray()
        else ByteBuffer.allocate(1 + 2 * text.length).put(RAW).apply { asCharBuffer().put(text) }.array()

    /** [draft] is asked for on the worker; [done] hears on the main thread whether it is on the disk. Until then the one before stays. */
    fun keep(id: String, done: (Boolean) -> Unit = {}, draft: () -> TextDraft) = later {
        val new = draft()
        val waiting = leaving.entries.find { new.origin.isOf(it.key) }?.value
        val isKept = if (waiting != null) {
            waiting[id] = new
            true
        } else writeOrSay(id, new)
        mainExecutor.execute { done(isKept) }
    }

    private fun writeOrSay(id: String, draft: TextDraft): Boolean = try {
        write(id, Head(draft.origin, draft.encoding, draft.line, System.currentTimeMillis()), draft.text)
        true
    } catch (e: IOException) {
        Log.w(TAG, "Could not keep unsaved text: ${e.javaClass}")
        false
    }

    fun forget(id: String) = later {
        leaving.values.forEach { it.remove(id) }
        heads().remove(id)
        file(id).delete()
    }

    /** The drafts of [file] and the one called [wanted], the latest first. */
    fun find(file: Path, wanted: String? = null): List<Entry> = onWorker {
        val place = TextPlace(file)
        heads().filter { (id, head) -> id == wanted || head.isOf(place) }.map { entry(it, it.key != wanted && !it.value.isSurely(place)) }
            .sortedByDescending { it.savedAtMs }
    }

    /** All of them but those of files that lie in the trash. */
    fun list(): List<Entry> = onWorker {
        heads().filter { (_, head) -> !head.isInTrash || !head.origin.isStillThere() }.map { entry(it) }.sortedByDescending { it.savedAtMs }
    }

    private fun entry(draft: Map.Entry<String, Head>, isDoubtful: Boolean = false) = draft.value.run {
        Entry(draft.key, Paths.get(URI(trashedFrom ?: origin.name)), line, savedAtMs, origin, isDoubtful)
    }

    fun read(id: String): TextDraft? = onWorker {
        heads()[id]?.let { head -> readText(id)?.let { TextDraft(head.origin, head.encoding, head.line, it) } }
    }

    /** Hands the draft [id] to the window whose draft is called [newId]; null when it is gone, or belongs to a window that is open. */
    fun claim(id: String, newId: String): TextDraft? = onWorker {
        if (TextEditorViewModel.isOpen(id)) return@onWorker null
        val draft = read(id) ?: return@onWorker null
        if (!file(id).renameTo(file(newId))) return@onWorker null
        heads[newId] = heads.remove(id)!!
        draft
    }

    /** What Ordo 1.4.0 left in the state of a window, its [text] or the [name] of the file with it. Returns what the draft is called now. */
    fun adopt(name: String?, text: String?, draft: (text: String) -> TextDraft): String? = onWorker {
        val id = name?.removeSuffix(ENDING)?.takeIf { it in heads() }
        val content = text ?: id?.let(::readText) ?: return@onWorker null
        (id ?: java.util.UUID.randomUUID().toString()).takeIf { writeOrSay(it, draft(content)) } ?: id
    }

    /** Whether there is unsaved text that is this file's, or could be. */
    fun holds(file: Path): Boolean = onWorker {
        val place = TextPlace(file)
        leaving.any { (key, drafts) -> key.name == place.name && drafts.isNotEmpty() } || heads().values.any { it.isOf(place) } ||
            heads.values.any { it.isNameless } && place.size <= TextEditorViewModel.MAX_FILE_SIZE &&
            MimeType.guessFromPath(file.toString()).isTextEditorType()
    }

    /**
     * [file] is about to move into the vault, and no copy of its text may stay behind. What was asked for before is written by the time [holds]
     * answers; what comes from now on waits in memory, and [holds] says so too.
     */
    fun stopKeeping(file: Path) = onWorker { leaving[TextPlace(file)] = HashMap() }

    /** The end of that. If the file stays after all, so does its text. */
    fun resumeKeeping(file: Path, hasMoved: Boolean) = later {
        val name = nameOf(file)
        val drafts = leaving.keys.find { it.name == name }?.let(leaving::remove).orEmpty()
        if (!hasMoved) drafts.forEach { (id, draft) -> writeOrSay(id, draft) }
    }

    /** Takes the drafts along with what was moved. One that cannot be written stays as it is: its file is still known by what it is. */
    fun rename(renamed: (name: String) -> Renamed) = later {
        val moved = heads().mapNotNull { (id, head) -> renamed(head.origin.name).takeIf { it != Renamed.Same }?.let { Triple(id, head, it) } }
        for ((id, head, to) in moved) if (to !is Renamed.To) forget(id) else readText(id)?.let { text ->
            val from = (head.trashedFrom ?: head.origin.name).takeIf { isTrash(to.name) }
            try {
                write(id, head.run { Head(origin.named(to.name), encoding, line, savedAtMs, from, isNameless) }, text)
            } catch (e: IOException) {
                Log.w(TAG, "Could not move unsaved text: ${e.javaClass}")
            }
        }
    }

    /** For tests: whatever was asked for has been done. */
    fun drain() = onWorker { }

    /** For tests: a new process knows only what is on the disk. */
    fun startAgain() = onWorker { directory = null }

    private const val TAG = "TextDrafts"
    private const val ENDING = ".draft"
    private const val RAW: Byte = -1

    // Nothing that a text of Ordo 1.4.0 would begin with.
    private val MARK = "\u0000ordo-draft ".encodeUtf8()
}

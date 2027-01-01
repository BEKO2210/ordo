/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import java.io.File
import java.io.IOException
import java.nio.CharBuffer
import java.nio.file.Files
import me.zhanghai.android.files.provider.common.sync
import me.zhanghai.android.files.provider.common.withPartFile
import me.zhanghai.android.files.util.TextCharset
import me.zhanghai.android.files.util.utf8Prefix
import me.zhanghai.android.files.viewer.PathChanges

/**
 * Ordo Music's playlists and favourites: plain M3U8 files in Music/Playlists, so other music apps read them too.
 * Entries are written relative to the playlist's folder ("../Rock/song.mp3"); reading also takes absolute paths and
 * the plain .m3u files other apps write. Favourites are the playlist [FAVORITES_FILE].
 */
class PlaylistStore(val dir: File) {
    class Undo internal constructor(
        originals: () -> Collection<String>, private val restore: (Map<String, String?>) -> Unit
    ) {
        private val tracks by lazy(originals)
        private val moved = mutableMapOf<String, String?>()
        init { undos[this] = true }
        fun restore() = synchronized(READ_MODIFY_WRITE_LOCK) { restore(moved) }

        internal fun follow(changes: PathChanges) {
            for (original in tracks) {
                val current = moved.getOrDefault(original, original) ?: continue
                val next = changes.after(current)
                if (current != next) moved[original] = next
            }
        }
    }

    fun rename(name: String, title: String): String = synchronized(READ_MODIFY_WRITE_LOCK) {
        val target = fileName(title)?.substringBeforeLast('.')?.plus(".${File(name).extension}")
            ?: throw IOException("Empty playlist name")
        val source = File(dir, name)
        if (!source.isFile) throw IOException("Playlist no longer exists")
        if (target == name) return@synchronized name
        val destination = File(dir, target)
        if (destination.exists()) throw IOException("Playlist already exists")
        if (!source.renameTo(destination)) throw IOException("Could not rename playlist")
        target
    }

    fun deleteWithUndo(name: String): Undo = synchronized(READ_MODIFY_WRITE_LOCK) {
        val bytes = bytesOf(name)
        delete(name)
        Undo({ M3u.parse(TextCharset.decode(bytes).text, dir).distinct() }) { moved ->
            if (File(dir, name).exists()) throw IOException("Playlist already exists")
            val restored = if (moved.isEmpty()) bytes else transform(bytes) { M3u.follow(it, dir, moved) }
            save(name, restored)
        }
    }

    fun removeWithUndo(name: String, paths: Collection<String>): Undo = synchronized(READ_MODIFY_WRITE_LOCK) {
        val removed = mutableListOf<Pair<String, List<M3u.Entry>>>()
        edit(name) { original ->
            paths.distinct().fold(original) { text, path ->
                val (rest, entries) = M3u.take(text, dir, path)
                removed += path to entries
                rest
            }
        }
        Undo({ removed.map { it.first } }) { moved ->
            if (!File(dir, name).isFile) throw IOException("Playlist no longer exists")
            edit(name) { original ->
                removed.asReversed().fold(original) { text, (path, entries) ->
                    moved.getOrDefault(path, path)?.let { M3u.putBack(text, dir, it, entries) } ?: text
                }
            }
        }
    }

    fun reorder(name: String, expected: List<String>, order: List<Int>) {
        synchronized(READ_MODIFY_WRITE_LOCK) {
            if (order.sorted() != expected.indices.toList()) throw IOException("Invalid playlist order")
            edit(name) { text ->
                if (M3u.parse(text, dir) != expected) throw IOException("Playlist changed meanwhile")
                M3u.reorder(text, dir, order)
            }
        }
    }

    fun names(): List<String> =
        dir.listFiles { file -> file.isFile && file.extension.lowercase() in EXTENSIONS }
            ?.map { it.name }
            ?.sortedWith(compareBy<String> { it != FAVORITES_FILE }.thenBy(String.CASE_INSENSITIVE_ORDER) { it })
            .orEmpty()

    fun read(name: String): List<String> {
        val file = File(dir, name)
        // No playlist is that large, and the library reads all of them each time it opens.
        if (!file.isFile || file.length() > MAX_PLAYLIST_BYTES) return emptyList()
        // Plain .m3u files of other apps are often Windows-1252: the shared detector, not UTF-8 alone.
        return M3u.parse(TextCharset.decode(file.readBytes()).text, dir)
    }

    fun write(name: String, paths: List<String>) = synchronized(READ_MODIFY_WRITE_LOCK) {
        save(name, M3u.write(paths, dir).toByteArray())
    }

    private fun save(name: String, bytes: ByteArray, expected: ByteArray? = null) {
        dir.mkdirs()
        val file = File(dir, name)
        // A copy first, then a rename: a failed write never leaves half a playlist.
        withPartFile(dir) { temp ->
            temp.writeBytes(bytes)
            temp.sync()
            if (expected != null && (Files.isSymbolicLink(file.toPath()) || !bytesOf(name).contentEquals(expected))) {
                throw IOException("Playlist changed meanwhile")
            }
            if (!temp.renameTo(file)) throw IOException("Could not save $file")
        }
    }

    /** Adds what is not in it yet, at the end, in the given order. Returns how many were new. */
    fun add(name: String, paths: List<String>, requireFiles: Boolean = false): Int {
        synchronized(READ_MODIFY_WRITE_LOCK) {
            if (requireFiles && paths.any { !File(it).isFile }) throw IOException("File no longer exists")
            val file = File(dir, name)
            val current = if (file.isFile) read(name) else emptyList()
            val new = paths.distinct().filter { it !in current }
            if (new.isEmpty()) {
                if (!file.exists()) write(name, emptyList())
                return 0
            }
            if (!file.isFile) {
                write(name, new)
                return new.size
            }
            edit(name) { text ->
                val start = if (text.isEmpty() || text.endsWith('\n') || text.endsWith('\r')) text else text + "\n"
                start + new.joinToString("") { M3u.appendLine(it, dir) }
            }
            return new.size
        }
    }

    fun remove(name: String, paths: Collection<String>) {
        synchronized(READ_MODIFY_WRITE_LOCK) {
            if (File(dir, name).isFile) paths.forEach { takeOut(name, it) }
        }
    }

    /** Of a list that may be changed: one too large to read must fail here, never count as empty. */
    private fun bytesOf(name: String): ByteArray {
        val file = File(dir, name)
        if (file.length() > MAX_PLAYLIST_BYTES) throw IOException("$name is too large for a playlist")
        return file.readBytes()
    }

    /** The entries of [path] in the playlist [name], for [putBack]. */
    fun entriesOf(name: String, path: String): List<M3u.Entry> =
        M3u.take(TextCharset.decode(bytesOf(name)).text, dir, path).second

    internal fun entriesOf(name: String, paths: Set<String>) =
        M3u.Positions(TextCharset.decode(bytesOf(name)).text, dir, paths)

    /** Unlike [remove] this leaves every other line as it is: nobody asked to change a list another app wrote. */
    fun takeOut(name: String, path: String) = edit(name) { M3u.take(it, dir, path).first }

    internal fun removeFromAll(paths: Set<String>): List<Exception> = synchronized(READ_MODIFY_WRITE_LOCK) {
        // No action may take the song out with Undo between these two removals.
        forgetUndo(paths)
        val normalized = paths.mapTo(hashSetOf(), M3u::normalize)
        buildList {
            for (name in names()) {
                try {
                    edit(name) { M3u.take(it, dir, normalized) }
                } catch (e: Exception) {
                    add(e)
                }
            }
        }
    }

    /** Undoes [takeOut]; a song that is in the list again stays once, and a list deleted meanwhile stays deleted. */
    fun putBack(name: String, path: String, entries: List<M3u.Entry>) {
        if (File(dir, name).isFile) edit(name) { M3u.putBack(it, dir, path, entries) }
    }

    private fun edit(name: String, change: (String) -> String) {
        synchronized(READ_MODIFY_WRITE_LOCK) {
            val bytes = bytesOf(name)
            val changed = transform(bytes, change)
            if (!changed.contentEquals(bytes)) save(name, changed)
        }
    }

    private fun transform(bytes: ByteArray, change: (String) -> String): ByteArray {
        val (text, charsetName) = TextCharset.decode(bytes)
        val charset = charset(charsetName)
        val content = text.toByteArray(charset)
        val mark = bytes.copyOf((bytes.size - content.size).coerceAtLeast(0))
        if (!(mark + content).contentEquals(bytes)) throw IOException("Unknown characters in a playlist")
        val changed = change(text)
        if (changed == text) return bytes
        // Fails for a character the list's own character set does not have, where toByteArray() writes "?".
        val encoded = charset.newEncoder().encode(CharBuffer.wrap(changed))
        return mark + ByteArray(encoded.remaining()).also { encoded.get(it) }
    }

    fun delete(name: String) = synchronized(READ_MODIFY_WRITE_LOCK) {
        val file = File(dir, name)
        if (!file.delete() && file.exists()) throw IOException("Could not delete $name")
    }

    /** One pass over each playlist, so A → B and B → A do not collapse into one track. */
    internal fun follow(paths: Map<String, String?>): List<Exception> = synchronized(READ_MODIFY_WRITE_LOCK) {
        buildList {
            val renamed = paths.values.toHashSet()
            for (name in names()) try {
                val file = File(dir, name)
                // Never replace a symlink, or change the bytes of a file in the user's batch.
                if (Files.isSymbolicLink(file.toPath()) || file.path in renamed) continue
                val before = bytesOf(name)
                val after = transform(before) { M3u.follow(it, dir, paths) }
                if (!before.contentEquals(after)) save(name, after, before)
            } catch (e: IOException) {
                add(e)
            }
        }
    }

    fun isFavorite(path: String): Boolean = path in read(FAVORITES_FILE)

    /** Turns the heart on or off; returns whether the song is a favourite now. */
    fun toggleFavorite(path: String): Boolean =
        synchronized(READ_MODIFY_WRITE_LOCK) {
            if (isFavorite(path)) {
                remove(FAVORITES_FILE, listOf(path))
                false
            } else {
                add(FAVORITES_FILE, listOf(path), requireFiles = true)
                true
            }
        }

    companion object {
        fun music() = PlaylistStore(File(android.os.Environment.getExternalStoragePublicDirectory(
            android.os.Environment.DIRECTORY_MUSIC), "Playlists"))

        fun video() = PlaylistStore(File(android.os.Environment.getExternalStoragePublicDirectory(
            android.os.Environment.DIRECTORY_MOVIES), "Playlists"))

        const val FAVORITES_FILE = "Favorites.m3u8"
        private const val MAX_PLAYLIST_BYTES = 8L * 1024 * 1024
        private val EXTENSIONS = setOf("m3u8", "m3u")
        private val READ_MODIFY_WRITE_LOCK = Any()
        private val undos = java.util.WeakHashMap<Undo, Boolean>()

        fun forgetUndo(path: String) = forgetUndo(setOf(path))

        internal fun forgetUndo(paths: Set<String>) = synchronized(READ_MODIFY_WRITE_LOCK) {
            if (undos.isNotEmpty()) followUndo(PathChanges(paths.associateWith { null }))
        }

        private fun followUndo(changes: PathChanges) {
            undos.keys.forEach { it.follow(changes) }
        }

        internal fun followAll(changes: PathChanges): List<Exception> = synchronized(READ_MODIFY_WRITE_LOCK) {
            followUndo(changes)
            listOf(music(), video()).flatMap { it.follow(changes.paths) }
        }

        /** A file name for a new playlist: what the user typed, without characters a file name can't have. */
        fun fileName(title: String): String? =
            title.trim().replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "").trim().trimStart('.')
                .takeIf { it.isNotEmpty() }?.utf8Prefix(200)?.let { "$it.m3u8" }

        fun title(fileName: String): String = fileName.substringBeforeLast('.')
    }
}

/**
 * M3U / M3U8 as every player writes it: "#EXTM3U", optional "#EXTINF" lines, then one path per line. Paths are
 * handled as strings (java.nio.file only exists from Android 8).
 */
object M3u {
    internal fun reorder(text: String, baseDir: File, order: List<Int>): String {
        val prefix = mutableListOf<String>()
        val blocks = mutableListOf<String>()
        val pending = mutableListOf<String>()
        for (line in lines(text)) {
            pending += line
            if (parse(line, baseDir).isEmpty()) continue
            if (blocks.isEmpty()) {
                val info = pending.indexOfFirst { it.trimStart().startsWith("#EXTINF") }
                val count = if (info >= 0) info else pending.lastIndex
                prefix += pending.take(count)
                repeat(count) { pending.removeAt(0) }
            }
            blocks += pending.joinToString("")
            pending.clear()
        }
        return prefix.joinToString("") + order.mapIndexed { index, source ->
            val block = blocks[source]
            if (index < order.lastIndex || pending.isNotEmpty()) block.withLineEnd() else block
        }.joinToString("") + pending.joinToString("")
    }

    internal fun follow(text: String, baseDir: File, paths: Map<String, String?>): String {
        val changes = PathChanges(paths)
        val rest = mutableListOf<String>()
        for (raw in lines(text)) {
            val old = parse(raw, baseDir).singleOrNull()
            val target = old?.let(changes::after)
            if (target == old) {
                rest += raw
                continue
            }
            if (target == null) {
                takeInfo(rest)
                continue
            }
            if ('\r' in target || '\n' in target) throw IOException("A playlist entry must fit on one line")
            val name = raw.trimEnd('\r', '\n')
            val next = when {
                name.startsWith("file://") -> "file://$target"
                name.startsWith('/') -> target
                else -> line(target, baseDir)
            }
            rest += next + raw.drop(name.length)
        }
        return rest.joinToString("")
    }

    fun parse(text: String, baseDir: File): List<String> =
        text.removePrefix("\uFEFF").lineSequence()
            // Not trimmed: a file name may begin or end with a space.
            .filter { it.isNotBlank() && !it.trimStart().startsWith("#") }
            .map { line ->
                // Only a Windows path has no "/"; elsewhere "\" is part of a name.
                val path = line.removePrefix("file://").let { if ('/' in it) it else it.replace('\\', '/') }
                normalize(if (path.startsWith("/")) path else "${baseDir.path}/$path")
            }
            .toList()

    fun write(paths: List<String>, baseDir: File): String = buildString {
        append("#EXTM3U\n")
        for (path in paths) append(line(path, baseDir)).append('\n')
    }

    internal fun appendLine(path: String, baseDir: File): String = line(path, baseDir) + "\n"

    private fun line(path: String, baseDir: File): String {
        val line = relative(normalize(path), normalize(baseDir.path))
        // "./" for a name that would read as a comment or a Windows path.
        return if (line.startsWith("/") || line.startsWith("../")) line else "./$line"
    }

    /** The lines of one song, its "#EXTINF" above it included, and before which line of the rest they stood. */
    class Entry(val line: Int, val text: String)

    /** The line numbers a sequence of single moves would have used, from one pass over the playlist.
     * A skipped file still occupies its lines. Repeated entries of the same file come out together. */
    internal class Positions(text: String, baseDir: File, paths: Set<String>) {
        private class Match(val index: Int, val entry: Entry, val length: Int)
        private val matches = mutableMapOf<String, MutableList<Match>>()
        private val removed: IntArray

        init {
            var count = 0
            var lines = 0
            take(text, baseDir, paths) { path, entry, length ->
                matches.getOrPut(path) { mutableListOf() }
                    .add(Match(++count, Entry(entry.line + lines, entry.text), length))
                lines += length
            }
            removed = IntArray(count + 1)
        }

        val files get() = matches.keys

        // Prefix sums by match index keep updates and lookups logarithmic even in a long playlist.
        fun entries(path: String): List<Entry> {
            var own = 0
            return matches.getValue(path).map { match ->
                var line = match.entry.line - own
                var i = match.index - 1
                while (i > 0) {
                    line -= removed[i]
                    i -= i and -i
                }
                own += match.length
                Entry(line, match.entry.text)
            }
        }

        fun remove(path: String) {
            for (match in matches.getValue(path)) {
                var i = match.index
                while (i < removed.size) {
                    removed[i] += match.length
                    i += i and -i
                }
            }
        }
    }

    /** [text] without the entries of [path], and those entries. */
    fun take(text: String, baseDir: File, path: String): Pair<String, List<Entry>> {
        val entries = mutableListOf<Entry>()
        val rest = take(text, baseDir, setOf(normalize(path))) { _, entry, _ -> entries.add(entry) }
        return rest to entries
    }

    internal fun take(
        text: String, baseDir: File, normalized: Set<String>, keep: ((String, Entry, Int) -> Unit)? = null
    ): String {
        val rest = mutableListOf<String>()
        for (line in lines(text)) {
            val path = parse(line, baseDir).singleOrNull()
            if (path == null || path !in normalized) {
                rest += line
                continue
            }
            val info = takeInfo(rest)
            keep?.invoke(path, Entry(rest.size, info.joinToString("") + line), info.size + 1)
        }
        return rest.joinToString("")
    }

    private fun takeInfo(rest: MutableList<String>): List<String> {
        val comments = rest.takeLastWhile { it.trimStart().startsWith("#") }
        val info = comments.dropWhile { !it.trimStart().startsWith("#EXTINF") }
        repeat(info.size) { rest.removeAt(rest.lastIndex) }
        return info
    }

    /** Undoes [take], also for a song that is at another [path] now. */
    fun putBack(text: String, baseDir: File, path: String, entries: List<Entry>): String {
        if (normalize(path) in parse(text, baseDir)) return text
        val lines = lines(text).toMutableList()
        for (entry in entries.asReversed()) {
            val index = entry.line.coerceAtMost(lines.size)
            val own = lines(entry.text).toMutableList()
            if (parse(own.last(), baseDir) != listOf(normalize(path))) own[own.lastIndex] = line(path, baseDir) + "\n"
            if (index > 0) lines[index - 1] = lines[index - 1].withLineEnd()
            if (index < lines.size) own[own.lastIndex] = own.last().withLineEnd()
            lines.addAll(index, own)
        }
        return lines.joinToString("")
    }

    /** With their line ends. */
    private fun lines(text: String): List<String> =
        text.split(Regex("(?<=\n)|(?<=\r)(?!\n)")).filter { it.isNotEmpty() }

    private fun String.withLineEnd(): String = if (endsWith('\n') || endsWith('\r')) this else this + "\n"

    /** "/a/b/../c/./d" → "/a/c/d". */
    internal fun normalize(path: String): String {
        val parts = ArrayDeque<String>()
        for (part in path.split('/')) {
            when (part) {
                "", "." -> {}
                ".." -> parts.removeLastOrNull()
                else -> parts.addLast(part)
            }
        }
        return parts.joinToString("/", prefix = "/")
    }

    /** [target] seen from [base], e.g. "/m/Rock/a.mp3" from "/m/Playlists" → "../Rock/a.mp3". */
    internal fun relative(target: String, base: String): String {
        val t = target.split('/').filter { it.isNotEmpty() }
        val b = base.split('/').filter { it.isNotEmpty() }
        var common = 0
        while (common < t.size && common < b.size && t[common] == b[common]) common++
        if (common == 0) return target
        return (List(b.size - common) { ".." } + t.drop(common)).joinToString("/")
    }
}

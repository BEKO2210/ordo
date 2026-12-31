/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text.home

import android.content.Context
import me.zhanghai.android.files.vault.VaultProvider
import me.zhanghai.android.files.viewer.document.DocumentFile
import androidx.annotation.StringRes
import java.io.File
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.externalTextTypes
import me.zhanghai.android.files.file.guessFromExtension
import me.zhanghai.android.files.filelist.ContentSearch
import me.zhanghai.android.files.filelist.OrdoLink
import me.zhanghai.android.files.home.HomeRepository
import me.zhanghai.android.files.settings.HiddenFromView
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.text.TextDrafts
import me.zhanghai.android.files.viewer.text.TextPlaceStore
import me.zhanghai.android.files.viewer.text.isTextEditorType
import me.zhanghai.android.files.viewer.text.readable
import me.zhanghai.android.files.viewer.video.subtitles.SubtitleFiles

enum class TextKind(@StringRes val labelRes: Int) {
    NOTES(R.string.text_home_notes),
    CODE(R.string.text_home_code);

    companion object {
        private val NOTE_ENDINGS = setOf("txt", "text", "md", "markdown", "mkd", "mdown")
        // Code, structured text and configuration files. For other endings Android’s type decides.
        private val CODE_ENDINGS = (
            "atom bash bat c cc cfg cmake conf cpp cs csproj css csv cxx dart dic diff dockerignore editorconfig eml env geojson " +
                "gitattributes gitconfig gitignore gitmodules go gpx gradle groovy h har hh hpp " +
                "hxx ini ino ipynb java js json json5 jsonc jsonl jsx kml ksh kt kts less lst lua mjs ndjson nfo opml patch php phtml plist pom prop properties " +
                "ps1 psm1 py pyi pyw rake rb rs rss rst sass scss service sh sql svelte swift tex toml ts tsv tsx vue webmanifest " +
                "xaml xml xsd xsl xslt yaml yml zsh"
            ).split(' ').toSet() + externalTextTypes.keys + SubtitleFiles.MIME_TYPES.keys
        private const val LOG_ENDING = "log"
        internal val endings get() = NOTE_ENDINGS + CODE_ENDINGS + LOG_ENDING
        private val OLD_LOG = Regex("""\.log\.\d+$""")

        /** Null for a file that is no text to write on. [mimeType] is what the phone's index says. */
        fun of(name: String, mimeType: String?): TextKind? {
            // A film can be called .ts like a program.
            if (mimeType != null && (mimeType.startsWith("video/") || mimeType.startsWith("audio/") || mimeType.startsWith("image/"))) return null
            val lower = name.lowercase()
            val ending = lower.substringAfterLast('.', "")
            return when {
                ending == LOG_ENDING || OLD_LOG.containsMatchIn(lower) -> CODE
                ending in NOTE_ENDINGS -> NOTES
                ending in CODE_ENDINGS -> CODE
                ending.isEmpty() -> null
                MimeType.guessFromExtension(ending).isTextEditorType() -> CODE
                else -> null
            }
        }
    }
}

/** A text of the phone. With a [line] (from 0) it is one that was written on; [draft] names what was written if it is not saved. */
class TextFile(
    override val path: String, val kind: TextKind, override val size: Long, override val timeMs: Long, val line: Int? = null, val draft: String? = null,
    /** Where it is for the editor: also a text on a server can have a draft. */
    val file: Path = Paths.get(path), private val preview: String? = null
) : DocumentFile {
    val title: String get() = preview ?: name
}

/** Where Ordo Text knows its texts from: the phone's own index, and what the editor remembers. Nothing here walks through folders. */
object TextLibrary {
    /** Like the file list: what is hidden there is not named here either. Every list and search of Ordo Text passes through here. */
    private fun isShown(path: String, showHiddenFiles: Boolean): Boolean =
        (showHiddenFiles || "/." !in path && !isHiddenFromView(path)) && "/${Trash.DIRECTORY_NAME}/" !in path

    /** The file itself, or a folder it is in. */
    private fun isHiddenFromView(path: String): Boolean = path.startsWith('/') &&
        generateSequence(path) { it.substringBeforeLast('/').ifEmpty { null } }.any { HiddenFromView.contains(Paths.get(it)) }

    /** What Ordo itself puts beside a file or in its place. The file list shows it, but nobody writes on it. */
    private fun isOwn(name: String): Boolean =
        name.endsWith(OrdoLink.EXTENSION, ignoreCase = true) || "$name.".contains(EditRecipeStore.SUFFIX + ".", ignoreCase = true)

    private val showHiddenFiles get() = Settings.FILE_LIST_SHOW_HIDDEN_FILES.valueCompat

    fun texts(context: Context): List<TextFile> {
        val showHiddenFiles = showHiddenFiles
        return HomeRepository(context).loadFiles { name, mimeType -> !isOwn(name) && TextKind.of(name, mimeType) != null }.mapNotNull {
            if (!isShown(it.path, showHiddenFiles)) null
            else TextFile(it.path, TextKind.of(it.name, it.mimeType)!!, it.size, it.modifiedMs)
        }
    }

    fun edited(): List<TextFile> {
        val showHiddenFiles = showHiddenFiles
        return TextPlaceStore(application).readAll().asSequence().mapNotNull { entry ->
            val file = runCatching { File(java.net.URI(entry.pathUri)) }.getOrNull() ?: return@mapNotNull null
            if (isOwn(file.name) || !isShown(file.path, showHiddenFiles) || !file.isFile) return@mapNotNull null
            TextFile(file.path, kindOf(file.name), file.length(), entry.savedAtMs, entry.place)
        }.take(MAX_EDITED).toList()
    }

    /** Also of a file that is gone or that no list names: what was typed is still there. */
    fun drafts(): List<TextFile> {
        val showHiddenFiles = showHiddenFiles
        return TextDrafts.list().filter { !VaultProvider.isVault(it.file) && isShown(readable(it.file), showHiddenFiles) }.map {
            val path = readable(it.file)
            TextFile(path, kindOf(path.substringAfterLast('/')), 0, it.savedAtMs, it.line, it.id, it.file, it.preview)
        }
    }

    // The editor also opens what this page would not have listed.
    private fun kindOf(name: String) = TextKind.of(name, null) ?: TextKind.CODE

    /** Those of [texts] with [query] in the name, then those with it in the text; [found] gets all so far. Ends when interrupted. */
    fun search(texts: List<TextFile>, query: String, found: (List<TextFile>, isDone: Boolean) -> Unit) {
        val search = ContentSearch(query, useRegex = false, searchContent = true)
        val (named, others) = texts.partition { search.nameMatches(it.name) }
        found(named, others.isEmpty())
        val all = named.toMutableList()
        var told = System.nanoTime()
        for (text in others) {
            if (Thread.interrupted()) throw InterruptedException()
            if (text.size > ContentSearch.MAX_CONTENT_SIZE) continue
            val matches = try {
                File(text.path).inputStream().use { search.contentMatches(it) }
            } catch (e: java.io.InterruptedIOException) {
                throw InterruptedException()
            } catch (e: java.io.IOException) {
                false
            }
            if (matches) all += text
            if (matches && System.nanoTime() - told > 300_000_000) {
                found(all.toList(), false)
                told = System.nanoTime()
            }
        }
        found(all.toList(), true)
    }

    private const val MAX_EDITED = 8
}

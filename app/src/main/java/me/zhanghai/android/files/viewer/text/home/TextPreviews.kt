/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.text.home

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java8.nio.file.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.isAppPrivateFile
import me.zhanghai.android.files.settings.HiddenFromView
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.vault.VaultProvider
import me.zhanghai.android.files.viewer.FilePlaceStore
import me.zhanghai.android.files.viewer.text.TextDrafts
import me.zhanghai.android.files.viewer.text.TextEditorViewModel
import me.zhanghai.android.files.viewer.text.codeColors
import me.zhanghai.android.files.viewer.text.nameOf

/** A draft can outlive its original. Keep the same path restrictions even when the file is gone. */
private fun File.isPublicTextPath(requireFile: Boolean): Boolean = try {
    isAbsolute && "/." !in path && "/${Trash.DIRECTORY_NAME}/" !in path && (!requireFile || isFile) && canonicalPath == path &&
        !application.isAppPrivateFile(path) && generateSequence(Paths.get(path)) { it.parent }.none(HiddenFromView::contains)
} catch (_: Exception) {
    false
}

/** Pins, sharing and previews read from the original still require a real file. */
internal fun File.isPublicText(): Boolean = isPublicTextPath(requireFile = true)

internal class TextPins : FilePlaceStore(application, NAME, keepsStart = true) {
    fun set(files: List<String>, on: Boolean, done: () -> Unit) = enqueue {
        val uris = files.filter { !on || File(it).isPublicText() }.map { nameOf(Paths.get(it)) }
        if (on) pinAll(uris) else forget(uris.toSet())
        me.zhanghai.android.files.app.mainExecutor.execute(done)
    }

    companion object { const val NAME = "text_pins" }
}

/** No disk or memory cache. One bounded prefix per attached holder, with at most two workers. */
internal object TextPreviews {
    private val io = Dispatchers.IO.limitedParallelism(2)
    private const val LIMIT = 4096

    suspend fun load(file: TextFile, accent: Int): CharSequence? = runInterruptible(io) {
        try {
            val local = File(file.path)
            val draft = file.draft
            if (VaultProvider.isVault(file.file) || !local.isPublicTextPath(requireFile = draft == null)) {
                return@runInterruptible null
            }
            val prefix = if (draft != null) {
                TextDrafts.prefix(draft, file.file, LIMIT, ::read)
            } else {
                if (local.length() > TextEditorViewModel.MAX_FILE_SIZE) return@runInterruptible null
                local.inputStream().use { read(it) }
            }
            if (prefix.isNullOrBlank() || !local.isPublicTextPath(requireFile = draft == null)) null
            else format(prefix, file.kind, accent)
        } catch (_: java.io.IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    /** Do not read one more character to finish a multi-byte sequence at the boundary. */
    internal fun read(input: InputStream, draft: Boolean = false): String? {
        val bytes = ByteArray(LIMIT)
        var size = 0
        while (size < bytes.size) {
            val count = input.read(bytes, size, bytes.size - size)
            if (count <= 0) break
            size += count
        }
        val start = if (draft && bytes[0] == 0.toByte()) {
            val end = bytes.indexOf(10)
            if (end < 0) return null
            end + 1
        } else 0
        val out = CharBuffer.allocate(size)
        val result = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, start, size - start), out, size < LIMIT)
        if (result.isError) return null
        out.flip()
        return out.toString().removePrefix("\uFEFF").takeUnless { text ->
            text.any { it.isISOControl() && it !in "\r\n\t" }
        }
    }

    private val task = Regex("""^\s*[-*+]\s+\[([xX ])]\s*""")
    private val title = Regex("""^#{1,6}\s+""")
    private val bold = Regex("""\*\*([^*]+)\*\*""")
    private val tokens = Regex("""//.*|#.*|"[^"\n]*"|'[^'\n]*'|\b\d+(?:\.\d+)?|\b[a-zA-Z_]\w*""")
    private val keywords = "val var const let fun def fn import from class package return if else for in while private public void true false null new function async await export".split(' ').toSet()

    fun format(text: String, kind: TextKind, accent: Int): CharSequence {
        val lines = text.lineSequence().take(12).map { it.take(160) }
        val out = SpannableStringBuilder()
        fun span(style: Any, start: Int, end: Int = out.length) {
            if (end > start) out.setSpan(style, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (kind == TextKind.CODE) {
            val source = lines.joinToString("\n")
            out.append(source)
            val colors = codeColors(CODE_PAPER, accent, CODE_PAPER)
            for (match in tokens.findAll(source)) {
                val word = match.value
                val key = when {
                    word.startsWith("//") || word.startsWith('#') -> "comment"
                    word.first() in "\"'" -> "string"
                    word.first().isDigit() -> "number"
                    word in keywords -> "keyword"
                    word.first().isUpperCase() -> "type"
                    else -> "name"
                }
                span(ForegroundColorSpan(colors.getValue(key)), match.range.first, match.range.last + 1)
            }
        } else for ((i, line) in lines.withIndex()) {
            if (i > 0) out.append('\n')
            val start = out.length
            val heading = title.find(line)
            val check = task.find(line)
            val done = check != null && check.groupValues[1] != " "
            if (check != null) {
                out.append(if (done) "☑  " else "☐  ")
                span(ForegroundColorSpan(accent), start)
            }
            var cursor = (heading ?: check)?.value?.length ?: 0
            for (match in bold.findAll(line, cursor)) {
                out.append(line.substring(cursor, match.range.first))
                val from = out.length
                out.append(match.groupValues[1])
                span(StyleSpan(Typeface.BOLD), from)
                cursor = match.range.last + 1
            }
            out.append(line.substring(cursor))
            if (done) span(StrikethroughSpan(), start + 3)
            if (heading != null) {
                span(StyleSpan(Typeface.BOLD), start)
                span(RelativeSizeSpan(1.32f), start)
            }
        }
        return out
    }

    const val CODE_PAPER = 0xFF182234.toInt()
}

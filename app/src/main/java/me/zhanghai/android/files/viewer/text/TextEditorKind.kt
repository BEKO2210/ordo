/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import android.content.Context
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.settings.SettingLiveData
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.FilePlaceStore
import me.zhanghai.android.files.viewer.text.home.TextKind

/** How the editor shows a file of this [name], and what it offers for it. */
internal class TextEditorKind(name: String) {
    private val ending = name.substringAfterLast('.', "").lowercase()
    val isMarkdown = ending in MARKDOWN_ENDINGS

    /** Whether it can be shown "Formatted". */
    val hasFormat = isMarkdown || ending in FORMAT_ENDINGS

    /**
     * Written for people: letters of their own width, lines that wrap, the keyboard's suggestions, no brackets that close by themselves.
     * In code, data and logs a line stays a line.
     */
    val isProse = when (TextKind.of(name, null)) {
        TextKind.NOTES -> true
        // Android takes many a file for plain text; what Ordo Text knows as code is none.
        null -> MimeType.guessFromPath(name).value in PROSE_TYPES
        else -> false
    }

    val lineNumbers: SettingLiveData<Boolean> = if (isProse) Settings.TEXT_EDITOR_NOTE_LINE_NUMBERS else Settings.TEXT_EDITOR_LINE_NUMBERS
    val wrap: SettingLiveData<Boolean> = if (isProse) Settings.TEXT_EDITOR_WRAP else Settings.TEXT_EDITOR_CODE_WRAP

    /** In sp, or 0 for the size of the design. Until Ordo 1.5.1 there was one size for all. */
    var textSize: Int
        get() = ownTextSize.valueCompat.takeIf { it > 0 } ?: Settings.TEXT_EDITOR_TEXT_SIZE.valueCompat
        set(value) = ownTextSize.putValue(value)
    private val ownTextSize get() = if (isProse) Settings.TEXT_EDITOR_NOTE_TEXT_SIZE else Settings.TEXT_EDITOR_CODE_TEXT_SIZE

    /**
     * What a file is opened in that was never switched: a Markdown file of more than a screen is mostly there to be read, and in its
     * tables and links that is hard. A short note is written on, and so are code and data, where the signs themselves matter.
     */
    fun firstView(text: String): String = if (isMarkdown && text.length > LONG_TEXT) "read" else "write"

    private companion object {
        /** Same as in utils/text-editor/src/languages.js. */
        val MARKDOWN_ENDINGS = setOf("md", "markdown", "mkd", "mdown")
        val FORMAT_ENDINGS = "json webmanifest geojson har ipynb xml svg xsd xsl xslt plist rss atom opml gpx kml xaml csproj pom csv tsv"
            .split(' ').toSet()
        val PROSE_TYPES = setOf("text/plain", "text/markdown")
        const val LONG_TEXT = 1500
    }
}

/** Whether a file was last seen as text, formatted or as both. */
internal class TextViewStore(context: Context) : FilePlaceStore(context, PREFERENCES_NAME, keepsStart = true) {
    companion object {
        const val PREFERENCES_NAME = "text_views"
        private val VIEWS = listOf("write", "read", "both")

        fun viewOf(name: String): String? = TextViewStore(application).read(name)?.let(VIEWS::getOrNull)

        // A long single line needs a character offset. Keep it out of Last edited, with the same privacy and move rules as views.
        fun readingOffset(name: String): Int =
            TextViewStore(application).read(name)?.let { (it - VIEWS.size).coerceAtLeast(0) } ?: 0

        fun leaveReading(name: String, offset: Int) {
            if (Settings.TEXT_REMEMBER_EDITED.valueCompat) TextViewStore(application).scheduleSave(name, VIEWS.size + offset)
        }

        /** Only of a file that may be remembered, like its place ([TextPlaceStore]). */
        fun leave(name: String, view: String) =
            TextViewStore(application).scheduleSave(name, isNew = Settings.TEXT_REMEMBER_EDITED.valueCompat) { VIEWS.indexOf(view) }
    }
}

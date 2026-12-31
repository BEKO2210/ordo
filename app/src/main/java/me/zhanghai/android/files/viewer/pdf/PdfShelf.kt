/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.content.Context
import java.io.File
import java.net.URI
import java8.nio.file.Paths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.isAppPrivateFile
import me.zhanghai.android.files.home.HomeRepository
import me.zhanghai.android.files.settings.HiddenFromView
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.FilePlaceStore
import me.zhanghai.android.files.viewer.Renamed
import me.zhanghai.android.files.viewer.document.DocumentFile

/** Always checked on IO, including on a preview hit. The file list's "show hidden" never applies here. */
internal fun File.isPublicPdfFile(): Boolean = try {
    isAbsolute && "/." !in path && "/${Trash.DIRECTORY_NAME}/" !in path && isFile &&
        canonicalPath == path && !application.isAppPrivateFile(path) &&
        generateSequence(Paths.get(path)) { it.parent }.none(HiddenFromView::contains)
} catch (_: Exception) {
    false
}

internal class PdfFile(
    override val path: String, override val size: Long, override val timeMs: Long, val pinned: Boolean, val lastRead: Long?,
    val page: Int?, val count: Int?
) : DocumentFile {
    val uri get() = Paths.get(path).toUri().toString()
}

/** Page zero deliberately has no PdfPageStore entry. The second store remembers even these visits and the
 * page count at the time. Never open a document to populate the library. */
internal class PdfShelf(private val context: Context) {
    private val pages = PdfPageStore(context)
    val recent = FilePlaceStore(context, RECENT, keepsStart = true)
    val pins = FilePlaceStore(context, PINS, keepsStart = true)

    fun files(): List<PdfFile> {
        val pinned = pins.readAll().mapTo(hashSetOf()) { it.pathUri }
        val remember = Settings.PDF_REMEMBER.valueCompat
        val visits = if (remember) recent.readAll().associateBy { it.pathUri } else emptyMap()
        val places = if (remember) pages.readAll().associateBy { it.pathUri } else emptyMap()
        return HomeRepository(context).loadFiles { name, type ->
            name.endsWith(".pdf", ignoreCase = true) || type == "application/pdf"
        }.mapNotNull { item ->
            if (!File(item.path).isPublicPdfFile()) return@mapNotNull null
            val key = Paths.get(item.path).toUri().toString()
            val visit = visits[key]
            val place = places[key]
            val count = visit?.place?.takeIf { it in 1..PDF_MAX_PAGES }
            val page = place?.place?.takeIf { it in 0 until (count ?: PDF_MAX_PAGES) } ?: count?.let { 0 }
            PdfFile(item.path, item.size, item.modifiedMs, key in pinned, visit?.savedAtMs ?: place?.savedAtMs, page, count)
        }.also(PdfPreviews::retain)
    }

    fun leave(uri: String, page: Int, count: Int) = FilePlaceStore.enqueue {
        if (!Settings.PDF_REMEMBER.valueCompat) return@enqueue
        if (!uri.startsWith("file:")) {
            // Keep the existing position behaviour for Ordo's remote paths, never list them.
            pages.save(uri, page)
        } else if (isPublic(uri)) {
            pages.save(uri, page)
            recent.save(uri, count)
            changed()
        } else {
            pages.forgetIfGone(uri)
            recent.forgetIfGone(uri)
        }
    }

    fun pin(uris: List<String>, on: Boolean) = FilePlaceStore.enqueue {
        if (on) pins.pinAll(uris.filter(::isPublic)) else pins.forget(uris.toSet())
        changed()
    }

    fun clearHistory() {
        pages.clear()
        recent.clear()
        FilePlaceStore.enqueue { changed() }
    }

    fun moved(from: String, to: String) {
        PdfPreviews.clear()
        for (store in listOf(pages, recent, pins)) store.scheduleRename { Renamed.of(it, from, to) }
        FilePlaceStore.enqueue { changed() }
    }

    fun forget(uris: Set<String>) {
        recent.forget(uris)
        pins.forget(uris)
        changed()
    }

    companion object {
        const val RECENT = "pdf_recent"
        const val PINS = "pdf_pins"
        val changes = MutableStateFlow(0)
        fun changed() = changes.update { it + 1 }

        private fun isPublic(uri: String) = runCatching { File(URI(uri)).isPublicPdfFile() }.getOrDefault(false)
    }
}

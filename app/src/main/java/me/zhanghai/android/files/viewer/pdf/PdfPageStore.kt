/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.pdf

import android.content.Context
import me.zhanghai.android.files.viewer.FilePlaceStore

/** The page (from 0) each PDF was left at; the first page is no entry. */
internal class PdfPageStore(context: Context) : FilePlaceStore(context, PREFERENCES_NAME, keepsStart = false) {
    companion object {
        const val PREFERENCES_NAME = "pdf_pages"

        fun drain() = FilePlaceStore.drain()
    }
}

/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import java.io.File

/** The translation pipeline appends one line per approved batch. */
internal object TranslationLanguages {
    private val directory = File("../utils/translations")
    private val quantities = directory.resolve("quantities.txt").readLines().flatMap { line ->
        val (codes, forms) = line.split(':')
        val required = forms.trim().split(' ').toSet()
        codes.split(' ').map { it to required }
    }.toMap()

    val folders = directory.resolve("complete.txt").readLines().flatMap { it.split(' ') }.associate { code ->
        val qualifier = if (code == "id") "in" else code
        "values-$qualifier" to quantities.getValue(code)
    }.also { require(it.isNotEmpty()) }
}

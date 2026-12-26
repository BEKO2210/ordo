/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

/**
 * Google Play translates Ordo's texts into these languages on upload, but leaves `<plurals>` out: "3 files" stayed
 * English in an otherwise translated app. The plurals for them live in the repository.
 */
class PluralTranslationsTest {
    private val res = File("src/main/res")

    // Folder to the quantities its language tells apart.
    private val languages = mapOf(
        "values-bn" to setOf("one", "other"),
        "values-es" to setOf("one", "many", "other"),
        "values-fr" to setOf("one", "many", "other"),
        "values-hi" to setOf("one", "other"),
        "values-in" to setOf("other"),
        "values-ja" to setOf("other"),
        "values-pt" to setOf("one", "many", "other"),
        "values-ru" to setOf("one", "few", "many", "other")
    )

    private fun plurals(folder: String): Map<String, Map<String, String>> =
        File(res, folder).listFiles { file -> file.extension == "xml" }!!.flatMap { file ->
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
                .getElementsByTagName("plurals")
            (0 until nodes.length).map { nodes.item(it) as Element }
        }.filter { it.getAttribute("translatable") != "false" }.associate { plural ->
            val items = plural.getElementsByTagName("item")
            plural.getAttribute("name") to (0 until items.length).map { items.item(it) as Element }
                .associate { it.getAttribute("quantity") to it.textContent }
        }

    private fun placeholders(text: String): List<String> =
        Regex("""%(?:\d+\$)?,?[ds]""").findAll(text).map { it.value }.sorted().toList()

    @Test
    fun everyPluralIsTranslatedWithItsQuantitiesAndPlaceholders() {
        val english = plurals("values")
        val problems = mutableListOf<String>()
        for ((folder, quantities) in languages) {
            val translated = plurals(folder)
            for ((name, source) in english) {
                val items = translated[name]
                if (items == null) {
                    problems += "$folder/$name: missing"
                    continue
                }
                if (!items.keys.containsAll(quantities)) problems += "$folder/$name: quantities ${items.keys}"
                for ((quantity, text) in items) {
                    // Any other quantity may spell the number out ("since yesterday"), but never invent a placeholder.
                    val wanted = placeholders(source.getValue("other"))
                    val found = placeholders(text)
                    val fits = if (quantity == "other") found == wanted else wanted.containsAll(found)
                    if (!fits) problems += "$folder/$name/$quantity: placeholders in \"$text\""
                }
            }
        }
        assertEquals(problems.joinToString("\n"), 0, problems.size)
    }
}

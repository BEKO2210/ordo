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
 * Ordo brings its own texts in these languages (utils/translations). Google Play's automatic translation, which
 * supplied them before, changed strings behind our back and once made the app impossible to install. A text that is
 * missing here would show in English in the middle of a translated screen, so every new one has to be translated.
 */
class StringTranslationsTest {
    private val res = File("src/main/res")
    private val folders = listOf("values-bn", "values-es", "values-fr", "values-hi", "values-in", "values-ja", "values-pt",
        "values-ru")

    private class Texts(val strings: Map<String, String>, val arrays: Map<String, List<String>>)

    private fun texts(folder: String): Texts {
        val strings = mutableMapOf<String, String>()
        val arrays = mutableMapOf<String, List<String>>()
        File(res, folder).listFiles { file -> file.extension == "xml" && !file.name.startsWith("donottranslate") }!!
            .forEach { file ->
                val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
                val children = root.childNodes
                (0 until children.length).mapNotNull { children.item(it) as? Element }
                    .filter { it.getAttribute("translatable") != "false" }
                    .forEach { element ->
                        when (element.tagName) {
                            "string" -> strings[element.getAttribute("name")] = element.textContent
                            "string-array" -> {
                                val items = element.getElementsByTagName("item")
                                arrays[element.getAttribute("name")] =
                                    (0 until items.length).map { items.item(it).textContent }
                            }
                        }
                    }
            }
        return Texts(strings, arrays)
    }

    private fun placeholders(text: String): List<String> =
        // No space among the flags: "100 % the original" is a percent sign and a word, not a placeholder.
        Regex("""%(?:\d+\$)?[,+\-0#]*\d*(?:\.\d+)?[a-zA-Z%]""").findAll(text).map { it.value }.sorted().toList()

    @Test
    fun everyTextIsTranslatedWithItsPlaceholders() {
        val english = texts("values")
        val problems = mutableListOf<String>()
        for (folder in folders) {
            val translated = texts(folder)
            for ((name, source) in english.strings) {
                val text = translated.strings[name]
                when {
                    text == null -> problems += "$folder/$name: missing"
                    placeholders(text) != placeholders(source) -> problems += "$folder/$name: placeholders in \"$text\""
                }
            }
            for ((name, source) in english.arrays) {
                val items = translated.arrays[name]
                when {
                    items == null -> problems += "$folder/$name: array missing"
                    items.size != source.size -> problems += "$folder/$name: ${items.size} items, not ${source.size}"
                }
            }
        }
        assertEquals(problems.take(40).joinToString("\n"), 0, problems.size)
    }

    @Test
    fun textsTheCommandReaderExecutesStayEnglish() {
        // The reader knows German and English verbs only: a translated example chip did nothing, a translated clean-up
        // command was refused as "not sure this deletes".
        val english = texts("values")
        val strings = listOf("analysis_suggestion_old_downloads_command", "analysis_suggestion_download_apks_command")
        val arrays = listOf("ai_examples", "ai_examples_preview")
        // Chinese had them translated since before this test: the same chips did nothing there.
        for (folder in folders + listOf("values-zh-rCN", "values-zh-rTW")) {
            val translated = texts(folder)
            for (name in strings) assertEquals("$folder/$name", english.strings[name], translated.strings[name])
            for (name in arrays) assertEquals("$folder/$name", english.arrays[name], translated.arrays[name])
        }
    }
}

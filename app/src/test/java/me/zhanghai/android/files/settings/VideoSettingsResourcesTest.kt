/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import me.zhanghai.android.files.viewer.video.VideoPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class VideoSettingsResourcesTest {
    private fun parse(file: String) =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$file")).documentElement

    // House rule "never text only": every row of Ordo Video's settings carries a symbol, as the other settings do.
    @Test
    fun everyVideoSettingHasASymbol() {
        val all = parse("xml/settings_video.xml").getElementsByTagName("*")
        val rows = (0 until all.length).map { all.item(it) as Element }
            .filter { it.tagName != "PreferenceCategory" && it.tagName != "PreferenceScreen" }
        assertTrue(rows.size > 20)
        for (row in rows) {
            val icon = row.getAttribute("android:icon")
            assertTrue("${row.getAttribute("android:key")} has no symbol", icon.startsWith("@drawable/"))
            assertTrue(icon, File("src/main/res/drawable/${icon.removePrefix("@drawable/")}.xml").exists())
        }
    }

    // A symbol drawn on the 24 grid inside the 960 viewport shrinks to a dot ("auto_awesome" did): the new symbols'
    // paths reach well past 24.
    @Test
    fun newSymbolsUseTheirWholeViewport() {
        val drawables = File("src/main/res/drawable").listFiles { file ->
            file.name.startsWith("video_upscale_") || file.name.startsWith("settings_video_") ||
                file.name == "video_subtitles_off_icon_24dp.xml"
        }!!
        assertTrue(drawables.size >= 16)
        for (file in drawables) {
            val numbers = Regex("""-?\d+(\.\d+)?""").findAll(
                Regex("""pathData="([^"]*)"""").findAll(file.readText()).joinToString(" ") { it.groupValues[1] }
            ).map { it.value.toDouble() }.toList()
            assertTrue(file.name, numbers.max() > 240)
        }
    }

    // An entry too few or a swapped one would store another speed than the one it names.
    @Test
    fun everySpeedOfThePlayerIsInTheSettingsOfEveryLanguage() {
        fun items(file: String, name: String): List<String>? {
            val arrays = parse(file).getElementsByTagName("string-array")
            val array = (0 until arrays.length).map { arrays.item(it) as Element }
                .singleOrNull { it.getAttribute("name") == name } ?: return null
            return array.getElementsByTagName("item").let { items -> List(items.length) { items.item(it).textContent } }
        }
        assertEquals(
            VideoPrefs.SPEEDS,
            items("values/donottranslate_ordo_prefs.xml", "pref_entry_values_video_speed")!!.map { it.toFloat() }
        )
        val named = File("src/main/res").listFiles { file -> file.name.startsWith("values") }!!
            .flatMap { folder -> folder.listFiles { file -> file.extension == "xml" }!!.map { "${folder.name}/${it.name}" } }
            .mapNotNull { file -> items(file, "video_settings_speed_entries")?.let { file to it } }
        // English, German, Chinese twice, and every language that is finished.
        val finished = File("../utils/translations/complete.txt").readText().split(Regex("\\s+")).count { it.isNotEmpty() }
        assertEquals(finished + 4, named.size)
        for ((file, entries) in named) {
            assertEquals(file, VideoPrefs.SPEEDS, entries.map { entry ->
                // Persian writes its own digits and decimal sign.
                entry.substringBefore('×').trim().map { if (it.isDigit()) Character.digit(it, 10).toString() else if (it == ',' || it == '٫') "." else it.toString() }
                    .joinToString("").toFloat()
            })
        }
    }

    // The upscaling sheet explains every choice: one summary per entry, in English and German.
    @Test
    fun everyUpscalerChoiceHasAnExplanation() {
        for (values in listOf("values", "values-de")) {
            val arrays = parse("$values/video_picture_strings.xml").getElementsByTagName("string-array")
            fun items(name: String) = (0 until arrays.length).map { arrays.item(it) as Element }
                .single { it.getAttribute("name") == name }.getElementsByTagName("item").length
            assertEquals(values, items("video_settings_upscaler_entries"), items("video_settings_upscaler_summaries"))
        }
    }
}

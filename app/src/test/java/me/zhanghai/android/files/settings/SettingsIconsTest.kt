/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.settings

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class SettingsIconsTest {
    @Test
    fun everySettingsPageUsesEachIconOnlyOnce() {
        val pages = File("src/main/res/xml").listFiles { file ->
            file.name.startsWith("settings_") && file.extension == "xml"
        }!!.sortedBy { it.name }
        assertTrue("No settings pages found", pages.isNotEmpty())
        for (page in pages) {
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(page)
                .documentElement.getElementsByTagName("*")
            val rows = (0 until nodes.length).map { nodes.item(it) as Element }
                .filter { it.hasAttribute("android:icon") }
            val duplicates = rows.groupBy { it.getAttribute("android:icon") }
                .filterValues { it.size > 1 }
                .mapValues { (_, entries) -> entries.map { it.getAttribute("android:key") } }
            // No exceptions: all current duplicates have fitting existing replacements.
            assertEquals(page.name, emptyMap<String, List<String>>(), duplicates)
            for (row in rows) {
                val icon = row.getAttribute("android:icon").removePrefix("@drawable/")
                assertTrue("${page.name}: $icon", File("src/main/res/drawable/$icon.xml").exists())
            }
        }
    }
}

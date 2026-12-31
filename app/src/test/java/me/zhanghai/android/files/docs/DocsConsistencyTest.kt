/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.docs

import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.ai.CommandCheck
import me.zhanghai.android.files.ai.CommandModel
import me.zhanghai.android.files.ai.DeviceMemory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.File
import java.io.StringReader
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * README.md and docs/KI-BEFEHLE.md must say what the code does. When a fact here changes in the code, the docs
 * have to change with it, or this test fails.
 */
class DocsConsistencyTest {
    private val repo = File(System.getProperty("user.dir")!!).let { if (File(it, "README.md").exists()) it else it.parentFile!! }
    private val readme = File(repo, "README.md").readText()
    private val aiDoc = File(repo, "docs/KI-BEFEHLE.md").readText()
    private val readmeDe = File(repo, "README.de.md").readText()

    private fun gigabytesDe(bytes: Long) = gigabytes(bytes).replace('.', ',')

    private fun gigabytes(bytes: Long) = String.format(Locale.ROOT, "%.1f GB", bytes / 1e9)

    @Test
    fun readmeNamesTheShippedModelAndItsSize() {
        val quant = CommandModel.FILE_NAME.substringAfter("4b-").substringBefore(".gguf").uppercase(Locale.ROOT)
        assertTrue("README must name quant $quant", readme.contains("($quant)"))
        assertTrue("README must state model size", readme.contains("about ${gigabytes(CommandModel.SIZE)}"))
        assertTrue("KI-BEFEHLE.md must mark $quant as chosen",
            aiDoc.contains("**Qwen3.5-4B $quant** (gewählt"))
    }

    // Play uses region codes even for some languages with a single Android translation.
    @Test
    fun storeListingsFitGooglePlay() {
        val metadata = File(repo, "fastlane/metadata/android")
        val regional = mapOf(
            "bn" to "bn-BD", "es" to "es-ES", "fr" to "fr-FR", "hi" to "hi-IN", "ja" to "ja-JP",
            "pt" to "pt-BR", "ru" to "ru-RU", "tr" to "tr-TR", "it" to "it-IT", "pl" to "pl-PL",
            "ko" to "ko-KR", "nl" to "nl-NL", "pt-rPT" to "pt-PT", "cs" to "cs-CZ", "el" to "el-GR",
            "hu" to "hu-HU", "da" to "da-DK", "nb" to "no-NO", "fi" to "fi-FI", "iw" to "iw-IL",
            "is" to "is-IS", "gl" to "gl-ES", "eu" to "eu-ES"
        )
        val translations = File(repo, "utils/translations/complete.txt").readText().trim().split(Regex("\\s+"))
        val locales = setOf("de-DE", "en-US", "zh-CN", "zh-TW") + translations.map { regional[it] ?: it }
        assertEquals(locales, metadata.listFiles()!!.filter { it.isDirectory }.map { it.name }.toSet())
        val limits = mapOf(
            "title.txt" to 30, "short_description.txt" to 80,
            "full_description.txt" to 4000, "changelogs/default.txt" to 500
        )
        for (locale in locales) for ((name, limit) in limits) {
            val file = metadata.resolve("$locale/$name")
            assertTrue("Missing $file", file.isFile)
            val text = file.readText()
            val singleLine = name == "title.txt" || name == "short_description.txt"
            val value = if (singleLine) text.removeSuffix("\n") else text
            assertTrue("Empty $file", value.isNotBlank())
            assertTrue("$file exceeds $limit characters", value.length <= limit)
            if (singleLine) assertFalse("Multiple lines in $file", '\n' in value)
            if (name == "changelogs/default.txt") {
                assertEquals(file.toString(), "Ordo " + BuildConfig.VERSION_NAME, value.substringBefore('\n').removeSuffix(":"))
            }
        }
    }

    @Test
    fun readmeStatesTheRealRequirements() {
        assertTrue("README must state min RAM", readme.contains("at least ${DeviceMemory.boxGigabytes(CommandModel.minRam)} GB RAM"))
        assertTrue("README must state free space",
            readme.contains("about ${gigabytes(CommandModel.SIZE + CommandModel.SPARE_SPACE)} free space"))
    }

    @Test
    fun readmeDescribesEveryAction() {
        val words = mapOf("move" to "move", "copy" to "copy", "organize" to "tidy up", "delete" to "trash")
        CommandCheck.ACTIONS.forEach { action ->
            assertTrue("README must describe action $action", readme.contains(words.getValue(action)))
        }
    }

    // The settings the READMEs name must be the ones the app shows: the entry names before " – " in each language.
    @Test
    fun readmesNameTheRealSettings() {
        val res = File(repo, "app/src/main/res")
        fun entries(values: String, array: String): List<String> {
            val xml = File(res, "$values/settings_ordo_strings.xml").readText()
            val body = Regex("<string-array name=\"$array\">(.*?)</string-array>", RegexOption.DOT_MATCHES_ALL)
                .find(xml)!!.groupValues[1]
            return Regex("<item>(.*?)</item>").findAll(body).map { it.groupValues[1].substringBefore(" –") }.toList()
        }
        for ((readmeText, values) in listOf(readme to "values", readmeDe to "values-de")) {
            for (name in entries(values, "settings_ai_speed_entries") + entries(values, "settings_motion_entries") +
                entries(values, "settings_home_header_position_entries")) {
                assertTrue("README ($values) must name the setting \"$name\"",
                    readmeText.contains(name, ignoreCase = true))
            }
        }
    }

    @Test
    fun germanReadmeStatesTheSameFacts() {
        val quant = CommandModel.FILE_NAME.substringAfter("4b-").substringBefore(".gguf").uppercase(Locale.ROOT)
        assertTrue(readmeDe.contains("($quant)"))
        assertTrue(readmeDe.contains("rund ${gigabytesDe(CommandModel.SIZE)}"))
        assertTrue(readmeDe.contains("mindestens ${DeviceMemory.boxGigabytes(CommandModel.minRam)} GB RAM"))
        assertTrue(readmeDe.contains("rund ${gigabytesDe(CommandModel.SIZE + CommandModel.SPARE_SPACE)} freier Speicher"))
        assertTrue(readmeDe.contains("Version ${BuildConfig.VERSION_NAME}"))
        listOf("verschieben", "kopieren", "aufräumen", "Papierkorb").forEach { assertTrue(it, readmeDe.contains(it)) }
    }

    @Test
    fun readmeScreenshotsExist() {
        Regex("src=\"(docs/[^\"]+)\"").findAll(readme + readmeDe).forEach {
            assertTrue("missing ${it.groupValues[1]}", File(repo, it.groupValues[1]).exists())
        }
    }

    @Test
    fun relativeLinksInTranslatedDocsResolve() {
        val pages = listOf("en", "zh-CN", "zh-TW").flatMap { language ->
            File(repo, "docs/$language").listFiles { file -> file.extension == "md" }!!.toList()
        }
        assertTrue("translated docs are gone", pages.isNotEmpty())
        for (page in pages) {
            Regex("\\]\\(([^)\\s#]+)").findAll(page.readText()).map { it.groupValues[1] }
                .filterNot { it.startsWith("http") || it.startsWith("mailto:") }
                .forEach { assertTrue("${page.path}: $it is missing", File(page.parentFile, it).exists()) }
        }
    }

    @Test
    fun websiteImagesExist() {
        for (page in listOf("docs/index.html", "docs/en/index.html")) {
            val dir = File(repo, page).parentFile!!
            Regex("(?:src|poster)=\"((?:\\.\\./)?media/[^\"]+)\"").findAll(File(repo, page).readText()).forEach {
                assertTrue("$page: missing ${it.groupValues[1]}", File(dir, it.groupValues[1]).exists())
            }
        }
    }

    @Test
    fun readmeVersionAndAndroidMatchTheBuild() {
        assertTrue(readme.contains("version ${BuildConfig.VERSION_NAME}"))
        assertTrue(readme.contains("Android-7.0%2B"))
    }

    // Each foreground service type needs its own permission (API 34+ throws without it), and the Play
    // declaration doc must name the type the manifest really declares.
    @Test
    fun foregroundServiceTypesHavePermissionAndPlayDoc() {
        val manifest = File(repo, "app/src/main/AndroidManifest.xml").readText()
        val playDoc = File(repo, "docs/PLAY-BERECHTIGUNGEN.md").readText()
        val services = Regex("""\.(\w+Service)"\s+android:foregroundServiceType="(\w+)"""").findAll(manifest).toList()
        assertTrue("no foreground service found in the manifest", services.isNotEmpty())
        services.forEach {
            val (service, type) = it.destructured
            val permission = "FOREGROUND_SERVICE_" + type.replace(Regex("([a-z])([A-Z])"), "$1_$2").uppercase(Locale.ROOT)
            assertTrue("manifest must declare $permission", manifest.contains("android.permission.$permission\""))
            assertTrue("PLAY-BERECHTIGUNGEN.md must list $service as $type", playDoc.contains("$service` | `$type`"))
        }
    }

    // The Play permission inventory has to name every permission and every exported component the app
    // manifest declares, inside the two section-1 tables. A mention anywhere else in the file, including the
    // "Nicht im App-Manifest" list and the exported="false" prose, does not count. Library entries live in the
    // merged manifest and are not part of this check.
    @Test
    fun playDocNamesEveryAppPermissionAndExportedComponent() {
        val manifest = File(repo, "app/src/main/AndroidManifest.xml").readText()
        val playDoc = File(repo, "docs/PLAY-BERECHTIGUNGEN.md").readText()
        val permissions = manifestPermissions(manifest)
        assertTrue("no uses-permission in the app manifest", permissions.isNotEmpty())
        val permissionTable = sectionTable(playDoc, "### Berechtigungen")
        permissions.forEach { name ->
            val short = name.substringAfterLast('.')
            assertTrue("permission table must name $name", backticked(permissionTable, short))
        }
        val exported = exportedComponents(manifest)
        assertTrue("no exported component in the app manifest", exported.isNotEmpty())
        val exportedTable = sectionTable(playDoc, """### Exportierte Komponenten (`android:exported="true"`)""")
        exported.forEach { name ->
            val short = name.substringAfterLast('.')
            assertTrue("exported-component table must name $name", backticked(exportedTable, short))
        }
    }

    @Test
    fun aNameOnlyInTheNotInManifestListDoesNotCount() {
        val doc = """
            ### Berechtigungen

            | Berechtigung | Anmerkung |
            | --- | --- |
            | `INTERNET` | — |
            | `FOREGROUND_SERVICE_DATA_SYNC` | — |

            Nicht im App-Manifest: `ACCESS_FINE_LOCATION`, `READ_MEDIA_IMAGES`

            ### Berechtigungen aus Bibliotheken
        """.trimIndent()
        val table = sectionTable(doc, "### Berechtigungen")
        assertTrue(backticked(table, "INTERNET"))
        assertFalse(
            "a name only in the not-in-manifest list must not count",
            backticked(table, "ACCESS_FINE_LOCATION")
        )
        assertFalse(
            "FOREGROUND_SERVICE must not match FOREGROUND_SERVICE_DATA_SYNC",
            backticked(table, "FOREGROUND_SERVICE")
        )
    }

    @Test
    fun aNameOnlyInTheNotExportedProseDoesNotCount() {
        val doc = """
            ### Exportierte Komponenten (`android:exported="true"`)

            | Komponente | Filter |
            | --- | --- |
            | `home.HomeActivity` | MAIN |

            `exported="false"`: `home.OnboardingActivity`

            ### `<queries>`
        """.trimIndent()
        val table = sectionTable(doc, """### Exportierte Komponenten (`android:exported="true"`)""")
        assertTrue(backticked(table, "HomeActivity"))
        assertFalse(backticked(table, "OnboardingActivity"))
    }

    @Test
    fun manifestParseSkipsCommentsRemovesAndReadsSdk23() {
        val xml = """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android" xmlns:tools="http://schemas.android.com/tools">
                <uses-permission android:name="android.permission.INTERNET" />
                <!-- <uses-permission android:name="android.permission.CAMERA" /> -->
                <uses-permission android:name="android.permission.NFC" tools:node="remove" />
                <uses-permission-sdk-23 android:name="android.permission.ACCESS_COARSE_LOCATION" />
                <activity android:name=".Visible" android:exported="true" />
                <activity android:name=".Hidden" android:exported="false" />
                <provider android:name=".Removed" android:exported="true" tools:node="remove" />
            </manifest>
        """.trimIndent()
        val permissions = manifestPermissions(xml)
        assertTrue(permissions.contains("android.permission.INTERNET"))
        assertTrue(permissions.contains("android.permission.ACCESS_COARSE_LOCATION"))
        assertFalse(permissions.contains("android.permission.CAMERA"))
        assertFalse(permissions.contains("android.permission.NFC"))
        val exported = exportedComponents(xml)
        assertTrue(exported.contains(".Visible"))
        assertFalse(exported.contains(".Hidden"))
        assertFalse(exported.contains(".Removed"))
    }

    private fun manifestPermissions(xml: String): List<String> {
        val doc = parseManifest(xml)
        val names = mutableListOf<String>()
        for (tag in listOf("uses-permission", "uses-permission-sdk-23")) {
            val nodes = doc.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val element = nodes.item(i) as Element
                if (element.getAttribute("tools:node") == "remove") continue
                val name = element.getAttribute("android:name")
                if (name.isNotEmpty()) names += name
            }
        }
        return names
    }

    private fun exportedComponents(xml: String): List<String> {
        val doc = parseManifest(xml)
        val names = mutableListOf<String>()
        for (tag in listOf("activity", "activity-alias", "service", "receiver", "provider")) {
            val nodes = doc.getElementsByTagName(tag)
            for (i in 0 until nodes.length) {
                val element = nodes.item(i) as Element
                if (element.getAttribute("tools:node") == "remove") continue
                if (element.getAttribute("android:exported") != "true") continue
                val name = element.getAttribute("android:name")
                if (name.isNotEmpty()) names += name
            }
        }
        return names
    }

    private fun parseManifest(xml: String): org.w3c.dom.Document {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        factory.isExpandEntityReferences = false
        return factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
    }

    /** The first markdown table under a heading, and nothing after it. */
    private fun sectionTable(doc: String, heading: String): String {
        val lines = doc.lines()
        val start = lines.indexOfFirst { it.trim() == heading }
        check(start >= 0) { "heading missing: $heading" }
        val table = mutableListOf<String>()
        var seen = false
        for (line in lines.drop(start + 1)) {
            if (line.startsWith("|")) {
                seen = true
                table += line
            } else if (seen) {
                break
            }
        }
        check(table.isNotEmpty()) { "table missing under $heading" }
        return table.joinToString("\n")
    }

    private fun backticked(table: String, short: String): Boolean =
        Regex("""`(?:[\w.]+\.)?${Regex.escape(short)}`""").containsMatchIn(table)
}

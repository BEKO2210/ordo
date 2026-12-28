/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.theme

import com.google.android.material.color.utilities.Hct
import com.google.android.material.color.utilities.MaterialDynamicColors
import com.google.android.material.color.utilities.SchemeContent
import me.zhanghai.android.files.file.FolderColor
import me.zhanghai.android.files.theme.custom.CustomAccent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The twelve accents and that of the new design must be readable in light and dark: WCAG 2.2 contrast ratios, computed from the colour values
 * the accent overlays really use (read from the resource XML of the repository, @color references followed,
 * values-night on top of values for dark). docs/BARRIEREFREIHEIT.md lists what this covers and what it does not.
 *
 * - 1.4.3 text (4.5:1): accent as text, onPrimary on primary, onPrimaryContainer on primaryContainer,
 *   the snackbar action (primaryInverse) on the inverse surface.
 * - 1.4.11 non-text (3:1): the accent as progress bar, switch, ring, icon against page and card backgrounds.
 */
class AccentContrastTest {
    private val repo = File(System.getProperty("user.dir")!!).let { if (File(it, "README.md").exists()) it else it.parentFile!! }
    private val res = File(repo, "app/src/main/res")

    private class Check(val theme: String, val accent: String, val what: String, val ratio: Double, val min: Double) {
        val ok get() = ratio >= min
        override fun toString() = String.format(
            Locale.ROOT, "%-5s %-7s %-4s %-60s %6.2f:1 (min %.1f)", theme, accent, if (ok) "ok" else "FAIL", what, ratio, min
        )
    }

    private val accents = listOf("Aurora", "Blue", "Mint", "Violet", "Folder", "Amber", "Orange", "Azure", "Magenta", "Pink", "Red",
        "Lime", "Turquoise")

    @Test
    fun accentsMeetWcagContrastInLightAndDark() {
        val checks = allChecks()
        val failed = checks.filter { !it.ok }
        println(checks.joinToString("\n"))
        assertTrue(
            "${failed.size} of ${checks.size} accent colour pairs miss WCAG 2.2:\n" + checks.joinToString("\n"),
            failed.isEmpty()
        )
    }

    /**
     * A colour of the user's own: Material's content scheme makes the roles (the same call DynamicColors makes for
     * CustomThemeHelper), here measured against Ordo's backgrounds like the presets: for awkward colours and for
     * every bundled Combo Studio pair. A pair passing 3:1 between its two colours says nothing about these roles.
     */
    @Test
    fun customAccentMeetsWcagContrastInLightDarkAndBlack() {
        val awkward =
            listOf("#FFFF00", "#FEFEFE", "#FFFFFF", "#010101", "#000000", "#0000FF", "#FF0000", "#00FF00", "#808080")
        val seeds = awkward.map { parse(it) } + CustomAccent.COMBOS.flatten().map { it.accent }
        val roles = MaterialDynamicColors()
        val checks = mutableListOf<Check>()
        for (night in listOf(false, true)) {
            val colors = colors(night)
            val theme = if (night) "dark" else "light"
            val backgrounds = backgrounds(colors, night)
            for (seed in seeds) {
                val scheme = SchemeContent(Hct.fromInt(seed), night, 0.0)
                val accent = CustomAccent.toHex(seed)
                val primary = roles.primary().getArgb(scheme)
                for ((name, background) in backgrounds) {
                    checks += Check(theme, accent, "text: accent on $name", contrast(primary, background), 4.5)
                }
                checks += Check(
                    theme, accent, "onPrimary on primary", contrast(roles.onPrimary().getArgb(scheme), primary), 4.5
                )
                checks += Check(
                    theme, accent, "onPrimaryContainer on primaryContainer",
                    contrast(roles.onPrimaryContainer().getArgb(scheme), roles.primaryContainer().getArgb(scheme)), 4.5
                )
                checks += Check(
                    theme, accent, "snackbar action: primaryInverse on inverse surface",
                    contrast(
                        roles.inversePrimary().getArgb(scheme), parse(colors.resolve("@color/ordo_surface_inverse"))
                    ),
                    4.5
                )
            }
        }
        // The closest calls, for docs/BARRIEREFREIHEIT.md.
        println(checks.groupBy { it.theme to it.what.substringBefore(" on ") }.values
            .joinToString("\n") { group -> group.minByOrNull { it.ratio }.toString() })
        val failed = checks.filter { !it.ok }
        assertTrue(
            "${failed.size} of ${checks.size} custom accent colour pairs miss WCAG 2.2:\n" + failed.joinToString("\n"),
            failed.isEmpty()
        )
    }

    @Test
    fun overlaysDefineTheWholeColourFamilyForEveryAccent() {
        val overlays = overlays()
        assertEquals(accents, overlays.keys.toList())
        for ((accent, items) in overlays) {
            for (name in listOf("colorPrimary", "colorOnPrimary", "colorPrimaryContainer", "colorOnPrimaryContainer", "colorPrimaryInverse")) {
                assertTrue("$accent overlay lacks $name", items.containsKey(name))
            }
        }
    }

    /**
     * No two accents of one row look alike, neither to most people nor to those who see no red or no green at all (the
     * hardest case of red-green weakness). CIEDE2000: 2.3 is just noticeable side by side.
     */
    @Test
    fun accentsDifferAlsoWithoutRedOrGreen() {
        val problems = mutableListOf<String>()
        for (night in listOf(false, true)) {
            val colors = colors(night)
            val primaries = overlays().mapValues { parse(colors.resolve(it.value.getValue("colorPrimary"))) }.toList()
            for ((i, a) in primaries.withIndex()) for (b in primaries.drop(i + 1)) {
                val names = setOf(a.first, b.first)
                // The first dot is the one or the other, by the design.
                if (names == setOf("Aurora", "Folder")) continue
                // The new design's own blue-violet beside Blue: the closest pair, told apart by lightness as well.
                val least = if (!night && names == setOf("Blue", "Folder")) 4.9 else 8.0
                val seen = difference(a.second, b.second, FULL)
                val weak = minOf(difference(a.second, b.second, NO_RED), difference(a.second, b.second, NO_GREEN))
                if (seen < least || weak < 3.0) {
                    problems += String.format(Locale.ROOT, "night=%b %s: %.1f, without red or green %.1f", night, names, seen, weak)
                }
            }
        }
        assertEquals("", problems.joinToString("\n"))
    }

    @Test
    fun limeFolderColourDiffersFromItsNeighbours() {
        for (night in listOf(false, true)) for (neighbour in listOf(FolderColor.YELLOW, FolderColor.GREEN)) {
            val difference = difference(FolderColor.LIME.tint(night)!!, neighbour.tint(night)!!, FULL)
            assertTrue("lime beside ${neighbour.value} night=$night: $difference", difference >= 8.0)
        }
    }

    /** The colour of errors while the accent is red (CustomThemeHelper): readable, and another colour to everybody. */
    @Test
    fun errorsAreNotTheRedAccent() {
        for (night in listOf(false, true)) {
            val colors = colors(night)
            val error = overlays("ThemeOverlay.Ordo.ErrorBesideRed.").getValue(if (night) "Dark" else "Light")
            val color = parse(error.getValue("colorError"))
            val accent = parse(colors.resolve("@color/accent_red_primary"))
            for (sight in listOf(FULL, NO_RED, NO_GREEN)) {
                val difference = difference(accent, color, sight)
                assertTrue("night=$night: $difference", difference >= 8)
            }
            for ((name, background) in backgrounds(colors, night)) {
                assertTrue("night=$night on $name", contrast(color, background) >= 4.5)
            }
            assertTrue(contrast(color, parse(error.getValue("colorOnError"))) >= 4.5)
            assertEquals(error.getValue("colorError"), error.getValue("colorErrorContainer"))
            assertEquals(error.getValue("colorOnError"), error.getValue("colorOnErrorContainer"))
        }
    }

    @Test
    fun accentScreensTakeTheAccentFromTheTheme() {
        val allowed = listOf("/ai/", "command_sheet.xml", "onboarding_activity.xml", "OnboardingActivity.kt", "ai_colors.xml",
            "ai_field_outline.xml")
        val offenders = listOf("java", "res").map { File(repo, "app/src/main/$it") }
            .flatMap { it.walkTopDown().filter { f -> f.isFile && f.extension in setOf("kt", "xml") }.toList() }
            .filter { f -> allowed.none { f.path.replace('\\', '/').contains(it) } }
            .filter { f -> Regex("ai_accent|ai_glow_|ai_on_accent").containsMatchIn(f.readText()) }
            .map { it.relativeTo(repo).path }
        assertTrue("These files use the fixed AI colours instead of ?colorPrimary: $offenders", offenders.isEmpty())
    }

    private fun allChecks(): List<Check> {
        val overlays = overlays()
        val checks = mutableListOf<Check>()
        for (night in listOf(false, true)) {
            val colors = colors(night)
            val theme = if (night) "dark" else "light"
            val backgrounds = backgrounds(colors, night)
            for ((accent, items) in overlays) {
                fun item(name: String) = parse(colors.resolve(items.getValue(name)))
                val primary = item("colorPrimary")
                for ((name, background) in backgrounds) {
                    checks += Check(theme, accent, "text: accent on $name", contrast(primary, background), 4.5)
                    checks += Check(theme, accent, "non-text: accent on $name", contrast(primary, background), 3.0)
                }
                // Carries signs and curves in the accent, no text in it.
                checks += Check(
                    theme, accent, "non-text: accent on new design (window_raised)",
                    contrast(primary, parse(colors.resolve("@color/page_window_raised"))), 3.0
                )
                checks += Check(theme, accent, "onPrimary on primary", contrast(item("colorOnPrimary"), primary), 4.5)
                checks += Check(
                    theme, accent, "onPrimaryContainer on primaryContainer",
                    contrast(item("colorOnPrimaryContainer"), item("colorPrimaryContainer")), 4.5
                )
                checks += Check(
                    theme, accent, "snackbar action: primaryInverse on inverse surface",
                    contrast(item("colorPrimaryInverse"), parse(colors.resolve("@color/ordo_surface_inverse"))), 4.5
                )
            }
        }
        return checks
    }

    /** Page and card backgrounds of the Material 3 and the Material Components family, as the themes set them. */
    private fun backgrounds(colors: Map<String, String>, night: Boolean): List<Pair<String, Int>> {
        fun c(name: String) = parse(colors.resolve("@color/$name"))
        val surface = c("ordo_surface")
        val glass = colors.resolve("@color/ai_card")
        val list = mutableListOf(
            "M3 page (colorSurface)" to surface,
            "M3 card (container lowest)" to c("ordo_surface_container_lowest"),
            "M3 card (container low)" to c("ordo_surface_container_low"),
            "M3 card (container)" to c("ordo_surface_container"),
            "M3 card (container high)" to c("ordo_surface_container_high"),
            "M3 card (container highest)" to c("ordo_surface_container_highest"),
            "MC page (color_surface)" to c("color_surface"),
            "dashboard glass card on M3 page" to composite(glass, surface),
            "classic card" to composite(colors.resolve("@color/home_card"), surface)
        )
        for (step in listOf("ground", "card", "raised", "window", "sheet", "sheet_card")) {
            list += "new design ($step)" to c("page_$step")
        }
        if (night) {
            val black = parse("#FF000000")
            list += "black mode page" to black
            for (step in listOf("lowest", "low", "", "high", "highest")) {
                val name = "ordo_black_surface_container" + if (step.isEmpty()) "" else "_$step"
                list += "black mode card ($name)" to c(name)
            }
            list += "dashboard glass card on black" to composite(glass, black)
        }
        return list
    }

    private fun overlays(prefix: String = "ThemeOverlay.Ordo.Accent."): Map<String, Map<String, String>> {
        val doc = parseXml(File(res, "values/accent_overlays.xml"))
        val result = linkedMapOf<String, Map<String, String>>()
        val styles = doc.getElementsByTagName("style")
        for (i in 0 until styles.length) {
            val style = styles.item(i) as org.w3c.dom.Element
            val name = style.getAttribute("name")
            if (!name.startsWith(prefix)) continue
            val items = linkedMapOf<String, String>()
            val children = style.getElementsByTagName("item")
            for (j in 0 until children.length) {
                val child = children.item(j) as org.w3c.dom.Element
                items[child.getAttribute("name")] = child.textContent.trim()
            }
            result[name.removePrefix(prefix)] = items
        }
        return result
    }

    /** All <color> entries of values/, with values-night/ on top for dark. */
    private fun colors(night: Boolean): Map<String, String> {
        val map = linkedMapOf<String, String>()
        for (dir in if (night) listOf("values", "values-night") else listOf("values")) {
            val files = File(res, dir).listFiles { f -> f.extension == "xml" }!!.sortedBy { it.name }
            for (file in files) {
                val nodes = parseXml(file).getElementsByTagName("color")
                for (i in 0 until nodes.length) {
                    val node = nodes.item(i) as org.w3c.dom.Element
                    map[node.getAttribute("name")] = node.textContent.trim()
                }
            }
        }
        return map
    }

    private fun parseXml(file: File) =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)

    private fun Map<String, String>.resolve(value: String): String {
        var result = value
        var depth = 0
        while (result.startsWith("@")) {
            result = when (result) {
                "@android:color/white" -> "#FFFFFFFF"
                "@android:color/black" -> "#FF000000"
                "@android:color/transparent" -> "#00000000"
                else -> {
                    require(result.startsWith("@color/")) { "Unsupported reference $result" }
                    this[result.removePrefix("@color/")] ?: error("Unknown colour $result")
                }
            }
            require(++depth < 20) { "Reference loop at $value" }
        }
        return result
    }

    /** #RGB, #RRGGBB or #AARRGGBB to opaque ARGB; an alpha channel is dropped (see composite). */
    private fun parse(hex: String): Int {
        var digits = hex.removePrefix("#")
        if (digits.length == 3) digits = digits.map { "$it$it" }.joinToString("")
        require(digits.length == 6 || digits.length == 8) { "Bad colour $hex" }
        return 0xFF000000.toInt() or digits.takeLast(6).toInt(16)
    }

    /** A resolved #AARRGGBB colour laid over an opaque background. */
    private fun composite(foreground: String, background: Int): Int {
        val digits = foreground.removePrefix("#")
        val alpha = if (digits.length == 8) digits.take(2).toInt(16) / 255.0 else 1.0
        val color = parse(foreground)
        fun channel(shift: Int): Int {
            val fg = (color shr shift) and 0xFF
            val bg = (background shr shift) and 0xFF
            return Math.round(fg * alpha + bg * (1 - alpha)).toInt()
        }
        return 0xFF000000.toInt() or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    // https://www.w3.org/TR/WCAG22/#dfn-relative-luminance
    private fun luminance(color: Int): Double = linear(color).let { 0.2126 * it[0] + 0.7152 * it[1] + 0.0722 * it[2] }

    private fun linear(color: Int): List<Double> = listOf(16, 8, 0).map { shift ->
        val srgb = ((color shr shift) and 0xFF) / 255.0
        if (srgb <= 0.04045) srgb / 12.92 else Math.pow((srgb + 0.055) / 1.055, 2.4)
    }

    private fun multiply(matrix: List<Double>, v: List<Double>): List<Double> =
        List(3) { row -> (0..2).sumOf { matrix[3 * row + it] * v[it] } }

    /** CIELAB of [color] as somebody with [sight] sees it. */
    private fun lab(color: Int, sight: List<Double>): List<Double> {
        val toXyz = listOf(0.4124564, 0.3575761, 0.1804375, 0.2126729, 0.7151522, 0.0721750, 0.0193339, 0.1191920, 0.9503041)
        val white = multiply(toXyz, listOf(1.0, 1.0, 1.0))
        val (x, y, z) = multiply(toXyz, multiply(sight, linear(color)).map { it.coerceIn(0.0, 1.0) }).mapIndexed { i, value ->
            (value / white[i]).let { if (it > 216.0 / 24389) Math.cbrt(it) else (24389.0 / 27 * it + 16) / 116 }
        }
        return listOf(116 * y - 16, 500 * (x - y), 200 * (y - z))
    }

    /** CIEDE2000 (Sharma, Wu, Dalal 2005). */
    private fun difference(first: Int, second: Int, sight: List<Double>): Double {
        val (l1, a1, b1) = lab(first, sight)
        val (l2, a2, b2) = lab(second, sight)
        fun share(c: Double) = Math.sqrt(Math.pow(c, 7.0) / (Math.pow(c, 7.0) + Math.pow(25.0, 7.0)))
        fun cos(degrees: Double) = Math.cos(Math.toRadians(degrees))
        val stretch = 1 + 0.5 * (1 - share((Math.hypot(a1, b1) + Math.hypot(a2, b2)) / 2))
        val c1 = Math.hypot(a1 * stretch, b1)
        val c2 = Math.hypot(a2 * stretch, b2)
        val h1 = Math.toDegrees(Math.atan2(b1, a1 * stretch))
        val turn = (Math.toDegrees(Math.atan2(b2, a2 * stretch)) - h1 + 540).mod(360.0) - 180
        val l = (l1 + l2) / 2
        val c = (c1 + c2) / 2
        val h = (h1 + turn / 2).mod(360.0)
        val t = 1 - 0.17 * cos(h - 30) + 0.24 * cos(2 * h) + 0.32 * cos(3 * h + 6) - 0.20 * cos(4 * h - 63)
        val dl = (l2 - l1) / (1 + 0.015 * (l - 50) * (l - 50) / Math.sqrt(20 + (l - 50) * (l - 50)))
        val dc = (c2 - c1) / (1 + 0.045 * c)
        val dh = 2 * Math.sqrt(c1 * c2) * Math.sin(Math.toRadians(turn / 2)) / (1 + 0.015 * c * t)
        val rotation = -Math.sin(Math.toRadians(60 * Math.exp(-Math.pow((h - 275) / 25, 2.0)))) * 2 * share(c)
        return Math.sqrt(dl * dl + dc * dc + dh * dh + rotation * dc * dh)
    }

    // https://www.w3.org/TR/WCAG22/#dfn-contrast-ratio
    private fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private companion object {
        // Machado, Oliveira, Fernandes 2009, on linear RGB: sight without red and without green cones.
        val FULL = listOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)
        val NO_RED = listOf(0.152286, 1.052583, -0.204868, 0.114503, 0.786281, 0.099216, -0.003882, -0.048116, 1.051998)
        val NO_GREEN = listOf(0.367322, 0.860646, -0.227968, 0.280085, 0.672501, 0.047413, -0.011820, 0.042940, 0.968881)
    }
}

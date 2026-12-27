/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.testing

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A test that shows a bug stays red until the bug is fixed; five were silenced with @Ignore for weeks. */
class SilencedBugsTest {
    @Test
    fun noTestOfAKnownBugIsIgnored() {
        val root = if (File("src/test/java").isDirectory) File("src/test/java") else File("app/src/test/java")
        val sources = root.walkTopDown().filter { it.extension == "kt" || it.extension == "java" }.toList()
        assertTrue("no test sources in ${root.absolutePath}", sources.size > 100)
        val silenced = sources.flatMap { file ->
            SILENCED_BUG.findAll(file.readText()).map { "${file.name}: ${it.value}" }
        }
        assertEquals(emptyList<String>(), silenced)
    }

    @Test
    fun theRuleSeesEverySpelling() {
        val ignore = "@" + "Ignore"
        listOf("$ignore(\"bug: x\")", "@org.junit.${ignore.drop(1)}(\"known Bug: x\")", "$ignore(\n    \"bug: x\"\n)")
            .forEach { assertTrue(it, SILENCED_BUG.containsMatchIn(it)) }
    }

    private companion object {
        val SILENCED_BUG = Regex("""@(org\.junit\.)?Ignore\(\s*(value\s*=\s*)?"[^"]*\bbug\b[^"]*"""", RegexOption.IGNORE_CASE)
    }
}

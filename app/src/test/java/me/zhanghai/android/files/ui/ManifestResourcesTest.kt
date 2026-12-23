/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Google Play translates the app's strings on upload, generated ones included. A string with a variant per language
 * may not name a provider: Android then reads no authority at all and refuses to install the app
 * (INSTALL_PARSE_FAILED_MANIFEST_MALFORMED). Ordo 1.3.3 and 1.3.4 could not be installed from the open test for that.
 */
class ManifestResourcesTest {
    @Test
    fun noProviderTakesItsAuthorityFromAString() {
        val authorities = Regex("""android:authorities="([^"]*)"""")
            .findAll(File("src/main/AndroidManifest.xml").readText()).map { it.groupValues[1] }.toList()
        assertEquals(emptyList<String>(), authorities.filter { it.startsWith("@") })
    }

    @Test
    fun theBuildGeneratesNoStrings() {
        // They cannot be marked as not translatable, so Play translates them: the version stood still in seven languages.
        val generated = File("build.gradle").readLines().filter { it.trim().startsWith("resValue 'string'") }
        assertEquals(emptyList<String>(), generated)
    }
}

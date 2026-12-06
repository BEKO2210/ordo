/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import java.io.File
import java.net.URLEncoder
import java.nio.file.Files
import me.zhanghai.android.files.file.asMimeType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextEditorPathGuardTest {
    private val authority = "com.beko2210.ordo.file_provider"
    private val vaultAuthority = "com.beko2210.ordo.vault"

    @Test
    fun externalPathsCannotEnterPrivateRootsAfterNormalization() {
        val root = Files.createTempDirectory("ordo-private").toFile()
        try {
            val roots = listOf(root)
            assertFalse(allowed(File(root, "files/secret.txt").path, roots))
            assertFalse(allowed(File(root, "files/secret.txt").toURI().toString(), roots))
            assertFalse(allowed(File(root, "cache/../shared_prefs/secret.xml").path, roots))
            assertTrue(allowed(File(root.parentFile, "shared.txt").path, roots))
            assertTrue(
                isTextEditorPathAllowed(
                    File(root, "files/secret.txt").path, TextEditorOrigin.INTERNAL,
                    roots, setOf(authority), setOf(vaultAuthority)
                )
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun externalSymlinkIntoPrivateRootIsRejected() {
        val root = Files.createTempDirectory("ordo-private").toFile()
        val outside = Files.createTempDirectory("ordo-outside")
        val link = outside.resolve("link")
        try {
            Files.createDirectories(root.toPath().resolve("files"))
            Files.createSymbolicLink(link, root.toPath())
            assertFalse(allowed(link.resolve("files/secret.txt").toString(), listOf(root)))
        } finally {
            Files.deleteIfExists(link)
            root.deleteRecursively()
            outside.toFile().deleteRecursively()
        }
    }

    @Test
    fun foreignContentUriStaysAllowedButOwnPrivateProvidersDoNot() {
        val root = Files.createTempDirectory("ordo-private").toFile()
        try {
            val roots = listOf(root)
            assertTrue(allowed("content://other.app/document/42", roots))
            assertFalse(allowed("content://$vaultAuthority/token", roots))
            val privateUri = File(root, "files/secret.txt").toURI().toString()
            val sharedUri = File(root.parentFile, "shared.txt").toURI().toString()
            assertFalse(allowed("content://$authority/${encode(privateUri)}", roots))
            assertTrue(allowed("content://$authority/${encode(sharedUri)}", roots))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun editorMimeTypesMatchItsManifestFilters() {
        assertTrue("text/plain".asMimeType().isTextEditorType())
        assertTrue("application/json".asMimeType().isTextEditorType())
        assertTrue("application/xml".asMimeType().isTextEditorType())
        assertFalse("application/pdf".asMimeType().isTextEditorType())
    }

    private fun allowed(value: String, roots: List<File>): Boolean =
        isTextEditorPathAllowed(
            value, TextEditorOrigin.EXTERNAL, roots, setOf(authority), setOf(vaultAuthority)
        )

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}

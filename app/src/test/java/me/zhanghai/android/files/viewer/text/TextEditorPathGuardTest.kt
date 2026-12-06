/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import java.io.File
import me.zhanghai.android.files.file.asMimeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextEditorPathGuardTest {
    private val roots = listOf("/storage/emulated/10", "/storage/1234-ABCD")
    private val ownAuthorities = setOf(
        "com.beko2210.ordo.app_provider",
        "com.beko2210.ordo.documents",
        "com.beko2210.ordo.file_provider",
        "com.beko2210.ordo.vault",
        "com.beko2210.ordo.shizuku",
        "com.beko2210.ordo.midword_watch",
        "com.beko2210.ordo.strictmode"
    )

    @Test
    fun allowlistAcceptsOnlyForeignContentAndCanonicalSharedStorageFiles() {
        val cases = listOf(
            "content://other.app/document/42" to "content://other.app/document/42",
            "file:///storage/emulated/10/Download/note.txt" to
                "file:///storage/emulated/10/Download/note.txt",
            "file:///storage/1234-ABCD/Notes/note.txt" to
                "file:///storage/1234-ABCD/Notes/note.txt"
        )
        for ((input, expected) in cases) {
            assertEquals(input, expected, accepted(input)?.uri)
        }
    }

    @Test
    fun everyReviewedBypassIsRefused() {
        val ownFileProvider = "content://com.beko2210.ordo.file_provider/"
        val refused = listOf(
            "content://com.beko2210.ordo.file_provider/file%3A%2F%2F%2Fdata%2Fdata%2Fsecret",
            ownFileProvider + "content%3A%2F%2Fcom.beko2210.ordo.file_provider%2Ffile%253A%252F%252F%252Fdata%252Fdata%252Fsecret",
            ownFileProvider + "content%3A%2F%2Fcom.beko2210.ordo.vault%2Ftoken",
            ownFileProvider + "archive%3A%2F%2F%2Fdata%2Fdata%2Fsecret",
            "content://com.beko2210.ordo.vault/token",
            "content://0@com.beko2210.ordo.vault/token",
            "content://0@com.beko2210.ordo.file_provider/file",
            "content://other%2Eapp/document/42",
            "content://other.app:80/document/42",
            "file:/storage/emulated/10/note.txt",
            "file://localhost/storage/emulated/10/note.txt",
            "file:///storage/emulated/10/Download/../Android/data/secret",
            "file:///storage/emulated/10/android/data/other.app/secret",
            "file:///storage/emulated/10/Android/OBB/other.app/secret",
            "file:///storage/1234-ABCD/aNdRoId/MeDiA/other.app/secret",
            "file:///proc/self/environ",
            "file:///sys/kernel/notes",
            "file:///data/user/10/com.beko2210.ordo/files/secret",
            "archive:///storage/emulated/10/archive.zip!/note.txt",
            "/storage/emulated/10/relative.txt",
            "content:other.app/document/42",
            "CONTENT://other.app/document/42"
        )
        for (input in refused) {
            assertNull(input, accepted(input))
        }
        for (authority in ownAuthorities) {
            assertNull(authority, accepted("content://$authority/document/42"))
            assertNull(authority, accepted("content://0@$authority/document/42"))
        }
    }

    @Test
    fun canonicalPathMustRemainInsideAnAllowedVolume() {
        assertNull(accepted("file:///storage/emulated/10/link") { "/data/user/10/secret" })
        assertNull(accepted("file:///storage/emulated/10/link") { null })
        assertEquals(
            "/storage/emulated/10/Notes/real.txt",
            accepted("file:///storage/emulated/10/link") {
                "/storage/emulated/10/Notes/real.txt"
            }?.canonicalPath
        )
    }

    @Test
    fun editorOnlyClaimsItsSpecificInternalMimeTypes() {
        assertTrue("text/plain".asMimeType().isTextEditorType())
        assertTrue("application/json".asMimeType().isTextEditorType())
        assertTrue("application/xml".asMimeType().isTextEditorType())
        assertFalse("text/html".asMimeType().isTextEditorType())
        assertFalse("text/vcard".asMimeType().isTextEditorType())
        assertFalse("text/calendar".asMimeType().isTextEditorType())
        assertFalse("text/csv".asMimeType().isTextEditorType())
    }

    private fun accepted(
        value: String,
        canonicalize: (String) -> String? = { File(it).toPath().normalize().toString() }
    ): ExternalTextEditorTarget? =
        allowExternalTextEditorTarget(value, roots, ownAuthorities, canonicalize)
}

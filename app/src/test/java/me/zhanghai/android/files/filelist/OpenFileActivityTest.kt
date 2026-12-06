/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filelist

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OpenFileActivityTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun theResolvedNameIsChecked() {
        val shared = temp.newFolder("shared")
        val secret = temp.newFolder("secret").also { File(it, "prefs.xml").writeText("x") }
        val link = File(shared, "a.txt")
        Files.createSymbolicLink(link.toPath(), File(secret, "prefs.xml").toPath())
        val inShared = { name: String -> name.startsWith(shared.canonicalPath + "/") }
        // The link lies in shared storage but its target does not.
        assertNull(sharedFileCanonical(link.path, inShared))
        val plain = File(shared, "b.txt").also { it.writeText("x") }
        assertEquals(plain.canonicalPath, sharedFileCanonical(plain.path, inShared))
        assertNull(sharedFileCanonical("${shared.path}/../secret/prefs.xml", inShared))
        assertNull(sharedFileCanonical("${shared.path}/a\u0000b", inShared))
    }
}

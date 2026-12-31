/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.filelist

import me.zhanghai.android.files.filelist.BatchRename.Mode
import me.zhanghai.android.files.filelist.BatchRename.Problem
import me.zhanghai.android.files.filelist.BatchRename.Rule
import org.junit.Assert.*
import org.junit.Test

class BatchRenameRuleTest {
    @Test fun noAddedSpaceZeroStartMinimumDigitsAndNoOverflow() {
        val rule = Rule(Mode.NUMBER, "TV Show S04E", start = 0)
        assertEquals("TV Show S04E01.mkv", rule.suggest("x.mkv", false, 1).name)
        assertEquals("000TV Show S04E", rule.copy(front = true, digits = 3).suggest("x.ext", true, 0).name)
        assertEquals("TV Show S04E2147483648.tar.gz", rule.copy(start = Int.MAX_VALUE).suggest("x.tar.gz", false, 1).name)
        assertEquals("01-01.jpg", Rule(Mode.NUMBER, "{n}-{n}").suggest("x.jpg", false, 0).name)
    }

    @Test fun extensionAndInsertionRespectDotFilesAndFolders() {
        for (text in listOf("md", ".md")) {
            val rule = Rule(Mode.EXTENSION, text)
            assertEquals("a.md", rule.suggest("a.tar.gz", false, 0).name)
            assertEquals(".hidden.md", rule.suggest(".hidden", false, 0).name)
            assertEquals("a.txt", rule.suggest("a.txt", true, 0).name)
            assertEquals("readme.md", rule.suggest("readme", false, 0).name)
        }
        val both = Rule(Mode.ADD, "[", "]")
        assertEquals("[a.b].jpg", both.suggest("a.b.jpg", false, 0).name)
        assertEquals("[a.b]", both.suggest("a.b", true, 0).name)
    }

    @Test fun literalReplacementMayBeEmptyButNotLeaveAnEmptyStem() {
        val replace = Rule(Mode.REPLACE, "a+", "")
        assertEquals("x.txt", replace.suggest("A+xa+.txt", false, 0).name)
        assertEquals("A+x.txt", replace.copy(matchCase = true).suggest("A+xa+.txt", false, 0).name)
        assertEquals(Problem.EMPTY, replace.suggest("a+.txt", false, 0).problem)
        assertEquals("abc.txt", replace.copy(text = "").suggest("abc.txt", false, 0).name)
    }

    @Test fun problemsBelongToEachRowAndRespectTheDisk() {
        val changes = listOf("a" to "z", "b" to "Z", "c" to "X", "d" to "  ", "e" to "ä".repeat(128))
        val errors = BatchRename.problems(changes, listOf("x"), fat = true)
        assertEquals(listOf(Problem.DUPLICATE, Problem.DUPLICATE, Problem.EXISTS, Problem.EMPTY, Problem.LONG), errors)
        assertEquals(listOf(null, null, null), BatchRename.problems(changes.take(3), listOf("x"), ignoreCase = false))
        for (name in listOf("x?", "a:b", "a|b", "a*", "a\\", "a<", "a>", "a\"", "a.", "a ", "a\u0001")) {
            assertEquals(Problem.INVALID, BatchRename.problem(name, fat = true))
        }
        assertNull(BatchRename.problem("valid:?", fat = false))
        assertNull(BatchRename.problem("ä".repeat(127) + "a", fat = false))
        for (name in listOf(".", "..", "a/b", "a\u0000", "\ud800")) {
            assertEquals(Problem.INVALID, BatchRename.problem(name, fat = false))
        }
    }
}

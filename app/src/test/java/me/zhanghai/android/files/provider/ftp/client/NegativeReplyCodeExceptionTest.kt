/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.ftp.client

import java8.nio.file.AccessDeniedException
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.NoSuchFileException
import me.zhanghai.android.files.provider.common.InvalidFileNameException
import org.junit.Assert.assertEquals
import org.junit.Test

/** The same number says "not there" and "not allowed": a locked file must not be reported as deleted. */
class NegativeReplyCodeExceptionTest {
    private fun typeOf(code: Int, text: String) =
        NegativeReplyCodeException(code, "$code $text\r\n").toFileSystemException("/a.txt").javaClass

    @Test
    fun whatIsNotAllowedIsNotGone() {
        for (text in listOf(
            "a.txt: Permission denied", "Permission denied.", "Access is denied.", "No permission to delete /a.txt.",
            "a.txt: Operation not permitted"
        )) {
            assertEquals(text, AccessDeniedException::class.java, typeOf(550, text))
        }
        assertEquals(AccessDeniedException::class.java, typeOf(553, "No permission to rename."))
    }

    @Test
    fun whatIsThereAlreadyIsNotGone() {
        for (text in listOf("dir: File exists", "/dir already exists.")) {
            assertEquals(text, FileAlreadyExistsException::class.java, typeOf(550, text))
        }
    }

    @Test
    fun whatIsGoneOrBadlyNamedStaysSo() {
        assertEquals(NoSuchFileException::class.java, typeOf(550, "a.txt: No such file or directory"))
        assertEquals(NoSuchFileException::class.java, typeOf(550, "permissions.txt: No such file or directory"))
        assertEquals(InvalidFileNameException::class.java, typeOf(553, "Bad file name."))
    }
}

/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.ftp.client

import org.apache.commons.net.ftp.FTPReply
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** listFileOrNull may treat only [NegativeReplyCodeException.isAbsent] as missing. */
class NegativeReplyCodeAbsentTest {
    @Test
    fun onlyAnAnswerThatNamesNoFileMeansAbsent() {
        // A server without MLST: the folder was listed, the name was not in it.
        assertTrue(NegativeReplyCodeException(FTPReply.CLOSING_DATA_CONNECTION, "226").isAbsent)
        assertTrue(NegativeReplyCodeException(FTPReply.FILE_UNAVAILABLE, "550").isAbsent)
        assertTrue(NegativeReplyCodeException(FTPReply.SYNTAX_ERROR_IN_ARGUMENTS, "501").isAbsent)
        assertFalse(NegativeReplyCodeException(FTPReply.CANNOT_OPEN_DATA_CONNECTION, "425").isAbsent)
        assertFalse(NegativeReplyCodeException(FTPReply.FILE_ACTION_NOT_TAKEN, "450").isAbsent)
        assertFalse(NegativeReplyCodeException(FTPReply.NOT_LOGGED_IN, "530").isAbsent)
    }
}

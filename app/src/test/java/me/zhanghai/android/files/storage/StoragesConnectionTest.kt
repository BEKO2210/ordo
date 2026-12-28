/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import me.zhanghai.android.files.provider.ftp.client.Authority
import me.zhanghai.android.files.provider.ftp.client.Mode
import me.zhanghai.android.files.provider.ftp.client.Protocol
import me.zhanghai.android.files.provider.smb.client.Authority as SmbAuthority
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoragesConnectionTest {
    private val ftpAuthority = Authority(Protocol.FTP, "host", 21, "user", Mode.PASSIVE, "UTF-8")

    @Test
    fun aRenamedServerKeepsItsCachedConnection() {
        val before = FtpServer(1, "Old", ftpAuthority, "secret", "")
        val after = FtpServer(1, "New", ftpAuthority, "secret", "")
        assertFalse(Storages.closesCachedConnection(before, after))
    }

    @Test
    fun changedCredentialsCloseTheCachedConnection() {
        val before = FtpServer(1, "FTP", ftpAuthority, "old", "")
        val after = FtpServer(1, "FTP", ftpAuthority, "new", "")
        assertTrue(Storages.closesCachedConnection(before, after))
        val smb = SmbServer(1, "SMB", SmbAuthority("host", 445, "user", null), "pw", "")
        assertFalse(Storages.closesCachedConnection(smb, SmbServer(1, "Renamed", smb.authority, "pw", "")))
        assertTrue(Storages.closesCachedConnection(smb, SmbServer(1, "SMB", smb.authority, "other", "")))
    }
}

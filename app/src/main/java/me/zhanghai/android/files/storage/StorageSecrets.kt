/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import me.zhanghai.android.files.provider.sftp.client.PasswordAuthentication as SftpPassword
import me.zhanghai.android.files.provider.sftp.client.PublicKeyAuthentication as SftpKey
import me.zhanghai.android.files.provider.webdav.client.AccessTokenAuthentication as WebDavToken
import me.zhanghai.android.files.provider.webdav.client.NoneAuthentication as WebDavNone
import me.zhanghai.android.files.provider.webdav.client.PasswordAuthentication as WebDavPassword

/** The same storage without its password, key or token; null when it has none. */
internal fun Storage.withoutSecret(): Storage? =
    when (this) {
        is FtpServer ->
            if (password.isEmpty()) null else FtpServer(id, customName, authority, "", relativePath)
        is SmbServer ->
            if (password.isEmpty()) null else SmbServer(id, customName, authority, "", relativePath)
        is SftpServer -> {
            val empty = when (authentication) {
                is SftpPassword -> SftpPassword("")
                is SftpKey -> SftpKey("", null)
            }
            if (authentication == empty) null
            else SftpServer(id, customName, authority, empty, relativePath)
        }
        is WebDavServer -> {
            val empty = when (authentication) {
                is WebDavNone -> WebDavNone
                is WebDavPassword -> WebDavPassword("")
                is WebDavToken -> WebDavToken("")
            }
            if (authentication == empty) null
            else WebDavServer(id, customName, authority, empty, relativePath)
        }
        else -> null
    }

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

/**
 * This storage with the password, key or token [known] has: only when it has none itself, and only for the same user of
 * the same server and the same kind of login. Its name and folder stay its own.
 */
internal fun Storage.withSecretOf(known: Storage?): Storage {
    if (known == null || known.id != id || withoutSecret() != null) return this
    return when (this) {
        is FtpServer ->
            if (known !is FtpServer || known.authority != authority) this
            else FtpServer(id, customName, authority, known.password, relativePath)
        is SmbServer ->
            if (known !is SmbServer || known.authority != authority) this
            else SmbServer(id, customName, authority, known.password, relativePath)
        is SftpServer ->
            if (known !is SftpServer || known.authority != authority ||
                known.authentication::class != authentication::class) this
            else SftpServer(id, customName, authority, known.authentication, relativePath)
        is WebDavServer ->
            if (known !is WebDavServer || known.authority != authority ||
                known.authentication::class != authentication::class) this
            else WebDavServer(id, customName, authority, known.authentication, relativePath)
        else -> this
    }
}

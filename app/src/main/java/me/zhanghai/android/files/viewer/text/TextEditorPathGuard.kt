/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import java.net.URI

internal data class ExternalTextEditorTarget(
    val uri: String,
    val canonicalPath: String?
)

/**
 * Returns the exact foreign content URI, or a canonical shared-storage file URI. Everything else
 * fails closed. [canonicalize] is supplied by the Android boundary so this decision stays pure.
 */
internal fun allowExternalTextEditorTarget(
    value: String,
    storageRoots: List<String>,
    ownAuthorities: Set<String>,
    canonicalize: (String) -> String?
): ExternalTextEditorTarget? {
    val uri = try {
        URI(value)
    } catch (_: Exception) {
        return null
    }
    return when (uri.scheme) {
        "content" -> {
            if (!value.startsWith("content://") || uri.isOpaque) return null
            val authority = uri.rawAuthority ?: return null
            if (authority.isEmpty() || '%' in authority || ':' in authority) return null
            val providerAuthority = authority.substringAfterLast('@')
            if (providerAuthority.isEmpty() || ownAuthorities.any {
                    providerAuthority.equals(it, ignoreCase = true)
                }) {
                return null
            }
            ExternalTextEditorTarget(value, null)
        }
        "file" -> {
            if (!value.startsWith("file://") || uri.isOpaque ||
                !uri.rawAuthority.isNullOrEmpty() || uri.rawQuery != null ||
                uri.rawFragment != null) {
                return null
            }
            val rawPath = uri.rawPath ?: return null
            val path = uri.path ?: return null
            if (!rawPath.startsWith('/') || !path.startsWith('/') ||
                hasDotSegment(rawPath) || hasDotSegment(path)) {
                return null
            }
            val canonicalPath = canonicalize(path) ?: return null
            if (!canonicalPath.startsWith('/') ||
                !isAllowedSharedStoragePath(canonicalPath, storageRoots)) {
                return null
            }
            ExternalTextEditorTarget(fileUri(canonicalPath), canonicalPath)
        }
        else -> null
    }
}

private fun hasDotSegment(path: String): Boolean =
    path.split('/').any { it == "." || it == ".." }

private fun isAllowedSharedStoragePath(path: String, storageRoots: List<String>): Boolean {
    for (rootValue in storageRoots) {
        val root = rootValue.trimEnd('/')
        if (!path.startsWith("$root/", ignoreCase = true)) continue
        val relative = path.substring(root.length + 1)
        val segments = relative.split('/')
        if (segments.size >= 2 && segments[0].equals("Android", ignoreCase = true) &&
            segments[1].lowercase() in setOf("data", "obb", "media")) {
            return false
        }
        return true
    }
    return false
}

internal fun fileUri(path: String): String = URI("file", "", path, null).toASCIIString()

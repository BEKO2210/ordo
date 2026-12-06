/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text

import java.net.URI
import java.net.URLDecoder

internal data class ExternalTextEditorTarget(
    val uri: String,
    val canonicalPath: String?,
    val writable: Boolean
)

/**
 * Returns the exact foreign content URI, or a canonical shared-storage file URI. Everything else
 * fails closed. [canonicalize] is supplied by the Android boundary so this decision stays pure.
 */
internal fun allowExternalTextEditorTarget(
    value: String,
    storageRoots: List<String>,
    ownAuthorities: Set<String>,
    ownPackageNames: Set<String> = emptySet(),
    contentReadGranted: Boolean = false,
    contentWriteGranted: Boolean = false,
    persistedUris: List<String> = emptyList(),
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
            if (authority.isEmpty() || '%' in authority || ':' in authority ||
                authority.any(Char::isWhitespace)) return null
            val providerAuthority = authority.substringAfterLast('@')
            if (providerAuthority.isEmpty() || ownAuthorities.any {
                    providerAuthority.equals(it, ignoreCase = true)
                } || ownPackageNames.any {
                    providerAuthority.equals(it, ignoreCase = true) ||
                        providerAuthority.startsWith("$it.", ignoreCase = true)
                } || !contentReadGranted || persistedUris.any {
                    persistedUriCovers(it, value)
                } || isProtectedExternalStorageDocument(uri)) {
                return null
            }
            ExternalTextEditorTarget(value, null, contentWriteGranted)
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
                '\u0000' in path || "//" in path || hasDotSegment(rawPath) ||
                hasDotSegment(path)) {
                return null
            }
            val canonicalPath = canonicalize(path) ?: return null
            if (!canonicalPath.startsWith('/') ||
                !isAllowedSharedStoragePath(canonicalPath, storageRoots)) {
                return null
            }
            ExternalTextEditorTarget(fileUri(canonicalPath), canonicalPath, true)
        }
        else -> null
    }
}

private fun hasDotSegment(path: String): Boolean =
    path.split('/').any { it == "." || it == ".." }

private fun isAllowedSharedStoragePath(path: String, storageRoots: List<String>): Boolean {
    if ('\u0000' in path || "//" in path) return false
    for (rootValue in storageRoots) {
        val root = rootValue.trimEnd('/')
        if (root.isEmpty()) continue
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

private fun persistedUriCovers(persistedValue: String, targetValue: String): Boolean {
    val persisted = try {
        URI(persistedValue)
    } catch (_: Exception) {
        return false
    }
    val target = try {
        URI(targetValue)
    } catch (_: Exception) {
        return false
    }
    if (!persisted.scheme.equals("content", ignoreCase = true) ||
        !target.scheme.equals("content", ignoreCase = true) ||
        !providerAuthority(persisted).equals(providerAuthority(target), ignoreCase = true)) {
        return false
    }
    if (persisted == target) return true
    val targetId = documentId(target, "document") ?: documentId(target, "tree") ?: return false
    val treeId = documentId(persisted, "tree")
    if (treeId != null) return targetId == treeId || targetId.startsWith("$treeId/")
    return documentId(persisted, "document") == targetId
}

private fun providerAuthority(uri: URI): String =
    uri.rawAuthority.orEmpty().substringAfterLast('@')

private fun isProtectedExternalStorageDocument(uri: URI): Boolean {
    if (!providerAuthority(uri).equals("com.android.externalstorage.documents", ignoreCase = true)) {
        return false
    }
    return listOf("document", "tree").mapNotNull { documentId(uri, it) }.any { documentId ->
        val segments = documentId.substringAfter(':', "").split('/')
        ".." in segments || segments.size >= 2 &&
            segments[0].equals("Android", ignoreCase = true) &&
            segments[1].lowercase() in setOf("data", "obb", "media")
    }
}

// Document IDs contain encoded slashes, so the raw path is split first and each segment decoded.
private fun documentId(uri: URI, marker: String): String? {
    val segments = uri.rawPath?.split('/') ?: return null
    val index = segments.indexOf(marker)
    val segment = segments.getOrNull(index + 1)?.takeIf { index >= 0 && it.isNotEmpty() }
        ?: return null
    return try {
        URLDecoder.decode(segment.replace("+", "%2B"), "UTF-8")
    } catch (_: Exception) {
        null
    }
}

internal fun fileUri(path: String): String = URI("file", "", path, null).toASCIIString()

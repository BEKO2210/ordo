/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.file

import android.content.Context
import android.net.Uri
import android.os.StrictMode
import java.io.File
import java.io.IOException
import java8.nio.file.Path
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.provider.archive.archiveFile
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.viewer.image.canonicalizeAbsolutePath
import me.zhanghai.android.files.viewer.image.contentUriHost
import me.zhanghai.android.files.viewer.image.externalImageUriRejected

/** Where Ordo keeps what belongs to Ordo alone, and the few files in it that Ordo hands to other apps. */
internal object AppPrivateStorage {
    // Both are made by Ordo to give to another app (open with, share); see FileJobs and VideoPicture.
    const val OPEN_CACHE_DIRECTORY = "open_cache"
    const val SHARED_CSV_FILE = "ordo-messwerte.csv"

    /** [canonicalPath] already has `..` and symlinks resolved. */
    fun isPrivate(
        canonicalPath: String,
        dataRoots: List<String>,
        packageNames: List<String>,
        shareable: List<String>
    ): Boolean {
        val inside = dataRoots.any { isInside(canonicalPath, it) } ||
            isExternalAppSpecific(canonicalPath, packageNames)
        return inside && shareable.none { isInside(canonicalPath, it) }
    }

    fun isInside(path: String, directory: String): Boolean {
        val base = directory.trimEnd('/')
        return path == base || path.startsWith("$base/")
    }

    /** `…/Android/data|obb|media/<package>` on any volume. */
    fun isExternalAppSpecific(path: String, packageNames: List<String>): Boolean {
        val segments = path.split('/')
        for (index in 0 until segments.size - 2) {
            if (segments[index].equals("Android", ignoreCase = true) &&
                segments[index + 1].lowercase() in EXTERNAL_KINDS &&
                packageNames.any { segments[index + 2].equals(it, ignoreCase = true) }
            ) {
                return true
            }
        }
        return false
    }

    private val EXTERNAL_KINDS = setOf("data", "obb", "media")

    /** Paths from ApplicationInfo only: the Context accessors may create directories. */
    fun dataRoots(context: Context): List<String> {
        val info = context.applicationInfo
        val name = context.packageName
        return listOfNotNull(
            info.dataDir, info.deviceProtectedDataDir, "/data/data/$name", "/data/user/0/$name"
        ).distinct()
    }

    fun shareable(context: Context): List<String> {
        val cache = File(context.applicationInfo.dataDir, "cache")
        return listOf(File(cache, OPEN_CACHE_DIRECTORY).path, File(cache, SHARED_CSV_FILE).path)
    }
}

/**
 * Whether [path] lies in Ordo's own private storage, after `..` and symlinks are resolved. [allowShared] lets
 * the files Ordo makes for other apps through; the provider needs that, a path from an intent never does.
 * Archives count by the archive file; remote and document paths are not on this disk.
 */
internal fun Context.isAppPrivatePath(path: Path, allowShared: Boolean = false): Boolean {
    if (path.isArchivePath) return isAppPrivatePath(path.archiveFile, allowShared)
    if (!path.isLinuxPath) return false
    // A few lstat calls; this also runs on the main thread, where the debug build would log them.
    val oldPolicy = StrictMode.allowThreadDiskReads()
    try {
        // The kernel's resolution first (a symlink before a `..`), then the same clean-up the image viewer uses.
        val canonical = canonicalizeAbsolutePath(
            try {
                File(path.toString()).canonicalPath
            } catch (e: IOException) {
                path.toString()
            }
        )
        val shareable = if (allowShared) {
            AppPrivateStorage.shareable(this).map(::canonicalizeAbsolutePath)
        } else {
            emptyList()
        }
        return AppPrivateStorage.isPrivate(
            canonical,
            AppPrivateStorage.dataRoots(this).map(::canonicalizeAbsolutePath),
            listOf(packageName, BuildConfig.APPLICATION_ID).distinct(),
            shareable
        )
    } finally {
        StrictMode.setThreadPolicy(oldPolicy)
    }
}

/**
 * Own providers read with Ordo's access, so a URI another app names must not point at one, except the file
 * provider for a path that is not private (Ordo's own "open with" hands those out).
 */
internal fun ownContentAuthorityRejected(
    authority: String?,
    ownNames: List<String>,
    fileProviderAuthority: String
): Boolean {
    if (authority.isNullOrEmpty()) return false
    // "userId@authority" names the same provider.
    val host = authority.substringAfterLast('@')
    val own = ownNames.any { host.startsWith(it, ignoreCase = true) }
    return own && !(host == authority && host.equals(fileProviderAuthority, ignoreCase = true))
}

/** [uri] is from an intent of another app: a private file, or one of Ordo's own providers that exposes one. */
internal fun Context.appPrivateUriRejected(uri: String?): Boolean {
    val names = listOf(packageName, BuildConfig.APPLICATION_ID).distinct()
    val roots = AppPrivateStorage.dataRoots(this)
    val authority = uri?.takeIf { contentUriHost(it) != null }?.let { Uri.parse(it).authority }
    return externalImageUriRejected(uri, roots, names) ||
        ownContentAuthorityRejected(authority, names, BuildConfig.FILE_PROVIDIER_AUTHORITY) ||
        // The file provider's own URIs pass the line above (Ordo shares them), but Ordo opens them with its own uid,
        // which the provider trusts: resolve the file exactly as the provider does and refuse a private one here.
        (authority == BuildConfig.FILE_PROVIDIER_AUTHORITY && fileProviderTargetRejected(uri))
}

private fun Context.fileProviderTargetRejected(uri: String): Boolean {
    val embedded = FileProviderConfinement.embeddedUri(Uri.parse(uri).path) ?: return true
    val path = try {
        java8.nio.file.Paths.get(embedded)
    } catch (e: RuntimeException) {
        return true
    }
    return isAppPrivatePath(path, allowShared = true)
}

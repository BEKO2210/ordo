/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.backup

import java.io.File

private const val RESTORE_NAME_MAX_LENGTH = 4096
private const val RESTORE_CONFLICT_MAX_ATTEMPTS = 10_000

/**
 * Vault files sit in this folder, and every backup opens with it as an empty folder entry. A user folder of the same
 * name is never written into a backup, so a user folder can never be taken for the vault.
 */
const val BACKUP_VAULT_FOLDER = ".ordo-vault"

/** Backups of Ordo 0.7.0 and 0.7.1 named the vault folder in the app's language, as a user folder can be named. */
val LEGACY_BACKUP_VAULT_FOLDER_NAMES = setOf("Vault", "Tresor")

/** A backup that does not open with this entry is an older one, whose vault folder has a legacy name. */
fun isBackupFormatMarker(name: String, isDirectory: Boolean): Boolean =
    isDirectory && name.removeSuffix("/") == BACKUP_VAULT_FOLDER

/**
 * Entry names can be read without the password, so vault files are named by a running number. This entry, whose
 * content is encrypted like every file's, holds the path each number came from, one "1<tab>DCIM/a.jpg" per line.
 */
const val BACKUP_VAULT_INDEX = "$BACKUP_VAULT_FOLDER/index"

fun vaultIndexText(paths: List<String>): String =
    paths.withIndex().joinToString("") { (index, path) -> vaultIndexLine(index + 1, path) }

fun vaultIndexLine(number: Int, path: String): String = "$number\t$path\n"

/** The entry name of each vault file to the path it came from. */
fun parseVaultIndex(text: String): Map<String, String> {
    val index = linkedMapOf<String, String>()
    for (line in text.lineSequence().filter { it.isNotEmpty() }) {
        val number = line.substringBefore('\t')
        require(number == (index.size + 1).toString() && '\t' in line) { "Invalid vault index" }
        val path = line.substringAfter('\t')
        require(path.isNotEmpty()) { "Invalid vault index" }
        index["$BACKUP_VAULT_FOLDER/$number"] = path
    }
    return index
}

/** An index is a few lines per vault file; anything larger is a vault file of that name from a backup without index. */
const val BACKUP_VAULT_INDEX_MAX_SIZE = 16L * 1024 * 1024

/**
 * Where under shared storage the vault file in entry [name] came from: [index] knows the numbered entries, and
 * backups without one named the entry after the path. The path is checked like every entry's, because taking the
 * file out of the vault later writes it there.
 */
fun vaultFileRestorePath(name: String, index: Map<String, String>?): String {
    // Backups written before the alias fix named a vault file moved from "/sdcard/…" as "sdcard/…".
    // shortcut: a vault file that really came from a top-level folder named "sdcard" goes one level up; such a
    // folder is far rarer than these backups. Upgrade by recording the storage root in the index if one appears.
    val path = (if (index == null) {
        name.substringAfter('/')
    } else {
        index[name] ?: throw IllegalArgumentException("Vault entry is missing from the backup index.")
    }).removePrefix("sdcard/")
    restoreEntryPath(path)
    return path
}

data class RestoreEntryPath(val relativePath: String, val isVault: Boolean)

/**
 * Maps one archive entry to shared storage without accepting alternate path syntax. Keeping this
 * function free of Android classes makes the complete zip-slip policy directly unit-testable.
 */
fun restoreEntryPath(name: String, isLegacyBackup: Boolean = false): RestoreEntryPath {
    require(name.isNotEmpty()) { "The backup contains an empty file name." }
    require(name.length <= RESTORE_NAME_MAX_LENGTH) { "A file name in the backup is too long." }
    require(!name.startsWith('/') && !WINDOWS_ABSOLUTE_PATH.containsMatchIn(name)) {
        "The backup contains an absolute path."
    }
    require('\\' !in name) { "The backup contains a path with backslashes." }
    require(name.none { it != '\t' && Character.isISOControl(it) }) {
        "The backup contains a path with control characters."
    }
    val segments = name.split('/')
    require(segments.none { it.isEmpty() || it == "." || it == ".." }) {
        "The backup contains a path that leaves its folder."
    }
    require(!isProtectedAndroidPath(name)) { "The backup contains a protected Android folder." }
    val folder = segments.first()
    return RestoreEntryPath(
        name,
        folder == BACKUP_VAULT_FOLDER || isLegacyBackup && folder in LEGACY_BACKUP_VAULT_FOLDER_NAMES
    )
}

/** Android/data and Android/obb belong to apps: a restore never writes there, so a backup leaves them out. */
fun isProtectedAndroidPath(path: String): Boolean {
    val segments = path.split('/')
    return segments.size >= 2 && segments[0].equals("Android", ignoreCase = true) &&
        (segments[1].equals("data", ignoreCase = true) || segments[1].equals("obb", ignoreCase = true))
}

/** Canonical verification is repeated on-device after parent folders have been created. */
fun resolveRestoreFile(storageRoot: File, relativePath: String): File {
    restoreEntryPath(relativePath)
    val canonicalRoot = storageRoot.canonicalFile
    val target = File(canonicalRoot, relativePath).canonicalFile
    require(target.path.startsWith("${canonicalRoot.path}${File.separator}")) {
        "The backup path leaves shared storage."
    }
    return target
}

sealed class RestoreDestinationState {
    object Missing : RestoreDestinationState()
    data class ExistingFile(val size: Long) : RestoreDestinationState()
    object ExistingOther : RestoreDestinationState()
}

/**
 * Where a file of a backup goes. Existing files are never overwritten or deleted: when [relativePath] is taken, a free
 * " (restored)" name is chosen before the extension. A taken name says nothing about the content, not even with the
 * same size; whether the file is there already is decided by the caller, which compares the bytes.
 */
fun freeRestorePath(relativePath: String, isTaken: (String) -> Boolean): String {
    if (!isTaken(relativePath)) return relativePath
    for (number in 1..RESTORE_CONFLICT_MAX_ATTEMPTS) {
        val candidate = restoredName(relativePath, number)
        if (!isTaken(candidate)) return candidate
    }
    throw IllegalStateException("Too many conflicting restore names")
}

private fun restoredName(relativePath: String, number: Int): String {
    val fileName = relativePath.substringAfterLast('/')
    val dotIndex = fileName.lastIndexOf('.').takeIf { it > 0 } ?: fileName.length
    val cut = relativePath.length - fileName.length + dotIndex
    val suffix = if (number == 1) " (restored)" else " (restored $number)"
    return "${relativePath.substring(0, cut)}$suffix${relativePath.substring(cut)}"
}

private val WINDOWS_ABSOLUTE_PATH = Regex("^[A-Za-z]:/")

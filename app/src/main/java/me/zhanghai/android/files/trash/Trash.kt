/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.trash

import android.os.Environment
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.Properties
import java.util.UUID
import androidx.core.content.edit
import java8.nio.file.DirectoryIteratorException
import java8.nio.file.Files
import java8.nio.file.LinkOption
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.StandardCopyOption
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.provider.common.InvalidFileNameException
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.notExists
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.provider.linux.LinuxPath
import me.zhanghai.android.files.analysis.DuplicateSelection
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.provider.common.exactName
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.storage.VolumeAccess
import me.zhanghai.android.files.settings.FolderColors
import me.zhanghai.android.files.settings.HiddenFromView
import me.zhanghai.android.files.util.withNameSuffix
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.vault.DeletedFiles
import me.zhanghai.android.files.vault.hasVideoThumbnail
import me.zhanghai.android.files.viewer.text.TextMemory

class TrashEntry(
    val id: String,
    val root: String,
    val originalPath: String,
    val deletedAt: Long
) {
    val file: File
        get() = File(Trash.filesDir(root), id)

    val infoFile: File
        get() = File(Trash.infoDir(root), id + Trash.INFO_SUFFIX)

    /** Bytes of all files inside; a folder's own length() is only its inode size. */
    val size: Long
        get() = file.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    val name: String
        get() = originalPath.substringAfterLast('/')

    internal fun originalForDeletion(removed: File): Path? {
        val original = File(originalPath, removed.relativeTo(file).path)
        // The old name can already belong to a different file.
        return if (original.exists()) null else Paths.get(original.path)
    }
}

data class TrashScan(val entries: List<TrashEntry>, val orphans: List<Path>)

/** What a delete question offers. */
enum class DeleteOffer { TRASH, TRASH_OR_PERMANENT, PERMANENT }

/**
 * The one decision behind every delete question that can use the trash (file list, viewers). What can't go to the
 * trash is always deleted permanently, whatever the setting says: otherwise it could not be deleted at all.
 */
fun deleteOffer(trashEnabled: Boolean, canTrash: Boolean, offerPermanent: Boolean): DeleteOffer = when {
    !trashEnabled || !canTrash -> DeleteOffer.PERMANENT
    offerPermanent -> DeleteOffer.TRASH_OR_PERMANENT
    else -> DeleteOffer.TRASH
}

object Trash {
    const val DIRECTORY_NAME = ".OrdoTrash"
    const val INFO_SUFFIX = ".info"
    /** Android's own trash (MediaStore, Android 17): what other apps deleted. Nothing may be moved out of it. */
    const val SYSTEM_TRASH_DIRECTORY = ".trash-storage"
    private const val FILES_DIRECTORY_NAME = "files"
    private const val INFO_DIRECTORY_NAME = "info"
    private const val KEY_PATH = "path"
    private const val KEY_DELETED_AT = "deletedAt"
    private val PROTECTED_DIRECTORIES =
        listOf(DIRECTORY_NAME, "Android/data", "Android/obb", "Android/media")
    private val ROOT_REGEX = Regex(
        "^(/storage/emulated/\\d+|/storage/(?!emulated/|self/)[^/]+)/.+", RegexOption.DOT_MATCHES_ALL
    )

    private val PRIMARY_ALIASES = listOf("/sdcard", "/mnt/sdcard", "/storage/self/primary")

    @Suppress("DEPRECATION")
    private val primaryAliasResolver by lazy {
        PrimaryAliasResolver(Environment.getExternalStorageDirectory().path, PRIMARY_ALIASES) { path ->
            try {
                File(path).canonicalPath
            } catch (_: IOException) {
                null
            }
        }
    }

    val isEnabled: Boolean
        get() = Settings.TRASH_ENABLED.valueCompat

    // Only shared storage volumes get a trash: there a rename inside the volume is always possible.
    fun rootOf(path: String): String? {
        val root = ROOT_REGEX.matchEntire(path)?.groupValues?.get(1) ?: return null
        val relative = path.substring(root.length + 1)
        // App-private folders stay out of the shared trash, so their data never becomes visible.
        // Shared storage is case-insensitive, so "android/DATA" must match too.
        val excluded = PROTECTED_DIRECTORIES.any {
            relative.equals(it, true) || relative.startsWith("$it/", true)
        }
        return if (excluded) null else root
    }

    /** Whether [path] lies in `Android/media` of a shared volume, where messengers keep the media they share. */
    fun isSharedMedia(path: String): Boolean {
        val root = ROOT_REGEX.matchEntire(path)?.groupValues?.get(1) ?: return false
        return path.substring(root.length + 1).startsWith("Android/media/", true)
    }

    /** Whether [path] lies in [SYSTEM_TRASH_DIRECTORY] of a shared volume; such files can only be deleted for good. */
    fun isSystemTrash(path: String): Boolean {
        val root = ROOT_REGEX.matchEntire(path)?.groupValues?.get(1) ?: return false
        val relative = path.substring(root.length + 1)
        return relative.equals(SYSTEM_TRASH_DIRECTORY, true) || relative.startsWith("$SYSTEM_TRASH_DIRECTORY/", true)
    }

    // Info files live on shared storage, so other apps could forge them; restore only to safe paths.
    fun isValidOriginalPath(path: String, root: String): Boolean =
        exactName(path) && path.split('/').drop(1).none { it.isEmpty() || it == "." || it == ".." } &&
            rootOf(path) == root

    /** "/sdcard/a" as "<primaryRoot>/a". Only these fixed names are resolved, never a symlink inside a volume. */
    fun resolveAlias(path: String, primaryRoot: String): String {
        val alias = PRIMARY_ALIASES.firstOrNull { path.startsWith("$it/") } ?: return path
        return primaryRoot + path.substring(alias.length)
    }

    // A file reached through an alias of the primary volume is trashed and recorded under its real path, so
    // restoring puts it back there. An alias that does not lead to that volume on this device stays as it is.
    private fun realPath(path: Path): Path {
        val pathString = path.toString()
        val resolved = if (path.isLinuxPath) primaryAliasResolver.resolve(pathString) else pathString
        if (!path.isLinuxPath || resolved == pathString) {
            return path
        }
        return path.fileSystem.getPath(resolved)
    }

    fun canTrash(path: Path): Boolean =
        path.isLinuxPath && realPath(path).toString().let { rootOf(it) != null && !isSystemTrash(it) } &&
            // The trash moves files itself, which Android 7 to 10 forbid on an SD card.
            VolumeAccess.volumeOf(path) == null

    fun deleteOffer(paths: Iterable<Path>): DeleteOffer =
        deleteOffer(isEnabled, isEnabled && paths.all(::canTrash), Settings.TRASH_OFFER_PERMANENT.valueCompat)

    fun filesDir(root: String): File = File(root, "$DIRECTORY_NAME/$FILES_DIRECTORY_NAME")

    /** The trashed file that [path], itself or its record, belongs to; null for anything outside the trash. */
    fun payloadOf(path: Path): File? {
        if (!path.isLinuxPath || !exactName(path)) return null
        val file = File(path.toString())
        val root = file.parentFile?.parentFile?.takeIf { it.name == DIRECTORY_NAME }?.parent ?: return null
        return when (file.parentFile) {
            filesDir(root) -> file
            infoDir(root) -> File(filesDir(root), file.name.removeSuffix(INFO_SUFFIX))
            else -> null
        }
    }

    fun infoDir(root: String): File = File(root, "$DIRECTORY_NAME/$INFO_DIRECTORY_NAME")

    // Writes the info file first, so a crash mid-move never leaves a trashed file without origin.
    @Throws(IOException::class)
    private fun prepare(path: Path, now: Long = System.currentTimeMillis()): TrashEntry {
        val pathString = path.toString()
        val root = rootOf(pathString)?.takeUnless { isSystemTrash(pathString) }
            ?: throw IOException("Not trashable: $pathString")
        val filesDir = filesDir(root)
        val infoDir = infoDir(root)
        if (!filesDir.isDirectory && !filesDir.mkdirs() || !infoDir.isDirectory && !infoDir.mkdirs()) {
            throw IOException("Cannot create trash in $root")
        }
        File(root, "$DIRECTORY_NAME/.nomedia").let { if (!it.exists()) it.createNewFile() }
        val id = "$now-${UUID.randomUUID().toString().take(8)}"
        val entry = TrashEntry(id, root, pathString, now)
        val info = entry.infoFile
        if (!info.createNewFile()) throw IOException("Trash record already exists")
        try {
            FileOutputStream(info).use {
                formatInfo(pathString, now).store(it, null)
                it.fd.sync()
            }
            LinuxCopyMove.syncDirectoryOf(info.path)
        } catch (e: IOException) {
            if (!info.delete() && info.exists()) e.addSuppressed(IOException("Cannot remove $info"))
            throw e
        }
        return entry
    }

    /** Returns where the file now lives in the trash; its file name is the entry id. */
    @Throws(IOException::class)
    fun moveToTrash(path: Path): Path = Paths.get(moveToTrashAndClean(path).file.path)

    internal fun moveToTrashAndClean(path: Path, stillSafe: (() -> Boolean)? = null): TrashEntry =
        moveToTrashEntry(path, stillSafe).also { entry -> DeletedFiles().use { it.trashed(entry) } }

    /** The exact entry created by this move, including the resolved original path. */
    @Throws(IOException::class)
    fun moveToTrashEntry(path: Path): TrashEntry = moveToTrashEntry(path, null)

    @Throws(IOException::class)
    internal fun moveToTrashEntry(path: Path, stillSafe: (() -> Boolean)?): TrashEntry {
        if (!exactName(path)) throw InvalidFileNameException(null)
        val path = realPath(path)
        val entry = prepare(path)
        val trashPath = Paths.get(entry.file.path)
        FolderColors.duringFileOperation {
            try {
                // Syncing the record can be slow on removable storage. Recheck before the actual rename.
                val finalCheck = (stillSafe as? DuplicateSelection.Check)?.prepare() ?: stillSafe
                val options = arrayOf<java8.nio.file.CopyOption>(LinkOption.NOFOLLOW_LINKS, StandardCopyOption.ATOMIC_MOVE)
                // Stage any private recipes without holding either global lock. The callback
                // still checks the selection in the same critical section as the actual rename.
                ImageFileUnits.transfer(path, trashPath, true, options) {
                    ImageFileUnits.withCheckedNames {
                        if (finalCheck?.invoke() == false) throw IOException("Duplicate changed before trash move")
                        path.moveTo(trashPath, *options)
                    }
                }
                if (ImageFileUnits.wasRetained(path)) throw IOException("Source retained")
            } catch (e: IOException) {
                // Only a move that left nothing in the trash may drop the record; otherwise the file is stranded (#441).
                if (trashPath.notExists(LinkOption.NOFOLLOW_LINKS)) {
                    removeInfo(entry.infoFile)
                }
                throw e
            }
            // It can come back from there; until then it is not listed (TextLibrary).
            TextMemory.moved(path, trashPath)
            // The file is in the trash now: a folder colour that fails to follow must not cost its restore record.
            try {
                FolderColors.move(path, trashPath)
                HiddenFromView.move(path, trashPath)
            } catch (e: IOException) {
                e.printStackTrace()
            }
        }
        return entry
    }

    /** Undoes [moveToTrash] where nothing has the old name; false when something else is at work on [trashed]. */
    fun putBack(trashed: File, original: File): Boolean {
        val root = rootOf(original.path) ?: return false
        return withClaim(trashed) {
            Paths.get(trashed.path).moveTo(Paths.get(original.path), LinkOption.NOFOLLOW_LINKS, StandardCopyOption.ATOMIC_MOVE)
            if (trashed.exists()) throw IOException("Cannot restore $trashed")
            TextMemory.moved(Paths.get(trashed.path), Paths.get(original.path))
            removeInfo(File(infoDir(root), trashed.name + INFO_SUFFIX))
        }
    }

    /** Trashed files with no record or an invalid one; emptying the trash removes them too. */
    fun orphans(): List<Path> = scan().orphans

    fun scan(): TrashScan {
        // Payloads before records: a trash move writes its record first, so a new payload never looks orphaned.
        val roots = roots()
        val payloads = roots.associateWith { root -> Paths.get(filesDir(root).path).children().orEmpty() }
        val knownFiles = hashSetOf<String>()
        val unreadableRoots = hashSetOf<String>()
        val entries = roots.flatMap { entriesIn(it, knownFiles, unreadableRoots) }
            .sortedByDescending { it.deletedAt }
        return TrashScan(
            entries,
            payloads.flatMap { (root, files) ->
                if (root in unreadableRoots) {
                    emptyList<Path>()
                } else {
                    val names = files.toHashSet()
                    files.filter { path ->
                        // Ordo only makes text IDs. Keep any other name byte-for-byte for "Empty trash".
                        if (!exactName(path)) return@filter !path.notExists(LinkOption.NOFOLLOW_LINKS)
                        val file = path.toFile()
                        file.path !in knownFiles && file.exists() && ImageFileUnits.endings.none { ending ->
                            if (!file.name.endsWith(ending)) return@none false
                            val name = file.name.removeSuffix(ending)
                            if (path.resolveSibling(name) in names) return@none true
                            // Edits arrive before the picture. Check the move's reservation first,
                            // then confirm absence in case the rename finished during this scan.
                            val picture = File(file.parentFile, name).toPath()
                            picture in EditRecipeStore.replacing ||
                                !java.nio.file.Files.notExists(picture, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                        }
                    }
                }
            }
        )
    }

    fun formatInfo(originalPath: String, deletedAt: Long): Properties =
        Properties().apply {
            setProperty(KEY_PATH, originalPath)
            setProperty(KEY_DELETED_AT, deletedAt.toString())
        }

    fun parseInfo(id: String, root: String, properties: Properties): TrashEntry? {
        // The id comes from a file name another app may have chosen: "...info", "..info" or ".info" would make the
        // entry a trash folder itself, and a purge or delete would take every trashed file with it.
        if (id.isEmpty() || id == "." || id == ".." || !exactName(id)) return null
        val path = properties.getProperty(KEY_PATH)?.takeIf { isValidOriginalPath(it, root) }
            ?: return null
        val deletedAt = properties.getProperty(KEY_DELETED_AT)?.toLongOrNull() ?: return null
        return TrashEntry(id, root, path, deletedAt)
    }

    @Suppress("DEPRECATION")
    fun roots(): List<String> {
        val roots = mutableListOf(Environment.getExternalStorageDirectory().path)
        File("/storage").listFiles()?.forEach {
            if (it.name != "emulated" && it.name != "self" && it.isDirectory) {
                roots += it.path
            }
        }
        return roots
    }

    // Info files can be forged or corrupt; Properties.load() throws IllegalArgumentException on a bad \u escape.
    @Throws(IOException::class)
    fun readInfo(infoFile: File): Properties? =
        try {
            Properties().also { properties -> infoFile.inputStream().use { properties.load(it) } }
        } catch (e: IllegalArgumentException) {
            e.printStackTrace()
            null
        }

    internal fun removeInfo(info: File) {
        val path = Paths.get(info.path)
        // On an SD card before Android 11 only the system may delete it.
        val isGone = VolumeAccess.systemPath(path)?.let { runCatching { it.delete() }.isSuccess } ?: info.delete()
        if (!isGone && info.exists()) ImageFileUnits.report(path, IOException("Cannot remove $info"))
    }

    fun entries(): List<TrashEntry> = roots().flatMap { entriesIn(it) }.sortedByDescending { it.deletedAt }

    private fun entriesIn(
        root: String,
        knownFiles: MutableSet<String>? = null,
        unreadableRoots: MutableSet<String>? = null
    ): List<TrashEntry> {
        val directory = infoDir(root)
        val infoFiles = Paths.get(directory.path).children()
        if (infoFiles == null) {
            if (directory.exists()) {
                unreadableRoots?.add(root)
            }
            return emptyList()
        }
        return infoFiles.mapNotNull { path ->
            // A lossy .info name must never claim another file with a literal replacement character.
            if (!exactName(path)) return@mapNotNull null
            val infoFile = path.toFile()
            if (!infoFile.name.endsWith(INFO_SUFFIX)) return@mapNotNull null
            val id = infoFile.name.removeSuffix(INFO_SUFFIX)
            val properties = try {
                readInfo(infoFile)
            } catch (e: IOException) {
                e.printStackTrace()
                knownFiles?.add(File(filesDir(root), id).path)
                return@mapNotNull null
            } ?: return@mapNotNull null
            val entry = parseInfo(id, root, properties) ?: return@mapNotNull null
            knownFiles?.add(entry.file.path)
            entry.takeIf { it.file.exists() }
        }
    }

    data class Summary(val count: Int, val size: Long)

    /**
     * Count and size of all entries for the home screen. Reading every entry costs about 1 ms each on shared storage
     * (14 s for 15,000), so each root's result is kept with its info folder's mtime and read again only after an entry
     * came or went there (any trash, restore or delete renames or removes a file in that folder).
     */
    fun summary(now: Long = System.currentTimeMillis()): Summary =
        roots().map { root ->
            val mtime = infoDir(root).lastModified()
            if (mtime == 0L) return@map Summary(0, 0)
            val key = SUMMARY_KEY_PREFIX + root
            parseSummary(defaultSharedPreferences.getString(key, null), mtime) ?: entriesIn(root).let { entries ->
                Summary(entries.size, entries.sumOf { it.size }).also {
                    // A change within the same mtime tick (FAT: 2 s) would not change the key: an mtime that recent
                    // is not trusted, and the next call reads the entries again.
                    if (now - mtime > SUMMARY_MTIME_TICK_MILLIS) {
                        defaultSharedPreferences.edit { putString(key, formatSummary(it, mtime)) }
                    }
                }
            }
        }.fold(Summary(0, 0)) { a, b -> Summary(a.count + b.count, a.size + b.size) }

    fun formatSummary(summary: Summary, mtime: Long): String = "$mtime:${summary.count}:${summary.size}"

    /** The stored summary when it belongs to [mtime], else null. */
    fun parseSummary(stored: String?, mtime: Long): Summary? {
        val parts = stored?.split(':')?.takeIf { it.size == 3 } ?: return null
        if (parts[0].toLongOrNull() != mtime) return null
        val count = parts[1].toIntOrNull() ?: return null
        val size = parts[2].toLongOrNull() ?: return null
        return Summary(count, size)
    }

    private const val SUMMARY_KEY_PREFIX = "trash_summary_"
    private const val SUMMARY_MTIME_TICK_MILLIS = 2_000L

    fun restoreTarget(originalPath: String, firstNumber: Int = 1, exists: (String) -> Boolean): String {
        if (!exactName(originalPath)) throw InvalidFileNameException(null)
        if (!exists(originalPath)) {
            return originalPath
        }
        val directory = originalPath.substringBeforeLast('/')
        val name = originalPath.substringAfterLast('/')
        // A very long "extension" is part of the name: it can be cut.
        val dotIndex = name.lastIndexOf('.').takeIf { it > 0 && name.length - it <= 32 } ?: name.length
        var number = firstNumber
        while (true) {
            val candidate = "$directory/${name.withNameSuffix(" ($number)", dotIndex)}"
            if (!exists(candidate)) {
                return candidate
            }
            ++number
        }
    }

    fun isExpired(entry: TrashEntry, retentionDays: Int, now: Long): Boolean =
        isExpired(entry.deletedAt, retentionDays, now)

    // 2024-01-01: Ordo is younger, so an earlier time comes from a clock that was wrong and says nothing about the age.
    private const val EARLIEST_DELETED_AT = 1_704_067_200_000L

    private fun isExpired(deletedAt: Long, retentionDays: Int, now: Long): Boolean =
        retentionDays > 0 && deletedAt >= EARLIEST_DELETED_AT &&
            now - deletedAt > retentionDays * 24L * 60 * 60 * 1000

    /** Protects entry claims, never a question waiting for its answer. */
    val entryLock = Any()
    private val claimedEntries = mutableSetOf<String>()

    fun withClaim(payload: File, action: () -> Unit): Boolean {
        val key = File(payload.parentFile!!.canonicalFile, payload.name).path
        synchronized(entryLock) {
            if (!claimedEntries.add(key)) return false
        }
        try {
            action()
        } finally {
            synchronized(entryLock) { claimedEntries.remove(key) }
        }
        return true
    }

    internal fun entryForDeletion(payload: File): TrashEntry? {
        val info = infoFileForPayload(payload) ?: return null
        if (!info.isFile) return null
        val properties = try {
            readInfo(info)
        } catch (e: IOException) {
            e.printStackTrace()
            return null
        } ?: return null
        return parseInfo(payload.name, payload.parentFile!!.parentFile!!.parent!!, properties)
    }

    // Runs on app start in background; deletes entries older than the retention setting.
    fun purgeExpired(now: Long = System.currentTimeMillis()) =
        DeletedFiles().use { purgeExpired(now, it) }

    private fun purgeExpired(now: Long, batch: DeletedFiles) {
        val retentionDays = Settings.TRASH_RETENTION_DAYS.valueCompat.toIntOrNull() ?: return
        val scan = scan()
        for (entry in scan.entries) {
            if (isExpired(entry, retentionDays, now)) {
                withClaim(entry.file) {
                    // Restored meanwhile: nothing of it is left here to delete.
                    val removedPath = Paths.get(entry.file.path)
                    if (entry.file.exists() && removedPath.deleteTree(entry, batch)) {
                        FolderColors.delete(removedPath)
                        HiddenFromView.delete(removedPath)
                        TextMemory.deleted(removedPath)
                        removeInfo(entry.infoFile)
                    }
                }
            }
        }
        // Orphans (#441) have no record; their name still starts with the time they were trashed. A payload
        // without such a name has no known age and waits for "Empty trash".
        for (path in scan.orphans) {
            val deletedAt = path.fileName.toString().substringBefore('-').toLongOrNull() ?: continue
            if (isExpired(deletedAt, retentionDays, now)) {
                // A forged or unreadable record protects its payload until explicit emptying.
                // Match the exact bytes even when another name has the same displayed spelling.
                val infoDir = path.parent.parent.resolve(INFO_DIRECTORY_NAME)
                val info = if (path is LinuxPath && infoDir is LinuxPath) {
                    infoDir.resolve(path.fileNameByteString!! + INFO_SUFFIX.toByteString())
                } else infoDir.resolve(path.fileName.toString() + INFO_SUFFIX)
                withClaim(path.toFile()) {
                    if (!info.notExists(LinkOption.NOFOLLOW_LINKS) || !path.deleteTree()) return@withClaim
                    if (exactName(path)) {
                        FolderColors.delete(path)
                        HiddenFromView.delete(path)
                        TextMemory.deleted(path)
                    }
                }
            }
        }
    }

    private fun infoFileForPayload(payload: File): File? =
        payload.parentFile?.parentFile?.let { File(File(it, INFO_DIRECTORY_NAME), payload.name + INFO_SUFFIX) }
}

internal class PrimaryAliasResolver(
    private val primaryRoot: String,
    private val aliases: List<String>,
    private val canonicalPath: (String) -> String?
) {
    // Only a match is kept: a lookup that failed, e.g. while the storage was not ready, is tried again.
    private val primaryAliases = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun resolve(path: String): String {
        val alias = aliases.firstOrNull { path.startsWith("$it/") } ?: return path
        if (alias !in primaryAliases) {
            val primaryCanonical = canonicalPath(primaryRoot)
            if (primaryCanonical == null || canonicalPath(alias) != primaryCanonical) return path
            primaryAliases += alias
        }
        return primaryRoot + path.substring(alias.length)
    }
}

// File.listFiles() can give two different children the same String. Keep what readdir returned.
private fun Path.children(): List<Path>? = try {
    Files.newDirectoryStream(this).use { it.toList() }
} catch (_: IOException) {
    null
} catch (_: DirectoryIteratorException) {
    null
}

/** Never follow a link or remove a folder's record while a child could not be deleted. */
internal fun Path.deleteTree(entry: TrashEntry? = null, batch: DeletedFiles? = null): Boolean {
    try {
        val attributes = Files.readAttributes(this, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        val file = if (exactName(this)) toFile() else null
        val original = file?.let { entry?.originalForDeletion(it) }
        val video = attributes.isRegularFile && original != null && hasVideoThumbnail(original, file)
        if (attributes.isDirectory) {
            ImageFileUnits.checkFolder(this)
            val children = children() ?: return false
            var complete = true
            for (child in ImageFileUnits.withoutCompanions(children)) {
                if (!child.deleteTree(entry, batch)) complete = false
            }
            if (!complete) return false
        }
        if (file != null && attributes.isRegularFile) {
            if (!LinuxCopyMove.withNameLock { ImageFileUnits.deleteLocal(file) }) return false
        } else {
            delete()
        }
        if (original != null) batch?.deleted(original, video)
        return true
    } catch (_: IOException) {
        return false
    }
}

/** The entry itself is a link when resolving it changes more than its parent folder. */
internal fun File.isLink(): Boolean {
    val parent = absoluteFile.parentFile ?: return false
    return canonicalPath != File(parent.canonicalPath, name).path
}

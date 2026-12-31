/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import java8.nio.file.CopyOption
import java8.nio.file.FileAlreadyExistsException
import java8.nio.file.Files
import java8.nio.file.LinkOption
import java8.nio.file.NoSuchFileException
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.StandardCopyOption
import java8.nio.file.attribute.BasicFileAttributes
import me.zhanghai.android.files.storage.VolumeAccess
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.mainExecutor
import me.zhanghai.android.files.ai.CommandFiles
import me.zhanghai.android.files.analysis.DuplicateStamp
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.guessFromExtension
import me.zhanghai.android.files.file.isImage
import me.zhanghai.android.files.filejob.isJobCancel
import me.zhanghai.android.files.filejob.userMessageRes
import me.zhanghai.android.files.provider.common.exactName
import me.zhanghai.android.files.provider.common.CopyPublication
import me.zhanghai.android.files.provider.common.FileSnapshot
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.FreshFileAttributes
import me.zhanghai.android.files.provider.common.InPlaceWriteJournal
import me.zhanghai.android.files.provider.common.InvalidFileNameException
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.createDirectories
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.provider
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.provider.common.readSymbolicLinkByteString
import me.zhanghai.android.files.provider.common.replaceJournal
import me.zhanghai.android.files.provider.common.resolveForeign
import me.zhanghai.android.files.provider.document.resolver.DocumentResolver
import me.zhanghai.android.files.provider.ftp.FtpPath
import me.zhanghai.android.files.provider.ftp.client.Client as FtpClient
import me.zhanghai.android.files.provider.sftp.SftpPath
import me.zhanghai.android.files.provider.smb.SmbPath
import me.zhanghai.android.files.provider.webdav.WebDavPath
import me.zhanghai.android.files.provider.linux.LinuxPath
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.provider.common.toJournalPath
import me.zhanghai.android.files.provider.common.toJournalString
import me.zhanghai.android.files.provider.common.toCopyOptions
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.linux.LinuxFileKey
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.util.showToast
import org.json.JSONArray
import org.json.JSONObject

internal object ImageFileUnits {
    const val JOURNAL_PREFIX = "image-unit:"
    val endings = listOf(EditRecipeStore.SUFFIX, EditRecipeStore.SUFFIX + ".bak")
    private class Job(val report: (Path, IOException) -> Unit) {
        val listings = mutableMapOf<Path, Set<String>>()
        val handled = mutableSetOf<Path>()
        val selected = mutableSetOf<Path>()
        var visiting: Pair<Path, BasicFileAttributes>? = null
    }

    private val job = ThreadLocal<Job>()
    private val raw = ThreadLocal<Boolean>()
    private val retained = object : ThreadLocal<MutableSet<Path>>() {
        override fun initialValue() = mutableSetOf<Path>()
    }

    fun <T> visiting(file: Path, attributes: BasicFileAttributes, action: () -> T): T {
        val current = job.get() ?: return action()
        current.visiting = file to attributes
        try { return action() } finally { current.visiting = null }
    }

    val store: EditRecipeStore
        get() = EditRecipeStore(File(application.noBackupFilesDir, "image-edit-recipes").toPath())

    private fun appOrNull() = try { application } catch (_: UninitializedPropertyAccessException) { null }

    fun isPicture(name: String): Boolean {
        val extension = name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
        return extension in CommandFiles.KINDS.getValue("image") ||
            extension.isNotEmpty() && appOrNull() != null && MimeType.guessFromExtension(extension).isImage
    }

    fun hasEdit(picture: File): Boolean {
        if (!exactName(picture.path)) return true
        if (!isPicture(picture.name)) return false
        return try {
            if (endings.any { (picture.name + it).toByteArray().size <= 255 && File(picture.path + it).exists() }) true
            else appOrNull()?.let { store.filesFor(picture.toPath()).isNotEmpty() } == true
        } catch (_: IOException) {
            true
        }
    }

    fun <T> reporting(report: (Path, IOException) -> Unit, action: () -> T): T {
        val previous = job.get()
        job.set(Job(report))
        try {
            return FtpClient.withListings { DocumentResolver.withListings { EditRecipeStore.cachingFiles(action) } }
        } finally {
            job.set(previous)
            retained.remove()
        }
    }

    fun wasRetained(path: Path): Boolean = path in retained.get()
    fun wasHandled(path: Path): Boolean = job.get()?.handled?.contains(path) == true

    fun transferLocal(source: File, target: File, move: Boolean, action: () -> Unit) {
        if (!exactName(source.path) || !exactName(target.path)) throw InvalidFileNameException(null)
        if (!isPicture(pictureName(source)) && !isPicture(pictureName(target)) &&
            !(move && source.isDirectory)) return action()
        transfer(Paths.get(source.path), Paths.get(target.path), move, arrayOf(LinkOption.NOFOLLOW_LINKS), action)
    }

    // Only the active names matter. A textual prefix would also block a sibling such as Album2.
    fun requireFolderAvailable(file: File) {
        if (!exactName(file.path)) throw InvalidFileNameException(null)
        val folder = file.toPath().normalize()
        if (EditRecipeStore.replacing.any { it.normalize().startsWith(folder) } ||
            InPlaceWriteJournal.hasWriterUnder(folder)) {
            throw FileInUseException(file.path)
        }
    }

    fun requireFolderAvailable(path: Path) {
        if (exactName(path)) return requireFolderAvailable(path.toFile())
        // A raw name cannot own a text recipe, but a byte-addressed writer may still be active.
        if (InPlaceWriteJournal.hasWriterUnder(path.normalize())) throw FileInUseException(null)
    }

    fun checkFolder(path: Path) {
        if (path.isLinuxPath) LinuxCopyMove.withNameLock { requireFolderAvailable(path) }
    }

    fun deleteLocal(file: File): Boolean {
        requireFolderAvailable(file)
        if (!isPicture(pictureName(file)) || !regularFile(file)) return file.delete()
        return synchronized(EditRecipeStore.operationLock) {
            if (file.toPath() in EditRecipeStore.replacing) throw FileInUseException(file.path)
            val edits = appOrNull()?.let { store.filesFor(file.toPath(), true).values.map { it.toFile() } }
                ?: endings.map { File(file.path + it) }.filter(::regularFile)
            if (!file.delete()) return@synchronized false
            if (edits.isNotEmpty()) EditRecipeStore.invalidateLookup()
            var complete = true
            for (edit in edits) if (!edit.delete()) complete = false
            complete
        }
    }

    // Saving a recipe takes operationLock. Keep the same lock order as transfer and delete
    // across the final duplicate check and the operation that consumes it.
    inline fun <T> withCheckedNames(action: () -> T): T = LinuxCopyMove.withNameLock {
        synchronized(EditRecipeStore.operationLock, action)
    }

    fun deleteUnchangedCopy(
        original: File, copy: File, delete: (File) -> Boolean, sameContent: () -> Boolean
    ): Boolean {
        if (!exactName(original.path) || !exactName(copy.path)) return false
        val picture = isPicture(copy.name)
        fun stamps() = listOf(original, copy).associateWith { file ->
            val edits = when {
                !picture -> emptyList()
                appOrNull() == null -> endings.map { File(file.path + it) }.filter { it.exists() }
                else -> store.filesFor(file.toPath(), includeShadowed = true).values.map { it.toFile() }
            }
            (edits + file).associateWith { DuplicateStamp.read(it)?.takeIf { stamp -> stamp.key.second != 0L } }
        }
        // Open streams can still compare equal after either name has been replaced.
        val before = stamps()
        if (before.values.any { it.containsValue(null) } || !sameContent() ||
            picture && editHashes(original, true) != editHashes(copy, true)) return false
        return withCheckedNames { stamps() == before && delete(copy) }
    }

    fun editHashes(file: File, includeShadowed: Boolean = false): Map<String, String> {
        if (appOrNull() == null) {
            return endings.mapNotNull { ending ->
                val recipe = File(file.path + ending)
                if (recipe.exists()) ending to EditRecipeStore.hashFile(recipe.toPath()) else null
            }.toMap()
        }
        return store.filesFor(file.toPath(), includeShadowed).mapKeys { EditRecipeStore.SUFFIX + it.key }
            .mapValues { store.contentHash(it.value) }
    }

    fun <T> withoutRecipes(action: () -> T): T {
        val previous = raw.get()
        raw.set(true)
        try {
            return action()
        } finally {
            raw.set(previous)
        }
    }

    fun report(path: Path, error: IOException) {
        val report = job.get()?.report
        if (report != null) report(path, error)
        else {
            error.printStackTrace()
            mainExecutor.execute { application.showToast(R.string.image_unit_incomplete) }
        }
        if (error is InterruptedIOException && error.isJobCancel()) throw error
    }

    private fun exists(path: Path): Boolean = try {
        path.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        true
    } catch (_: NoSuchFileException) {
        false
    }

    fun isPicture(path: Path): Boolean = exactName(path) && isPicture(path.fileName?.toString().orEmpty())

    private fun pictureName(path: Path): String =
        if (path.isLinuxPath) pictureName(path.toFile()) else path.fileName?.toString().orEmpty()

    private fun pictureName(file: File): String {
        val name = file.name
        val parent = file.parentFile
        if (parent?.name == "files" && parent.parentFile?.name == Trash.DIRECTORY_NAME) {
            val info = File(parent.parentFile, "info/$name${Trash.INFO_SUFFIX}")
            return try {
                Trash.readInfo(info)?.getProperty("path")?.substringAfterLast('/') ?: "payload.jpg"
            } catch (_: java.io.FileNotFoundException) {
                "payload.jpg"
            }
        }
        return name
    }

    private fun attributes(path: Path) = job.get()?.visiting?.takeIf { it.first == path }?.second
        ?: path.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)

    private fun regular(path: Path) = try {
        attributes(path).isRegularFile
    } catch (_: NoSuchFileException) {
        false
    }

    private fun recipeBeside(picture: Path, ending: String): Path? {
        val name = picture.fileName.toString() + ending
        val longName = name.toByteArray().size > 255
        if (longName && picture.isLinuxPath) return null
        return try {
            picture.resolveSibling(name).takeIf(::regular)
        } catch (e: IOException) {
            if (!longName || e is InterruptedIOException) throw e
            null
        }
    }

    private fun siblings(path: Path): Set<String>? {
        if (path is DocumentResolver.Path) return DocumentResolver.listedSiblings(path)
        if (path is FtpPath) return FtpClient.listedSiblings(path.getParent() ?: return null)
        if (path !is SftpPath && path !is WebDavPath && path !is SmbPath) return null
        val parent = path.parent ?: return null
        return job.get()?.listings?.getOrPut(parent) {
            Files.newDirectoryStream(parent).use { files -> files.mapTo(hashSetOf()) { it.fileName.toString() } }
        }
    }

    fun recipes(path: Path, includeShadowed: Boolean = false, known: BasicFileAttributes? = null): Map<String, Path> {
        if (!exactName(path) || path.parent == null || !isPicture(pictureName(path)) ||
            !(known?.isRegularFile ?: regular(path))) return emptyMap()
        if (path.isLinuxPath && appOrNull() != null) {
            // Adjacent files can be readable only through Ordo's root-capable provider.
            return store.filesFor(path.toFile().toPath(), includeShadowed) {
                regular(path.resolveSibling(it.fileName.toString()))
            }.mapKeys { EditRecipeStore.SUFFIX + it.key }.mapValues { path.fileSystem.getPath(it.value.toString()) }
        }
        val siblings = siblings(path)
        return (if (includeShadowed) emptyMap() else volumeRecipes(path)) + endings.mapNotNull { ending ->
            val name = path.fileName.toString() + ending
            if (siblings != null && name !in siblings && job.get()?.selected?.contains(path.resolveSibling(name)) != true) {
                return@mapNotNull null
            }
            recipeBeside(path, ending)?.let { ending to it }
        }.toMap()
    }

    /** The edits of a picture on an SD card that is changed through the system: in Ordo's folder, by the direct path. */
    private fun volumeRecipes(path: Path): Map<String, Path> {
        val directPath = VolumeAccess.directPath(path)
        if (directPath === path || appOrNull() == null) return emptyMap()
        val picture = directPath.toFile().toPath()
        return store.privateFilesFor(picture, picture).mapKeys { EditRecipeStore.SUFFIX + it.key }
            .mapValues { Paths.get(it.value.toString()) }
    }

    fun companionOf(path: Path): Path? {
        val name = path.fileName?.toString() ?: return null
        return companionName(name)?.takeIf { exactName(path) }?.let { path.resolveSibling(it) }
    }

    private fun companionName(name: String): String? {
        val ending = endings.firstOrNull { name.endsWith(it) } ?: return null
        val picture = name.removeSuffix(ending)
        return picture.takeIf(::isPicture)
    }

    private fun regularFile(file: File) = exactName(file.path) && java.nio.file.Files.isRegularFile(
        file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS
    )

    private inline fun <T> pair(edit: T, picture: T?, regular: (T) -> Boolean) =
        picture != null && regular(picture) && regular(edit)

    fun withoutCompanionFiles(files: List<File>): List<File> {
        val selected = files.toCollection(linkedSetOf())
        return selected.filterNot { file ->
            pair(file, companionName(file.name)?.let { File(file.parentFile, it) }?.takeIf { it in selected }, ::regularFile)
        }
    }

    // Analysis must also exclude orphaned edits, without probing for a picture.
    private val setAsideName = Regex(
        """(?:\.ordo-edit\.json|^\.ordo-edit-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})\.bak\.[1-9][0-9]*$""",
        RegexOption.IGNORE_CASE
    )

    fun isEditName(name: String) = endings.any { name.endsWith(it, ignoreCase = true) } ||
        setAsideName.containsMatchIn(name)

    fun withoutCompanions(paths: List<Path>, target: Path? = null, regular: (Path) -> Boolean = {
        Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS)
    }): List<Path> {
        if (target != null && !exactName(target)) return paths
        val selected = paths.toCollection(linkedSetOf())
        return selected.filterNot { edit ->
            val paired = pair(edit, companionOf(edit)?.takeIf(selected::contains), regular)
            if (paired) job.get()?.selected?.add(edit)
            paired
        }
    }

    fun accompaniesPicture(path: Path, attributes: BasicFileAttributes, target: Path? = null) =
        (target == null || exactName(target)) && pair(path, companionOf(path)) {
            if (it == path) attributes.isRegularFile else Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS)
        }

    private fun sync(path: Path) {
        if (path !is LinuxPath) return
        LinuxCopyMove.syncFile(path.toByteString())
        LinuxCopyMove.syncDirectoryOf(path.toString())
        if (path.parent?.fileName?.toString() == "image-edit-recipes") LinuxCopyMove.syncDirectoryOf(path.parent.toString())
    }

    private fun privateDestination(picture: Path, content: Path, ending: String): Path =
        picture.fileSystem.getPath(store.privateSidecarFor(picture.toFile().toPath(), content.toFile().toPath()).toString() +
            ending.removePrefix(EditRecipeStore.SUFFIX))

    fun destination(picture: Path, ending: String, content: Path = picture): Path {
        if (!picture.isLinuxPath || appOrNull() == null) return picture.resolveSibling(picture.fileName.toString() + ending)
        if ((picture.fileName.toString() + ending).toByteArray().size > 255) {
            return privateDestination(picture, content, ending)
        }
        val recipe = store.sidecarFor(picture.toFile().toPath(), content.toFile().toPath())
        return picture.fileSystem.getPath(recipe.toString() + ending.removePrefix(EditRecipeStore.SUFFIX))
    }

    private fun setAside(recipe: Path, beside: Path = recipe) {
        if (!recipe.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS).isRegularFile) {
            throw IOException("Not a regular recipe: $recipe")
        }
        val base = beside.fileName.toString().removeSuffix(".bak")
        var number = 1
        while (true) {
            val name = "$base.bak.${number++}"
            val free = beside.resolveSibling(if (name.toByteArray().size <= 255) name else ".ordo-edit-${UUID.randomUUID()}.bak.1")
            if (exists(free)) continue
            try {
                if (recipe.isLinuxPath && recipe.parent == free.parent) recipe.moveTo(free, StandardCopyOption.ATOMIC_MOVE)
                else recipe.moveTo(free)
                EditRecipeStore.invalidateLookup()
                if (free.isLinuxPath) LinuxCopyMove.syncDirectoryOf(free.toString())
                return
            } catch (_: FileAlreadyExistsException) {
                // Both .bak and the active name belong to the incoming picture.
            }
        }
    }

    fun publishRestored(part: Path, target: Path) = LinuxCopyMove.withNameLock {
        val image = isPicture(target.fileName.toString())
        locked(image || companionOf(target) != null) {
            withoutRecipes {
                if (exists(target)) throw FileAlreadyExistsException(target.toString())
                if (image) clearOrphans(target, part)
                part.moveTo(target, StandardCopyOption.ATOMIC_MOVE)
                if (endings.any { target.fileName.toString().endsWith(it) }) EditRecipeStore.invalidateLookup()
            }
        }
    }

    private fun clearAdjacentOrphans(target: Path) {
        for (ending in endings) recipeBeside(target, ending)?.let { setAside(it) }
    }

    private fun clearOrphans(target: Path, content: Path, remote: FileSnapshot? = null) {
        clearAdjacentOrphans(target)
        if (!target.isLinuxPath || appOrNull() == null || !store.hasPrivateFiles()) return
        val path = target.toFile().toPath()
        val files = if (content.isLinuxPath && exactName(content)) {
            if (Files.isSymbolicLink(content)) return
            store.privateFilesFor(path, content.toFile().toPath())
        } else {
            val state = remote?.state ?: return
            store.privateFilesFor(path, state.first ?: return, state.second?.toMillis() ?: return)
        }
        for (file in files.values) setAside(target.fileSystem.getPath(file.toString()))
    }

    private fun copyRecipe(source: Path, target: Path, validate: () -> Unit = {}, invalidate: Boolean = true,
                           state: FileSnapshot = FileSnapshot.read(source)) {
        target.parent.createDirectories()
        CopyPublication(target, requireWholeFile = true) {
            state.check(source)
            validate()
        }.run {
            if (source is LinuxPath && target is LinuxPath && source.toFile().canRead()) {
                LinuxCopyMove.copy(source.toByteString(), target.toByteString(),
                    arrayOf(LinkOption.NOFOLLOW_LINKS).toCopyOptions(), sync = true)
            } else source.copyTo(target, LinkOption.NOFOLLOW_LINKS)
        }
        if (invalidate) EditRecipeStore.invalidateLookup()
        sync(target)
        state.check(source)
    }

    private fun attach(picture: Path, ending: String, source: Path, content: Path = picture,
                       state: FileSnapshot = FileSnapshot.read(source), validate: () -> Unit = {}): Path {
        val target = destination(picture, ending, content)
        try {
            copyRecipe(source, target, validate, state = state)
            return target
        } catch (e: IOException) {
            if (e is InterruptedIOException || !picture.isLinuxPath || exists(target) ||
                e.userMessageRes() == R.string.file_job_reason_full) throw e
            val fallback = privateDestination(picture, content, ending)
            if (fallback == target) throw e
            copyRecipe(source, fallback, validate, state = state)
            return fallback
        }
    }

    private inline fun <T> locked(local: Boolean, action: () -> T): T =
        if (local) synchronized(EditRecipeStore.operationLock, action) else action()

    private fun sameDevice(source: Path, target: Path): Boolean {
        val from = attributes(source).fileKey()
        val to = target.parent.readAttributes(BasicFileAttributes::class.java).fileKey()
        return from !is LinuxFileKey || to !is LinuxFileKey || from.onSameDevice(to)
    }

    // A rename can repair the name without ever opening the picture through its decoded spelling.
    // Only the two exact byte siblings can follow it. Private recipes have no such byte key.
    private fun renameRawPicture(source: LinuxPath, target: LinuxPath, action: () -> Unit) = withCheckedNames {
        val sourceAttributes = attributes(source)
        if (!sourceAttributes.isRegularFile || exists(target)) return@withCheckedNames action()
        requireAvailable(target)
        val picture = FileSnapshot.from(source, sourceAttributes)
        val edits = endings.mapNotNull { ending ->
            val name = source.fileNameByteString!! + ending.toByteString()
            if (name.length > 255) return@mapNotNull null
            val file = source.resolveSibling(name)
            try {
                val edit = attributes(file)
                if (edit.isRegularFile) Triple(ending, file, FileSnapshot.from(file, edit)) else null
            } catch (_: NoSuchFileException) {
                null
            } catch (e: IOException) {
                // Leave an unreadable edit alone. Warn, but allow repairing the picture name.
                report(source, e)
                null
            }
        }
        clearOrphans(target, source, picture)
        picture.check(source)
        action()
        LinuxCopyMove.duringCleanup {
            for ((ending, file, state) in edits) {
                try {
                    picture.check(target)
                    if (exists(source)) throw FileInUseException(source.toString())
                    state.check(file)
                    val to = destination(target, ending)
                    if (to.parent != target.parent) to.parent.createDirectories()
                    file.moveTo(to, StandardCopyOption.ATOMIC_MOVE, LinkOption.NOFOLLOW_LINKS)
                    EditRecipeStore.invalidateLookup()
                } catch (e: IOException) {
                    report(target, e)
                }
            }
        }
    }

    fun transfer(source: Path, target: Path, move: Boolean, options: Array<out CopyOption>, action: () -> Unit) {
        if (raw.get() == true || source == target) return action()
        retained.get().remove(source)
        withoutRecipes {
            val atomic = StandardCopyOption.ATOMIC_MOVE in options
            if ((atomic && source.provider != target.provider) || !exactName(target)) {
                return@withoutRecipes action()
            }
            if (!exactName(source)) {
                if (move && atomic && source is LinuxPath && target is LinuxPath && source.parent == target.parent &&
                    StandardCopyOption.REPLACE_EXISTING !in options && isPicture(target)) {
                    return@withoutRecipes renameRawPicture(source, target, action)
                }
                return@withoutRecipes action()
            }
            val local = if (move && source.isLinuxPath && target.isLinuxPath) attributes(source) else null
            if (local?.isDirectory == true) return@withoutRecipes moveFolder(source, target, action)
            if (move) {
                val directSource = VolumeAccess.directPath(source)
                val directTarget = VolumeAccess.directPath(target)
                // Both on SD cards: the edits in Ordo's folder follow the direct path of a folder renamed by the system.
                if (directSource !== source && directTarget !== target && attributes(source).isDirectory) {
                    return@withoutRecipes moveFolder(source, target, action, directSource, directTarget)
                }
            }
            val image = isPicture(pictureName(source))
            val targetImage = isPicture(pictureName(target))
            if (!image && !targetImage) return@withoutRecipes action()

            val attributes = local ?: attributes(source)
            if (!attributes.isRegularFile) return@withoutRecipes action()

            // A second transfer must not clear the first one's guard when it finishes.
            val destination = target.takeIf { targetImage && it.isLinuxPath }?.toFile()?.toPath()
            withCheckedNames {
                requireAvailable(source)
                if (destination != null && !EditRecipeStore.replacing.add(destination)) {
                    throw FileInUseException(target.toString())
                }
            }
            try {
                fun transfer() = transferFile(source, target, move, options, atomic, image, targetImage, attributes, action)
                if (move && !source.isLinuxPath && source.provider == target.provider) serverRename(target, ::transfer)
                else transfer()
            } finally {
                if (destination != null) EditRecipeStore.replacing.remove(destination)
            }
        }
    }

    private fun requireAvailable(path: Path) {
        if (path.isLinuxPath && path.toFile().toPath() in EditRecipeStore.replacing) {
            throw FileInUseException(path.toString())
        }
    }

    // Two paths on the same provider can alias one folder. Serialize only competing
    // renames of the same leaf name, never a remote call under a local filesystem lock.
    private class Rename {
        val lock = ReentrantLock()
        var users = 0
    }

    private val renames = mutableMapOf<Path, Rename>()

    internal fun queuedForRename(target: Path, thread: Thread) = synchronized(renames) {
        renames[target.fileName]?.lock?.hasQueuedThread(thread) == true
    }

    private fun serverRename(target: Path, action: () -> Unit) {
        val name = target.fileName ?: return action()
        val rename = synchronized(renames) { renames.getOrPut(name) { Rename() }.also { ++it.users } }
        try {
            rename.lock.lockInterruptibly()
            try { action() } finally { rename.lock.unlock() }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException().apply { initCause(e) }
        } finally {
            synchronized(renames) { if (--rename.users == 0) renames.remove(name) }
        }
    }

    private fun transferFile(source: Path, target: Path, move: Boolean, options: Array<out CopyOption>,
                             atomic: Boolean, image: Boolean, targetImage: Boolean,
                             attributes: BasicFileAttributes, action: () -> Unit) {
        val replace = StandardCopyOption.REPLACE_EXISTING in options
        val local = source.isLinuxPath && target.isLinuxPath
        val initial = FileSnapshot.from(source, attributes)
        var failed = false
        fun editFailed(file: Path, error: IOException) {
            failed = true
            if (move && !local) retained.get().add(source)
            report(file, error)
        }
        fun readEdits() = try {
            if (move || replace) FreshFileAttributes.read { recipes(source, known = attributes) }
            else recipes(source, known = attributes)
        } catch (e: IOException) {
            editFailed(source, e)
            emptyMap()
        }
        val version = EditRecipeStore.version
        var edits = if (source.isLinuxPath) withCheckedNames { readEdits() } else readEdits()
        val previous = if (target.isLinuxPath || replace) FileSnapshot.existing(target) else null
        fun checkTarget() {
            if (!FileSnapshot.unchanged(target, previous)) {
                if (!replace && previous == null) throw FileAlreadyExistsException(target.toString())
                throw FileInUseException(target.toString())
            }
        }
        if (previous != null && local && Files.isSameFile(source, target)) {
            if (move && source.parent == target.parent && source.fileName.toString().equals(target.fileName.toString(), true)) {
                val privateEdits = edits.filterValues { it.parent != source.parent }
                fun changeCase() {
                    withCheckedNames {
                        initial.check(source)
                        if (recipes(source) != edits) throw FileInUseException(source.toString())
                        action()
                        val adjacent = edits.filterValues { it.parent == source.parent }
                        for ((ending, file) in adjacent) {
                            try {
                                file.moveTo(target.resolveSibling(target.fileName.toString() + ending), StandardCopyOption.ATOMIC_MOVE)
                            } catch (e: IOException) { report(target, e) }
                        }
                        if (adjacent.isNotEmpty()) finishRename(source, target, emptyList())
                    }
                }
                if (!rename(source, target, privateEdits, privateOnly = true, action = ::changeCase)) changeCase()
                return
            }
            return action()
        }
        if (previous != null && (!replace || previous.directory)) return action()
        val old = if (previous != null && targetImage) FreshFileAttributes.read { recipes(target, true) } else emptyMap()
        if (!local || old.isEmpty() && edits.isEmpty() && !failed) {
            if (move && old.isNotEmpty() && source.provider != target.provider) ForeignCopyMove.requireOtherFile(source, target)
            val states = edits.values.associateWith { file ->
                try { FileSnapshot.read(file) } catch (e: IOException) { editFailed(file, e); null }
            }
            val saved = if (old.isEmpty()) null else Replacement.prepare(target, old, null, emptyMap())
            try {
                if (target.isLinuxPath && targetImage) withCheckedNames {
                    checkTarget()
                    clearOrphans(target, source, initial)
                }
                if (local && atomic) withCheckedNames {
                    initial.check(source)
                    checkTarget()
                    action()
                } else if (target.isLinuxPath || replace || edits.isNotEmpty()) {
                    CopyPublication(target, requireWholeFile = saved != null || move) {
                        if (target.isLinuxPath || replace && saved == null) checkTarget()
                        if (local) initial.check(source)
                        if (target.isLinuxPath && targetImage) clearAdjacentOrphans(target)
                    }.run {
                        // Only the old picture was approved for replacement. Its name is now free.
                        if (saved != null && !target.isLinuxPath) {
                            val free = options.filterNot { it == StandardCopyOption.REPLACE_EXISTING }.toTypedArray()
                            if (move) source.moveTo(target, *free) else source.copyTo(target, *free)
                        } else action()
                    }
                } else action()
            } catch (e: Exception) {
                try { saved?.complete(null) } catch (recovery: IOException) { e.addSuppressed(recovery) }
                throw e
            }
            // The provider has finished the picture. Each edit now gets the ordinary
            // non-atomic transfer, including the provider's copy-and-delete fallback.
            try {
                val changed = source.isLinuxPath && image && version != EditRecipeStore.version
                if (changed) try {
                    edits = withCheckedNames {
                        if (move) movedRecipes(source, initial) else {
                            initial.check(source)
                            readEdits()
                        }
                    }
                } catch (e: IOException) { editFailed(source, e); return }
                job.get()?.handled?.addAll(edits.values)
                for ((ending, file) in edits) try {
                    if (!changed) (states[file] ?: continue).check(file)
                    val to = destination(target, ending)
                    if (to.isLinuxPath && to.parent != target.parent) to.parent.createDirectories()
                    if (move) file.moveTo(to, LinkOption.NOFOLLOW_LINKS)
                    else CopyPublication(to, requireWholeFile = true) {}.run {
                        file.copyTo(to, LinkOption.NOFOLLOW_LINKS)
                    }
                    EditRecipeStore.invalidateLookup()
                } catch (e: Exception) {
                    if (e !is IOException && e !is UnsupportedOperationException) throw e
                    editFailed(file, e as? IOException ?: IOException(e))
                }
            } finally {
                try { saved?.complete(true) } catch (e: IOException) { report(target, e) }
            }
            return
        }

        val attemptRename = move && sameDevice(source, target)
        if (atomic && !attemptRename) throw java8.nio.file.AtomicMoveNotSupportedException(
            source.toString(), target.toString(), null
        )
        val editStates = edits.values.associateWith { FileSnapshot.read(it) }
        var replacement = if (old.isNotEmpty() || previous != null && attemptRename && edits.isNotEmpty()) {
            Replacement.prepare(target, old, source.takeIf { attemptRename }, edits)
        } else null
        try {
            withCheckedNames {
                checkTarget()
                clearOrphans(target, source)
            }
            if (attemptRename && !failed) {
                try {
                    val prepared = replacement
                    withCheckedNames {
                        initial.check(source)
                        checkTarget()
                        if (version != EditRecipeStore.version) edits = readEdits()
                        if (prepared != null) {
                            if (failed || prepared.keys.keys != edits.values.toSet()) {
                                throw FileInUseException(source.toString())
                            }
                            for ((file, before) in prepared.keys) before.check(file)
                            source.moveTo(target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                        }
                    }
                    if (prepared != null) {
                        LinuxCopyMove.duringCleanup {
                            try {
                                LinuxCopyMove.syncDirectoryOf(target.toString())
                                initial.check(target)
                                prepared.complete(true)
                                withCheckedNames {
                                    if (exists(source)) throw FileInUseException(source.toString())
                                    for ((file, before) in prepared.keys) before.check(file)
                                    finishRename(source, target, edits.values)
                                }
                            } catch (e: IOException) { prepared.release(); report(target, e) }
                        }
                        return
                    }
                    if (rename(source, target, edits) {
                        initial.check(source)
                        checkTarget()
                        if (atomic) action() else source.moveTo(target, StandardCopyOption.ATOMIC_MOVE)
                    }) return
                    failed = true
                } catch (e: java8.nio.file.AtomicMoveNotSupportedException) {
                    if (atomic) throw e
                    replacement?.complete(false)
                    replacement = if (old.isNotEmpty()) Replacement.prepare(target, old, null, edits) else null
                }
            }
            if (atomic) throw FileInUseException(source.toString())
            CopyPublication(target, requireWholeFile = move || replacement != null) {
                initial.check(source)
                checkTarget()
                if (targetImage) clearAdjacentOrphans(target)
            }.run {
                if (move) source.copyTo(target, *options, StandardCopyOption.COPY_ATTRIBUTES, LinkOption.NOFOLLOW_LINKS)
                else action()
            }
        } catch (e: Exception) {
            try { replacement?.complete(null) } catch (recovery: IOException) { e.addSuppressed(recovery) }
            throw e
        }
        var synced = false
        try {
            val published = FileSnapshot.read(target)
            if (move || replacement != null) {
                sync(target)
                published.check(target)
            }
            synced = true
            initial.check(source)
            val keys = if (version != EditRecipeStore.version) withCheckedNames {
                requireAvailable(source)
                edits = readEdits()
                edits.values.associateWith { FileSnapshot.read(it) }
            } else {
                for ((file, before) in editStates) before.check(file)
                editStates
            }
            if (failed) {
                if (move) retained.get().add(source)
                return
            }
            job.get()?.handled?.addAll(edits.values)
            val attached = edits.map { (ending, recipe) ->
                val to = attach(target, ending, recipe, state = keys.getValue(recipe)) { published.check(target) }
                to to FileSnapshot.read(to)
            }
            withCheckedNames {
                published.check(target)
                for ((file, before) in attached) before.check(file)
                requireAvailable(source)
                if (recipes(source) != edits) throw FileInUseException(source.toString())
                for ((file, before) in keys) before.check(file)
                initial.check(source)
                if (move) {
                    source.delete()
                    for (file in edits.values) file.delete()
                    EditRecipeStore.invalidateLookup()
                }
            }
        } catch (e: IOException) {
            if (move) retained.get().add(source)
            report(source, e)
        } finally {
            if (!synced) replacement?.release()
            else try { replacement?.complete(true) } catch (e: IOException) { report(target, e) }
        }
    }

    private fun movedRecipes(source: Path, published: FileSnapshot): Map<String, Path> {
        if (exists(source)) throw FileInUseException(source.toString())
        // The picture has already moved. Its old name can still have adjacent recipes.
        val found = endings.mapNotNull { ending ->
            recipeBeside(source, ending)?.let { ending to it }
        }.toMap(mutableMapOf())
        val state = published.state
        if (state?.first != null && state.second != null) {
            for ((ending, file) in store.privateFilesFor(source.toFile().toPath(), state.first!!, state.second!!.toMillis())) {
                found.putIfAbsent(EditRecipeStore.SUFFIX + ending, Paths.get(file.toString()))
            }
        }
        return found
    }

    private fun finishRename(source: Path, target: Path, old: Collection<Path>) {
        try {
            LinuxCopyMove.syncDirectoryOf(target.toString())
            if (source.parent != target.parent) LinuxCopyMove.syncDirectoryOf(source.toString())
            job.get()?.handled?.addAll(old)
            EditRecipeStore.invalidateLookup()
            for (file in old) file.delete()
        } catch (e: IOException) { report(target, e) }
    }

    private fun rename(source: Path, target: Path, edits: Map<String, Path>,
                       privateOnly: Boolean = false, action: () -> Unit): Boolean {
        val before = edits.values.associateWith { FileSnapshot.read(it) }
        fun checkEdits() {
            if (!privateOnly && recipes(source) != edits) throw FileInUseException(source.toString())
            for ((file, snapshot) in before) snapshot.check(file)
        }
        if (edits.isEmpty()) {
            withCheckedNames { checkEdits(); action() }
            return true
        }
        LinuxCopyMove.syncDirectoryOf("${source.parent}/")
        val staged = mutableListOf<Pair<Path, FileSnapshot>>()
        var ready = false
        try {
            for ((ending, file) in edits) {
                val to = if (privateOnly) privateDestination(target, source, ending).also { copyRecipe(file, it) }
                    else attach(target, ending, file, source)
                staged.add(to to FileSnapshot.read(to))
            }
            ready = true
            withCheckedNames {
                checkEdits()
                for ((path, snapshot) in staged) snapshot.check(path)
                action()
                finishRename(source, target, edits.values)
            }
        } catch (e: IOException) {
            if (!exists(source)) throw e
            for ((path, snapshot) in staged) {
                if (snapshot.key == null || !snapshot.matches(path, FileSnapshot.existing(path))) throw FileInUseException(path.toString())
                path.delete()
            }
            if (ready || e is InterruptedIOException) throw e
            if (e.userMessageRes() != R.string.file_job_reason_full) {
                report(source, e)
                return false
            }
            withCheckedNames {
                checkEdits()
                action()
                for ((ending, file) in edits) {
                    try {
                        val to = if (privateOnly) privateDestination(target, target, ending) else destination(target, ending)
                        file.moveTo(to, StandardCopyOption.ATOMIC_MOVE)
                    } catch (failure: IOException) { report(target, failure) }
                }
                finishRename(source, target, emptyList())
            }
        }
        return true
    }

    /** The files are read through [source] and [target]; the edits in Ordo's folder are found by the direct paths. */
    private fun moveFolder(source: Path, target: Path, action: () -> Unit,
                           directSource: Path = source, directTarget: Path = target) {
        fun checkFolders() {
            requireFolderAvailable(directSource.toFile())
            requireFolderAvailable(directTarget.toFile())
        }
        if (appOrNull() == null) return withCheckedNames { checkFolders(); action() }
        val recipes = store
        val version = EditRecipeStore.version
        val copies = linkedMapOf<Path, Path>()
        val orphans = mutableListOf<Path>()
        fun collect() {
            copies.clear()
            orphans.clear()
            if (exists(target) || !sameDevice(source, target)) return
            // Include the future name: a stranded edit there must be set aside before the rename.
            if (!recipes.mayHavePrivateFiles(directSource.toFile().toPath(), directTarget.toFile().toPath())) return
            Files.walkFileTree(source, object : java8.nio.file.SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attributes: BasicFileAttributes): java8.nio.file.FileVisitResult {
                    if (attributes.isRegularFile && isPicture(file)) {
                        val relative = source.relativize(file)
                        val future = directTarget.resolveForeign(relative).toFile().toPath()
                        val original = directSource.resolveForeign(relative).toFile().toPath()
                        try {
                            recipes.privateFilesFor(future, original).values.mapTo(orphans) { Paths.get(it.toString()) }
                            for ((ending, recipe) in recipes.privateFilesFor(original, original)) {
                                copies[Paths.get(recipe.toString())] =
                                    Paths.get(recipes.privateSidecarFor(future, original).toString() + ending)
                            }
                        } catch (_: java.nio.file.NoSuchFileException) {
                            // A child disappeared during the walk.
                        } catch (_: java.nio.file.AccessDeniedException) {
                            // Ordo cannot name an edit for a place it cannot look into: this one stays where it is.
                        }
                    }
                    return java8.nio.file.FileVisitResult.CONTINUE
                }
                override fun visitFileFailed(file: Path, exc: IOException): java8.nio.file.FileVisitResult {
                    if (exc is InterruptedIOException) throw exc
                    return java8.nio.file.FileVisitResult.CONTINUE
                }
            })
        }
        if (recipes.hasPrivateFiles()) collect()
        val before = withCheckedNames {
            checkFolders()
            if (!recipes.hasPrivateFiles()) return action()
            if (version != EditRecipeStore.version) collect()
            for (file in orphans) setAside(file)
            if (copies.isEmpty()) return action()
            EditRecipeStore.version
        }
        val staged = linkedMapOf<Path, Pair<Path, FileSnapshot>>()
        val originals = copies.keys.associateWith { FileSnapshot.read(it) }
        try {
            for ((from, to) in copies) {
                try {
                    copyRecipe(from, to, invalidate = false)
                    staged[from] = to to FileSnapshot.read(to)
                } catch (e: IOException) {
                    if (e.userMessageRes() != R.string.file_job_reason_full) throw e
                    report(from, e)
                }
            }
            withCheckedNames {
                checkFolders()
                if (before != EditRecipeStore.version) {
                    val planned = copies.toMap()
                    collect()
                    if (copies != planned) throw FileInUseException(source.toString())
                }
                for ((file, snapshot) in originals) snapshot.check(file)
                for ((to, snapshot) in staged.values) snapshot.check(to)
                action()
                if (staged.isNotEmpty()) finishRename(directSource, directTarget, staged.keys)
            }
        } catch (e: IOException) {
            if (exists(source)) for ((to, snapshot) in staged.values) {
                if (FileSnapshot.existing(to) == snapshot) to.delete()
            }
            throw e
        } finally {
            EditRecipeStore.invalidateLookup()
        }
    }

    fun delete(path: Path, action: () -> Unit) {
        if (raw.get() == true) return action()
        LinuxCopyMove.withLocalNameLock(path) {
            if (path.isLinuxPath) requireFolderAvailable(path)
            if (!exactName(path) || !isPicture(pictureName(path))) return action()
            locked(path.isLinuxPath) {
                requireAvailable(path)
                val edits = try {
                    FreshFileAttributes.read { recipes(path, true) } +
                        volumeRecipes(path).mapKeys { "${it.key}.shadowed" }
                } catch (e: IOException) {
                    if (e is FileInUseException) throw e
                    report(path, e)
                    emptyMap()
                }
                action()
                if (edits.isNotEmpty()) EditRecipeStore.invalidateLookup()
                job.get()?.handled?.addAll(edits.values)
                for (recipe in edits.values) {
                    try { Files.delete(recipe) } catch (e: IOException) { report(path, e) }
                }
            }
        }
    }

    private class Replacement(
        val target: Path, val backup: Path, val pairs: List<Pair<Path, Path>>, val record: JSONObject,
        var journalRecord: String = JOURNAL_PREFIX + record.toString()
    ) {
        var keys: Map<Path, FileSnapshot> = emptyMap()

        fun release() { replaceJournal?.release(journalRecord) }

        private fun keepAside(saved: Path) {
            try {
                setAside(saved, target.resolveSibling(target.fileName.toString() + EditRecipeStore.SUFFIX))
            } catch (e: IOException) {
                if (e is InterruptedIOException || !exists(saved)) throw e
                // The volume may be absent or read-only. Keep the bytes outside the pending folder.
                setAside(saved, backup.resolveSibling(saved.fileName))
            }
        }

        /** Move the picture last so its presence under the backup name means recovery is still pending. */
        private fun restoreDocument() {
            val originalName = target.fileName.toString()
            val edits = pairs.filter { (_, saved) -> exists(saved) }.map { (original, saved) ->
                original.fileName.toString().removePrefix(originalName) to saved
            }
            val name = record.optString("restore", originalName)
            val free = Trash.restoreTarget("/$name", 2) { candidate ->
                val leaf = candidate.drop(1)
                // At a new name even an unrelated backup recipe must not be attached to this picture.
                val suffixes = if (leaf == name) edits.map { it.first } else endings
                exists(target.resolveSibling(leaf)) || suffixes.any { exists(target.resolveSibling(leaf + it)) }
            }.drop(1)
            if (free != name) {
                // A restart between two renames must use the same number even though an edit now has that name.
                val updated = JOURNAL_PREFIX + record.put("restore", free).toString()
                checkNotNull(replaceJournal).updateRequired(journalRecord, updated)
                journalRecord = updated
            }
            for ((ending, saved) in edits) {
                saved.provider.move(saved, target.resolveSibling(free + ending))
            }
            backup.provider.move(backup, target.resolveSibling(free))
        }

        fun complete(success: Boolean?) = LinuxCopyMove.duringCleanup {
            try {
                if (!target.isLinuxPath && !exists(target.parent)) throw NoSuchFileException(target.parent.toString())
                if (exists(backup)) {
                    if (target.isLinuxPath) {
                        val picture = FileSnapshot.existing(target)
                        val current = if (success == null && picture != null) pictureHash(target) else null
                        picture?.check(target)
                        val publish = success ?: (current != record.getString("old") ||
                            record.has("same") && !exists(record.getString("same").toJournalPath()))
                        val expected = if (publish) record.optString("incoming") else record.getString("old")
                        for ((index, pair) in pairs.withIndex()) {
                            val (original, saved) = pair
                            if (!exists(saved)) continue
                            if (success == null && current != expected) {
                                keepAside(saved)
                                continue
                            }
                            if ((index >= record.getInt("count")) == publish) {
                                val ending = if (saved.fileName.toString().endsWith(".bak")) endings.last() else endings.first()
                                val existing = when {
                                    exists(original) -> original
                                    publish && success == null && !Files.isSymbolicLink(target) ->
                                        privateDestination(target, target, ending).takeIf(::exists)
                                    else -> null
                                }
                                if (existing == null) {
                                    val validate: () -> Unit = {
                                        if (picture == null) throw FileInUseException(target.toString())
                                        picture.check(target)
                                    }
                                    if (publish) attach(target, ending, saved, validate = validate)
                                    else copyRecipe(saved, original, validate)
                                } else if (success != false) {
                                    if (pictureHash(existing) != pictureHash(saved)) {
                                        keepAside(saved)
                                        if (success == true) report(target, FileInUseException(existing.toString()))
                                        continue
                                    }
                                    sync(existing)
                                }
                            }
                            saved.delete()
                        }
                        Files.newDirectoryStream(backup).use { entries ->
                            for (file in entries) if (ForeignCopyMove.isPartFileName(file.fileName.toString())) file.delete()
                        }
                        backup.delete()
                        EditRecipeStore.invalidateLookup()
                    } else if (target is DocumentResolver.Path && success != true) {
                        if (success == null && exists(target)) {
                            replaceJournal?.removeShortDocument(journalRecord, target.toJournalString())
                        }
                        restoreDocument()
                    } else if (!exists(target) || success == null &&
                        replaceJournal?.removeShortDocument(journalRecord, target.toJournalString()) == true) {
                        for ((original, saved) in pairs) if (exists(saved)) {
                            if (!exists(original)) saved.provider.move(saved, original)
                            else throw FileInUseException(original.toString())
                        }
                        backup.provider.move(backup, target)
                    } else if (success == true) {
                        for ((_, saved) in pairs) if (exists(saved)) Files.delete(saved)
                        Files.delete(backup)
                    }
                }
                replaceJournal?.forget(journalRecord)
            } finally { release() }
        }

        companion object {
            private fun pictureHash(path: Path): String? {
                val attributes = path.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                if (attributes.isRegularFile) return store.contentHash(path.toFile().toPath())
                if (!attributes.isSymbolicLink) return null
                val link = path.readSymbolicLinkByteString().toBytes()
                return "link-" + java.security.MessageDigest.getInstance("SHA-256").digest(link)
                    .joinToString("") { "%02x".format(it) }
            }

            fun prepare(target: Path, old: Map<String, Path>, source: Path?, incoming: Map<String, Path>): Replacement {
                val local = target.isLinuxPath
                val previous = FileSnapshot.read(target)
                val backup = if (local) Paths.get(store.replacementFolder(target.toFile().toPath()).toString())
                    else ForeignCopyMove.uniqueBackupFile(target)
                if (exists(backup)) throw FileInUseException(target.toString())
                val record = JSONObject().put("target", target.toJournalString()).put("backup", backup.toJournalString())
                    .put("count", old.size)
                val pairs = mutableListOf<Pair<Path, Path>>()
                val hash = if (local) pictureHash(target) ?: throw FileInUseException(target.toString()) else ""
                record.put("old", hash)
                for ((ending, original) in old) {
                    pairs.add(original to if (local) backup.resolve(hash + ending)
                        else backup.resolveSibling(backup.fileName.toString() + ending))
                }
                if (source != null && incoming.isNotEmpty()) {
                    val next = pictureHash(source) ?: throw FileInUseException(source.toString())
                    record.put("incoming", next)
                    if (hash == next) record.put("same", source.toJournalString())
                    for (ending in incoming.keys) pairs.add(destination(target, ending, source) to
                        backup.resolve(if (hash == next) "new-$next$ending" else next + ending))
                }
                record.put("recipes", JSONArray(pairs.map { (from, to) ->
                    JSONArray(listOf(from.toJournalString(), to.toJournalString()))
                }))
                val unit = Replacement(target, backup, pairs, record)
                try {
                    val journal = replaceJournal ?: throw IOException("No replacement journal")
                    journal.recordRequired(unit.journalRecord)
                    if (local) {
                        if (source != null) unit.keys = incoming.values.associateWith { FileSnapshot.read(it) }
                        val originals = old.values.associateWith { FileSnapshot.read(it) }
                        for ((index, pair) in unit.pairs.withIndex()) {
                            val from = if (index < old.size) pair.first else incoming.values.elementAt(index - old.size)
                            copyRecipe(from, pair.second)
                            if (Thread.interrupted()) throw InterruptedIOException()
                        }
                        LinuxCopyMove.syncDirectoryOf(backup.toString())
                        LinuxCopyMove.syncDirectoryOf(backup.parent.toString())
                        withCheckedNames {
                            previous.check(target)
                            for ((file, snapshot) in originals) snapshot.check(file)
                            for (original in old.values) {
                                original.delete()
                                LinuxCopyMove.syncDirectoryOf(original.toString())
                            }
                        }
                    } else {
                        previous.check(target)
                        target.moveTo(backup)
                        for ((original, saved) in unit.pairs) original.moveTo(saved)
                    }
                } catch (e: IOException) {
                    try { unit.complete(false) } catch (recovery: IOException) { e.addSuppressed(recovery) }
                    if (e is InterruptedIOException) throw e
                    throw IOException(application.getString(R.string.image_unit_replace_failed), e)
                }
                return unit
            }

            fun recover(text: String) {
                val record = JSONObject(text.removePrefix(JOURNAL_PREFIX))
                val array = record.getJSONArray("recipes")
                val pairs = List(array.length()) { index ->
                    array.getJSONArray(index).let { it.getString(0).toJournalPath() to it.getString(1).toJournalPath() }
                }
                val unit = Replacement(record.getString("target").toJournalPath(),
                    record.getString("backup").toJournalPath(), pairs, record, text)
                if (!unit.target.isLinuxPath) return unit.complete(null)
                val path = unit.target.toFile().toPath()
                withCheckedNames {
                    if (!EditRecipeStore.replacing.add(path)) throw FileInUseException(path.toString())
                }
                try {
                    unit.complete(null)
                } finally {
                    EditRecipeStore.replacing.remove(path)
                }
            }
        }
    }

    fun recoverReplacements() = withoutRecipes {
        replaceJournal?.recoverRecords(JOURNAL_PREFIX, Replacement::recover)
    }
}

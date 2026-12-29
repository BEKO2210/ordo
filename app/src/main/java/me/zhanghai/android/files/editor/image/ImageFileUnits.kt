/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.os.Looper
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
import me.zhanghai.android.files.provider.common.ByteStringListPath
import me.zhanghai.android.files.provider.common.CopyPublication
import me.zhanghai.android.files.provider.common.FileSnapshot
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.FreshFileAttributes
import me.zhanghai.android.files.provider.common.InPlaceWriteJournal
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.createDirectories
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.provider.common.fingerprint
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.provider
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.provider.common.readSymbolicLinkByteString
import me.zhanghai.android.files.provider.common.replaceJournal
import me.zhanghai.android.files.provider.common.resolveForeign
import me.zhanghai.android.files.provider.document.resolver.DocumentResolver
import me.zhanghai.android.files.provider.ftp.FtpPath
import me.zhanghai.android.files.provider.sftp.SftpPath
import me.zhanghai.android.files.provider.smb.SmbPath
import me.zhanghai.android.files.provider.webdav.WebDavPath
import me.zhanghai.android.files.provider.linux.LinuxPath
import me.zhanghai.android.files.provider.common.sync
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
    private val raw = ThreadLocal<Boolean>()
    private val reporter = ThreadLocal<((Path, IOException) -> Unit)?>()
    private val retained = object : ThreadLocal<MutableSet<Path>>() {
        override fun initialValue() = mutableSetOf<Path>()
    }
    private val handled = object : ThreadLocal<MutableSet<Path>>() {
        override fun initialValue() = mutableSetOf<Path>()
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
        if (!isPicture(picture.name)) return false
        return try {
            if (endings.any { (picture.name + it).toByteArray().size <= 255 && File(picture.path + it).exists() }) true
            else appOrNull()?.let { store.filesFor(picture.toPath()).isNotEmpty() } == true
        } catch (_: IOException) {
            true
        }
    }

    fun <T> reporting(report: (Path, IOException) -> Unit, action: () -> T): T {
        val previous = reporter.get()
        reporter.set(report)
        retained.get().clear()
        handled.get().clear()
        try {
            return DocumentResolver.withListings { EditRecipeStore.cachingFiles(action) }
        } finally {
            reporter.set(previous)
            retained.remove()
            handled.remove()
        }
    }

    fun wasRetained(path: Path): Boolean = path in retained.get()
    fun wasHandled(path: Path): Boolean = path in handled.get()

    fun transferLocal(source: File, target: File, move: Boolean, action: () -> Unit) {
        if (!isPicture(pictureName(source)) && !isPicture(pictureName(target)) &&
            !(move && source.isDirectory)) return action()
        transfer(Paths.get(source.path), Paths.get(target.path), move, arrayOf(LinkOption.NOFOLLOW_LINKS), action)
    }

    // Only the active names matter. A textual prefix would also block a sibling such as Album2.
    fun requireFolderAvailable(file: File) {
        val folder = file.toPath().normalize()
        if (EditRecipeStore.replacing.any { it.normalize().startsWith(folder) } ||
            InPlaceWriteJournal.hasWriterUnder(folder)) {
            throw FileInUseException(file.path)
        }
    }

    fun checkFolder(path: Path) {
        if (path.isLinuxPath) LinuxCopyMove.withNameLock { requireFolderAvailable(path.toFile()) }
    }

    fun deleteLocal(file: File): Boolean {
        requireFolderAvailable(file)
        if (!isPicture(pictureName(file)) ||
            !java.nio.file.Files.isRegularFile(file.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) return file.delete()
        return synchronized(EditRecipeStore.operationLock) {
            if (file.toPath() in EditRecipeStore.replacing) throw FileInUseException(file.path)
            val edits = appOrNull()?.let { store.filesFor(file.toPath(), true).values.map { it.toFile() } }
                ?: endings.map { File(file.path + it) }.filter { it.isFile }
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
        val report = reporter.get()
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

    // A replacement character from decoding a raw name could address a different file.
    private fun hasRawName(path: Path): Boolean = path is ByteStringListPath<*> &&
        '\uFFFD' in path.toString() && path.toByteString() != path.toString().toByteString()

    fun isPicture(path: Path): Boolean = !hasRawName(path) && isPicture(path.fileName?.toString().orEmpty())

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

    /** Null when there is none. Some servers count characters and can have a recipe whose name is over 255 bytes, others
     * refuse to look for such a name: then there is none, and the picture itself is no worse for it. */
    private fun recipeBeside(picture: Path, ending: String): Path? {
        val name = picture.fileName.toString() + ending
        val recipe = picture.resolveSibling(name)
        val longName = name.toByteArray().size > 255
        if (longName && picture.isLinuxPath) return null
        val attributes = try {
            recipe.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        } catch (_: NoSuchFileException) {
            return null
        } catch (e: IOException) {
            if (!longName || e is InterruptedIOException) throw e
            return null
        }
        if (!attributes.isRegularFile) throw IOException("Not a regular recipe: $recipe")
        return recipe
    }

    fun recipes(path: Path, includeShadowed: Boolean = false): Map<String, Path> {
        if (hasRawName(path) || !isPicture(pictureName(path)) || path.parent == null) return emptyMap()
        if (path.isLinuxPath && appOrNull() != null) {
            val found = store.filesFor(path.toFile().toPath(), includeShadowed).mapKeys { EditRecipeStore.SUFFIX + it.key }
                .mapValues { path.fileSystem.getPath(it.value.toString()) }
            if (found.isEmpty()) return found
            val attributes = path.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            return when {
                attributes.isSymbolicLink -> found.filterValues { it.parent == path.parent }
                attributes.isRegularFile -> found
                else -> emptyMap()
            }
        }
        val siblings = if (!includeShadowed && path is DocumentResolver.Path) DocumentResolver.listedSiblings(path) else null
        val found = endings.mapNotNull { ending ->
            if (siblings != null && path.fileName.toString() + ending !in siblings) return@mapNotNull null
            recipeBeside(path, ending)?.let { ending to it }
        }.toMap()
        return if (found.isEmpty() || canHaveRecipe(path)) found else emptyMap()
    }

    private fun canHaveRecipe(path: Path): Boolean = try {
        val attributes = path.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        attributes.isRegularFile || attributes.isSymbolicLink
    } catch (_: NoSuchFileException) {
        false
    }

    fun companionOf(path: Path): Path? {
        val name = path.fileName?.toString() ?: return null
        return companionName(name)?.takeUnless { hasRawName(path) }?.let { path.resolveSibling(it) }
    }

    private fun companionName(name: String): String? {
        val ending = endings.firstOrNull { name.endsWith(it) } ?: return null
        val picture = name.removeSuffix(ending)
        return picture.takeIf(::isPicture)
    }

    fun withoutCompanionFiles(files: List<File>): List<File> {
        val selected = files.toHashSet()
        return files.distinct().filterNot { file ->
            companionName(file.name)?.let { File(file.parentFile, it) }?.let {
                it in selected && !java.nio.file.Files.isDirectory(it.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)
            } == true
        }
    }

    // Analysis must also exclude orphaned edits, without probing for a picture.
    private val setAsideName = Regex(
        """(?:\.ordo-edit\.json|^\.ordo-edit-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})\.bak\.[1-9][0-9]*$""",
        RegexOption.IGNORE_CASE
    )

    fun isEditName(name: String) = endings.any { name.endsWith(it, ignoreCase = true) } ||
        setAsideName.containsMatchIn(name)

    fun isCompanionFile(file: File): Boolean = companionName(file.name)?.let { File(file.parentFile, it).isFile } == true

    fun withoutCompanions(paths: List<Path>, target: Path? = null): List<Path> {
        if (target != null && hasRawName(target)) return paths
        val selected = paths.toCollection(linkedSetOf())
        val pairs = selected.mapNotNull { path -> companionOf(path)?.takeIf { it in selected }?.let { path to it } }
        if (pairs.isEmpty()) return selected.toList()
        // Jobs are constructed on the UI thread. Resolve selected pairs only when the worker consumes the list.
        return object : AbstractList<Path>() {
            private val filtered by lazy {
                for ((recipe, picture) in pairs) {
                    // The batch rename preview runs on the UI thread and only has names here.
                    val network = picture is SftpPath || picture is FtpPath || picture is WebDavPath || picture is SmbPath
                    if (network && Looper.myLooper() == Looper.getMainLooper() ||
                        !Files.isDirectory(picture, LinkOption.NOFOLLOW_LINKS)) selected.remove(recipe)
                }
                selected.toList()
            }
            override val size get() = filtered.size
            override fun get(index: Int) = filtered[index]
        }
    }

    fun accompaniesPicture(path: Path, target: Path? = null): Boolean =
        companionOf(path)?.let { (target == null || !hasRawName(target)) && canHaveRecipe(it) } == true

    private fun sync(path: Path) {
        if (path.isLinuxPath) {
            if (path is LinuxPath) LinuxCopyMove.syncFile(path.toByteString()) else path.toFile().sync()
            LinuxCopyMove.syncDirectoryOf(path.toString())
            if (path.parent?.fileName?.toString() == "image-edit-recipes") {
                LinuxCopyMove.syncDirectoryOf(path.parent.toString())
            }
        }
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
        val files = if (content.isLinuxPath) {
            if (Files.isSymbolicLink(content)) return
            store.privateFilesFor(path, content.toFile().toPath())
        } else {
            val state = remote?.state ?: return
            store.privateFilesFor(path, state.first ?: return, state.second?.toMillis() ?: return)
        }
        for (file in files.values) setAside(target.fileSystem.getPath(file.toString()))
    }

    private fun key(file: Path) = file.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS).fileKey()

    private fun copyRecipe(source: Path, target: Path, validate: () -> Unit = {}, invalidate: Boolean = true,
                           state: FileSnapshot = FileSnapshot.read(source)) {
        target.parent.createDirectories()
        val providerSource = target.isLinuxPath && !source.isLinuxPath
        CopyPublication(target, beforeLock = { if (providerSource) state.check(source) }, requireWholeFile = true) {
            if (!providerSource) state.check(source)
            validate()
        }.run {
            if (source is LinuxPath && target is LinuxPath) {
                LinuxCopyMove.copy(source.toByteString(), target.toByteString(), arrayOf(LinkOption.NOFOLLOW_LINKS).toCopyOptions(), sync = true)
            } else if (source.provider == target.provider) source.copyTo(target, LinkOption.NOFOLLOW_LINKS)
            else ForeignCopyMove.copy(source, target, LinkOption.NOFOLLOW_LINKS, sync = true)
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
        if (!source.isLinuxPath || !target.isLinuxPath) return false
        val from = key(source)
        val to = target.parent.readAttributes(BasicFileAttributes::class.java).fileKey()
        return from !is LinuxFileKey || to !is LinuxFileKey || from.onSameDevice(to)
    }

    fun transfer(source: Path, target: Path, move: Boolean, options: Array<out CopyOption>, action: () -> Unit) {
        if (raw.get() == true || source == target) return action()
        retained.get().remove(source)
        withoutRecipes {
            val atomic = StandardCopyOption.ATOMIC_MOVE in options
            if ((atomic && source.provider != target.provider) || hasRawName(source) || hasRawName(target)) {
                return@withoutRecipes action()
            }
            if (move && source.isLinuxPath && target.isLinuxPath && Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
                return@withoutRecipes moveFolder(source, target, action)
            }
            val image = isPicture(pictureName(source))
            val targetImage = isPicture(pictureName(target))
            if (!image && !targetImage) return@withoutRecipes action()

            // A second transfer must not clear the first one's guard when it finishes.
            val destination = target.takeIf { targetImage && it.isLinuxPath }?.toFile()?.toPath()
            withCheckedNames {
                requireAvailable(source)
                if (destination != null && !EditRecipeStore.replacing.add(destination)) {
                    throw FileInUseException(target.toString())
                }
            }
            try {
                transferFile(source, target, move, options, atomic, image, targetImage, action)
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
            try {
                rename.lock.lockInterruptibly()
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException().apply { initCause(e) }
            }
            try {
                action()
            } finally {
                rename.lock.unlock()
            }
        } finally {
            synchronized(renames) { if (--rename.users == 0) renames.remove(name) }
        }
    }

    private fun transferFile(source: Path, target: Path, move: Boolean, options: Array<out CopyOption>,
                             atomic: Boolean, image: Boolean, targetImage: Boolean, action: () -> Unit) {
        val replace = StandardCopyOption.REPLACE_EXISTING in options
        val local = source.isLinuxPath
        val serverMove = move && !local && source.provider == target.provider
        var failed = false
        fun readEdits() = try {
            when {
                !image -> emptyMap()
                move || replace -> FreshFileAttributes.read { recipes(source) }
                else -> recipes(source)
            }
        } catch (e: IOException) {
            report(source, e)
            failed = true
            emptyMap()
        }
        val version = EditRecipeStore.version
        var edits = if (local && image) withCheckedNames { readEdits() } else readEdits()
        val previous = if (target.isLinuxPath || replace || edits.isNotEmpty()) FileSnapshot.existing(target) else null
        val occupied = previous != null
        val original = if (local || edits.isNotEmpty()) FileSnapshot.read(source) else null
        if (original?.directory == true) return action()
        fun checkTarget() {
            if (!FileSnapshot.unchanged(target, previous)) {
                if (!replace && previous == null) throw FileAlreadyExistsException(target.toString())
                throw FileInUseException(target.toString())
            }
        }
        if (occupied && local && target.isLinuxPath && Files.isSameFile(source, target)) {
            if (move && source.parent == target.parent && source.fileName.toString().equals(target.fileName.toString(), true)) {
                val privateEdits = edits.filterValues { it.parent != source.parent }
                fun changeCase() {
                    withCheckedNames {
                        original?.check(source)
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
        if (occupied && (!replace || Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS))) return action()
        val old = if (occupied && targetImage) FreshFileAttributes.read { recipes(target, true) } else emptyMap()
        if (old.isEmpty() && edits.isEmpty() && !failed) {
            val remote = if (!local && target.isLinuxPath && targetImage && appOrNull() != null &&
                store.hasPrivateFiles()) FileSnapshot.read(source) else null
            fun prepareTarget() {
                if (target.isLinuxPath && targetImage) {
                    checkTarget()
                    clearOrphans(target, source, remote)
                }
            }
            if (serverMove && atomic) {
                serverRename(target, action)
            } else if (move && atomic) {
                withCheckedNames {
                    original?.check(source)
                    prepareTarget()
                    action()
                }
            } else {
                if (target.isLinuxPath) withCheckedNames { prepareTarget() }
                if (!serverMove && (target.isLinuxPath || replace)) {
                    CopyPublication(target) {
                        checkTarget()
                        if (local) original?.check(source)
                        if (target.isLinuxPath && targetImage) clearAdjacentOrphans(target)
                    }.run(action)
                } else action()
            }
            if (local && image && withCheckedNames { version != EditRecipeStore.version }) {
                try {
                    val published = FileSnapshot.read(target)
                    val latest = withCheckedNames {
                        if (move) movedRecipes(source, published) else {
                            original?.check(source)
                            readEdits()
                        }
                    }
                    for ((ending, recipe) in latest) {
                        val before = FileSnapshot.read(recipe)
                        attach(target, ending, recipe, state = before) {
                            if (move) published.check(target) else checkCopy(published, target, source)
                        }
                        if (move) {
                            if (!target.isLinuxPath) published.check(target)
                            withCheckedNames {
                                if (target.isLinuxPath) published.check(target)
                                if (exists(source) || before.key == null) throw FileInUseException(recipe.toString())
                                before.check(recipe)
                                recipe.delete()
                                EditRecipeStore.invalidateLookup()
                            }
                        }
                    }
                } catch (e: IOException) { report(target, e) }
            }
            return
        }
        if (original == null && Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) return action()
        if (move && occupied && source.provider != target.provider) ForeignCopyMove.requireOtherFile(source, target)
        val attemptRename = move && sameDevice(source, target)
        // These file systems compare by authority. SMB also limits renames to one share.
        val acrossServers = serverMove && when (source) {
            is SftpPath, is FtpPath, is WebDavPath -> source.fileSystem != target.fileSystem
            is SmbPath -> target is SmbPath &&
                (source.authority != target.authority || source.sharePath?.name != target.sharePath?.name)
            else -> false
        }
        if (atomic && !attemptRename && (!serverMove || acrossServers)) throw java8.nio.file.AtomicMoveNotSupportedException(
            source.toString(), target.toString(), null
        )
        val initial = original ?: FileSnapshot.read(source)
        val editStates = edits.values.associateWith { FileSnapshot.read(it) }
        if (serverMove && failed) throw FileInUseException(source.toString())
        var replacement = if (old.isNotEmpty() || occupied && (attemptRename || serverMove) && edits.isNotEmpty()) {
            Replacement.prepare(target, old, source.takeIf { attemptRename }, edits)
        } else null
        try {
            if (target.isLinuxPath) withCheckedNames {
                checkTarget()
                clearOrphans(target, source, initial)
            } else if (replacement == null) clearOrphans(target, source)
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
            if (atomic && !serverMove) throw FileInUseException(source.toString())
            // The prepared name must still be free. Replacement consent belonged to the saved picture.
            val freeOptions = options.filterNot { it == StandardCopyOption.REPLACE_EXISTING }.toTypedArray()
            if (serverMove) {
                serverRename(target) {
                    moveServerPicture(source, target, initial, edits, editStates, atomic, acrossServers) {
                        if (replace) source.moveTo(target, *freeOptions) else action()
                    }
                }
            } else CopyPublication(target, requireWholeFile = move || replacement != null) {
                if (local) initial.check(source)
                if (target.isLinuxPath || replacement == null) checkTarget()
                else if (exists(target)) throw FileAlreadyExistsException(target.toString())
                if (target.isLinuxPath && targetImage) clearAdjacentOrphans(target)
            }.run {
                if (!move && replacement != null && !target.isLinuxPath) {
                    source.copyTo(target, *freeOptions)
                } else if (!move) action() else {
                    val copyOptions = (options.filter { it != StandardCopyOption.ATOMIC_MOVE } +
                        StandardCopyOption.COPY_ATTRIBUTES + LinkOption.NOFOLLOW_LINKS).distinct().toTypedArray()
                    if (source.provider != target.provider) ForeignCopyMove.copy(source, target, *copyOptions, sync = true)
                    else source.copyTo(target, *copyOptions)
                }
            }
        } catch (e: Exception) {
            try { replacement?.complete(null) } catch (recovery: IOException) { e.addSuppressed(recovery) }
            throw e
        }
        var synced = false
        try {
            val published = FileSnapshot.read(target)
            if (target.isLinuxPath && (move || replacement != null)) {
                sync(target)
                published.check(target)
            }
            synced = true
            if (serverMove) return
            initial.check(source)
            val keys = if (local && version != EditRecipeStore.version) withCheckedNames {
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
            handled.get().addAll(edits.values)
            val attached = mutableMapOf<Path, Pair<Path, FileSnapshot>>()
            for ((ending, recipe) in edits) {
                val to = attach(target, ending, recipe, state = keys.getValue(recipe)) {
                    checkCopy(published, target, source)
                }
                attached[to] = recipe to FileSnapshot.read(to)
            }
            fun checkCopies() {
                checkCopy(published, target, source)
                for ((file, pair) in attached) checkCopy(pair.second, file, pair.first)
            }
            fun finishSource() {
                requireAvailable(source)
                val current = if (move) FreshFileAttributes.read { recipes(source) } else recipes(source)
                if (current != edits) throw FileInUseException(source.toString())
                for ((file, before) in keys) before.check(file)
                initial.check(source)
                if (move) {
                    source.delete()
                    for (file in edits.values) file.delete()
                    EditRecipeStore.invalidateLookup()
                }
            }
            if (!target.isLinuxPath) checkCopies()
            if (local) withCheckedNames {
                if (target.isLinuxPath) checkCopies()
                finishSource()
            } else InPlaceWriteJournal.withReservation(source) {
                if (target.isLinuxPath) withCheckedNames { checkCopies() }
                finishSource()
            }
        } catch (e: IOException) {
            if (move) retained.get().add(source)
            report(source, e)
        } finally {
            if (!synced) replacement?.release()
            else try { replacement?.complete(true) } catch (e: IOException) { report(target, e) }
        }
    }

    // Keep server-side renames cheap. If a rename would require copying, keep the original
    // recipe until the picture has arrived, so even a failed upload leaves the pair together.
    private fun moveServerPicture(
        source: Path, target: Path, initial: FileSnapshot, edits: Map<String, Path>,
        states: Map<Path, FileSnapshot>, atomic: Boolean, acrossServers: Boolean, movePicture: () -> Unit
    ) {
        val staged = linkedMapOf<Path, Pair<Path, FileSnapshot>>()
        val copied = mutableSetOf<Path>()
        try {
            for ((ending, recipe) in edits) {
                val to = destination(target, ending)
                val before = states.getValue(recipe)
                before.check(recipe)
                if (!acrossServers) {
                    try {
                        recipe.moveTo(to, StandardCopyOption.ATOMIC_MOVE)
                        staged[recipe] = to to before
                        continue
                    } catch (e: java8.nio.file.AtomicMoveNotSupportedException) {
                        if (atomic) throw e
                    }
                }
                copyRecipe(recipe, to, state = before)
                copied.add(recipe)
                staged[recipe] = to to FileSnapshot.read(to)
            }
            for ((recipe, pair) in staged) {
                val (to, snapshot) = pair
                if (recipe in copied) {
                    val original = states.getValue(recipe)
                    original.check(recipe)
                    if (acrossServers) {
                        val current = FileSnapshot.read(to)
                        if (!snapshot.sameIdentity(to, current)) throw FileInUseException(to.toString())
                        val expected = original.state?.first
                        if (expected == null || current.state?.first != expected || current.state != snapshot.state) {
                            verifyCopyBytes(to, recipe)
                        }
                        staged[recipe] = to to current
                    } else snapshot.check(to)
                } else snapshot.checkPublished(to, FileSnapshot.read(to))
            }
            initial.check(source)
            movePicture()
        } catch (e: Exception) {
            LinuxCopyMove.duringCleanup {
                for ((recipe, pair) in staged) try {
                    val (to, snapshot) = pair
                    initial.check(source)
                    if (snapshot.key == null) continue
                    if (recipe in copied) {
                        if (exists(target)) continue
                        states.getValue(recipe).check(recipe)
                        snapshot.check(to)
                        to.delete()
                    } else {
                        snapshot.checkPublished(to, FileSnapshot.read(to))
                        to.moveTo(recipe, StandardCopyOption.ATOMIC_MOVE)
                    }
                } catch (cleanup: IOException) { e.addSuppressed(cleanup) }
            }
            throw e
        }
        handled.get().addAll(edits.values)
        for (recipe in copied) try {
            val (to, snapshot) = staged.getValue(recipe)
            checkCopy(snapshot, to, recipe)
            states.getValue(recipe).check(recipe)
            recipe.delete()
        } catch (e: IOException) { report(source, e) }
    }

    private fun checkCopy(snapshot: FileSnapshot, target: Path, source: Path) {
        snapshot.checkWritten(target) { verifyCopyBytes(target, source) }
    }

    private fun verifyCopyBytes(target: Path, source: Path) {
        val expected = source.newInputStream().use { fingerprint(it) }
        val size = expected.substringBefore(':').toLong()
        if (target.newInputStream().use { fingerprint(it, size) } != expected) {
            throw FileInUseException(target.toString())
        }
    }

    private fun movedRecipes(source: Path, published: FileSnapshot): Map<String, Path> {
        if (exists(source)) throw FileInUseException(source.toString())
        // The picture has already moved. Its old name can still have adjacent recipes.
        val found = store.filesFor(source.toFile().toPath()).entries.associateTo(mutableMapOf()) {
            EditRecipeStore.SUFFIX + it.key to source.fileSystem.getPath(it.value.toString())
        }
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
            handled.get().addAll(old)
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

    private fun moveFolder(source: Path, target: Path, action: () -> Unit) {
        fun checkFolders() {
            requireFolderAvailable(source.toFile())
            requireFolderAvailable(target.toFile())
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
            if (!recipes.mayHavePrivateFiles(source.toFile().toPath(), target.toFile().toPath())) return
            Files.walkFileTree(source, object : java8.nio.file.SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attributes: BasicFileAttributes): java8.nio.file.FileVisitResult {
                    if (attributes.isRegularFile && isPicture(file)) {
                        val future = target.resolveForeign(source.relativize(file)).toFile().toPath()
                        val original = file.toFile().toPath()
                        try {
                            recipes.privateFilesFor(future, original).values.mapTo(orphans) { Paths.get(it.toString()) }
                            for ((ending, recipe) in recipes.privateFilesFor(original, original)) {
                                copies[Paths.get(recipe.toString())] =
                                    Paths.get(recipes.privateSidecarFor(future, original).toString() + ending)
                            }
                        } catch (_: java.nio.file.NoSuchFileException) {
                            // A child disappeared during the walk.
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
                if (staged.isNotEmpty()) finishRename(source, target, staged.keys)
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
            if (path.isLinuxPath) requireFolderAvailable(path.toFile())
            if (hasRawName(path) || !isPicture(pictureName(path))) return action()
            locked(path.isLinuxPath) {
                requireAvailable(path)
                val edits = FreshFileAttributes.read { recipes(path, true) }
                action()
                if (edits.isNotEmpty()) EditRecipeStore.invalidateLookup()
                handled.get().addAll(edits.values)
                for (recipe in edits.values) {
                    try { Files.delete(recipe) } catch (e: IOException) { report(path, e) }
                }
            }
        }
    }

    private class Replacement(
        val target: Path, val backup: Path, val pairs: List<Pair<Path, Path>>, val record: JSONObject,
        val journalRecord: String = JOURNAL_PREFIX + record.toString()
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

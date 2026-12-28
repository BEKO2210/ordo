/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.util.UUID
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
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.guessFromExtension
import me.zhanghai.android.files.file.isImage
import me.zhanghai.android.files.filejob.userMessageRes
import me.zhanghai.android.files.provider.common.ByteStringListPath
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.createDirectories
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.provider
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.provider.common.replaceJournal
import me.zhanghai.android.files.provider.common.resolveForeign
import me.zhanghai.android.files.provider.common.sync
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.provider.common.toJournalPath
import me.zhanghai.android.files.provider.common.toJournalString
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
            return EditRecipeStore.cachingFiles(action)
        } finally {
            reporter.set(previous)
            retained.remove()
            handled.remove()
        }
    }

    fun wasRetained(path: Path): Boolean = path in retained.get()
    fun wasHandled(path: Path): Boolean = path in handled.get()

    fun transferLocal(source: File, target: File, move: Boolean, action: () -> Unit) = LinuxCopyMove.withNameLock {
        transfer(Paths.get(source.path), Paths.get(target.path), move, arrayOf(LinkOption.NOFOLLOW_LINKS), action)
    }

    fun deleteLocal(file: File): Boolean {
        if (!isPicture(pictureName(file)) || java.nio.file.Files.isSymbolicLink(file.toPath())) return file.delete()
        return synchronized(EditRecipeStore.operationLock) {
            val edits = appOrNull()?.let { store.filesFor(file.toPath(), true).values.map { it.toFile() } }
                ?: endings.map { File(file.path + it) }.filter { it.isFile }
            if (!file.delete()) return@synchronized false
            if (edits.isNotEmpty()) EditRecipeStore.invalidateLookup()
            var complete = true
            for (edit in edits) if (!edit.delete()) complete = false
            complete
        }
    }

    fun deleteUnchangedCopy(original: File, copy: File, delete: (File) -> Boolean): Boolean {
        if (!isPicture(copy.name)) return delete(copy)
        return LinuxCopyMove.withNameLock {
            synchronized(EditRecipeStore.operationLock) {
                editHashes(original) == editHashes(copy) && delete(copy)
            }
        }
    }

    fun editHashes(file: File) = store.filesFor(file.toPath()).mapKeys { EditRecipeStore.SUFFIX + it.key }
        .mapValues { (_, recipe) ->
            java.nio.file.Files.newInputStream(recipe, java.nio.file.LinkOption.NOFOLLOW_LINKS).use(::recipeHash)
        }

    private fun recipeHash(input: InputStream): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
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

    fun isPicture(path: Path): Boolean = !hasRawName(path) && isPicture(pictureName(path))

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

    fun recipes(path: Path, includeShadowed: Boolean = false): Map<String, Path> {
        if (!isPicture(path) || path.parent == null) return emptyMap()
        if (path.isLinuxPath && appOrNull() != null) {
            try {
                val found = store.filesFor(path.toFile().toPath(), includeShadowed).mapKeys { EditRecipeStore.SUFFIX + it.key }
                    .mapValues { path.fileSystem.getPath(it.value.toString()) }
                return if (found.isNotEmpty() && Files.isSymbolicLink(path)) found.filterValues { it.parent == path.parent }
                    else found
            } catch (e: java.nio.file.NoSuchFileException) {
                if (!Files.isSymbolicLink(path)) throw e
            }
        }
        return endings.mapNotNull { ending ->
            val recipe = path.resolveSibling(path.fileName.toString() + ending)
            if (!exists(recipe)) null else {
                if (!recipe.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS).isRegularFile) {
                    throw IOException("Not a regular recipe: $recipe")
                }
                ending to recipe
            }
        }.toMap()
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
        return files.distinct().filter { file -> companionName(file.name)?.let { File(file.parentFile, it) } !in selected }
    }

    fun isCompanionFile(file: File): Boolean = companionName(file.name)?.let { File(file.parentFile, it).isFile } == true

    fun withoutCompanions(paths: List<Path>, target: Path? = null): List<Path> {
        if (target != null && hasRawName(target)) return paths
        val selected = paths.toHashSet()
        return paths.distinct().filter { companionOf(it) !in selected }
    }

    fun accompaniesPicture(path: Path, target: Path? = null): Boolean =
        companionOf(path)?.let { (target == null || !hasRawName(target)) && exists(it) } == true

    private fun sync(path: Path) {
        if (path.isLinuxPath) {
            path.toFile().sync()
            LinuxCopyMove.syncDirectoryOf(path.toString())
            if (appOrNull()?.let { path.parent?.toString() == File(it.noBackupFilesDir, "image-edit-recipes").path } == true) {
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

    private fun setAside(recipe: Path) {
        if (!recipe.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS).isRegularFile) {
            throw IOException("Not a regular recipe: $recipe")
        }
        val base = recipe.fileName.toString().removeSuffix(".bak")
        var number = 1
        while (true) {
            val name = "$base.bak.${number++}"
            val free = recipe.resolveSibling(if (name.toByteArray().size <= 255) name else ".ordo-edit-${UUID.randomUUID()}.bak.1")
            if (exists(free)) continue
            try {
                if (recipe.isLinuxPath) recipe.moveTo(free, StandardCopyOption.ATOMIC_MOVE)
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
                if (image && target.isLinuxPath) part.moveTo(target, StandardCopyOption.ATOMIC_MOVE)
                else part.moveTo(target)
                if (endings.any { target.fileName.toString().endsWith(it) }) EditRecipeStore.invalidateLookup()
            }
        }
    }

    private fun clearOrphans(target: Path, content: Path?, keep: Set<Path> = emptySet()) {
        for (ending in endings) {
            val name = target.fileName.toString() + ending
            if (target.isLinuxPath && name.toByteArray().size > 255) continue
            val recipe = target.resolveSibling(name)
            if (recipe !in keep && exists(recipe)) setAside(recipe)
        }
        if (content != null && target.isLinuxPath && appOrNull() != null && !Files.isSymbolicLink(content)) {
            for (file in store.privateFilesFor(target.toFile().toPath(), content.toFile().toPath()).values) {
                val recipe = target.fileSystem.getPath(file.toString())
                if (recipe !in keep) setAside(recipe)
            }
        }
    }

    private fun copyRecipe(source: Path, target: Path, move: RecipeMove? = null) {
        if (target.isLinuxPath) EditRecipeStore.invalidateLookup()
        val state = ForeignCopyMove.movedFileState(source)
        target.parent.createDirectories()
        val oldKey = if (move != null) RecipeMove.key(source) else null
        if (source.provider == target.provider) source.copyTo(target, LinkOption.NOFOLLOW_LINKS)
        else ForeignCopyMove.copy(source, target, LinkOption.NOFOLLOW_LINKS, sync = true)
        move?.copied(source, target, oldKey)
        sync(target)
        ForeignCopyMove.requireUnchanged(source, state)
    }

    private fun attach(picture: Path, recipes: Map<String, Path>, content: Path = picture, move: RecipeMove? = null) {
        for ((ending, source) in recipes) {
            val target = destination(picture, ending, content)
            try {
                copyRecipe(source, target, move)
            } catch (e: IOException) {
                if (e is InterruptedIOException || !picture.isLinuxPath || e is FileAlreadyExistsException ||
                    exists(target)) throw e
                val privateRecipe = privateDestination(picture, content, ending)
                if (move != null && e.userMessageRes() == R.string.file_job_reason_full) {
                    val to = if (source.parent == content.parent) target else privateRecipe
                    move.withoutSpace(source, to)
                    sync(to)
                } else {
                    if (privateRecipe == target) throw e
                    try {
                        copyRecipe(source, privateRecipe, move)
                    } catch (fallback: IOException) {
                        fallback.addSuppressed(e)
                        throw fallback
                    }
                }
            }
        }
    }

    private inline fun <T> locked(local: Boolean, action: () -> T): T =
        if (local) synchronized(EditRecipeStore.operationLock, action) else action()

    private fun sameDevice(source: Path, target: Path): Boolean {
        if (!source.isLinuxPath || !target.isLinuxPath) return false
        val from = source.readAttributes(BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS).fileKey()
        val to = target.parent.readAttributes(BasicFileAttributes::class.java).fileKey()
        return from !is LinuxFileKey || to !is LinuxFileKey || from.onSameDevice(to)
    }

    fun transfer(source: Path, target: Path, move: Boolean, options: Array<out CopyOption>, action: () -> Unit) {
        if (raw.get() == true || source == target) return action()
        retained.get().remove(source)
        if (hasRawName(source) || hasRawName(target)) return withoutRecipes(action)
        if (move && source.isLinuxPath && Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
            return withoutRecipes { moveFolder(source, target, action) }
        }
        val image = isPicture(pictureName(source))
        val targetImage = isPicture(pictureName(target))
        if (!image && !targetImage) return withoutRecipes(action)
        withoutRecipes {
            val localMove = move && sameDevice(source, target)
            if (move && !localMove && source.isLinuxPath && StandardCopyOption.ATOMIC_MOVE in options) {
                throw java8.nio.file.AtomicMoveNotSupportedException(source.toString(), target.toString(), null)
            }
            val replacing = StandardCopyOption.REPLACE_EXISTING in options
            var lookupFailed = false
            fun currentRecipes(): Map<String, Path> = try {
                if (image) recipes(source) else emptyMap()
            } catch (e: IOException) {
                if (e is InterruptedIOException) throw e
                lookupFailed = true
                report(source, e)
                emptyMap()
            }
            var version = EditRecipeStore.version
            var edits = locked(source.isLinuxPath) { currentRecipes() }
            val occupied = (target.isLinuxPath || replacing || edits.isNotEmpty()) && exists(target)
            if (occupied) {
                if (source.isLinuxPath && target.isLinuxPath && Files.isSameFile(source, target)) return@withoutRecipes action()
                if (!replacing) throw FileAlreadyExistsException(target.toString())
                if (move && (!source.isLinuxPath || !target.isLinuxPath)) ForeignCopyMove.requireOtherFile(source, target)
            }
            if (!source.isLinuxPath && edits.isEmpty() && !lookupFailed && !target.isLinuxPath && !replacing) {
                return@withoutRecipes action()
            }
            val foreignPicture = targetImage && target.isLinuxPath && !source.isLinuxPath
            val state = if (!localMove && (move || edits.isNotEmpty() || foreignPicture)) {
                ForeignCopyMove.movedFileState(source)
            } else null
            val replacement = locked(target.isLinuxPath) {
                if (occupied && targetImage) {
                    val old = recipes(target, true)
                    if (old.isNotEmpty() && Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS)) {
                        throw IOException(application.getString(R.string.image_unit_replace_failed))
                    }
                    if (old.isNotEmpty() || target.isLinuxPath &&
                        Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) Replacement.prepare(target, old) else null
                } else null
            }
            try {
                if ((targetImage || edits.isNotEmpty()) && (target.isLinuxPath || edits.isNotEmpty()) &&
                    (!occupied || replacement != null)) {
                    locked(target.isLinuxPath) {
                        clearOrphans(target, source.takeIf { it.isLinuxPath })
                        val size = state?.first
                        val modified = state?.second?.toMillis()
                        if (foreignPicture && size != null && modified != null && appOrNull() != null) {
                            for (file in store.privateFilesFor(target.toFile().toPath(), size, modified).values) {
                                setAside(target.fileSystem.getPath(file.toString()))
                            }
                        }
                    }
                }
                if (localMove && !lookupFailed) {
                    synchronized(EditRecipeStore.operationLock) {
                        if (version != EditRecipeStore.version) edits = currentRecipes()
                        if (!lookupFailed && rename(source, target, edits, options, action, replacement)) {
                            return@withoutRecipes
                        }
                        lookupFailed = true
                    }
                }
                if (move) {
                    val copyOptions = (options.filter { it != StandardCopyOption.ATOMIC_MOVE } +
                        StandardCopyOption.COPY_ATTRIBUTES + LinkOption.NOFOLLOW_LINKS).distinct().toTypedArray()
                    if (source.provider != target.provider) {
                        ForeignCopyMove.copy(source, target, *copyOptions, sync = true)
                    } else source.copyTo(target, *copyOptions)
                } else {
                    action()
                }
            } catch (e: Exception) {
                try { locked(target.isLinuxPath) { replacement?.restore() } }
                catch (recovery: IOException) { e.addSuppressed(recovery) }
                throw e
            }
            try {
                if (move || replacement != null || edits.isNotEmpty()) sync(target)
            } catch (e: IOException) {
                if (move) retained.get().add(source)
                replacement?.release()
                report(target, e)
                return@withoutRecipes
            }
            try {
                locked(source.isLinuxPath && target.isLinuxPath) {
                    ForeignCopyMove.requireUnchanged(source, state)
                    val keys = mutableMapOf<Path, Any?>()
                    val before = locked(source.isLinuxPath) {
                        if (source.isLinuxPath && !lookupFailed && (version != EditRecipeStore.version || edits.isNotEmpty())) {
                            edits = currentRecipes()
                        }
                        version = EditRecipeStore.version
                        handled.get().addAll(edits.values)
                        if (move) edits.values.associateWith {
                            if (source.isLinuxPath && !target.isLinuxPath) keys[it] = RecipeMove.key(it)
                            ForeignCopyMove.movedFileState(it)
                        } else emptyMap()
                    }
                    if (!lookupFailed) attach(target, edits)
                    if (move && !lookupFailed) {
                        locked(source.isLinuxPath) {
                            if (source.isLinuxPath && !target.isLinuxPath && version != EditRecipeStore.version &&
                                (recipes(source) != edits || keys.any { (path, key) -> RecipeMove.key(path) != key })) {
                                throw FileInUseException(source.toString())
                            }
                            for ((file, saved) in before) ForeignCopyMove.requireUnchanged(file, saved)
                            ForeignCopyMove.requireUnchanged(source, state)
                            source.delete()
                            for ((file, saved) in before) {
                                ForeignCopyMove.requireUnchanged(file, saved)
                                file.delete()
                            }
                            if (edits.isNotEmpty()) EditRecipeStore.invalidateLookup()
                        }
                    } else if (move) retained.get().add(source)
                }
            } catch (e: IOException) {
                if (move) retained.get().add(source)
                report(source, e)
            }
            try { replacement?.finish() } catch (e: IOException) { report(target, e) }
        }
    }

    private fun rename(
        source: Path, target: Path, edits: Map<String, Path>, options: Array<out CopyOption>,
        action: () -> Unit, replacement: Replacement?
    ): Boolean {
        handled.get().addAll(edits.values)
        if (edits.isNotEmpty()) LinuxCopyMove.syncDirectoryOf("${source.parent}/")
        val staged = RecipeMove(source, target)
        try {
            attach(target, edits, source, staged)
        } catch (e: IOException) {
            if (!staged.rollback(e) || e is InterruptedIOException) throw e
            report(source, e)
            return false
        }
        try {
            if (StandardCopyOption.ATOMIC_MOVE in options) action()
            else source.moveTo(target, StandardCopyOption.ATOMIC_MOVE, LinkOption.NOFOLLOW_LINKS)
        } catch (e: Exception) {
            if (exists(source)) staged.rollback(e)
            throw e
        }
        if (edits.isNotEmpty() || replacement != null) {
            try {
                LinuxCopyMove.syncDirectoryOf(target.toString())
                if (source.parent != target.parent) LinuxCopyMove.syncDirectoryOf(source.toString())
                staged.finish()
                replacement?.finish()
            } catch (e: IOException) {
                replacement?.release()
                report(target, e)
            }
        }
        return true
    }

    private fun moveFolder(source: Path, target: Path, action: () -> Unit) {
        if (appOrNull() == null) return action()
        val directory = File(application.noBackupFilesDir, "image-edit-recipes")
        if (!directory.exists() || !target.isLinuxPath || exists(target) || !sameDevice(source, target)) return action()
        val version = EditRecipeStore.version
        val copies = mutableListOf<Pair<Path, Path>>()
        val orphans = mutableListOf<Path>()
        val recipes = store
        Files.walkFileTree(source, object : java8.nio.file.SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attributes: BasicFileAttributes): java8.nio.file.FileVisitResult {
                if (attributes.isRegularFile && isPicture(file)) {
                    val future = target.resolveForeign(source.relativize(file)).toFile().toPath()
                    val original = file.toFile().toPath()
                    for (orphan in recipes.privateFilesFor(future, original).values) {
                        orphans.add(Paths.get(orphan.toString()))
                    }
                    for ((ending, recipe) in recipes.privateFilesFor(original, original)) {
                        val to = recipes.privateSidecarFor(future, original).toString() + ending
                        copies.add(Paths.get(recipe.toString()) to Paths.get(to))
                    }
                }
                return java8.nio.file.FileVisitResult.CONTINUE
            }
        })
        synchronized(EditRecipeStore.operationLock) {
            if (version != EditRecipeStore.version) throw FileInUseException(source.toString())
            for (file in orphans) setAside(file)
            val staged = RecipeMove(source, target)
            try {
                for ((from, to) in copies) {
                    try {
                        copyRecipe(from, to, staged)
                    } catch (e: IOException) {
                        if (e.userMessageRes() != R.string.file_job_reason_full || exists(to)) throw e
                        staged.withoutSpace(from, to)
                        sync(to)
                    }
                }
                action()
            } catch (e: Exception) {
                if (exists(source)) staged.rollback(e)
                throw e
            }
            if (copies.isNotEmpty()) {
                try {
                    LinuxCopyMove.syncDirectoryOf(target.toString())
                    LinuxCopyMove.syncDirectoryOf(source.toString())
                    staged.finish()
                } catch (e: IOException) {
                    report(target, e)
                }
            }
        }
    }

    fun delete(path: Path, action: () -> Unit) {
        if (raw.get() == true || !isPicture(path)) return action()
        locked(path.isLinuxPath) {
            withoutRecipes {
                val edits = recipes(path, true)
                action()
                if (edits.isNotEmpty()) EditRecipeStore.invalidateLookup()
                handled.get().addAll(edits.values)
                for (recipe in edits.values) {
                    try { recipe.delete() } catch (e: IOException) { report(path, e) }
                }
            }
        }
    }

    private class Replacement(private val record: JSONObject) {
        private val target = record.getString("target").toJournalPath()
        private val backup = record.getString("backup").toJournalPath()
        private val pairs: List<Pair<Path, Path>> = record.getJSONArray("recipes").let { array ->
            List(array.length()) { index ->
                array.getJSONArray(index).let { it.getString(0).toJournalPath() to it.getString(1).toJournalPath() }
            }
        }
        private var journalRecord = JOURNAL_PREFIX + record.toString()

        fun release() {
            replaceJournal?.release(journalRecord)
        }

        fun restore() {
            try {
                if (!exists(backup)) return
                if (exists(target)) return
                clearOrphans(target, backup.takeIf { it.isLinuxPath }, pairs.map { it.first }.toSet())
                for ((original, saved) in pairs) {
                    if (exists(original)) {
                        if (sameBytes(original, saved)) continue
                        setAside(original)
                    }
                    copyRecipe(saved, original)
                }
                if (target.isLinuxPath) backup.moveTo(target, StandardCopyOption.ATOMIC_MOVE)
                else backup.moveTo(target)
                sync(target)
                for ((_, saved) in pairs) if (exists(saved)) saved.delete()
                replaceJournal?.forget(journalRecord)
            } finally {
                replaceJournal?.release(journalRecord)
            }
        }

        private fun discardBackup() {
            if (exists(backup)) backup.delete()
            for ((_, saved) in pairs) if (exists(saved)) saved.delete()
        }

        fun finish() {
            val previous = journalRecord
            record.put("committed", true)
            journalRecord = JOURNAL_PREFIX + record.toString()
            val journal = replaceJournal ?: throw IOException(application.getString(R.string.image_unit_replace_failed))
            try {
                journal.recordRequired(journalRecord, previous)
                discardBackup()
                journal.forget(journalRecord)
            } finally {
                journal.release(previous)
                journal.release(journalRecord)
            }
        }

        companion object {
            private fun sameBytes(first: Path, second: Path): Boolean =
                Files.newInputStream(first, LinkOption.NOFOLLOW_LINKS).use(::recipeHash) ==
                    Files.newInputStream(second, LinkOption.NOFOLLOW_LINKS).use(::recipeHash)

            fun prepare(target: Path, recipes: Map<String, Path>): Replacement {
                val extension = pictureName(target).substringAfterLast('.', "jpg")
                val backup = target.resolveSibling(".ordo-bak-${UUID.randomUUID()}.$extension")
                val pairs = recipes.map { (ending, original) ->
                    original to backup.resolveSibling(backup.fileName.toString() + ending)
                }
                val record = JSONObject().put("target", target.toJournalString()).put("backup", backup.toJournalString())
                    .put("recipes", JSONArray(pairs.map { (original, saved) ->
                        JSONArray(listOf(original.toJournalString(), saved.toJournalString()))
                    })).put("committed", false)
                val unit = Replacement(record)
                val journal = replaceJournal ?: throw IOException(application.getString(R.string.image_unit_replace_failed))
                journal.recordRequired(unit.journalRecord)
                try {
                    for ((original, saved) in pairs) copyRecipe(original, saved)
                    sync(target)
                    if (target.isLinuxPath) target.moveTo(backup, StandardCopyOption.ATOMIC_MOVE)
                    else target.moveTo(backup)
                    sync(backup)
                    for ((original, _) in pairs) original.delete()
                } catch (e: Exception) {
                    try { unit.restore() } catch (recovery: IOException) { e.addSuppressed(recovery) }
                    throw IOException(application.getString(R.string.image_unit_replace_failed), e)
                }
                return unit
            }

            fun recover(text: String) {
                val record = try { JSONObject(text.removePrefix(JOURNAL_PREFIX)) } catch (e: Exception) {
                    throw IOException("Invalid image replacement record", e)
                }
                val unit = Replacement(record)
                locked(unit.target.isLinuxPath) {
                    if (!exists(unit.backup.parent)) throw NoSuchFileException(unit.backup.parent.toString())
                    if (record.getBoolean("committed")) unit.discardBackup() else unit.restore()
                }
            }
        }
    }

    fun recoverReplacements() = LinuxCopyMove.withNameLock {
        withoutRecipes {
            if (appOrNull() != null) synchronized(EditRecipeStore.operationLock) { RecipeMove.recover() }
            replaceJournal?.recoverRecords(JOURNAL_PREFIX, Replacement::recover)
        }
    }
}

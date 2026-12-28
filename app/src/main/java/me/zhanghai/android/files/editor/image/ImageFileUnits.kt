/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import java.io.File
import java.io.IOException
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
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.file.isImage
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.createDirectories
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.provider.common.replaceJournal
import me.zhanghai.android.files.provider.common.resolveForeign
import me.zhanghai.android.files.provider.common.sync
import me.zhanghai.android.files.provider.common.toJournalPath
import me.zhanghai.android.files.provider.common.toJournalString
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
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

    fun isPicture(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT) in CommandFiles.KINDS.getValue("image") ||
            appOrNull() != null && MimeType.guessFromPath(name).isImage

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
        Paths.get(file.path).delete()
        return true
    }

    fun sameEdits(first: File, second: File): Boolean {
        if (!isPicture(first.name) && !isPicture(second.name)) return true
        fun hashes(file: File): Map<String, List<Byte>> = store.filesFor(file.toPath()).mapValues { (_, recipe) ->
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            recipe.toFile().inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                    digest.update(buffer, 0, count)
                }
            }
            digest.digest().toList()
        }
        return hashes(first) == hashes(second)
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

    private fun pictureName(path: Path): String {
        val name = path.fileName?.toString().orEmpty()
        if (isPicture(name)) return name
        if (path.isLinuxPath && path.parent?.fileName?.toString() == "files" &&
            path.parent?.parent?.fileName?.toString() == Trash.DIRECTORY_NAME) {
            val info = File(path.parent.parent.toString(), "info/$name${Trash.INFO_SUFFIX}")
            return try {
                Trash.readInfo(info)?.getProperty("path")?.substringAfterLast('/') ?: "payload.jpg"
            } catch (_: java.io.FileNotFoundException) {
                "payload.jpg"
            }
        }
        return name
    }

    fun recipes(path: Path, includeShadowed: Boolean = false): Map<String, Path> {
        if (!isPicture(pictureName(path))) return emptyMap()
        if (path.isLinuxPath && appOrNull() != null) {
            try {
                val found = store.filesFor(path.toFile().toPath(), includeShadowed).mapKeys { EditRecipeStore.SUFFIX + it.key }
                    .mapValues { Paths.get(it.value.toString()) }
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
        return companionName(name)?.let { path.resolveSibling(it) }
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

    fun withoutCompanions(paths: List<Path>): List<Path> {
        val selected = paths.toHashSet()
        return paths.distinct().filter { companionOf(it) !in selected }
    }

    fun accompaniesPicture(path: Path): Boolean = companionOf(path)?.let(::exists) == true

    private fun sync(path: Path) {
        if (path.isLinuxPath) {
            path.toFile().sync()
            LinuxCopyMove.syncDirectoryOf(path.toString())
            if (appOrNull()?.let { path.parent?.toString() == File(it.noBackupFilesDir, "image-edit-recipes").path } == true) {
                LinuxCopyMove.syncDirectoryOf(path.parent.toString())
            }
        }
    }

    fun destination(picture: Path, ending: String): Path {
        if (!picture.isLinuxPath || appOrNull() == null) return picture.resolveSibling(picture.fileName.toString() + ending)
        val recipe = if ((picture.fileName.toString() + ending).toByteArray().size > 255) {
            store.privateSidecarFor(picture.toFile().toPath())
        } else store.sidecarFor(picture.toFile().toPath())
        return Paths.get(recipe.toString() + ending.removePrefix(EditRecipeStore.SUFFIX))
    }

    private fun copyRecipe(source: Path, target: Path) {
        EditRecipeStore.invalidateLookup()
        val state = ForeignCopyMove.movedFileState(source)
        target.parent.createDirectories()
        source.copyTo(target, LinkOption.NOFOLLOW_LINKS)
        sync(target)
        ForeignCopyMove.requireUnchanged(source, state)
    }

    private fun attach(picture: Path, recipes: Map<String, Path>) {
        for ((ending, source) in recipes) {
            val target = destination(picture, ending)
            try {
                copyRecipe(source, target)
            } catch (e: IOException) {
                if (e is InterruptedIOException || !picture.isLinuxPath || e is FileAlreadyExistsException) throw e
                val privateRecipe = Paths.get(store.privateSidecarFor(picture.toFile().toPath()).toString() +
                    ending.removePrefix(EditRecipeStore.SUFFIX))
                if (privateRecipe == target) throw e
                try {
                    copyRecipe(source, privateRecipe)
                } catch (fallback: IOException) {
                    fallback.addSuppressed(e)
                    throw fallback
                }
            }
        }
    }

    fun transfer(source: Path, target: Path, move: Boolean, options: Array<out CopyOption>, action: () -> Unit) {
        if (raw.get() == true) return action()
        synchronized(EditRecipeStore.operationLock) {
            withoutRecipes {
                retained.get().remove(source)
                if (move && source.isLinuxPath && Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) {
                    moveFolder(source, target, action)
                    return@withoutRecipes
                }
                val image = isPicture(pictureName(source))
                val targetImage = isPicture(pictureName(target))
                if (!image && !targetImage) return@withoutRecipes action()
                var lookupFailed = false
                val edits = try {
                    recipes(source)
                } catch (e: IOException) {
                    if (e is InterruptedIOException) throw e
                    lookupFailed = true
                    report(source, e)
                    emptyMap()
                }
                val replacing = StandardCopyOption.REPLACE_EXISTING in options
                val old = if (targetImage && replacing && exists(target)) recipes(target, true) else emptyMap()
                if (targetImage && (target.isLinuxPath || edits.isNotEmpty()) && !exists(target)) {
                    for (ending in endings) {
                        if ((target.fileName.toString() + ending).toByteArray().size <= 255 &&
                            exists(target.resolveSibling(target.fileName.toString() + ending))) {
                            throw IOException(application.getString(R.string.image_unit_replace_failed))
                        }
                    }
                }
                if (edits.isEmpty() && old.isEmpty() && !lookupFailed) return@withoutRecipes action()
                handled.get().addAll(edits.values)
                if (source == target || source.isLinuxPath && target.isLinuxPath &&
                    exists(target) && Files.isSameFile(source, target)) return@withoutRecipes action()
                if (exists(target) && !replacing) throw FileAlreadyExistsException(target.toString())
                val state = if (move) ForeignCopyMove.movedFileState(source) else null
                val recipeStates = if (move) edits.values.associateWith { ForeignCopyMove.movedFileState(it) } else emptyMap()
                val replacement = if (old.isEmpty()) null else Replacement.prepare(target, old)
                try {
                    if (move) {
                        source.copyTo(target, *(options.filter { it != StandardCopyOption.ATOMIC_MOVE } +
                            StandardCopyOption.COPY_ATTRIBUTES).distinct().toTypedArray())
                        sync(target)
                    } else {
                        action()
                        if (replacement != null) sync(target)
                    }
                } catch (e: Exception) {
                    try { replacement?.restore() } catch (recovery: IOException) { e.addSuppressed(recovery) }
                    throw e
                }
                var complete = !lookupFailed
                try {
                    attach(target, edits)
                    if (edits.isNotEmpty()) sync(target)
                } catch (e: IOException) {
                    complete = false
                    report(source, e)
                }
                try { replacement?.finish() } catch (e: IOException) { report(target, e) }
                if (move) {
                    if (complete) {
                        try {
                            for ((recipe, before) in recipeStates) ForeignCopyMove.requireUnchanged(recipe, before)
                            ForeignCopyMove.requireUnchanged(source, state)
                            source.delete()
                            for ((recipe, before) in recipeStates) {
                                ForeignCopyMove.requireUnchanged(recipe, before)
                                recipe.delete()
                            }
                        } catch (e: IOException) {
                            retained.get().add(source)
                            report(source, e)
                        }
                    } else retained.get().add(source)
                }
            }
        }
    }

    private fun moveFolder(source: Path, target: Path, action: () -> Unit) {
        if (appOrNull() == null) return action()
        val directory = File(application.noBackupFilesDir, "image-edit-recipes")
        if (!directory.exists()) return action()
        val copies = mutableListOf<Pair<Path, Path>>()
        Files.walkFileTree(source, object : java8.nio.file.SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attributes: BasicFileAttributes): java8.nio.file.FileVisitResult {
                if (attributes.isRegularFile && isPicture(file.fileName.toString())) {
                    val future = target.resolveForeign(source.relativize(file))
                    for ((ending, recipe) in recipes(file, true)) {
                        if (recipe.parent.toString() != directory.path) continue
                        val to = if (target.isLinuxPath) {
                            Paths.get(store.privateSidecarFor(future.toFile().toPath(), file.toFile().toPath()).toString() +
                                ending.removePrefix(EditRecipeStore.SUFFIX).removeSuffix(".shadowed"))
                        } else throw java8.nio.file.AtomicMoveNotSupportedException(source.toString(), target.toString(), null)
                        copies += recipe to to
                    }
                }
                return java8.nio.file.FileVisitResult.CONTINUE
            }
        })
        val written = mutableListOf<Path>()
        try {
            for ((from, to) in copies) {
                copyRecipe(from, to)
                written.add(to)
            }
            action()
        } catch (e: Exception) {
            if (exists(source)) for (path in written) {
                try { path.delete() } catch (cleanup: IOException) { e.addSuppressed(cleanup) }
            }
            throw e
        }
        if (copies.isNotEmpty()) LinuxCopyMove.syncDirectoryOf(target.toString())
        for ((from, _) in copies) {
            try { from.delete() } catch (e: IOException) { report(target, e) }
        }
    }

    fun delete(path: Path, action: () -> Unit) {
        if (raw.get() == true) return action()
        synchronized(EditRecipeStore.operationLock) {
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

        fun restore() {
            try {
                if (!exists(backup)) return
                if (exists(target)) return
                for ((original, saved) in pairs) {
                    if (exists(original)) {
                        if (!sameBytes(original, saved)) throw IOException("The saved edit conflicts with $original")
                    } else copyRecipe(saved, original)
                }
                backup.moveTo(target)
                sync(target)
                for ((_, saved) in pairs) if (exists(saved)) saved.delete()
                replaceJournal?.forget(journalRecord)
            } finally {
                replaceJournal?.release(journalRecord)
            }
        }

        fun finish() {
            val previous = journalRecord
            record.put("committed", true)
            journalRecord = JOURNAL_PREFIX + record.toString()
            val journal = replaceJournal ?: throw IOException(application.getString(R.string.image_unit_replace_failed))
            try {
                journal.recordRequired(journalRecord, previous)
                if (exists(backup)) backup.delete()
                for ((_, saved) in pairs) if (exists(saved)) saved.delete()
                journal.forget(journalRecord)
            } finally {
                journal.release(previous)
                journal.release(journalRecord)
            }
        }

        companion object {
            private fun sameBytes(first: Path, second: Path): Boolean {
                fun hash(path: Path): ByteArray = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS).use { input ->
                    val digest = java.security.MessageDigest.getInstance("SHA-256")
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                    digest.digest()
                }
                return hash(first).contentEquals(hash(second))
            }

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
                    target.moveTo(backup)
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
                if (record.getBoolean("committed")) {
                    if (exists(unit.backup)) unit.backup.delete()
                    for ((_, saved) in unit.pairs) if (exists(saved)) saved.delete()
                } else unit.restore()
            }
        }
    }

    fun recoverReplacements() = LinuxCopyMove.withNameLock {
        synchronized(EditRecipeStore.operationLock) {
            withoutRecipes { replaceJournal?.recoverRecords(JOURNAL_PREFIX, Replacement::recover) }
        }
    }
}

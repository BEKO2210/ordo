/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import java.io.IOException
import java.nio.file.attribute.BasicFileAttributes
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
import me.zhanghai.android.files.provider.common.sync
import me.zhanghai.android.files.provider.common.withPartFile

/** Stores a sidecar beside writable local files, otherwise in an explicitly supplied app-private directory. */
class EditRecipeStore(private val privateDirectory: Path) {
    /**
     * A private recipe is named by the picture's path, size and time, so that looking it up costs a few file checks
     * instead of reading the whole picture.
     */
    fun sidecarFor(original: Path, content: Path = original): Path {
        val sibling = original.resolveSibling(original.fileName.toString() + SUFFIX)
        val parent = original.parent
        if (parent != null && Files.isWritable(parent) && fitsBeside(original.fileName.toString())) return sibling
        val named = if (original == content || Files.isSymbolicLink(content)) content.toRealPath()
            else original.parent.toRealPath().resolve(original.fileName)
        return privateDirectory.resolve(privateName(named, content))
    }

    internal fun privateSidecarFor(original: Path, content: Path = original): Path =
        privateDirectory.resolve(privateName(original.toFile().canonicalFile.toPath(), content))

    internal fun filesFor(original: Path, includeShadowed: Boolean = false): Map<String, Path> {
        val result = linkedMapOf<String, Path>()
        val adjacent = original.resolveSibling(original.fileName.toString() + SUFFIX)
        for (ending in listOf("", ".bak")) {
            if ((adjacent.fileName.toString() + ending).toByteArray().size <= 255) {
                val file = adjacent.resolveSibling(adjacent.fileName.toString() + ending)
                if (recipeExists(file)) result[ending] = file
            }
        }
        if (result.size == 2 && !includeShadowed) return result
        for ((ending, file) in privateFilesFor(original, original)) {
            if (ending !in result || includeShadowed) {
                result[if (ending in result) "$ending.shadowed" else ending] = file
            }
        }
        return result
    }

    internal fun privateFilesFor(original: Path, content: Path): Map<String, Path> =
        privateFilesFor { privateSidecarFor(original, content) }

    internal fun privateFilesFor(original: Path, size: Long, modified: Long): Map<String, Path> =
        privateFilesFor { privateDirectory.resolve(privateName(original.toFile().canonicalFile.toPath(), size, modified)) }

    private fun privateFilesFor(sidecar: () -> Path): Map<String, Path> {
        val names = lookupCache.get()?.let { cache ->
            val version = lookupVersion.get()
            cache[privateDirectory]?.takeIf { it.first == version }?.second ?: run {
                val found = try {
                    Files.newDirectoryStream(privateDirectory).use { entries -> entries.map { it.fileName.toString() }.toSet() }
                } catch (_: NoSuchFileException) {
                    emptySet()
                }
                cache[privateDirectory] = version to found
                found
            }
        }
        if (names != null) {
            if (names.isEmpty()) return emptyMap()
        } else {
            try {
                Files.readAttributes(privateDirectory, BasicFileAttributes::class.java)
            } catch (_: NoSuchFileException) {
                return emptyMap()
            }
        }
        val result = linkedMapOf<String, Path>()
        val privateRecipe = sidecar()
        for (ending in listOf("", ".bak")) {
            val file = privateRecipe.resolveSibling(privateRecipe.fileName.toString() + ending)
            if ((names == null || file.fileName.toString() in names) && recipeExists(file)) {
                result[ending] = file
            }
        }
        return result
    }

    /**
     * Without any edit left in [recipe] the saved file goes. [keepBackup] keeps the file being replaced as
     * `<sidecar>.bak` (an edit this version could not read).
     */
    fun save(original: Path, recipe: EditRecipe, keepBackup: Boolean = false): Path = synchronized(operationLock) {
        invalidateLookup()
        // A picture deleted while it was edited: no sidecar for nothing, and the caller learns why.
        if (!Files.isRegularFile(original)) throw NoSuchFileException(original.toString())
        val sidecar = sidecarFor(original)
        Files.createDirectories(sidecar.parent)
        if (keepBackup && Files.isRegularFile(sidecar, LinkOption.NOFOLLOW_LINKS)) {
            Files.copy(sidecar, sidecar.resolveSibling(sidecar.fileName.toString() + ".bak"),
                StandardCopyOption.REPLACE_EXISTING)
        }
        if (recipe.operations.isEmpty()) {
            // Every edit was taken back: no empty file stays beside the picture. A private one of an earlier version
            // may turn up once the current one is gone, hence until none is found.
            while (true) Files.delete(find(original) ?: return@synchronized sidecar)
        }
        // A name of its own, created new: a file that happens to have the temporary name is never written over.
        withPartFile(sidecar.parent.toFile()) { part ->
            val temporary = part.toPath()
            Files.write(temporary, recipe.toJson().toByteArray(StandardCharsets.UTF_8), StandardOpenOption.CREATE_NEW)
            part.sync()
            try {
                Files.move(temporary, sidecar, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temporary, sidecar, StandardCopyOption.REPLACE_EXISTING)
            }
        }
        sidecar
    }

    fun load(original: Path): LoadedRecipe? {
        val sidecar = find(original) ?: return null
        return EditRecipe.parse(readRecipeFile(sidecar))
    }

    fun rename(from: Path, to: Path, renamePicture: () -> Unit) = synchronized(operationLock) {
        if (from == to || !Files.isRegularFile(from)) {
            renamePicture()
            return@synchronized
        }
        val old = find(from) ?: sidecarFor(from)
        val newer = sidecarFor(to, from)
        for (ending in listOf("", ".bak")) {
            val source = old.resolveSibling(old.fileName.toString() + ending)
            if (Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
                source.toFile().sync()
                LinuxCopyMove.syncDirectoryOf("${source.parent}/")
            }
        }
        renamePicture()
        moveRecipes(old, newer)
    }

    fun moveBeside(from: Path, to: Path) = synchronized(operationLock) {
        try {
            val beside = from.resolveSibling(from.fileName.toString() + SUFFIX)
            val backup = beside.resolveSibling(beside.fileName.toString() + ".bak")
            val old = if (Files.isRegularFile(beside, LinkOption.NOFOLLOW_LINKS) ||
                Files.isRegularFile(backup, LinkOption.NOFOLLOW_LINKS)) beside else {
                val real = to.toRealPath()
                privateDirectory.resolve(privateName(real.resolveSibling(from.fileName.toString()), real))
            }
            moveRecipes(old, sidecarFor(to))
        } catch (e: java.io.IOException) {
            e.printStackTrace()
        }
    }

    private fun moveRecipes(old: Path, newer: Path) {
        if (old == newer) return
        for (ending in listOf("", ".bak")) {
            val source = old.resolveSibling(old.fileName.toString() + ending)
            val target = newer.resolveSibling(newer.fileName.toString() + ending)
            try {
                val hasSource = Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)
                if (hasSource && Files.exists(target, LinkOption.NOFOLLOW_LINKS) && Files.isSameFile(source, target)) {
                    Files.move(source, target, StandardCopyOption.ATOMIC_MOVE)
                    continue
                }
                if (ending.isEmpty() && Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                    moveToFreeName(target, newer.resolveSibling(newer.fileName.toString() + ".bak"))
                }
                if (!hasSource) continue
                Files.createDirectories(target.parent)
                moveToFreeName(source, target)
            } catch (e: java.io.IOException) {
                e.printStackTrace()
            }
        }
    }

    private fun moveToFreeName(source: Path, target: Path) {
        var candidate = target
        var number = 1
        while (true) {
            try {
                Files.move(source, candidate)
                return
            } catch (_: java.nio.file.FileAlreadyExistsException) {
                candidate = target.resolveSibling(target.fileName.toString() + ".${number++}")
            }
        }
    }

    /**
     * The saved recipe file of [original], or null. Private recipes saved by earlier versions are named by the
     * picture's whole content: while any is left, [readLegacy] reads the picture once to find it and renames it.
     */
    fun find(original: Path, readLegacy: Boolean = true): Path? {
        if (fitsBeside(original.fileName.toString())) {
            val adjacent = original.resolveSibling(original.fileName.toString() + SUFFIX)
            if (recipeExists(adjacent)) return adjacent
        }
        try {
            Files.readAttributes(privateDirectory, BasicFileAttributes::class.java)
        } catch (_: NoSuchFileException) {
            return null
        }
        // The same key as sidecarFor: a picture reached through a link must find its edit, or its original is shared.
        val sidecar = privateDirectory.resolve(privateName(original.toRealPath(), original))
        if (recipeExists(sidecar)) return sidecar
        if (!readLegacy || !hasLegacyRecipes()) return null
        val legacy = privateDirectory.resolve(contentHash(original) + SUFFIX)
        if (!recipeExists(legacy)) return null
        return try {
            invalidateLookup()
            Files.move(legacy, sidecar, StandardCopyOption.ATOMIC_MOVE)
            sidecar
        } catch (_: java.io.IOException) {
            if (recipeExists(sidecar)) sidecar else legacy
        }
    }

    private fun recipeExists(path: Path): Boolean = try {
        val attributes = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        if (!attributes.isRegularFile) throw IOException("Not a regular recipe: $path")
        true
    } catch (_: NoSuchFileException) {
        false
    }

    private fun hasLegacyRecipes(): Boolean = try {
        Files.newDirectoryStream(privateDirectory).use { entries ->
            entries.any { LEGACY_NAME.matches(it.fileName.toString()) }
        }
    } catch (_: NoSuchFileException) {
        false
    }

    /** The name for the picture [file] as if it were called [named]. */
    private fun privateName(named: Path, file: Path): String {
        val attributes = Files.readAttributes(file, BasicFileAttributes::class.java)
        return privateName(named, attributes.size(), attributes.lastModifiedTime().toMillis())
    }

    private fun privateName(named: Path, size: Long, modified: Long): String {
        val key = "$named\u0000$size\u0000$modified"
        return KEY_PREFIX + MessageDigest.getInstance("SHA-256").digest(key.toByteArray(StandardCharsets.UTF_8)).hex() + SUFFIX
    }

    private fun contentHash(original: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(original).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().hex()
    }

    companion object {
        internal val operationLock = Any()
        private val lookupVersion = java.util.concurrent.atomic.AtomicLong()
        private val lookupCache = ThreadLocal<MutableMap<Path, Pair<Long, Set<String>>>>()

        internal val version: Long get() = lookupVersion.get()

        internal fun invalidateLookup() { lookupVersion.incrementAndGet() }

        internal fun <T> cachingFiles(action: () -> T): T {
            val previous = lookupCache.get()
            lookupCache.set(mutableMapOf())
            try {
                return action()
            } finally {
                if (previous == null) lookupCache.remove() else lookupCache.set(previous)
            }
        }

        const val SUFFIX = ".ordo-edit.json"

        /** A file name has at most 255 bytes. */
        fun fitsBeside(name: String): Boolean = (name + SUFFIX).toByteArray().size <= 255

        private const val KEY_PREFIX = "k"
        private val LEGACY_NAME = Regex("[0-9a-f]{64}" + Regex.escape(SUFFIX))
    }
}

private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

/**
 * A recipe file may come from anywhere (a shared folder, another app): read it only when it is a small regular file and
 * not a link. Real recipes are a few kilobytes; 64 operations stay far below the limit.
 */
fun readRecipeFile(sidecar: Path): String = String(readRecipeBytes(sidecar), StandardCharsets.UTF_8)

internal fun readRecipeBytes(sidecar: Path): ByteArray {
    // One open without following links, and a bounded read: the file cannot grow or turn into a link after a check.
    val bytes = Files.newInputStream(sidecar, LinkOption.NOFOLLOW_LINKS).use { input ->
        val buffer = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(8192)
        while (true) {
            val read = input.read(chunk)
            if (read < 0) break
            buffer.write(chunk, 0, read)
            require(buffer.size() <= MAX_RECIPE_FILE_BYTES) { "Edit recipe file too large" }
        }
        buffer.toByteArray()
    }
    return bytes
}

// The brush budget (20,000 points, ~23 bytes each) alone writes ~460 KB: the reader must take what the editor saves.
const val MAX_RECIPE_FILE_BYTES = 1024L * 1024

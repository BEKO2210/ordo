/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import android.content.Context
import java.io.File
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
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.sync
import me.zhanghai.android.files.provider.common.withPartFile
import me.zhanghai.android.files.trash.Trash
import okio.ByteString.Companion.encodeUtf8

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
        return privateDestination(named, content)
    }

    private fun futureName(path: Path) = path.toAbsolutePath().parent.toFile().canonicalFile.toPath().resolve(path.fileName)

    internal fun privateSidecarFor(original: Path, content: Path = original): Path {
        val named = if (original == content) original.toRealPath() else futureName(original)
        return privateDestination(named, content)
    }

    // Keep only hashes, so moving a picture into the vault leaves no readable path here.
    // The recipe key already includes the canonical path. A missing index entry costs a walk.
    private val folders get() = try {
        application.getSharedPreferences("image-recipe-folders", Context.MODE_PRIVATE)
    } catch (_: UninitializedPropertyAccessException) {
        null
    }

    private fun folderKey(path: Path) = path.toString().encodeUtf8().sha256().hex()

    private fun privateDestination(named: Path, content: Path): Path {
        val name = privateName(named, content)
        rememberFolders(name, named)
        return privateDirectory.resolve(name)
    }

    private fun rememberFolders(name: String, named: Path) {
        val index = folders
        if (index != null && !index.contains(name)) {
            val parents = generateSequence(named.parent) { it.parent }.map(::folderKey).toSet()
            index.edit().putStringSet(name, parents).apply()
        }
    }

    internal fun mayHavePrivateFiles(source: Path, target: Path): Boolean {
        val names = cachedNames() ?: privateDirectory.toFile().list()?.toSet() ?: return false
        if (names.isEmpty()) return false
        val from = folderKey(source.toFile().canonicalFile.toPath())
        val to = folderKey(futureName(target))
        val index = folders ?: return true
        val unknown = mutableSetOf<String>()
        for (name in names) {
            val base = name.removeSuffix(".bak")
            if (!base.startsWith(KEY_PREFIX) || !base.endsWith(SUFFIX)) continue
            val parents = index.getStringSet(base, null)
            if (parents == null) unknown += base
            else if (from in parents || to in parents) return true
        }
        if (unknown.isEmpty()) return false

        // Old keys contain no readable path. Search the mounted volume once on the worker.
        // A miss here says nothing about a card which is currently absent.
        val storage = Trash.rootOf(source.toString())?.let(::File) ?: source.parent?.takeIf { it.parent != null }?.toFile()
            ?: return true
        val root = storage.canonicalFile.toPath()
        val volume = folderKey(root)
        unknown.removeAll { index.getBoolean("$volume/$it", false) }
        if (unknown.isEmpty()) return false
        Files.walkFileTree(root, object : java.nio.file.SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attrs: BasicFileAttributes): java.nio.file.FileVisitResult {
                if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException()
                if (attrs.isRegularFile && ImageFileUnits.isPicture(file.fileName.toString())) {
                    val key = privateName(file, attrs.size(), attrs.lastModifiedTime().toMillis())
                    if (unknown.remove(key)) rememberFolders(key, file)
                }
                return if (unknown.isEmpty()) java.nio.file.FileVisitResult.TERMINATE
                    else java.nio.file.FileVisitResult.CONTINUE
            }

            override fun visitFileFailed(file: Path, exc: IOException) = java.nio.file.FileVisitResult.CONTINUE
        })
        index.edit().apply { for (key in unknown) putBoolean("$volume/$key", true) }.apply()
        // Also check the future path on this first rename.
        return true
    }

    internal fun filesFor(original: Path, includeShadowed: Boolean = false): Map<String, Path> {
        if (!Files.isRegularFile(original, LinkOption.NOFOLLOW_LINKS)) return emptyMap()
        return filesFor(original, includeShadowed) { Files.isRegularFile(it, LinkOption.NOFOLLOW_LINKS) }
    }

    internal fun filesFor(original: Path, includeShadowed: Boolean, adjacent: (Path) -> Boolean): Map<String, Path> {
        val result = linkedMapOf<String, Path>()
        for (ending in listOf("", ".bak")) {
            val name = original.fileName.toString() + SUFFIX + ending
            if (name.toByteArray().size > 255) continue
            val file = original.resolveSibling(name)
            if (adjacent(file)) result[ending] = file
        }
        if (result.size == 2 && !includeShadowed) return result
        for ((ending, file) in privateFilesFor(original, original)) {
            if (ending !in result || includeShadowed) {
                result[if (ending in result) "$ending.shadowed" else ending] = file
            }
        }
        if (result.size < 2) for ((ending, file) in pendingFiles(original)) result.putIfAbsent(ending, file)
        return result
    }

    internal fun replacementFolder(original: Path): Path =
        privateDirectory.resolve(PENDING + MessageDigest.getInstance("SHA-256")
            .digest(futureName(original).toString().toByteArray()).hex())

    // During atomic replacement the name stays visible. Only a recipe for these exact bytes may follow it.
    private fun pendingFiles(original: Path): Map<String, Path> {
        val cache = lookupCache.get()?.get(privateDirectory)
        if (cache != null && cache.first == version && PENDING !in cache.second) return emptyMap()
        if (!Files.isDirectory(privateDirectory) || Files.isSymbolicLink(original)) return emptyMap()
        if (!Files.isRegularFile(original)) return emptyMap()
        val directory = replacementFolder(original)
        if (!Files.isDirectory(directory)) return emptyMap()
        // An unresolved replacement must be recovered before a destructive operation can use it.
        if (Thread.holdsLock(operationLock)) throw FileInUseException(original.toString())
        val hash = contentHash(original)
        return listOf("", ".bak").mapNotNull { ending ->
            val file = directory.resolve(hash + SUFFIX + ending)
            if (recipeExists(file)) ending to file else null
        }.toMap()
    }

    internal fun privateFilesFor(original: Path, content: Path): Map<String, Path> = try {
        privateFilesFor(original, content) { privateName(it, content) }
    } catch (_: java.nio.file.AccessDeniedException) {
        emptyMap()
    } catch (_: NoSuchFileException) {
        emptyMap()
    }

    internal fun privateFilesFor(original: Path, size: Long, modified: Long): Map<String, Path> =
        privateFilesFor(original, null) { privateName(it, size, modified) }

    internal fun hasPrivateFiles(): Boolean = cachedNames()?.isNotEmpty() ?: !privateDirectory.toFile().list().isNullOrEmpty()

    private fun cachedNames(): Set<String>? =
        lookupCache.get()?.let { cache ->
            val version = lookupVersion.get()
            cache[privateDirectory]?.takeIf { it.first == version }?.second ?: run {
                val found: Set<String> = try {
                    Files.newDirectoryStream(privateDirectory).use { entries ->
                        entries.mapTo(mutableSetOf()) { it.fileName.toString() }.apply {
                            if (any { it.startsWith(PENDING) }) add(PENDING)
                        }
                    }
                } catch (_: NoSuchFileException) {
                    emptySet()
                }
                cache[privateDirectory] = version to found
                found
            }
        }

    private fun privateFilesFor(original: Path, content: Path?, key: (Path) -> String): Map<String, Path> {
        val names = cachedNames()
        if (names?.isEmpty() ?: !Files.isDirectory(privateDirectory)) return emptyMap()
        val result = linkedMapOf<String, Path>()
        val named = if (original == content) original.toRealPath() else futureName(original)
        val privateRecipe = privateDirectory.resolve(key(named))
        for (ending in listOf("", ".bak")) {
            val file = privateRecipe.resolveSibling(privateRecipe.fileName.toString() + ending)
            if ((names == null || file.fileName.toString() in names) && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                result[ending] = file
            }
        }
        if (result.isNotEmpty()) rememberFolders(privateRecipe.fileName.toString(), named)
        return result
    }

    /**
     * Without any edit left in [recipe] the saved file goes. [keepBackup] keeps the file being replaced as
     * `<sidecar>.bak` (an edit this version could not read).
     */
    fun save(original: Path, recipe: EditRecipe, keepBackup: Boolean = false): Path {
        fun identity(file: Path): Any? = try {
            val attributes = Files.readAttributes(file, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            if (!attributes.isRegularFile) throw FileInUseException(file.toString())
            Triple(attributes.fileKey(), attributes.size(), attributes.lastModifiedTime())
        } catch (_: NoSuchFileException) {
            null
        }
        val picture = synchronized(operationLock) {
            if (original in replacing) throw FileInUseException(original.toString())
            identity(original) ?: throw NoSuchFileException(original.toString())
        }
        val sidecar = sidecarFor(original)
        Files.createDirectories(sidecar.parent)
        val previous = identity(sidecar)
        val empty = recipe.operations.isEmpty()
        // Compute legacy content keys outside the lock, even when removing the final edit.
        val legacy = if (empty && hasLegacyRecipes()) privateDirectory.resolve(contentHash(original.toRealPath()) + SUFFIX)
            else null
        fun publish(part: Path, target: Path) {
            try {
                Files.move(part, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(part, target, StandardCopyOption.REPLACE_EXISTING)
            }
        }
        fun commit(part: Path?, backup: Path?) = synchronized(operationLock) {
            if (original in replacing || identity(original) != picture || identity(sidecar) != previous) {
                throw FileInUseException(original.toString())
            }
            invalidateLookup()
            try {
                if (backup != null) {
                    val target = sidecar.resolveSibling(sidecar.fileName.toString() + ".bak")
                    identity(target)
                    publish(backup, target)
                }
                if (part != null) publish(part, sidecar) else {
                    // A shadowed private edit must not reappear after removing the adjacent one.
                    while (true) Files.delete(find(original, readLegacy = false) ?: break)
                    if (legacy != null && recipeExists(legacy)) Files.delete(legacy)
                }
                sidecar
            } finally {
                invalidateLookup()
            }
        }
        fun saveWithBackup(part: Path?): Path {
            if (!keepBackup || !Files.isRegularFile(sidecar, LinkOption.NOFOLLOW_LINKS)) return commit(part, null)
            return withPartFile(sidecar.parent.toFile()) { backup ->
                Files.copy(sidecar, backup.toPath(), LinkOption.NOFOLLOW_LINKS)
                backup.sync()
                commit(part, backup.toPath())
            }
        }
        if (empty) return saveWithBackup(null)
        return withPartFile(sidecar.parent.toFile()) { part ->
            Files.write(part.toPath(), recipe.toJson().toByteArray(StandardCharsets.UTF_8), StandardOpenOption.CREATE_NEW)
            part.sync()
            saveWithBackup(part.toPath())
        }
    }

    fun load(original: Path): LoadedRecipe? {
        val sidecar = find(original) ?: return null
        return EditRecipe.parse(readRecipeFile(sidecar))
    }

    /**
     * The saved recipe file of [original], or null. Private recipes saved by earlier versions are named by the
     * picture's whole content: while any is left, [readLegacy] reads the picture once to find it and renames it.
     */
    fun find(original: Path, readLegacy: Boolean = true): Path? {
        if (!Files.isRegularFile(original, LinkOption.NOFOLLOW_LINKS)) return null
        if (fitsBeside(original.fileName.toString())) {
            val adjacent = original.resolveSibling(original.fileName.toString() + SUFFIX)
            if (recipeExists(adjacent)) return adjacent
        }
        try {
            Files.readAttributes(privateDirectory, BasicFileAttributes::class.java)
        } catch (_: NoSuchFileException) {
            return null
        }
        // Resolve aliases of the parent folder just as sidecarFor does.
        val named = original.toRealPath()
        val sidecar = privateDirectory.resolve(privateName(named, original))
        val found = recipeExists(sidecar)
        val backup = privateDirectory.resolve(sidecar.fileName.toString() + ".bak")
        if (found || Files.isRegularFile(backup, LinkOption.NOFOLLOW_LINKS)) {
            rememberFolders(sidecar.fileName.toString(), named)
        }
        if (found) return sidecar
        pendingFiles(original)[""]?.let { return it }
        if (!readLegacy || !hasLegacyRecipes()) return null
        val legacy = privateDirectory.resolve(contentHash(original.toRealPath()) + SUFFIX)
        if (!recipeExists(legacy)) return null
        return try {
            invalidateLookup()
            rememberFolders(sidecar.fileName.toString(), named)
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
    } catch (_: java.nio.file.AccessDeniedException) {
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
        return KEY_PREFIX + key.encodeUtf8().sha256().hex() + SUFFIX
    }

    internal fun contentHash(original: Path): String = hashFile(original)

    companion object {
        internal fun hashFile(original: Path): String {
            val digest = MessageDigest.getInstance("SHA-256")
            Files.newInputStream(original, LinkOption.NOFOLLOW_LINKS).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException()
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return digest.digest().hex()
        }

        internal val operationLock = Any()
        internal val replacing = java.util.concurrent.ConcurrentHashMap.newKeySet<Path>()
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

        private const val PENDING = ".ordo-bak-"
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

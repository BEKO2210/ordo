/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Stores a sidecar beside writable local files, otherwise in an explicitly supplied app-private directory. */
class EditRecipeStore(private val privateDirectory: Path) {
    fun sidecarFor(original: Path): Path {
        val sibling = original.resolveSibling(original.fileName.toString() + SUFFIX)
        val parent = original.parent
        return if (parent != null && Files.isWritable(parent)) sibling else privateDirectory.resolve(hash(original) + SUFFIX)
    }

    fun save(original: Path, recipe: EditRecipe): Path {
        val sidecar = sidecarFor(original)
        Files.createDirectories(sidecar.parent)
        val temporary = sidecar.resolveSibling(sidecar.fileName.toString() + ".tmp")
        Files.write(temporary, recipe.toJson().toByteArray(StandardCharsets.UTF_8))
        try {
            Files.move(temporary, sidecar, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(temporary, sidecar, StandardCopyOption.REPLACE_EXISTING)
        }
        return sidecar
    }

    fun load(original: Path): LoadedRecipe? {
        val sidecar = sidecarFor(original)
        if (!Files.isRegularFile(sidecar)) return null
        return EditRecipe.parse(String(Files.readAllBytes(sidecar), StandardCharsets.UTF_8))
    }

    private fun hash(original: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(original).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object { const val SUFFIX = ".ordo-edit.json" }
}

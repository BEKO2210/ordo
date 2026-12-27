/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.vault

import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java8.nio.file.Path
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ImageRecipeChanges
import me.zhanghai.android.files.editor.image.readRecipeFile
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.util.stackTraceWithoutMessages

/**
 * What still names the file at [path] once it is in the vault. Collected before the move, so that [kept] goes into the
 * vault together with the file; [remove] takes away only what is in there, and only once the file itself is gone.
 * [putBackTraces] is the way back. No trace is worth failing a move for: one that stays is logged, without the name.
 */
internal class VaultTraces(private val path: Path) {
    val kept = LinkedHashMap<String, String>()

    /** Files that went into the vault with this one. */
    val removedFiles = mutableSetOf<Path>()

    private val removals = mutableListOf<() -> Unit>()

    init {
        if (path.isLinuxPath) {
            attempt(::collectEdit)
        }
    }

    fun remove() = removals.forEach { attempt(it) }

    private fun collectEdit() {
        val picture = File(path.toString())
        for ((key, file) in editFiles(picture)) {
            if (!file.exists()) continue
            val text = readRecipeFile(file.toPath())
            // No text of ours, so the vault would not get all of it.
            if (!file.holds(text)) throw IOException("Not an edit")
            kept[key] = text
            removals += {
                // Not with java.nio, which a cancelled job interrupts: the picture is gone by now.
                if (!file.holds(text)) throw IOException("The edit was saved again meanwhile")
                if (file.parentFile == picture.parentFile) {
                    val sibling = path.resolveSibling(file.name)
                    sibling.delete()
                    removedFiles.add(sibling)
                } else if (!file.delete()) {
                    throw IOException("Cannot delete the edit")
                }
            }
        }
    }
}

private fun attempt(action: () -> Unit) {
    try {
        action()
    } catch (e: Exception) {
        Log.w("VaultTraces", "Not done for a file of the vault: ${e.stackTraceWithoutMessages()}")
    }
}

/** The edit of a picture and the one an older Ordo could not read (EditRecipeStore), by their key in [VaultTraces.kept]. */
internal val VAULT_EDIT_ENDINGS =
    mapOf("edit" to EditRecipeStore.SUFFIX, "edit.bak" to "${EditRecipeStore.SUFFIX}.bak")

private fun editFiles(picture: File): Map<String, File> {
    val store = EditRecipeStore(File(application.noBackupFilesDir, "image-edit-recipes").toPath())
    val edit = store.sidecarFor(picture.toPath()).toFile()
    return VAULT_EDIT_ENDINGS.mapValues { File(edit.path.removeSuffix(EditRecipeStore.SUFFIX) + it.value) }
}

private fun File.holds(text: String): Boolean =
    isFile && length() == text.toByteArray().size.toLong() && readText() == text

/** Whether an edit already lies where the one in [kept] would go with its picture at [picturePath]. */
internal fun isEditPlaceTaken(kept: Map<String, String>, picturePath: String): Boolean =
    VAULT_EDIT_ENDINGS.any { (key, ending) ->
        kept[key]?.let { text -> File(picturePath + ending).let { it.exists() && !it.holds(text) } } == true
    }

/** After [file] came out of the vault; may run again after a failure. The vault's copy must stay until this is through. */
@Throws(IOException::class)
internal fun putBackTraces(kept: Map<String, String>, file: File) {
    if (kept.keys.any { it in VAULT_EDIT_ENDINGS }) {
        for ((key, edit) in editFiles(file)) {
            val text = kept[key] ?: continue
            if (edit.holds(text)) continue
            edit.parentFile!!.mkdirs()
            if (!edit.createNewFile()) throw FileAlreadyExistsException(edit)
            try {
                FileOutputStream(edit).use {
                    it.write(text.toByteArray())
                    it.fd.sync()
                }
            } catch (e: IOException) {
                edit.delete()
                throw e
            }
        }
        // File lists and the gallery may have shown the picture before its edit was there.
        ImageRecipeChanges.notifyChanged()
    }
}

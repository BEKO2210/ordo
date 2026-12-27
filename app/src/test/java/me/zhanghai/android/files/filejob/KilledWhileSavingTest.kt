/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.graphics.Bitmap
import java.io.File
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.editor.image.BitmapRecipeRenderer
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ImageExportFormat
import me.zhanghai.android.files.editor.image.RotateOperation
import me.zhanghai.android.files.editor.image.freeExportFile
import me.zhanghai.android.files.vault.Vault
import me.zhanghai.android.files.viewer.audio.CoverChange
import me.zhanghai.android.files.viewer.audio.PlaylistStore
import me.zhanghai.android.files.viewer.audio.SongTagIo
import me.zhanghai.android.files.viewer.audio.TagChanges
import me.zhanghai.android.files.viewer.audio.TagField
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.GraphicsMode

/** What Ordo writes beside the file jobs, killed at every step: the old or the new file, and nothing left behind. */
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KilledWhileSavingTest : KillTestBase() {
    /** [action] leaves the old or the new content of [file], whichever it is. */
    private fun assertOldOrNew(file: File, precious: List<ByteArray> = emptyList(), action: () -> Unit) {
        val old = file.takeIf { it.exists() }?.readBytes()
        action()
        val new = file.readBytes()
        if (old == null) file.delete() else file.writeBytes(old)
        val rules = Rules(precious, listOfNotNull(old, new), check = { files ->
            "$file is gone".takeIf { old != null && file.path !in files }
        })
        killAtEveryStep(rules, false, action)
        if (old == null) file.delete() else file.writeBytes(old)
        killAtEveryStep(rules, true, action)
    }

    @Test
    fun aPlaylist() {
        val store = PlaylistStore(File(storage, "Music/Playlists"))
        store.write("Mix.m3u8", listOf("/a.mp3"))
        assertOldOrNew(File(store.dir, "Mix.m3u8")) { store.write("Mix.m3u8", listOf("/a.mp3", "/b.mp3")) }
    }

    @Test
    fun theEditOfAPicture() {
        val picture = put(storage, "a.jpg")
        val store = EditRecipeStore(File(application.noBackupFilesDir, "image-edit-recipes").toPath())
        fun save(quarterTurns: Int) = store.save(picture.toPath(), EditRecipe(listOf(RotateOperation(quarterTurns))))
        save(1)
        assertOldOrNew(File(storage, "a.jpg" + EditRecipeStore.SUFFIX), listOf(picture.readBytes())) { save(2) }
    }

    @Test
    fun theTagsOfASong() {
        val song = File(storage, "song.mp3")
        song.writeBytes(javaClass.getResourceAsStream("/tags/song.mp3")!!.use { it.readBytes() })
        assertOldOrNew(song) {
            SongTagIo.write(
                song, TagChanges(mapOf(TagField.TITLE to "New"), CoverChange.Keep), File(application.cacheDir, "tags")
            )
        }
        assertEquals("New", SongTagIo.read(song)[TagField.TITLE])
    }

    @Test
    fun theCopyOfAnEditedPicture() {
        val bitmap = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888)
        val picture = File(storage, "a.jpg")
        picture.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        fun export() = BitmapRecipeRenderer.write(
            bitmap, picture, freeExportFile(storage, "a", "jpg"), ImageExportFormat.JPEG
        )
        assertOldOrNew(File(storage, "a-bearbeitet.jpg"), listOf(picture.readBytes())) { export() }
    }

    /** The edit comes out of the vault with its picture and must be whole, or the picture cannot be edited any more. */
    @Test
    fun aPictureWithItsEditOutOfTheVault() {
        val picture = put(storage, "a.jpg")
        val store = EditRecipeStore(File(application.noBackupFilesDir, "image-edit-recipes").toPath())
        val edit = store.save(picture.toPath(), EditRecipe(listOf(RotateOperation(1)))).toFile()
        val contents = listOf(picture, edit).map { it.readBytes() }
        MoveToVaultJob(listOf(picture.linux)).runJobOk()
        assertTrue(!edit.exists())
        killAtEveryStep(Rules(contents.take(1), contents.drop(1), check = { files ->
            // In the vault it lies in the information of the picture.
            "the edit is gone".takeIf { edit.path !in files && Vault.store.entries().none { "edit" in Vault.store.kept(it) } }
        })) { RestoreVaultJob(Vault.store.entries()).runJobOk() }
        assertTrue(edit.exists())
    }
}

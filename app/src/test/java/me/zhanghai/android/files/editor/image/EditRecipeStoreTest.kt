/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import me.zhanghai.android.files.testing.NoJournal
import me.zhanghai.android.files.testing.DiskSteps
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Before
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class EditRecipeStoreTest {
    @get:Rule val noJournal = NoJournal()
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Before
    fun setUp() = useRobolectricApplication()

    @Test
    fun writableOriginalGetsAtomicSiblingWithoutChangingOriginal() {
        val directory = temporaryFolder.newFolder("pictures")
        val original = directory.resolve("image.jpg").also { it.writeBytes(byteArrayOf(1, 2, 3)) }
        val privateDirectory = temporaryFolder.newFolder("private").toPath()
        val store = EditRecipeStore(privateDirectory)
        val recipe = EditRecipe(listOf(ExposureOperation(1f)))

        val sidecar = store.save(original.toPath(), recipe)

        assertEquals("image.jpg.ordo-edit.json", sidecar.fileName.toString())
        assertTrue(sidecar.toFile().isFile)
        assertArrayEquals(byteArrayOf(1, 2, 3), original.readBytes())
        assertEquals(recipe.toJson(), store.load(original.toPath())!!.recipe.toJson())
    }

    @Test
    fun renameMovesTheSidecarWithThePicture() {
        val directory = temporaryFolder.newFolder("pictures")
        val original = directory.resolve("a.jpg").also { it.writeBytes(byteArrayOf(1)) }
        val store = EditRecipeStore(temporaryFolder.newFolder("private").toPath())
        val recipe = EditRecipe(listOf(ExposureOperation(1f)))
        store.save(original.toPath(), recipe)
        directory.resolve("a.jpg.ordo-edit.json.bak").writeText("older")
        val renamed = directory.resolve("b.jpg").toPath()
        store.rename(original.toPath(), renamed) { java.nio.file.Files.move(original.toPath(), renamed) }

        assertFalse(directory.resolve("a.jpg.ordo-edit.json").exists())
        assertFalse(directory.resolve("a.jpg.ordo-edit.json.bak").exists())
        assertEquals(recipe.toJson(), store.load(renamed)!!.recipe.toJson())
        assertEquals("older", directory.resolve("b.jpg.ordo-edit.json.bak").readText())
    }

    @Test
    fun renamingOntoTheSameRecipeKeepsItActive() {
        val directory = temporaryFolder.newFolder("same")
        val original = directory.resolve("Photo.jpg").apply { writeText("picture") }
        val renamed = directory.resolve("photo.jpg")
        val store = EditRecipeStore(temporaryFolder.newFolder("same-private").toPath())
        val recipe = EditRecipe(listOf(ExposureOperation(1f)))
        val sidecar = store.save(original.toPath(), recipe)
        java.nio.file.Files.move(original.toPath(), renamed.toPath())
        val alias = directory.resolve("photo.jpg" + EditRecipeStore.SUFFIX).toPath()
        java.nio.file.Files.createLink(alias, sidecar)

        store.moveBeside(original.toPath(), renamed.toPath())

        assertEquals(recipe, store.load(renamed.toPath())!!.recipe)
        assertFalse(directory.resolve("photo.jpg" + EditRecipeStore.SUFFIX + ".bak").exists())
    }

    @Test
    fun renamePreservesEveryExistingBackupAndBothOldRecipes() {
        val directory = temporaryFolder.newFolder("occupied")
        val original = directory.resolve("a.jpg").apply { writeText("picture") }
        val renamed = directory.resolve("b.jpg")
        val store = EditRecipeStore(temporaryFolder.newFolder("occupied-private").toPath())
        val recipe = EditRecipe(listOf(ExposureOperation(1f)))
        store.save(original.toPath(), recipe)
        directory.resolve("a.jpg" + EditRecipeStore.SUFFIX + ".bak").writeText("source backup")
        directory.resolve("b.jpg" + EditRecipeStore.SUFFIX).writeText("destination recipe")
        directory.resolve("b.jpg" + EditRecipeStore.SUFFIX + ".bak").writeText("destination backup")
        directory.resolve("b.jpg" + EditRecipeStore.SUFFIX + ".bak.1").writeText("older backup")
        java.nio.file.Files.move(original.toPath(), renamed.toPath())

        store.moveBeside(original.toPath(), renamed.toPath())

        assertEquals(recipe, store.load(renamed.toPath())!!.recipe)
        assertEquals("destination backup", directory.resolve("b.jpg" + EditRecipeStore.SUFFIX + ".bak").readText())
        assertEquals("older backup", directory.resolve("b.jpg" + EditRecipeStore.SUFFIX + ".bak.1").readText())
        assertEquals("destination recipe", directory.resolve("b.jpg" + EditRecipeStore.SUFFIX + ".bak.2").readText())
        assertEquals("source backup", directory.resolve("b.jpg" + EditRecipeStore.SUFFIX + ".bak.3").readText())
    }

    @Test
    fun renameKeepsARecipeBackupEvenWhenTheActiveRecipeIsGone() {
        val directory = temporaryFolder.newFolder("backup-only")
        val original = directory.resolve("a.jpg").apply { writeText("picture") }
        val renamed = directory.resolve("b.jpg")
        val backup = directory.resolve("a.jpg" + EditRecipeStore.SUFFIX + ".bak").apply { writeText("older") }
        val store = EditRecipeStore(temporaryFolder.newFolder("backup-only-private").toPath())
        java.nio.file.Files.move(original.toPath(), renamed.toPath())

        store.moveBeside(original.toPath(), renamed.toPath())

        assertFalse(backup.exists())
        assertEquals("older", directory.resolve("b.jpg" + EditRecipeStore.SUFFIX + ".bak").readText())
        assertEquals(null, store.load(renamed.toPath()))
    }

    @Test
    fun aPictureWithAVeryLongNameKeepsItsEditInOrdo() {
        val directory = temporaryFolder.newFolder("pictures")
        val original = directory.resolve("ü".repeat(125) + ".jpg").also { it.writeBytes(byteArrayOf(1, 2, 3)) }
        val privateDirectory = temporaryFolder.newFolder("private").toPath()
        val store = EditRecipeStore(privateDirectory)
        val recipe = EditRecipe(listOf(ExposureOperation(1f)))

        assertEquals(privateDirectory, store.save(original.toPath(), recipe).parent)

        assertEquals(recipe.toJson(), store.load(original.toPath())!!.recipe.toJson())
        assertEquals(listOf(original.name), directory.list()!!.toList())

        // Renamed, it keeps the edit: under another long name, then under a short one.
        val long = directory.resolve("ö".repeat(125) + ".jpg")
        store.rename(original.toPath(), long.toPath()) { assertTrue(original.renameTo(long)) }
        assertEquals(recipe.toJson(), store.load(long.toPath())!!.recipe.toJson())
        val short = directory.resolve("kurz.jpg")
        store.rename(long.toPath(), short.toPath()) { assertTrue(long.renameTo(short)) }
        assertEquals(recipe.toJson(), store.load(short.toPath())!!.recipe.toJson())
        assertEquals(0, privateDirectory.toFile().list()!!.size)
    }

    @Test
    fun takingBackEveryEditLeavesNoFileBehind() {
        val directory = temporaryFolder.newFolder("pictures")
        val original = directory.resolve("image.jpg").also { it.writeBytes(byteArrayOf(1, 2, 3)) }
        val store = EditRecipeStore(temporaryFolder.newFolder("private").toPath())
        store.save(original.toPath(), EditRecipe(listOf(ExposureOperation(1f))))

        store.save(original.toPath(), EditRecipe(emptyList()))

        assertEquals(listOf("image.jpg"), directory.list()!!.toList())
        assertEquals(null, store.load(original.toPath()))
        // Nothing saved before, nothing to take back.
        store.save(original.toPath(), EditRecipe(emptyList()))
        assertEquals(listOf("image.jpg"), directory.list()!!.toList())
    }

    @Test
    fun takingBackEveryEditKeepsTheBackupOfAnUnreadableOne() {
        val directory = temporaryFolder.newFolder("pictures")
        val original = directory.resolve("image.jpg").also { it.writeBytes(byteArrayOf(1, 2, 3)) }
        directory.resolve("image.jpg.ordo-edit.json").writeText("from a newer version")

        EditRecipeStore(temporaryFolder.newFolder("private").toPath())
            .save(original.toPath(), EditRecipe(emptyList()), keepBackup = true)

        assertEquals("from a newer version", directory.resolve("image.jpg.ordo-edit.json.bak").readText())
        assertFalse(directory.resolve("image.jpg.ordo-edit.json").exists())
    }

    @Test
    fun aFileWithTheTemporaryNameIsNotWrittenOver() {
        val directory = temporaryFolder.newFolder("pictures")
        val original = directory.resolve("image.jpg").also { it.writeBytes(byteArrayOf(1, 2, 3)) }
        val foreign = directory.resolve("image.jpg.ordo-edit.json.tmp").also { it.writeText("mine") }

        val sidecar = EditRecipeStore(temporaryFolder.newFolder("private").toPath())
            .save(original.toPath(), EditRecipe(listOf(ExposureOperation(1f))))

        assertEquals("mine", foreign.readText())
        assertEquals(setOf(original.name, foreign.name, sidecar.fileName.toString()), directory.list()!!.toSet())
    }

    @Test(timeout = 10_000)
    fun readOnlyFolderKeepsRecipePrivateAndFindsLegacyContentNamedOnes() {
        val directory = temporaryFolder.newFolder("readonly")
        val original = directory.resolve("image.jpg").also { it.writeBytes(byteArrayOf(4, 5, 6)) }
        val other = directory.resolve("other.jpg").also { it.writeBytes(byteArrayOf(7)) }
        val privateDirectory = temporaryFolder.newFolder("private-ro").toPath()
        // A recipe saved privately by an earlier version, named by the picture's SHA-256.
        val legacyName = java.security.MessageDigest.getInstance("SHA-256").digest(byteArrayOf(4, 5, 6))
            .joinToString("") { "%02x".format(it) } + EditRecipeStore.SUFFIX
        val recipe = EditRecipe(listOf(ExposureOperation(1f)))
        privateDirectory.resolve(legacyName).toFile().writeText(recipe.toJson())
        directory.setWritable(false)
        try {
            val store = EditRecipeStore(privateDirectory)

            assertEquals(recipe, store.load(original.toPath())!!.recipe)
            // Found once by content, then renamed: no later lookup reads the picture.
            assertFalse(privateDirectory.resolve(legacyName).toFile().exists())
            assertEquals(recipe, store.load(original.toPath())!!.recipe)
            assertEquals(null, store.load(other.toPath()))

            val saved = store.save(other.toPath(), recipe)
            assertEquals(privateDirectory, saved.parent)
            assertEquals(saved, store.find(other.toPath(), readLegacy = false))
        } finally {
            directory.setWritable(true)
        }
    }

    @Test(timeout = 10_000)
    fun saveOfADeletedPictureFailsWithoutWritingASidecar() {
        val directory = temporaryFolder.newFolder("deleted")
        val original = directory.resolve("gone.jpg")
        val store = EditRecipeStore(temporaryFolder.newFolder("private-deleted").toPath())

        assertThrows(java.nio.file.NoSuchFileException::class.java) {
            store.save(original.toPath(), EditRecipe(listOf(ExposureOperation(1f))))
        }
        assertFalse(directory.resolve("gone.jpg.ordo-edit.json").exists())
    }

    @Test(timeout = 10_000)
    fun replacingAnUnreadableRecipeKeepsABackup() {
        val directory = temporaryFolder.newFolder("damaged")
        val original = directory.resolve("image.jpg").also { it.writeBytes(byteArrayOf(1)) }
        val sidecar = directory.resolve("image.jpg.ordo-edit.json").also { it.writeText("{\"version\":9}") }
        val store = EditRecipeStore(temporaryFolder.newFolder("private-damaged").toPath())
        assertThrows(IllegalArgumentException::class.java) { store.load(original.toPath()) }

        store.save(original.toPath(), EditRecipe(listOf(ExposureOperation(1f))), keepBackup = true)

        assertEquals("{\"version\":9}", directory.resolve("image.jpg.ordo-edit.json.bak").readText())
        assertEquals(EditRecipe(listOf(ExposureOperation(1f))), store.load(original.toPath())!!.recipe)
        assertTrue(sidecar.isFile)
    }

    @Test
    fun oversizedRecipeFileIsRefusedUnread() {
        val directory = temporaryFolder.newFolder("big")
        val original = directory.resolve("image.jpg").also { it.writeBytes(byteArrayOf(1)) }
        directory.resolve("image.jpg.ordo-edit.json").writeBytes(ByteArray((MAX_RECIPE_FILE_BYTES + 1).toInt()) { ' '.code.toByte() })
        val store = EditRecipeStore(temporaryFolder.newFolder("private-big").toPath())
        assertThrows(IllegalArgumentException::class.java) { store.load(original.toPath()) }
    }
    @Test
    fun aStoppedRenameNeverPublishesARecipeBeforeItsPicture() {
        val directory = temporaryFolder.newFolder("stopped-rename")
        val original = directory.resolve("a.jpg").apply { writeText("picture") }
        val renamed = directory.resolve("b.jpg")
        val store = EditRecipeStore(temporaryFolder.newFolder("stopped-private").toPath())
        val recipe = EditRecipe(listOf(ExposureOperation(1f)))
        val sidecar = store.save(original.toPath(), recipe)

        assertThrows(java.io.IOException::class.java) {
            store.rename(original.toPath(), renamed.toPath()) {
                assertFalse(directory.resolve("b.jpg" + EditRecipeStore.SUFFIX).exists())
                throw java.io.IOException("Rename refused")
            }
        }

        assertEquals("picture", original.readText())
        assertEquals(recipe.toJson(), sidecar.toFile().readText())
        assertFalse(renamed.exists())
        assertFalse(directory.resolve("b.jpg" + EditRecipeStore.SUFFIX).exists())
    }

    @Test
    fun failureToMoveARecipeAfterThePictureRenameDoesNotReportTheRenameAsFailed() {
        val directory = temporaryFolder.newFolder("recipe-failure")
        val original = directory.resolve("a.jpg").apply { writeText("picture") }
        val renamed = directory.resolve("b.jpg")
        val store = EditRecipeStore(temporaryFolder.newFolder("failure-private").toPath())
        val recipe = EditRecipe(listOf(ExposureOperation(1f)))
        val sidecar = store.save(original.toPath(), recipe)
        val destination = directory.resolve("b.jpg" + EditRecipeStore.SUFFIX).toPath()
        var failed = false
        DiskSteps.watch({ call ->
            if (call.method == "fs.UnixNativeDispatcher.rename" && call.toString().contains(destination.toString())) {
                assertEquals("picture", renamed.readText())
                failed = true
                call.fail(java.io.IOException("Read only"))
            }
        }) {
            store.rename(original.toPath(), renamed.toPath()) { assertTrue(original.renameTo(renamed)) }
        }

        assertTrue(failed)
        assertEquals("picture", renamed.readText())
        assertFalse(original.exists())
        assertEquals(recipe.toJson(), sidecar.toFile().readText())
        assertFalse(destination.toFile().exists())
    }

    @Test
    fun aRecipeIsStillFoundWhenTheFolderBecomesReadOnly() {
        val directory = temporaryFolder.newFolder("changed-permissions")
        val original = directory.resolve("image.jpg").apply { writeText("picture") }
        val store = EditRecipeStore(temporaryFolder.newFolder("changed-private").toPath())
        val recipe = EditRecipe(listOf(ExposureOperation(1f)))
        store.save(original.toPath(), recipe)
        directory.setWritable(false)
        try {
            assertEquals(recipe, store.load(original.toPath())!!.recipe)
        } finally {
            directory.setWritable(true)
        }
    }

    @Test
    fun aPrivateRecipeIsStillFoundWhenTheFolderBecomesWritable() {
        val directory = temporaryFolder.newFolder("now-writable")
        val original = directory.resolve("image.jpg").apply { writeText("picture") }
        val store = EditRecipeStore(temporaryFolder.newFolder("was-private").toPath())
        val recipe = EditRecipe(listOf(ExposureOperation(1f)))
        directory.setWritable(false)
        try {
            store.save(original.toPath(), recipe)
        } finally {
            directory.setWritable(true)
        }
        assertEquals(recipe, store.load(original.toPath())!!.recipe)
    }

    @Test
    fun aDirectoryOrDanglingLinkAtTheRecipePathIsAnErrorRatherThanNoEdit() {
        val original = temporaryFolder.newFile("photo.jpg")
        val sidecar = original.toPath().resolveSibling(original.name + EditRecipeStore.SUFFIX)
        val store = EditRecipeStore(temporaryFolder.newFolder("invalid-private").toPath())
        java.nio.file.Files.createDirectory(sidecar)
        assertThrows(java.io.IOException::class.java) { store.load(original.toPath()) }
        java.nio.file.Files.delete(sidecar)
        java.nio.file.Files.createSymbolicLink(sidecar, sidecar.resolveSibling("missing"))
        assertThrows(java.io.IOException::class.java) { store.load(original.toPath()) }
    }


    @Test
    fun aPrivateRecipeIsFoundThroughALinkedFolder() {
        val folder = temporaryFolder.newFolder("linked-real")
        val original = folder.resolve("a".repeat(250) + ".jpg").apply { writeText("picture") }
        val link = temporaryFolder.root.resolve("linked").toPath()
        java.nio.file.Files.createSymbolicLink(link, folder.toPath())
        val store = EditRecipeStore(temporaryFolder.newFolder("linked-private").toPath())
        val recipe = EditRecipe(listOf(ExposureOperation(1f)))
        store.save(original.toPath(), recipe)

        assertEquals(recipe, store.load(link.resolve(original.name))!!.recipe)
    }
}

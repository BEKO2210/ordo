/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.net.Uri
import android.os.Looper
import android.system.OsConstants
import java.io.File
import java.io.IOException
import java.util.Random
import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.analysis.ScannedFile
import me.zhanghai.android.files.analysis.StorageAnalysis
import me.zhanghai.android.files.ai.CommandRunner
import me.zhanghai.android.files.ai.CommandFiles
import me.zhanghai.android.files.ai.CommandPlan
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.backup.BACKUP_VAULT_FOLDER
import me.zhanghai.android.files.backup.BackupStatus
import me.zhanghai.android.files.backup.BackupStatusLiveData
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ExposureOperation
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.provider.archive.ArchiveFileSystemProvider
import me.zhanghai.android.files.provider.archive.createArchiveRootPath
import me.zhanghai.android.files.provider.common.cleanUpLeftOverPartFiles
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.putBackReplacedFiles
import me.zhanghai.android.files.provider.linux.SyscallLog
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import me.zhanghai.android.files.testing.DiskSteps
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.trash.TrashEntry
import me.zhanghai.android.files.vault.Vault
import me.zhanghai.android.libarchive.Archive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowToast

class ImageFileUnitJobTest : KillTestBase() {
    private val recipes: EditRecipeStore
        get() = EditRecipeStore(File(RuntimeEnvironment.getApplication().noBackupFilesDir, "image-edit-recipes").toPath())

    private val edit = byteArrayOf(0, -1, 3, 10, 123, 34)
    private val backup = byteArrayOf(-2, 0, 9)

    private fun picture(parent: File, name: String = "p.jpg", privately: Boolean = false, text: String = "picture"): File {
        val picture = file(name, text, parent).apply { setLastModified(TIME) }
        val recipe = if (privately) recipes.privateSidecarFor(picture.toPath()) else recipes.sidecarFor(picture.toPath())
        recipe.parent.toFile().mkdirs()
        recipe.toFile().writeBytes(edit + text.toByteArray())
        File(recipe.toString() + ".bak").writeBytes(backup + text.toByteArray())
        return picture
    }

    private fun assertUnit(picture: File, text: String = "picture", message: String = picture.path) {
        assertEquals(message, text, picture.readText())
        val files = recipes.filesFor(picture.toPath())
        assertEquals(message, setOf("", ".bak"), files.keys)
        assertArrayEquals(message, edit + text.toByteArray(), files.getValue("").toFile().readBytes())
        assertArrayEquals(message, backup + text.toByteArray(), files.getValue(".bak").toFile().readBytes())
    }

    private fun replacing() = ScriptedPrompts().apply {
        answerConflicts(FileJobConflictAction.MERGE_OR_REPLACE, true)
    }

    private fun key(file: File): Any = checkNotNull(java.nio.file.Files.readAttributes(
        file.toPath(), java.nio.file.attribute.BasicFileAttributes::class.java
    ).fileKey())

    @Test
    fun sameVolumeMovesAndReplacementsKeepThePictureInode() {
        for (privately in listOf(false, true)) {
            val source = picture(dir("inode-$privately", storage), privately = privately)
            val original = key(source)
            val destination = dir("inode-moved-$privately", storage)
            MoveFileJob(listOf(source.linux), destination.linux).runJobOk()
            val moved = File(destination, source.name)
            assertEquals(original, key(moved))
            assertUnit(moved)
            val target = picture(dir("inode-replaced-$privately", storage), privately = !privately, text = "old")
            val prompts = MoveFileJob(listOf(moved.linux), target.parentFile!!.linux).runJobOk(replacing())
            assertEquals(1, prompts.conflicts.size)
            assertEquals(original, key(target))
            assertUnit(target)
            RenameFileJob(target.linux, "final.jpg").runJobOk()
            val renamed = File(target.parentFile, "final.jpg")
            assertEquals(original, key(renamed))
            assertUnit(renamed)
        }
    }

    @Test
    fun trashWithNoSpaceForAnyDataWriteKeepsThePictureAndItsOrigin() {
        for (privately in listOf(false, true)) for (links in listOf(false, true)) {
            val source = picture(dir("full-$privately-$links", storage), privately = privately)
            val original = key(source)
            val saved = recipes.filesFor(source.toPath()).mapValues { key(it.value.toFile()) }
            var writes = 0
            SyscallLog.before = { call ->
                if (!links && call.startsWith("link ")) throw SyscallException("link", OsConstants.EPERM)
            }
            try {
                DiskSteps.watch({ call ->
                    if (call.method.endsWith(".write")) {
                        ++writes
                        call.fail(IOException("ENOSPC"))
                    }
                }) { DeleteFileJob(listOf(source.linux)).runJobOk() }
            } finally {
                SyscallLog.before = {}
            }
            assertTrue(writes > 0)
            assertFalse(source.exists())
            startAgain()
            putBackReplacedFiles()
            val entry = Trash.entries().single { it.originalPath == source.path }
            assertEquals(original, key(entry.file))
            assertEquals(saved, recipes.filesFor(entry.file.toPath()).mapValues { key(it.value.toFile()) })
            assertUnit(entry.file)
            assertTrue(Trash.scan().orphans.isEmpty())
            RestoreTrashJob(listOf(entry)).runJobOk()
            assertFalse(entry.infoFile.exists())
            assertEquals(original, key(source))
            assertUnit(source)
        }
    }

    @Test
    fun aKillBetweenRecipeAndPictureRenamesOnAFullVolumeIsRecoverable() {
        class Killed : Error()
        for (privately in listOf(false, true)) {
            val source = picture(dir("killed-full-$privately", storage), privately = privately)
            val target = File(source.parentFile, "after.jpg")
            SyscallLog.before = { call ->
                if (call.startsWith("link ")) throw SyscallException("link", OsConstants.EPERM)
                if (call == "rename ${source.path} -> ${target.path}") throw Killed()
            }
            try {
                org.junit.Assert.assertThrows(Killed::class.java) {
                    DiskSteps.watch({ call ->
                        if (call.method.endsWith(".write")) call.fail(IOException("ENOSPC"))
                    }) { RenameFileJob(source.linux, target.name).runJobOk() }
                }
            } finally {
                SyscallLog.before = {}
            }
            startAgain()
            putBackReplacedFiles()
            assertUnit(source)
            assertFalse(target.exists())
            RenameFileJob(source.linux, target.name).runJobOk()
            assertUnit(target)
        }
    }

    @Test
    fun aKillAfterThePictureRenameOnAFullVolumeLeavesNoEditAtTheOldName() {
        class Killed : Error()
        for (privately in listOf(false, true)) {
            val source = picture(dir("after-full-$privately", storage), privately = privately)
            val old = recipes.filesFor(source.toPath()).values.toList()
            val target = File(source.parentFile, "after.jpg")
            SyscallLog.before = { call ->
                if (call.startsWith("fsync ") && target.exists()) throw Killed()
            }
            try {
                org.junit.Assert.assertThrows(Killed::class.java) {
                    DiskSteps.watch({ call ->
                        if (call.method.endsWith(".write")) call.fail(IOException("ENOSPC"))
                    }) { RenameFileJob(source.linux, target.name).runJobOk() }
                }
            } finally {
                SyscallLog.before = {}
            }
            startAgain()
            putBackReplacedFiles()
            assertUnit(target)
            assertFalse(source.exists())
            assertTrue(old.none { it.toFile().exists() })
            assertFalse(application.noBackupFilesDir.list()!!.any { it.startsWith("pending-recipe-") })
        }
    }

    @Test
    fun replacementNeverShowsTheIncomingRecipeBesideTheReplacedPicture() {
        for (privately in listOf(false, true)) {
            val source = picture(dir("publish-$privately", storage), privately = privately, text = "new")
            val target = picture(dir("prior-$privately", storage), privately = !privately, text = "old")
            val states = DiskSteps(listOf(storage, application.noBackupFilesDir)).record {
                MoveFileJob(listOf(source.linux), target.parentFile!!.linux).runJobOk(replacing())
            }
            for (state in states) {
                state.putBack()
                for (file in target.parentFile!!.listFiles().orEmpty().toList() + source) {
                    if (file.isFile && file.name.endsWith(".jpg")) file.setLastModified(TIME)
                }
                if (target.exists()) assertUnit(target, target.readText(), state.before)
                startAgain()
                putBackReplacedFiles()
                assertUnit(target, target.readText(), state.before)
                if (source.exists()) assertUnit(source, "new", state.before)
            }
            assertUnit(target, "new")
        }
    }

    @Test
    fun failedRenameRemovesOnlyTheNewRecipesAndCanBeRetried() {
        for (privately in listOf(false, true)) {
            val source = picture(dir("retry-$privately", storage), privately = privately)
            val target = File(source.parentFile, "again.jpg")
            val suffix = EditRecipeStore.SUFFIX
            val orphan = File(target.path + suffix).apply { writeText("from an earlier attempt") }
            var tried = false
            SyscallLog.before = { call ->
                if (call == "rename ${source.path} -> ${target.path}") {
                    tried = true
                    assertFalse(target.exists())
                    assertArrayEquals(edit + "picture".toByteArray(), orphan.readBytes())
                    throw SyscallException("rename", OsConstants.EIO)
                }
            }
            try {
                RenameFileJob(source.linux, target.name).runJobOk(ScriptedPrompts().apply {
                    answerErrors(FileJobErrorAction.NEGATIVE)
                })
            } finally {
                SyscallLog.before = {}
            }
            assertTrue(tried)
            assertUnit(source)
            assertFalse(target.exists())
            assertFalse(orphan.exists())
            assertFalse(File(orphan.path + ".bak").exists())
            assertEquals("from an earlier attempt", File(orphan.path + ".bak.1").readText())
            RenameFileJob(source.linux, target.name).runJobOk()
            assertUnit(target)
        }
    }

    @Test
    fun noOrphanBecomesTheArrivingPicturesEditOrBackup() {
        for (privately in listOf(false, true)) for (operation in listOf("copy", "move", "restore")) {
            val source = picture(dir("incoming-$operation-$privately", storage), privately = privately)
            val destination = dir("orphan-$operation-$privately", storage)
            val target = File(destination, source.name)
            val base = target.path + EditRecipeStore.SUFFIX
            File(base).writeText("old")
            File("$base.bak").writeText("older")
            File("$base.bak.1").writeText("oldest")
            val privateFile = recipes.privateSidecarFor(target.toPath(), source.toPath()).toFile()
            privateFile.parentFile!!.mkdirs()
            privateFile.writeText("old private")
            when (operation) {
                "copy" -> CopyFileJob(listOf(source.linux), destination.linux).runJobOk()
                "move" -> MoveFileJob(listOf(source.linux), destination.linux).runJobOk()
                else -> {
                    val entry = Trash.moveToTrashEntry(source.linux)
                    RestoreTrashJob(listOf(TrashEntry(entry.id, entry.root, target.path, entry.deletedAt))).runJobOk()
                }
            }
            assertUnit(target)
            assertEquals("oldest", File("$base.bak.1").readText())
            assertEquals("old", File("$base.bak.2").readText())
            assertEquals("older", File("$base.bak.3").readText())
            assertEquals("old private", File(privateFile.path + ".bak.1").readText())
        }
    }

    @Test
    fun extractingAPictureSetsAsideAnOrphanEvenWithoutAnIncomingEdit() {
        runCatching { FileSystemProvider.installProvider(ArchiveFileSystemProvider) }
        val archive = File(folder.root, "orphan.zip")
        archive.writeBytes(zipBytes("p.jpg" to "picture"))
        val target = dir("extracted", storage)
        val orphan = file("p.jpg${EditRecipeStore.SUFFIX}", "prior", target)
        val picture = File(target, "p.jpg")
        val content = file("original", "picture", folder.root)
        content.setLastModified(java.util.zip.ZipFile(archive).use { it.getEntry("p.jpg").time })
        val hidden = recipes.privateSidecarFor(picture.toPath(), content.toPath()).toFile()
        hidden.parentFile!!.mkdirs()
        hidden.writeText("old private")
        CopyFileJob(listOf(archive.linux.createArchiveRootPath().resolve("p.jpg")), target.linux).runJobOk()
        assertEquals("old private", File(hidden.path + ".bak.1").readText())
        assertEquals("picture", picture.readText())
        assertTrue(recipes.filesFor(picture.toPath()).isEmpty())
        assertEquals("prior", File(orphan.path + ".bak.1").readText())
    }

    @Test
    fun anEditSavedWhilePictureBytesAreInFlightReachesTheCopy() {
        for (privately in listOf(false, true)) for (move in listOf(false, true)) {
            val name = if (privately) "a".repeat(242) + ".jpg" else "new.jpg"
            val source = file(name, "picture", dir("saving-$privately-$move", storage))
            val destination = dir("saved-$privately-$move", card)
            val recipe = EditRecipe(listOf(ExposureOperation(1f)))
            var saved = false
            SyscallLog.before = { call ->
                if (!saved && call.startsWith("sendfile")) {
                    assertFalse(Thread.holdsLock(EditRecipeStore.operationLock))
                    saved = true
                    val save = java.util.concurrent.FutureTask { recipes.save(source.toPath(), recipe) }
                    Thread(save).start()
                    save.get(10, java.util.concurrent.TimeUnit.SECONDS)
                }
            }
            try {
                if (move) MoveFileJob(listOf(source.linux), destination.linux).runJobOk()
                else CopyFileJob(listOf(source.linux), destination.linux).runJobOk()
            } finally {
                SyscallLog.before = {}
            }
            assertTrue(saved)
            assertEquals(!move, source.exists())
            assertEquals(recipe, recipes.load(File(destination, name).toPath())!!.recipe)
        }
    }

    @Test
    fun aSlowProviderDoesNotBlockTheEditorForPicturesOrVideos() {
        for (name in listOf("a.jpg", "a.mp4")) {
            val source = file(name, "bytes", storage)
            val target = dir("remote-$name", card)
            val foreign = NioTestFileSystem()
            var checked = false
            foreign.beforeCreate = {
                assertFalse(Thread.holdsLock(EditRecipeStore.operationLock))
                checked = true
            }
            CopyFileJob(listOf(source.linux), foreign.path(target)).runJobOk()
            assertTrue(checked)
            assertEquals("bytes", File(target, name).readText())
            var deleted = false
            foreign.beforeDelete = {
                assertFalse(Thread.holdsLock(EditRecipeStore.operationLock))
                deleted = true
            }
            DeleteFileJob(listOf(foreign.path(File(target, name))), permanently = true).runJobOk()
            assertTrue(deleted)
        }
    }

    @Test
    fun copiesCarryBothOpaqueFilesAndSelectingThemAddsNoConflict() {
        for (privately in listOf(false, true)) {
            val source = picture(dir("copy-$privately", storage), privately = privately)
            val selected = listOf(source.linux) + recipes.filesFor(source.toPath()).values
                .filter { it.parent == source.parentFile!!.toPath() }.map { Paths.get(it.toString()) }
            val target = dir("copied-$privately", card)
            CopyFileJob(selected, target.linux).runJobOk()
            assertUnit(source)
            assertUnit(File(target, source.name))
            CopyFileJob(listOf(source.linux), source.parentFile!!.linux).runJobOk()
            assertUnit(File(source.parentFile, "p (1).jpg"))
        }
    }

    @Test
    fun recursiveCopyAndBothMovePathsCarryPrivateAndAdjacentRecipes() {
        for (privately in listOf(false, true)) {
            val source = dir("album-$privately", storage)
            picture(dir("inside", source), privately = privately)
            val target = dir("albums-$privately", card)
            CopyFileJob(listOf(source.linux), target.linux).runJobOk()
            assertUnit(File(target, "${source.name}/inside/p.jpg"))
            MoveFileJob(listOf(source.linux), dir("same-volume-$privately", storage).linux).runJobOk()
            val moved = File(storage, "same-volume-$privately/${source.name}")
            assertUnit(File(moved, "inside/p.jpg"))
            MoveFileJob(listOf(moved.linux), target.linux).runJobOk(replacing())
            assertFalse(moved.exists())
            assertUnit(File(target, "${source.name}/inside/p.jpg"))
        }
    }

    @Test
    fun movingAFolderAlsoRekeysAPrivateRecipeHiddenByASidecar() {
        val album = dir("shadowed-private", storage)
        val source = picture(album)
        val hidden = recipes.privateSidecarFor(source.toPath()).toFile()
        hidden.parentFile!!.mkdirs()
        hidden.writeText("earlier private edit")
        val destination = dir("shadowed-destination", storage)
        MoveFileJob(listOf(album.linux), destination.linux).runJobOk()
        val moved = File(destination, "${album.name}/${source.name}")
        assertUnit(moved)
        assertEquals("earlier private edit", recipes.privateSidecarFor(moved.toPath()).toFile().readText())
        assertFalse(hidden.exists())
    }

    @Test
    fun replaceRemovesTheTargetsOldEditEvenWhenTheIncomingPictureHasNone() {
        for (privately in listOf(false, true)) {
            val target = picture(dir("replace-$privately", card), privately = privately, text = "old")
            val oldRecipes = recipes.filesFor(target.toPath()).values.toList()
            val source = file("p.jpg", "new", dir("incoming-$privately", storage))
            CopyFileJob(listOf(source.linux), target.parentFile!!.linux).runJobOk(replacing())
            assertEquals("new", target.readText())
            assertTrue(recipes.filesFor(target.toPath()).isEmpty())
            assertTrue(oldRecipes.none { it.toFile().exists() })
        }
    }

    @Test
    fun deletingOrReplacingALinkDoesNotTakeTheReferencedPicturesPrivateEdit() {
        val original = picture(dir("link-original", storage), privately = true)
        val links = dir("links", card)
        val link = File(links, "alias.jpg")
        java.nio.file.Files.createSymbolicLink(link.toPath(), original.toPath())
        DeleteFileJob(listOf(link.linux), permanently = true).runJobOk()
        assertUnit(original)
        java.nio.file.Files.createSymbolicLink(link.toPath(), original.toPath())
        val incoming = file(link.name, "different", dir("link-replacement", storage))
        CopyFileJob(listOf(incoming.linux), links.linux).runJobOk(replacing())
        assertEquals("different", link.readText())
        assertUnit(original)
    }

    @Test
    fun aReplacementThatCannotKeepTheOldRecipeDoesNotTouchTheOldPicture() {
        for (privately in listOf(false, true)) {
            val source = picture(dir("replace-fail-source-$privately", storage), text = "new")
            val target = picture(dir("replace-fail-target-$privately", card), privately = privately, text = "old")
            SyscallLog.before = { call ->
                if (call.startsWith("open exclusively ") && ".ordo-bak-" in call) {
                    throw SyscallException("open", OsConstants.ENOSPC)
                }
            }
            try {
                CopyFileJob(listOf(source.linux), target.parentFile!!.linux).runJobOk(replacing().apply {
                    answerErrors(FileJobErrorAction.NEGATIVE)
                })
            } finally {
                SyscallLog.before = {}
            }
            assertUnit(target, "old")
            assertUnit(source, "new")
        }
    }

    @Test
    fun replacementJournalAlwaysKeepsTheOldPictureWithItsOwnRecipe() {
        for (privately in listOf(false, true)) {
            val source = picture(dir("replace-matrix-source-$privately", storage), privately = privately, text = "new")
            val target = picture(dir("replace-matrix-target-$privately", card), privately = privately, text = "old")
            val disk = DiskSteps(listOf(storage, card, application.noBackupFilesDir), powerCut = true)
            val states = disk.record { CopyFileJob(listOf(source.linux), target.parentFile!!.linux).runJobOk(replacing()) }
            for ((step, state) in states.withIndex()) {
                state.putBack()
                val oldPictures = target.parentFile!!.listFiles().orEmpty().filter { it.isFile && it.readText() == "old" }
                (oldPictures + source + target).filter { it.isFile }.forEach { it.setLastModified(TIME) }
                assertUnit(source, "new", "step=$step before=${state.before}")
                if (oldPictures.isNotEmpty()) assertTrue("old unit step=$step before=${state.before}", oldPictures.any {
                    runCatching { assertUnit(it, "old"); true }.getOrDefault(false)
                })
                startAgain()
                putBackReplacedFiles()
                cleanUpLeftOverPartFiles()
                if (target.isFile && target.readText() == "old") assertUnit(target, "old")
            }
            assertUnit(target, "new")
        }
    }

    @Test
    fun commandUndoOfCopyMoveAndDeleteKeepsTheEdit() {
        for (privately in listOf(false, true)) {
            val root = dir("undo-$privately", storage)
            val source = picture(dir("source", root), privately = privately)
            val destination = dir("destination", root)
            val runner = CommandRunner(
                root, false,
                trash = { image -> CommandRunner.Trashed(image, Trash.moveToTrashEntry(image.linux)) },
                untrash = { saved ->
                    val job = RestoreTrashJob(listOf(saved.handle as TrashEntry))
                    job.runJobOk()
                    job.restoredPaths.isNotEmpty()
                },
                trashEnabled = { false }, transfer = ImageFileUnits::transferLocal,
                deleteFile = ImageFileUnits::deleteLocal
            )
            for (action in listOf("copy", "move", "delete")) {
                val journal = runner.run(
                    CommandPlan(action, "source", "destination"), source.parentFile!!, destination,
                    listOf(source), emptyMap(), CommandFiles.snapshot(listOf(source))
                )
                assertEquals(action, 1, journal.done)
                assertEquals(action, 1, runner.undo(journal))
                assertUnit(source)
                assertTrue(destination.listFiles().orEmpty().isEmpty())
            }
        }
    }

    @Test
    fun undoKeepsACopyEditedDuringThePictureComparison() {
        for (name in listOf("p.jpg", "a".repeat(242) + ".jpg")) {
            val root = dir("undo-${name.length}", storage)
            val source = file(name, "picture", dir("source", root))
            val destination = dir("destination", root)
            val runner = CommandRunner(root, false, trash = { null }, untrash = { false },
                trashEnabled = { false }, transfer = ImageFileUnits::transferLocal, deleteFile = ImageFileUnits::deleteLocal)
            val journal = runner.run(CommandPlan("copy", "source", "destination"), source.parentFile!!, destination,
                listOf(source), emptyMap(), CommandFiles.snapshot(listOf(source)))
            val copy = journal.placed.single().to
            val latest = EditRecipe(listOf(ExposureOperation(1f)))
            var saved = false
            DiskSteps.watch({ call ->
                if (!saved && call.toString().startsWith("io.FileInputStream.read(65536 bytes")) {
                    assertFalse(Thread.holdsLock(EditRecipeStore.operationLock))
                    recipes.save(copy.toPath(), latest)
                    saved = true
                }
            }) { assertEquals(0, runner.undo(journal)) }
            assertTrue(saved)
            assertEquals("picture", copy.readText())
            assertEquals(latest, recipes.load(copy.toPath())!!.recipe)
        }
    }

    @Test
    fun aTargetThatRefusesSidecarsUsesPrivateStorage() {
        for (privately in listOf(false, true)) {
            val source = picture(dir("fallback-source-$privately", storage), privately = privately)
            val destination = dir("fallback-target-$privately", card)
            SyscallLog.before = { call ->
                if (call.startsWith("open exclusively ") && destination.path in call && "ordo-edit" in call) {
                    throw SyscallException("open", OsConstants.EACCES)
                }
            }
            try {
                MoveFileJob(listOf(source.linux), destination.linux).runJobOk()
            } finally {
                SyscallLog.before = {}
            }
            val target = File(destination, source.name)
            assertUnit(target)
            assertFalse(source.exists())
            assertTrue(recipes.filesFor(target.toPath()).values.all { it.parent.toFile() ==
                File(RuntimeEnvironment.getApplication().noBackupFilesDir, "image-edit-recipes") })
        }
    }

    @Test
    fun privateAndBinaryEditsGoIntoAndOutOfTheVault() {
        for (privately in listOf(false, true)) {
            val source = picture(dir("vault-$privately", storage), privately = privately)
            MoveToVaultJob(listOf(source.linux)).runJobOk()
            assertFalse(source.exists())
            val entry = Vault.store.entries().single()
            RestoreVaultJob(listOf(entry)).runJobOk()
            assertUnit(source)
            assertTrue(Vault.store.entries().isEmpty())
        }
    }

    @Test
    fun trashRestoreConflictPermanentDeleteAndExpiryTreatTheRecipesAsPayload() {
        for (privately in listOf(false, true)) {
            val source = picture(dir("trash-$privately", storage), privately = privately)
            val oldRecipes = recipes.filesFor(source.toPath()).values.toList()
            DeleteFileJob(listOf(source.linux)).runJobOk()
            val entry = Trash.entries().single { it.originalPath == source.path }
            assertUnit(entry.file)
            assertTrue(Trash.scan().orphans.isEmpty())
            assertTrue(oldRecipes.none { it.toFile().exists() })
            source.writeText("taken")
            val restore = RestoreTrashJob(listOf(entry))
            restore.runJob()
            shadowOf(Looper.getMainLooper()).idle()
            ShadowToast.reset()
            assertEquals("taken", source.readText())
            val restored = restore.restoredPaths.single().toFile()
            assertUnit(restored)
            val restoredRecipes = recipes.filesFor(restored.toPath()).values.toList()
            DeleteFileJob(listOf(restored.linux), permanently = true).runJobOk()
            assertFalse(restored.exists())
            assertTrue(restoredRecipes.none { it.toFile().exists() })
            source.delete()
            picture(source.parentFile!!, privately = privately)
            DeleteFileJob(listOf(source.linux)).runJobOk()
            val expired = Trash.entries().single { it.originalPath == source.path }
            me.zhanghai.android.files.settings.Settings.TRASH_RETENTION_DAYS.putValue("1")
            Trash.purgeExpired(expired.deletedAt + 2 * 86_400_000L)
            assertFalse(expired.file.exists())
            assertTrue(ImageFileUnits.endings.none { File(expired.file.path + it).exists() })
        }
    }

    @Test
    fun renameBatchAndLongNamesKeepTheEditWithoutChangingPictureBytes() {
        for (privately in listOf(false, true)) {
            val parent = dir("rename-$privately", storage)
            val images = (0..2).map { picture(parent, "$it.jpg", privately) }
            for ((index, image) in images.withIndex()) RenameFileJob(image.linux, "renamed-$index.jpg").runJobOk()
            for (index in images.indices) assertUnit(File(parent, "renamed-$index.jpg"))
            val longName = "ü".repeat(125) + ".jpg"
            RenameFileJob(File(parent, "renamed-0.jpg").linux, longName).runJobOk()
            assertUnit(File(parent, longName))
            assertEquals(2, recipes.filesFor(File(parent, longName).toPath()).size)
        }
    }

    @Test
    fun replacingThroughAnotherProviderCannotDeleteTheOnlyPicture() {
        for (privately in listOf(false, true)) {
            val source = picture(dir("alias-$privately", storage), privately = privately)
            val original = key(source)
            val foreign = fs.path(source)
            for ((from, to) in listOf(source.linux to foreign, foreign to source.linux)) {
                org.junit.Assert.assertThrows(java8.nio.file.FileSystemException::class.java) {
                    from.moveTo(to, java8.nio.file.StandardCopyOption.REPLACE_EXISTING)
                }
                assertEquals(original, key(source))
                assertUnit(source)
                assertFalse(source.parentFile!!.list()!!.any { ".ordo-part" in it || ".ordo-bak" in it })
            }
        }
    }

    @Test
    fun aForeignTargetThatRejectsARecipeKeepsTheMoveSourceAndReportsTheCopy() {
        for (privately in listOf(false, true)) {
            val source = picture(dir("refused-$privately", storage), privately = privately)
            val target = dir("refused-$privately", card)
            val foreign = NioTestFileSystem()
            foreign.beforeCreate = { path ->
                if ("ordo-edit" in path.fileName.toString()) throw IOException("No room for a second file")
            }
            val result = MoveFileJob(listOf(source.linux), foreign.path(target)).runJob()
            assertNotNull(result)
            assertUnit(source)
            assertEquals("picture", File(target, source.name).readText())
            ShadowToast.reset()
        }
    }

    @Test
    fun aFailureOnOnlyTheBackupRecipeStillKeepsTheWholeMoveSource() {
        for (privately in listOf(false, true)) {
            val source = picture(dir("backup-failure-$privately", storage), privately = privately)
            val destination = dir("backup-failure-$privately", card)
            val foreign = NioTestFileSystem()
            foreign.beforeCreate = { path ->
                if (EditRecipeStore.SUFFIX + ".bak" in path.fileName.toString()) throw IOException("Full")
            }
            assertNotNull(MoveFileJob(listOf(source.linux), foreign.path(destination)).runJob())
            assertUnit(source)
            assertEquals("picture", File(destination, source.name).readText())
            assertArrayEquals(edit + "picture".toByteArray(),
                File(destination, source.name + EditRecipeStore.SUFFIX).readBytes())
            ShadowToast.reset()
        }
    }

    @Test
    fun foreignRoundTripKeepsOpaqueRecipesByteForByte() {
        for (privately in listOf(false, true)) {
            val source = picture(dir("foreign-$privately", storage), privately = privately)
            val target = dir("foreign-$privately", card)
            val foreign = NioTestFileSystem()
            CopyFileJob(listOf(source.linux), foreign.path(target)).runJobOk()
            val returned = dir("returned-$privately", storage)
            CopyFileJob(listOf(foreign.path(File(target, source.name))), returned.linux).runJobOk()
            assertUnit(File(returned, source.name))
        }
    }

    @Test
    fun duplicateSearchNeverOffersAnEditedPictureForDeletion() {
        for (privately in listOf(false, true)) {
            val parent = dir("duplicates-$privately", storage)
            val edited = picture(parent, privately = privately)
            val plain = file("twin.jpg", "picture", parent)
            val files = listOf(edited, plain).map { ScannedFile(it.path, it.length(), it.lastModified()) }
            assertTrue(StorageAnalysis.duplicates(files).isEmpty())
        }
    }

    @Test
    fun uneditedPicturesAndOtherFilesAddNoTargetAccessesOrContentReads() {
        picture(dir("unrelated-private-edit", storage), privately = true)
        val source = dir("plain-files", storage)
        val files = (0 until 10_000).map { index -> file("$index.${if (index % 2 == 0) "jpg" else "txt"}", "data", source) }
        val foreign = NioTestFileSystem()
        var targetChecks = 0
        foreign.wrapAttributes = { ++targetChecks; it }
        val baseline = dir("plain-baseline", card)
        ImageFileUnits.withoutRecipes {
            CopyFileJob(files.map { it.linux }, foreign.path(baseline)).runJobOk()
        }
        val expectedChecks = targetChecks
        val expectedReads = SyscallLog.calls.count { it.startsWith("open ${source.path}/") }
        SyscallLog.calls.clear()
        targetChecks = 0
        val destination = dir("plain-copied", card)
        CopyFileJob(files.map { it.linux }, foreign.path(destination)).runJobOk()
        assertEquals(expectedChecks, targetChecks)
        assertEquals(expectedReads, SyscallLog.calls.count { it.startsWith("open ${source.path}/") })
        assertEquals(files.size, destination.listFiles()!!.size)
        for (original in files) assertEquals(original.readText(), File(destination, original.name).readText())
    }

    @Test
    fun singlePictureZipDoesNotAddAnUnselectedRecipe() {
        val source = picture(dir("zip", storage))
        val zip = File(card, "single.zip")
        ArchiveFileJob(listOf(source.linux), zip.linux, Archive.FORMAT_ZIP, Archive.FILTER_NONE, null).runJobOk()
        assertEquals(setOf(source.name), unzip(zip).keys)
        val all = File(card, "selected.zip")
        ArchiveFileJob(
            listOf(source.linux) + recipes.filesFor(source.toPath()).values.map { Paths.get(it.toString()) },
            all.linux, Archive.FORMAT_ZIP, Archive.FILTER_NONE, null
        ).runJobOk()
        assertEquals(3, unzip(all).size)
    }

    @Test
    fun aSelectedFolderAddsPrivateAndAdjacentRecipesToTheZip() {
        for (privately in listOf(false, true)) {
            val parent = dir("zip-folder-$privately", storage)
            val image = picture(parent, privately = privately)
            val target = File(card, "folder-$privately.zip")
            ArchiveFileJob(listOf(parent.linux), target.linux, Archive.FORMAT_ZIP, Archive.FILTER_NONE, null).runJobOk()
            java.util.zip.ZipFile(target).use { zip ->
                val prefix = "${parent.name}/${image.name}"
                assertArrayEquals(edit + "picture".toByteArray(),
                    zip.getInputStream(zip.getEntry(prefix + EditRecipeStore.SUFFIX)).use { it.readBytes() })
                assertArrayEquals(backup + "picture".toByteArray(),
                    zip.getInputStream(zip.getEntry(prefix + EditRecipeStore.SUFFIX + ".bak")).use { it.readBytes() })
            }
            assertUnit(image)
        }
    }

    @Test
    fun copyingToAForeignTargetThatRejectsRecipesReportsTheProblemAndKeepsTheOriginal() {
        for (privately in listOf(false, true)) {
            val source = picture(dir("copy-warning-$privately", storage), privately = privately)
            val destination = dir("copy-warning-$privately", card)
            val foreign = NioTestFileSystem()
            foreign.beforeCreate = { if ("ordo-edit" in it.fileName.toString()) throw IOException("Full") }
            val job = CopyFileJob(listOf(source.linux), foreign.path(destination))
            val prompts = ScriptedPrompts()
            assertNotNull(job.runJob(prompts))
            assertTrue(prompts.errors.isEmpty())
            assertTrue(prompts.conflicts.isEmpty())
            assertEquals("picture", File(destination, source.name).readText())
            assertUnit(source)
            ShadowToast.reset()
        }
    }

    @Test
    fun restoreLongPrivateRecipeAndConflictingEditKeepsBothPictures() {
        val name = "a".repeat(246) + ".jpg"
        val source = File(folder.root, "private.zip")
        source.writeBytes(zipBytes(
            "$BACKUP_VAULT_FOLDER/" to null, "Photos/$name" to "picture",
            "Photos/$name${EditRecipeStore.SUFFIX}" to "opaque", "Photos/$name${EditRecipeStore.SUFFIX}.bak" to "backup"
        ))
        val job = RestoreBackupJob(Uri.fromFile(source), null, 3, 19, 0)
        BackupStatusLiveData.value = BackupStatus.RestoreRunning(job.id, 0, null)
        job.runJob()
        shadowOf(Looper.getMainLooper()).idle()
        val result = BackupStatusLiveData.value as BackupStatus.RestoreDone
        assertEquals(0, result.failed)
        val image = File(storage, "Photos/$name")
        assertEquals("opaque", recipes.filesFor(image.toPath()).getValue("").toFile().readText())
        assertEquals("backup", recipes.filesFor(image.toPath()).getValue(".bak").toFile().readText())
    }

    @Test
    fun moveByCopyAndRestoreSurviveEveryDiskStep() {
        for (privately in listOf(false, true)) {
            for (powerCut in listOf(false, true)) {
                val source = picture(dir("matrix-$privately-$powerCut", storage), privately = privately)
                val target = dir("matrix-$privately-$powerCut", card)
                checkEveryStep(source, File(target, source.name), powerCut) {
                    MoveFileJob(listOf(source.linux), target.linux).runJobOk()
                }
                val restored = File(target, source.name)
                val back = dir("restore-matrix-$privately-$powerCut", storage)
                MoveFileJob(listOf(restored.linux), back.linux).runJobOk()
                val image = File(back, source.name)
                DeleteFileJob(listOf(image.linux)).runJobOk()
                val entry = Trash.entries().single { it.originalPath == image.path }
                checkEveryStep(entry.file, image, powerCut) { RestoreTrashJob(listOf(entry)).runJobOk() }
            }
        }
    }

    private fun checkEveryStep(source: File, target: File, powerCut: Boolean, action: () -> Unit) {
        val disk = DiskSteps(listOf(storage, card, application.noBackupFilesDir), powerCut)
        val states = disk.record(action)
        for ((index, state) in states.withIndex()) {
            state.putBack()
            for (image in listOf(source, target)) if (image.isFile) image.setLastModified(TIME)
            startAgain()
            putBackReplacedFiles()
            cleanUpLeftOverPartFiles()
            assertTrue("step $index before ${state.before}, private/power cut=$powerCut", listOf(source, target).any {
                runCatching { assertUnit(it); true }.getOrDefault(false)
            })
        }
        assertUnit(target)
    }

    @Test
    fun threeHundredSeededOperationSequencesKeepEachPictureWithItsEdit() {
        val random = Random(SEED)
        repeat(300) { sequence ->
            val root = dir("property-$sequence", storage)
            val active = linkedMapOf<File, String>()
            val trashed = linkedMapOf<TrashEntry, String>()
            repeat(3) { index ->
                val value = "picture-$sequence-$index"
                val image = picture(dir("start-$index", root), privately = sequence % 2 == 0, text = value)
                active[image] = value
            }
            repeat(12) { step ->
                val message = "seed=$SEED sequence=$sequence step=$step"
                try {
                    if (active.isEmpty() || random.nextInt(6) == 5 && trashed.isNotEmpty()) {
                        val (entry, value) = trashed.entries.first()
                        val job = RestoreTrashJob(listOf(entry))
                        job.runJob()
                        active[job.restoredPaths.single().toFile()] = value
                        trashed.remove(entry)
                        shadowOf(Looper.getMainLooper()).idle()
                        ShadowToast.reset()
                    } else {
                        val (source, value) = active.entries.elementAt(random.nextInt(active.size))
                        when (random.nextInt(5)) {
                            0 -> {
                                val destination = dir("copy-$step", root)
                                CopyFileJob(listOf(source.linux), destination.linux).runJobOk()
                                active[File(destination, source.name)] = value
                            }
                            1 -> {
                                val destination = dir("move-$step", root)
                                MoveFileJob(listOf(source.linux), destination.linux).runJobOk()
                                active.remove(source)
                                active[File(destination, source.name)] = value
                            }
                            2 -> {
                                val name = "renamed-$step.jpg"
                                RenameFileJob(source.linux, name).runJobOk()
                                active.remove(source)
                                active[File(source.parentFile, name)] = value
                            }
                            3 -> {
                                DeleteFileJob(listOf(source.linux)).runJobOk()
                                trashed[Trash.entries().single { it.originalPath == source.path }] = value
                                active.remove(source)
                            }
                            4 -> {
                                val destination = dir("replace-$step", root)
                                picture(destination, source.name, sequence % 2 != 0, "old-$step")
                                CopyFileJob(listOf(source.linux), destination.linux).runJobOk(replacing())
                                active[File(destination, source.name)] = value
                            }
                        }
                    }
                    active.forEach { (image, value) -> assertUnit(image, value, message) }
                    trashed.forEach { (entry, value) -> assertUnit(entry.file, value, message) }
                } catch (failure: Throwable) {
                    throw AssertionError(message, failure)
                }
            }
            DeleteFileJob(active.keys.map { it.linux } + trashed.keys.map { it.file.linux }, permanently = true).runJobOk()
        }
    }

    companion object {
        private const val TIME = 1_800_000_000_000L
        private const val SEED = 0x4F52444FL
    }
}

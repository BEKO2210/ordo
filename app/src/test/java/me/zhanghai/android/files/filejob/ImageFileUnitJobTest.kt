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
import java8.nio.file.StandardCopyOption
import me.zhanghai.android.files.R
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.provider.document.DocumentMoveTest
import me.zhanghai.android.files.provider.document.createDocumentTreeRootPath
import me.zhanghai.android.files.provider.linux.LinuxCopyMove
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
    fun aDocumentMoveToLocalStorageAsksForSpaceAndShowsTransferProgress() {
        val testAuthority = "me.zhanghai.android.files.test.photos"
        val provider = org.robolectric.Robolectric.buildContentProvider(DocumentMoveTest.FolderProvider::class.java)
            .create(android.content.pm.ProviderInfo().apply {
                authority = testAuthority
                exported = true
                grantUriPermissions = true
            }).get()
        provider.root = card
        val root = android.provider.DocumentsContract.buildTreeDocumentUri(testAuthority, "/").createDocumentTreeRootPath()
        val picture = file("from-cloud.jpg", "picture", card)
        val source = root.resolve(picture.name)
        val destination = dir("documents", storage)
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
        provider.reportedSize = destination.usableSpace + 1_000_000L
        MoveFileJob(listOf(source), destination.linux).runJobOk(prompts)
        assertEquals(listOf(application.getString(R.string.file_job_space_title)), prompts.errors)
        assertTrue(picture.exists())
        assertTrue(destination.list()!!.isEmpty())
        provider.reportedSize = null
        val texts = recordNotificationTexts()
        val move = MoveFileJob(listOf(source), destination.linux)
        move.runJobOk()
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(6))
        val moved = application.resources.getQuantityString(R.plurals.file_job_done_moved_format, 1, 1)
        assertTrue(moved in move.summary().orEmpty())
        assertTrue(application.getString(R.string.file_job_move_notification_title_one_format,
            picture.name, destination.name) in texts)
        assertFalse(picture.exists())
        assertEquals("picture", File(destination, picture.name).readText())
    }

    @Test
    fun deletingAPictureNamedFolderLeavesBothNeighboursAlone() {
        for (local in listOf(true, false)) {
            val parent = dir("neighbours-$local", storage)
            val album = dir("trip.jpg", parent)
            val neighbours = ImageFileUnits.endings.map { file(album.name + it, "keep$it", parent) }
            val files = listOf(album) + neighbours
            val paths = files.map { if (local) it.linux else fs.path(it) }
            assertEquals(files, ImageFileUnits.withoutCompanionFiles(files))
            assertEquals(paths, ImageFileUnits.withoutCompanions(paths))
            DeleteFileJob(listOf(paths.first()), permanently = true).runJobOk()
            assertFalse(album.exists())
            neighbours.zip(ImageFileUnits.endings).forEach { (file, ending) ->
                assertEquals("keep$ending", file.readText())
            }
        }
    }

    @Test
    fun anArchiveIncludesTheIndependentFileBesideAPictureNamedFolder() {
        val parent = dir("album", storage)
        val album = dir("trip.jpg", parent)
        val neighbour = file(album.name + EditRecipeStore.SUFFIX, "keep", parent)
        val zip = File(card, "album.zip")
        ArchiveFileJob(listOf(parent.linux), zip.linux, Archive.FORMAT_ZIP, Archive.FILTER_NONE, null).runJobOk()
        assertEquals("keep", unzip(zip)["${parent.name}/${neighbour.name}"])
    }

    @Test
    fun deletingADirectoryLinkOrBrokenLinkKeepsBothNeighbours() {
        for (broken in listOf(false, true)) {
            val parent = dir("links-$broken", storage)
            val target = File(parent, "folder")
            if (!broken) target.mkdir()
            val link = File(parent, "trip.jpg")
            java.nio.file.Files.createSymbolicLink(link.toPath(), target.toPath())
            val neighbours = ImageFileUnits.endings.map { file(link.name + it, "keep$it", parent) }
            DeleteFileJob(listOf(link.linux), permanently = true).runJobOk()
            assertFalse(java.nio.file.Files.isSymbolicLink(link.toPath()))
            neighbours.zip(ImageFileUnits.endings).forEach { (file, ending) ->
                assertEquals("keep$ending", file.readText())
            }
            assertEquals(!broken, target.isDirectory)
        }
    }

    @Test
    fun aSelectedRecipeNamedFolderCopiesInEitherOrder() {
        val image = file("a.jpg", "picture", storage)
        val album = dir(image.name + EditRecipeStore.SUFFIX, storage)
        file("nested/proof", "keep", album)
        val files = listOf(image, album)
        for (order in listOf(files, files.reversed())) {
            val target = dir("copy-${order.first().name}", card)
            CopyFileJob(order.map { it.linux }, target.linux).runJobOk()
            assertEquals("picture", File(target, image.name).readText())
            assertEquals("keep", File(target, "${album.name}/nested/proof").readText())
            assertEquals(order, ImageFileUnits.withoutCompanionFiles(order))
        }
    }

    @Test
    fun providerOnlyRecipesCopyWithSelectionAndFolder() {
        val album = dir("album", storage)
        val image = picture(album)
        val alias = "/data/provider-only"
        SyscallLog.onlyForTheProvider = mapOf(alias to album.path)
        val parent = Paths.get(alias)
        val selected = album.list()!!.map { parent.resolve(it) }
        val destination = dir("selected", card)
        CopyFileJob(selected, destination.linux).runJobOk()
        assertUnit(File(destination, image.name))
        CopyFileJob(listOf(parent), card.linux).runJobOk()
        assertUnit(File(card, "provider-only/${image.name}"))
        assertUnit(image)
    }

    @Test
    fun copyingAForeignPictureNamedFolderNeverSetsAsideANeighbour() {
        val album = dir("trip.jpg", card)
        for (denied in listOf(false, true)) {
            val parent = dir("destination-$denied", storage)
            val target = File(parent, album.name)
            val neighbour = file(album.name + EditRecipeStore.SUFFIX, "independent", parent)
            val source = fs.path(album)
            if (denied) {
                org.junit.Assert.assertThrows(IOException::class.java) {
                    ImageFileUnits.transfer(source, target.linux, false, emptyArray()) { throw IOException("Denied") }
                }
            } else CopyFileJob(listOf(source), parent.linux).runJobOk()
            assertEquals(!denied, target.isDirectory)
            assertEquals("independent", neighbour.readText())
            assertFalse(File(neighbour.path + ".bak.1").exists())
        }
    }

    @Test
    fun deletingAPictureLeavesALinkInPlaceOfItsRecipe() {
        val picture = file("trip.jpg", "picture", storage)
        val other = file("other", "keep", storage)
        val link = File(picture.path + EditRecipeStore.SUFFIX)
        java.nio.file.Files.createSymbolicLink(link.toPath(), other.toPath())
        picture.linux.delete()
        assertFalse(picture.exists())
        assertTrue(java.nio.file.Files.isSymbolicLink(link.toPath()))
        assertEquals("keep", other.readText())
    }

    @Test
    fun aForeignFolderNamedLikeAPictureIsMovedWithItsChildren() {
        val album = dir("trip.jpg", card)
        picture(album)
        MoveFileJob(listOf(fs.path(album)), storage.linux).runJobOk()
        assertFalse(album.exists())
        assertUnit(File(storage, "trip.jpg/p.jpg"))
    }

    @Test
    fun aServerMovesItsOwnPictureAndRecipesWithoutOpeningThem() {
        val source = picture(dir("server", card))
        val target = picture(dir("server-other", card), text = "old")
        fs.beforeRead = { throw AssertionError("Downloaded $it") }
        fs.path(source).moveTo(fs.path(target), StandardCopyOption.REPLACE_EXISTING)
        assertUnit(target)
        val renamed = File(target.parentFile, "new.jpg")
        fs.path(target).moveTo(fs.path(renamed), StandardCopyOption.ATOMIC_MOVE)
        assertUnit(renamed)
        assertFalse(source.exists())
        assertFalse(target.exists())
    }

    @Test
    fun aFailedServerRenameRestoresBothRecipesBeforeReturningTheOldPicture() {
        val source = picture(dir("server", card))
        val target = picture(dir("other", card), text = "old")
        fs.beforeRead = { throw AssertionError("Downloaded $it") }
        fs.beforeMove = { from, _ -> if (from == fs.path(source)) throw IOException("Disconnected") }
        org.junit.Assert.assertThrows(IOException::class.java) {
            fs.path(source).moveTo(fs.path(target), StandardCopyOption.REPLACE_EXISTING)
        }
        assertUnit(source)
        assertUnit(target, "old")
    }

    @Test
    fun anUnreadableEditRetainsItsSourceFolderAfterThePictureMoves() {
        val source = file("p.jpg", "picture", dir("server", card))
        val edit = file(source.name + EditRecipeStore.SUFFIX, "edit", source.parentFile!!)
        val target = File(dir("other", card), source.name)
        val path = fs.path(source)
        val errors = mutableListOf<IOException>()
        fs.beforeReadAttributes = { if (it == fs.path(edit)) throw IOException("Denied") }
        ImageFileUnits.reporting({ _, error -> errors.add(error) }) {
            path.moveTo(fs.path(target))
            assertTrue(ImageFileUnits.wasRetained(path))
        }
        assertEquals("Denied", errors.single().message)
        assertFalse(source.exists())
        assertEquals("picture", target.readText())
        assertEquals("edit", edit.readText())
    }

    @Test
    fun aFailedServerEditLeavesThePublishedPictureAloneAndContinues() {
        val source = picture(dir("server", card))
        val next = file("next.jpg", "next", source.parentFile!!)
        val destination = dir("other", card)
        val sidecar = File(source.path + EditRecipeStore.SUFFIX)
        fs.beforeMove = { from, _ ->
            if (from == fs.path(sidecar)) {
                assertFalse(source.exists())
                assertEquals("picture", File(destination, source.name).readText())
                throw IOException("Denied")
            }
        }
        assertEquals(application.getString(R.string.image_unit_incomplete),
            MoveFileJob(listOf(fs.path(source), fs.path(next)), fs.path(destination)).runJob())
        assertArrayEquals(edit + "picture".toByteArray(), sidecar.readBytes())
        assertEquals("next", File(destination, next.name).readText())
        assertArrayEquals(backup + "picture".toByteArray(), File(destination, sidecar.name + ".bak").readBytes())
    }

    @Test
    fun serverReplacementAttachesTheEditEvenWhenRemovingTheOldFilesFails() {
        for (move in listOf(true, false)) {
            val source = picture(dir("server-source-$move", card))
            val target = picture(dir("server-target-$move", card), text = "old")
            var refused = false
            fs.beforeDelete = { path ->
                if (".ordo-bak-" in path.fileName.toString()) {
                    refused = true
                    assertUnit(target)
                    throw IOException("Disconnected")
                }
            }
            val errors = mutableListOf<IOException>()
            ImageFileUnits.reporting({ _, error -> errors.add(error) }) {
                if (move) fs.path(source).moveTo(fs.path(target), StandardCopyOption.REPLACE_EXISTING)
                else fs.path(source).copyTo(fs.path(target), StandardCopyOption.REPLACE_EXISTING)
            }
            assertTrue(refused)
            assertEquals("Disconnected", errors.single().message)
            assertUnit(target)
            if (move) assertTrue(source.parentFile!!.list()!!.isEmpty()) else assertUnit(source)
        }
    }

    @Test
    fun aQuotaBoundaryOnTheSameDeviceFallsBackToCopyAndDelete() {
        for (privately in listOf(false, true)) {
            val source = picture(dir("quota-$privately", storage), privately = privately)
            val target = File(dir("media-$privately", storage), source.name)
            var denied = 0
            SyscallLog.before = { call ->
                if (call == "rename $source -> $target") {
                    ++denied
                    throw SyscallException("rename", OsConstants.EXDEV)
                }
            }
            try {
                MoveFileJob(listOf(source.linux), target.parentFile!!.linux).runJobOk()
            } finally {
                SyscallLog.before = {}
            }
            assertTrue(denied > 0)
            assertFalse(source.exists())
            assertUnit(target)
            assertEquals(3, target.parentFile!!.list()!!.size)
        }
    }

    @Test
    fun aProviderOnlyPictureStillMovesRenamesAndDeletes() {
        val root = dir("as-root", storage)
        val alias = "/data/only-root"
        SyscallLog.onlyForTheProvider = mapOf(alias to root.path)
        picture(dir("other", storage), privately = true)
        val source = file("image.jpg", "content", root)
        val path = Paths.get("$alias/image.jpg")
        RenameFileJob(path, "changed.jpg").runJobOk()
        assertFalse(source.exists())
        assertEquals("content", File(root, "changed.jpg").readText())
        MoveFileJob(listOf(Paths.get("$alias/changed.jpg")), card.linux).runJobOk()
        assertEquals("content", File(card, "changed.jpg").readText())
        source.writeText("other")
        DeleteFileJob(listOf(path), permanently = true).runJobOk()
        assertFalse(source.exists())
    }

    @Test
    fun anUnrelatedPrivateEditDoesNotWalkARenamedOrTrashedFolder() {
        val other = dir("album2", storage)
        val image = file("x".repeat(242) + ".jpg", "photo", other)
        val latest = EditRecipe(listOf(ExposureOperation(1f)))
        recipes.save(image.toPath(), latest)
        val album = dir("album", storage)
        file("keep.txt", "keep", dir("nested", album))
        val renamed = File(storage, "renamed")
        val visits = mutableListOf<String>()
        SyscallLog.before = { call ->
            if (call == "opendir $album" || call == "opendir $renamed") visits.add(call)
        }
        val entry = try {
            RenameFileJob(album.linux, renamed.name).runJobOk()
            Trash.moveToTrashEntry(renamed.linux)
        } finally {
            SyscallLog.before = {}
        }
        assertTrue(visits.toString(), visits.isEmpty())
        assertEquals("keep", File(entry.file, "nested/keep.txt").readText())
        assertEquals(latest, recipes.load(image.toPath())!!.recipe)
    }

    @Test
    fun aFolderRenameSetsAsideAPrivateEditAtTheFutureName() {
        val album = dir("album", storage)
        val source = file("photo.jpg", "picture", album)
        val target = File(storage, "renamed")
        val moved = File(target, source.name)
        val stranded = recipes.privateSidecarFor(moved.toPath(), source.toPath()).toFile()
        stranded.parentFile!!.mkdirs()
        stranded.writeText("other edit")
        album.linux.moveTo(target.linux)
        assertEquals("picture", moved.readText())
        assertTrue(recipes.filesFor(moved.toPath()).isEmpty())
        assertEquals("other edit", File(stranded.path + ".bak.1").readText())
    }

    @Test
    fun loadingAnOldPrivateEditIndexesItAndItsBackup() {
        val image = file("x".repeat(242) + ".jpg", "photo", dir("old", storage))
        val edit = EditRecipe(listOf(ExposureOperation(1f)))
        val saved = recipes.save(image.toPath(), edit).toFile()
        val index = application.getSharedPreferences("image-recipe-folders", 0)
        for (backupOnly in listOf(false, true)) {
            index.edit().clear().commit()
            if (backupOnly) assertTrue(saved.renameTo(File(saved.path + ".bak")))
            assertEquals(if (backupOnly) null else edit, recipes.load(image.toPath())?.recipe)
            assertTrue(index.contains(saved.name))
            checkUnrelatedRenames("loaded-$backupOnly", 0)
        }
    }

    @Test
    fun unknownPrivateKeysAreSearchedOnlyOncePerVolume() {
        val image = file("x".repeat(242) + ".jpg", "photo", dir("old", storage))
        val edit = EditRecipe(listOf(ExposureOperation(1f)))
        val saved = recipes.save(image.toPath(), edit).toFile()
        File(saved.parent, "k" + "0".repeat(64) + EditRecipeStore.SUFFIX).writeText("unplaced")
        application.getSharedPreferences("image-recipe-folders", 0).edit().clear().commit()
        checkUnrelatedRenames("unknown", 1)
        assertTrue(application.getSharedPreferences("image-recipe-folders", 0).contains(saved.name))
        image.parentFile!!.linux.moveTo(File(storage, "new").linux)
        assertEquals(edit, recipes.load(File(storage, "new/${image.name}").toPath())!!.recipe)
    }

    private fun checkUnrelatedRenames(name: String, expectedVisits: Int) {
        val album = dir(name, storage)
        file("nested/proof", "keep", album)
        val renamed = File(storage, "$name-again")
        var visits = 0
        SyscallLog.before = { if (it == "opendir $album" || it == "opendir $renamed") ++visits }
        try {
            RenameFileJob(album.linux, renamed.name).runJobOk()
            RenameFileJob(renamed.linux, album.name).runJobOk()
        } finally { SyscallLog.before = {} }
        assertEquals(expectedVisits, visits)
        assertEquals("keep", File(album, "nested/proof").readText())
    }

    @Test
    fun anUnindexedPrivateBackupStillFollowsItsFolder() {
        val album = dir("album", storage)
        val image = file("photo.jpg", "picture", dir("nested", album))
        val key = "${image.toPath().toRealPath()}\u0000${image.length()}\u0000${image.lastModified()}"
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val legacy = File(application.noBackupFilesDir, "image-edit-recipes/k$hash${EditRecipeStore.SUFFIX}.bak")
        legacy.parentFile!!.mkdirs()
        legacy.writeText("old backup")
        val target = File(storage, "renamed")
        album.linux.moveTo(target.linux)
        assertFalse(legacy.exists())
        val moved = File(target, "nested/photo.jpg")
        assertEquals("old backup", recipes.filesFor(moved.toPath()).getValue(".bak").toFile().readText())
    }

    @Test
    fun aFolderRenameSkipsUnreadableChildrenAndRepeatsAfterASave() {
        val album = dir("before", storage)
        val sealed = dir("sealed", album)
        file("unreadable.txt", "keep", sealed)
        picture(album, privately = true)
        val long = file("x".repeat(242) + ".jpg", "photo", album)
        val latest = EditRecipe(listOf(ExposureOperation(1f)))
        var saved = false
        SyscallLog.before = { call ->
            if (call == "opendir $album" && !saved) {
                assertFalse(LinuxCopyMove.nameLock.isHeldByCurrentThread)
                saved = true
                recipes.save(long.toPath(), latest)
            }
            if (call == "opendir $sealed") throw SyscallException("opendir", OsConstants.EACCES)
        }
        try {
            RenameFileJob(album.linux, "after").runJobOk()
        } finally {
            SyscallLog.before = {}
        }
        assertTrue(saved)
        assertFalse(album.exists())
        assertUnit(File(storage, "after/p.jpg"))
        assertEquals(latest, recipes.load(File(storage, "after/${long.name}").toPath())!!.recipe)
        assertEquals("keep", File(storage, "after/sealed/unreadable.txt").readText())
    }

    @Test
    fun aReservationMadeWhileStagingPrivateRecipesStopsTheFinalFolderRename() {
        val album = dir("album", storage)
        val picture = picture(album, privately = true)
        val reserved = File(album, "nested/new.jpg").toPath()
        val target = File(storage, "renamed")
        var staged = false
        SyscallLog.before = { call ->
            if (call.startsWith("sendfile") && !staged) {
                staged = true
                EditRecipeStore.replacing.add(reserved)
            }
        }
        try {
            org.junit.Assert.assertThrows(me.zhanghai.android.files.provider.common.FileInUseException::class.java) {
                album.linux.moveTo(target.linux)
            }
        } finally {
            SyscallLog.before = {}
            EditRecipeStore.replacing.remove(reserved)
        }
        assertTrue(staged)
        assertFalse(target.exists())
        assertUnit(picture)
    }

    @Test
    fun aFolderRenameFinishesWhileAnotherJobKeepsSavingEdits() {
        val album = dir("album", storage)
        picture(album, privately = true)
        val other = file("outside.jpg", "other", storage)
        val latest = EditRecipe(listOf(ExposureOperation(1f)))
        var walks = 0
        SyscallLog.before = { call ->
            if (call == "opendir $album") {
                ++walks
                if (!LinuxCopyMove.nameLock.isHeldByCurrentThread) {
                    val save = java.util.concurrent.FutureTask { recipes.save(other.toPath(), latest) }
                    Thread(save).start()
                    save.get(10, java.util.concurrent.TimeUnit.SECONDS)
                } else assertTrue(Thread.holdsLock(EditRecipeStore.operationLock))
            }
        }
        try {
            RenameFileJob(album.linux, "renamed").runJobOk()
        } finally {
            SyscallLog.before = {}
        }
        assertEquals(2, walks)
        assertEquals(latest, recipes.load(other.toPath())!!.recipe)
        assertUnit(File(storage, "renamed/p.jpg"))
        assertFalse(album.exists())
    }

    @Test
    fun aPrivateListingDuringSaveDoesNotHideTheFinishedEdit() {
        val source = file("x".repeat(242) + ".jpg", "photo", storage)
        val recipe = EditRecipe(listOf(ExposureOperation(1f)))
        var listed = false
        EditRecipeStore.cachingFiles {
            DiskSteps.watch({ call ->
                if (!listed && call.method == "io.FileDescriptor.sync") {
                    listed = true
                    assertTrue(recipes.filesFor(source.toPath()).isEmpty())
                }
            }) { recipes.save(source.toPath(), recipe) }
            assertTrue(listed)
            assertEquals(recipes.sidecarFor(source.toPath()), recipes.filesFor(source.toPath()).getValue(""))
        }
    }

    @Test
    fun fullPrivateStorageDoesNotBlockAnAlbumRenameOrDiscardItsRecipes() {
        val album = dir("album", storage)
        val source = picture(album, privately = true)
        val old = recipes.filesFor(source.toPath()).values.associate { it.toFile() to it.toFile().readBytes() }
        picture(album, "other.jpg")
        SyscallLog.before = { call ->
            if (call.startsWith("open exclusively ") && "image-edit-recipes" in call) {
                throw SyscallException("open", OsConstants.ENOSPC)
            }
        }
        try {
            assertEquals(application.getString(R.string.image_unit_incomplete), RenameFileJob(album.linux, "after").runJob())
        } finally {
            SyscallLog.before = {}
        }
        assertFalse(album.exists())
        assertEquals("picture", File(storage, "after/p.jpg").readText())
        assertUnit(File(storage, "after/other.jpg"))
        for ((file, bytes) in old) assertArrayEquals(bytes, file.readBytes())
    }

    @Test
    fun aCaseOnlyRenameChangesBothAdjacentNamesAfterThePicture() {
        val source = picture(storage, "Photo.jpg")
        val target = File(storage, "photo.jpg")
        java.nio.file.Files.createLink(target.toPath(), source.toPath())
        SyscallLog.before = { call ->
            if (call == "rename $source -> $target") {
                assertUnit(source)
                assertTrue(target.delete())
            }
        }
        try {
            RenameFileJob(source.linux, target.name).runJobOk()
        } finally {
            SyscallLog.before = {}
        }
        assertUnit(target)
        assertFalse(source.exists())
        for (ending in ImageFileUnits.endings) assertFalse(File(source.path + ending).exists())
    }

    @Test
    fun aCaseOnlyRenameChangesThePrivateKey() {
        val source = picture(storage, "Photo.jpg", true)
        val older = recipes.filesFor(source.toPath()).values.toList()
        val target = File(storage, "photo.jpg")
        java.nio.file.Files.createLink(target.toPath(), source.toPath())
        SyscallLog.before = { call ->
            if (call == "rename $source -> $target") assertTrue(target.delete())
        }
        try {
            RenameFileJob(source.linux, target.name).runJobOk()
        } finally {
            SyscallLog.before = {}
        }
        assertFalse(source.exists())
        assertUnit(target)
        assertTrue(older.none { it.toFile().exists() })
        assertTrue(recipes.privateSidecarFor(target.toPath()).toFile().isFile)
    }

    @Test
    fun cancellationDuringRecipeTransferStopsBeforeTheNextPicture() {
        for (move in listOf(false, true)) for (late in listOf(false, true)) {
            val parent = dir("cancel-$move-$late", storage)
            val source = if (late) file("p.jpg", "picture", parent) else picture(parent)
            val next = file("next.jpg", "next", source.parentFile!!)
            val target = dir("cancel-$move-$late", card)
            val latest = EditRecipe(listOf(ExposureOperation(1f)))
            var writingRecipe = false
            var interrupted = false
            fs.beforeCreate = {
                writingRecipe = "ordo-edit" in it.toString()
                if (late && !writingRecipe) recipes.save(source.toPath(), latest)
            }
            val sources = listOf(source.linux, next.linux)
            val job = if (move) MoveFileJob(sources, fs.path(target)) else CopyFileJob(sources, fs.path(target))
            DiskSteps.watch({ call ->
                if (writingRecipe && !interrupted && call.method == "io.FileDescriptor.sync") {
                    interrupted = true
                    Thread.currentThread().interrupt()
                }
            }) { assertEquals(application.getString(R.string.image_unit_incomplete), job.runJob()) }
            // The four jobs share this JUnit thread, unlike executor tasks.
            Thread.interrupted()
            ShadowToast.reset()
            assertTrue(interrupted)
            assertEquals("picture", File(target, source.name).readText())
            if (late) {
                assertEquals(!move, source.exists())
                assertEquals(latest.toJson(), File(source.path + EditRecipeStore.SUFFIX).readText())
            } else {
                assertEquals(!move, source.exists())
                assertArrayEquals(edit + "picture".toByteArray(), File(source.path + EditRecipeStore.SUFFIX).readBytes())
                assertArrayEquals(backup + "picture".toByteArray(), File(source.path + EditRecipeStore.SUFFIX + ".bak").readBytes())
            }
            assertTrue(next.exists())
            assertFalse(File(target, next.name).exists())
        }
    }

    @Test
    fun aLocalCommandMovesAPdfWithoutTheNativeProvider() {
        val source = file("notes.pdf", "pages", storage)
        val target = File(dir("documents", storage), source.name)
        val runner = CommandRunner(storage, false, trash = { null }, untrash = { false },
            transfer = ImageFileUnits::transferLocal)
        SyscallLog.before = { throw AssertionError("Unexpected provider call: $it") }
        try {
            assertTrue(runner.moveTo(source, target))
        } finally {
            SyscallLog.before = {}
        }
        assertFalse(source.exists())
        assertEquals("pages", target.readText())
    }

    @Test
    fun deletingATextFileDoesNotAcquireTheNameLock() {
        val file = file("document.txt", "text", storage)
        fs.beforeDelete = { assertFalse(LinuxCopyMove.nameLock.isHeldByCurrentThread) }
        fs.path(file).delete()
        assertFalse(file.exists())
    }

    @Test
    fun uneditedTransfersKeepTheOriginalMoveAndReplacementBehaviour() {
        for (move in listOf(false, true)) for (replace in listOf(false, true)) {
            for (direction in listOf("toServer", "fromServer", "local")) {
                fun execute(raw: Boolean): List<String> {
                    val source = file("plain.jpg", "source", storage)
                    val target = File(card, source.name)
                    if (replace) target.writeText("target")
                    val from = if (direction == "fromServer") fs.path(source) else source.linux
                    val to = if (direction == "toServer") fs.path(target) else target.linux
                    val options = if (replace) arrayOf(StandardCopyOption.REPLACE_EXISTING) else emptyArray()
                    val calls = mutableListOf<String>()
                    val probes = mutableListOf<String>()
                    fs.beforeReadAttributes = { path ->
                        if (direction == "fromServer") {
                            if (ImageFileUnits.companionOf(path) == from) probes.add(path.fileName.toString())
                            else calls.add(if (path == from) "picture attributes" else "other attributes")
                        }
                    }
                    fs.beforeRead = { calls.add("foreign read") }
                    fs.beforeDelete = { calls.add("foreign delete") }
                    SyscallLog.before = { call ->
                        if ((call.startsWith("open ") || call.startsWith("remove ")) && ".ordo-part" !in call) calls.add(call)
                        // The way without recipes decides here as well: whatever it does to the old picture, no more than that.
                        if (replace && !target.exists()) calls.add("no target at " + call.substringBefore(' '))
                    }
                    val operation: () -> Unit = { if (move) from.moveTo(to, *options) else from.copyTo(to, *options) }
                    try {
                        if (raw) ImageFileUnits.withoutRecipes(operation) else operation()
                    } finally {
                        SyscallLog.before = {}
                    }
                    assertEquals(!move, source.exists())
                    assertEquals("source", target.readText())
                    if (direction == "fromServer") {
                        assertEquals(if (raw) emptyList() else ImageFileUnits.endings.map { source.name + it }, probes)
                    }
                    assertTrue(target.delete())
                    return calls
                }
                val old = execute(true)
                // Outside a tree walk there is no known source type.
                val typeCheck = if (direction == "fromServer") listOf("picture attributes") else emptyList()
                assertEquals("$direction move=$move replace=$replace", typeCheck + old, execute(false))
            }
        }
    }

    @Test
    fun aBackupAloneAndLongPrivateNamesSurviveRenamingTwice() {
        val picture = file("original.jpg", "picture", storage)
        val suffix = EditRecipeStore.SUFFIX + ".bak"
        val backup = file(picture.name + suffix, "older", storage)
        val long = "x".repeat(242) + ".jpg"
        RenameFileJob(picture.linux, long).runJobOk()
        assertFalse(backup.exists())
        val privateFile = recipes.filesFor(File(storage, long).toPath()).getValue(".bak").toFile()
        assertEquals("older", privateFile.readText())
        RenameFileJob(File(storage, long).linux, "short.jpg").runJobOk()
        assertFalse(privateFile.exists())
        assertEquals("older", File(storage, "short.jpg$suffix").readText())
        assertEquals(null, recipes.load(File(storage, "short.jpg").toPath()))
    }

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
    fun fullTrashOffersPermanentDeleteAndSkipKeepsBothFiles() {
        for (privately in listOf(false, true)) {
            val source = picture(dir("full-$privately", storage), privately = privately)
            val original = key(source)
            val files = recipes.filesFor(source.toPath()).values.toList()
            for (answer in listOf(FileJobErrorAction.POSITIVE, FileJobErrorAction.NEUTRAL)) {
                val prompts = ScriptedPrompts().apply { answerErrors(answer) }
                DiskSteps.watch({ call ->
                    if (call.method.endsWith(".write")) call.fail(IOException("ENOSPC"))
                }) { DeleteFileJob(listOf(source.linux)).runJobOk(prompts) }
                assertEquals(listOf(application.getString(R.string.file_job_trash_error_title)), prompts.errors)
                assertTrue(Trash.entries().isEmpty())
                assertTrue(Trash.scan().orphans.isEmpty())
                if (answer == FileJobErrorAction.POSITIVE) {
                    assertEquals(original, key(source))
                    assertUnit(source)
                } else {
                    assertFalse(source.exists())
                    assertTrue(files.none { it.toFile().exists() })
                }
            }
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
                state.putBack(ageMillis = 0)
                assertTrue(state.before, target.isFile)
                assertUnit(target, target.readText(), state.before)
                startAgain()
                putBackReplacedFiles()
                assertNoStagingFiles(state.before)
                assertUnit(target, target.readText(), state.before)
                if (source.exists()) assertUnit(source, "new", state.before)
            }
            assertUnit(target, "new")
        }
    }

    private fun assertNoStagingFiles(before: String) {
        assertFalse(before, application.noBackupFilesDir.walk().any { ".ordo-bak-" in it.name })
    }

    @Test
    fun cancellationAfterReplacingThePictureStillRemovesBothOldSidecars() {
        val source = picture(dir("before", storage), text = "incoming")
        val target = picture(dir("after", storage), text = "previous")
        var interrupted = false
        SyscallLog.before = { call ->
            if (!interrupted && call == "fsync ${target.parent}" && !source.exists()) {
                interrupted = true
                Thread.currentThread().interrupt()
            }
        }
        try {
            source.linux.moveTo(target.linux, StandardCopyOption.REPLACE_EXISTING)
            assertTrue(interrupted)
            assertTrue(Thread.currentThread().isInterrupted)
        } finally {
            Thread.interrupted()
            SyscallLog.before = {}
        }
        assertTrue(source.parentFile!!.list()!!.isEmpty())
        assertUnit(target, "incoming")
    }

    @Test
    fun cancellingReplacementPreparationRestoresTheEditAndStopsTheJob() {
        val source = picture(dir("cancel-source", storage), text = "new")
        val next = file("next.jpg", "next", source.parentFile!!)
        val target = picture(dir("cancel-target", card), privately = true, text = "old")
        var count = 0
        SyscallLog.before = { call ->
            if (call.startsWith("fsync ") && ".ordo-bak-" in call && ++count == 2) {
                Thread.currentThread().interrupt()
            }
        }
        try {
            CopyFileJob(listOf(source.linux, next.linux), target.parentFile!!.linux).runJobOk(replacing())
        } finally {
            SyscallLog.before = {}
        }
        assertEquals(2, count)
        assertFalse(File(target.parentFile, next.name).exists())
        assertUnit(source, "new")
        assertUnit(target, "old")
        assertNoStagingFiles("cancel")
    }

    @Test
    fun aSaveDuringReplacementCannotAttachTheOldPicturesEditToNewBytes() {
        val source = file("plain.jpg", "new", dir("saving", storage))
        val target = file(source.name, "old", dir("replaced", card))
        var attempted = false
        SyscallLog.before = { call ->
            if (!attempted && call.startsWith("sendfile")) {
                attempted = true
                assertFalse(Thread.holdsLock(EditRecipeStore.operationLock))
                org.junit.Assert.assertThrows(IOException::class.java) {
                    recipes.save(target.toPath(), EditRecipe(listOf(ExposureOperation(1f))))
                }
            }
        }
        try {
            CopyFileJob(listOf(source.linux), target.parentFile!!.linux).runJobOk(replacing())
        } finally {
            SyscallLog.before = {}
        }
        assertTrue(attempted)
        assertEquals("new", target.readText())
        assertTrue(recipes.filesFor(target.toPath()).isEmpty())
    }

    @Test
    fun recoverySetsAsideAllRecipesWhenTheReplacementIsGoneOrChanged() {
        class Killed : Error()
        for (changed in listOf(false, true)) {
            val source = picture(dir("incoming-$changed", storage), text = "new")
            val target = picture(dir("previous-$changed", storage), privately = true, text = "old")
            val expected = listOf(source, target).flatMap { image ->
                recipes.filesFor(image.toPath()).values.map { it.toFile().readBytes().toList() }
            }
            SyscallLog.before = { call ->
                if (call == "fsync ${target.parent}" && !source.exists()) throw Killed()
            }
            try {
                org.junit.Assert.assertThrows(Killed::class.java) {
                    source.linux.moveTo(target.linux, StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                SyscallLog.before = {}
            }
            assertUnit(target, "new")
            if (changed) target.writeText("unrelated") else assertTrue(target.delete())
            startAgain()
            putBackReplacedFiles()
            assertNoStagingFiles("changed=$changed")
            assertTrue(File(application.noBackupFilesDir, "replaced-files").readText().isEmpty())
            assertEquals(changed, target.exists())
            if (changed) {
                assertEquals("unrelated", target.readText())
                assertTrue(recipes.filesFor(target.toPath()).isEmpty())
            }
            val saved = target.parentFile!!.listFiles()!!.filter { ".bak." in it.name }
            assertEquals(4, saved.size)
            assertEquals(expected.toSet(), saved.map { it.readBytes().toList() }.toSet())
        }
    }

    @Test
    fun replacementPublishesPrivatelyWhenTheFolderRefusesRecipes() {
        class Killed : Error()
        for (restart in listOf(false, true)) {
            val source = picture(dir("incoming-$restart", storage))
            val target = picture(dir("destination-$restart", storage), text = "old")
            var kill = restart
            SyscallLog.before = { call ->
                if (call.startsWith("open exclusively ${target.parent}/") && "ordo-edit" in call) {
                    throw SyscallException("open", OsConstants.EACCES)
                }
                if (kill && !source.exists() && call == "fsync ${application.noBackupFilesDir}/image-edit-recipes") {
                    kill = false
                    throw Killed()
                }
            }
            try {
                val job = MoveFileJob(listOf(source.linux), target.parentFile!!.linux)
                if (restart) {
                    org.junit.Assert.assertThrows(Killed::class.java) { job.runJobOk(replacing()) }
                    startAgain()
                    putBackReplacedFiles()
                } else job.runJobOk(replacing())
            } finally {
                SyscallLog.before = {}
            }
            assertUnit(target)
            assertTrue(recipes.filesFor(target.toPath()).values.all { it.parent.toFile().name == "image-edit-recipes" })
            assertNoStagingFiles("private fallback")
            assertFalse(source.exists())
        }
    }

    @Test
    fun aFailedJournalCleanupDoesNotHideTheReplacementOrLoseItsEdit() {
        val source = picture(dir("finish-source", storage), privately = true, text = "new")
        val target = picture(dir("finish-target", storage), text = "old")
        val journal = File(application.noBackupFilesDir, "replaced-files")
        var changes = 0
        DiskSteps.watch({ call ->
            if (call.renameTarget == journal && ++changes == 2) call.fail(IOException("ENOSPC"))
        }) {
            MoveFileJob(listOf(source.linux), target.parentFile!!.linux).runJobOk(replacing())
        }
        assertEquals(2, changes)
        assertUnit(target, "new")
        startAgain()
        putBackReplacedFiles()
        assertUnit(target, "new")
        assertNoStagingFiles("journal cleanup")
        assertTrue(journal.readText().isEmpty())
    }

    @Test
    fun aFailedPrepareDoesNotLeakItsFirstRecipe() {
        val source = picture(dir("prepare-source", storage), text = "new")
        val target = picture(dir("prepare-target", card), text = "old")
        var count = 0
        SyscallLog.before = { call ->
            if (call.startsWith("open exclusively ") && ".ordo-bak-" in call && ++count == 2) {
                throw SyscallException("open", OsConstants.ENOSPC)
            }
        }
        try {
            val prompts = replacing().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
            CopyFileJob(listOf(source.linux), target.parentFile!!.linux).runJob(prompts)
            assertEquals(1, prompts.errors.size)
        } finally {
            SyscallLog.before = {}
        }
        startAgain()
        putBackReplacedFiles()
        assertUnit(source, "new")
        assertUnit(target, "old")
        for (dir in listOf(card, application.noBackupFilesDir)) {
            assertFalse(dir.walk().any { ".ordo-bak-" in it.name })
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
    fun anEditedPictureReplacesALinkWithoutTouchingTheReferencedPicture() {
        val original = picture(dir("original", storage), privately = true)
        val link = File(dir("links", storage), "alias.jpg")
        java.nio.file.Files.createSymbolicLink(link.toPath(), original.toPath())
        val incoming = picture(dir("incoming", storage), link.name, text = "new")
        MoveFileJob(listOf(incoming.linux), link.parentFile!!.linux).runJobOk(replacing())
        assertFalse(java.nio.file.Files.isSymbolicLink(link.toPath()))
        assertFalse(incoming.exists())
        assertUnit(link, "new")
        assertUnit(original)
        assertNoStagingFiles("link")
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
                state.putBack(ageMillis = 0)
                val oldPictures = target.parentFile!!.listFiles().orEmpty().filter { it.isFile && it.readText() == "old" }
                assertTrue(state.before, target.isFile)
                assertTrue(state.before, target.readText() in listOf("old", "new"))
                assertUnit(source, "new", "step=$step before=${state.before}")
                if (oldPictures.isNotEmpty()) assertTrue("old unit step=$step before=${state.before}", oldPictures.any {
                    runCatching { assertUnit(it, "old"); true }.getOrDefault(false)
                })
                startAgain()
                putBackReplacedFiles()
                cleanUpLeftOverPartFiles()
                assertNoStagingFiles(state.before)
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
    fun undoKeepsEitherFileReplacedWhileTheOpenStreamsStillMatch() {
        for (name in listOf("p.jpg", "note.txt")) for (replaceCopy in listOf(true, false)) {
            val root = dir("swap-$name-$replaceCopy", storage)
            val source = file(name, "picture", dir("source", root))
            val destination = dir("destination", root)
            val runner = CommandRunner(root, false, trash = { null }, untrash = { false },
                trashEnabled = { false }, transfer = ImageFileUnits::transferLocal, deleteFile = ImageFileUnits::deleteLocal)
            val journal = runner.run(CommandPlan("copy", "source", "destination"), source.parentFile!!, destination,
                listOf(source), emptyMap(), CommandFiles.snapshot(listOf(source)))
            val copy = journal.placed.single().to
            val victim = if (replaceCopy) copy else source
            val replacement = file("replacement", "changed", root)
            assertTrue(replacement.setLastModified(victim.lastModified()))
            var swapped = false
            DiskSteps.watch({ call ->
                if (!swapped && call.toString().startsWith("io.FileInputStream.read(65536 bytes")) {
                    assertFalse(LinuxCopyMove.nameLock.isHeldByCurrentThread)
                    assertFalse(Thread.holdsLock(EditRecipeStore.operationLock))
                    assertTrue(replacement.renameTo(victim))
                    swapped = true
                }
            }) { assertEquals(0, runner.undo(journal)) }
            assertTrue(swapped)
            assertEquals(if (replaceCopy) "changed" else "picture", copy.readText())
            assertEquals(if (replaceCopy) "picture" else "changed", source.readText())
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
    fun aForeignTargetThatRejectsAnEditKeepsBothSourceEditsAndReportsIt() {
        for (privately in listOf(false, true)) {
            val source = picture(dir("refused-$privately", storage), privately = privately)
            val target = dir("refused-$privately", card)
            val foreign = NioTestFileSystem()
            foreign.beforeCreate = { path ->
                if ("ordo-edit" in path.fileName.toString()) throw IOException("No room for a second file")
            }
            val originals = recipes.filesFor(source.toPath()).values.associate { it.toFile() to it.toFile().readBytes() }
            val result = MoveFileJob(listOf(source.linux), foreign.path(target)).runJob()
            assertNotNull(result)
            assertFalse(source.exists())
            for ((file, bytes) in originals) assertArrayEquals(bytes, file.readBytes())
            assertEquals("picture", File(target, source.name).readText())
            ShadowToast.reset()
        }
    }

    @Test
    fun aFailureOnOnlyTheBackupKeepsTheBackupAtSource() {
        for (privately in listOf(false, true)) {
            val source = picture(dir("backup-failure-$privately", storage), privately = privately)
            val destination = dir("backup-failure-$privately", card)
            val foreign = NioTestFileSystem()
            foreign.beforeCreate = { path ->
                if (EditRecipeStore.SUFFIX + ".bak" in path.fileName.toString()) throw IOException("Full")
            }
            val originals = recipes.filesFor(source.toPath())
            assertNotNull(MoveFileJob(listOf(source.linux), foreign.path(destination)).runJob())
            assertFalse(source.exists())
            assertFalse(originals.getValue("").toFile().exists())
            assertArrayEquals(backup + "picture".toByteArray(), originals.getValue(".bak").toFile().readBytes())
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
            state.putBack(ageMillis = 0)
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
            val second = dir("property-$sequence", card)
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
                        val volume = if (random.nextBoolean()) root else second
                        val action = random.nextInt(6)
                        when (if (action == 3 && source.startsWith(second)) 1 else action) {
                            5 -> {
                                val album = source.parentFile!!
                                val destination = dir("folder-$step", volume)
                                MoveFileJob(listOf(album.linux), destination.linux).runJobOk()
                                for ((member, text) in active.filterKeys { it.parentFile == album }) {
                                    active.remove(member)
                                    active[File(destination, "${album.name}/${member.name}")] = text
                                }
                                assertFalse(album.exists())
                            }
                            0 -> {
                                val destination = dir("copy-$step", volume)
                                CopyFileJob(listOf(source.linux), destination.linux).runJobOk()
                                active[File(destination, source.name)] = value
                            }
                            1 -> {
                                val destination = dir("move-$step", volume)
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
                                val destination = dir("replace-$step", volume)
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

    @Test
    fun analysisTrashesRestoresAndDeletesOnlyWholePicturesIncludingPrivateBackups() {
        for (privately in listOf(false, true)) {
            val parent = dir("analysis-$privately", storage)
            val image = picture(parent, privately = privately)
            fun scanned() = StorageAnalysis.scan(parent, { false }) {}.single()
            val remove = AnalysisFileJob(storage.path, listOf(scanned()), emptySet())
            remove.runJobOk()
            assertFalse(image.exists())
            assertUnit(remove.entries.single().file)
            assertTrue(Trash.scan().orphans.isEmpty())
            val restore = UndoAnalysisFileJob(remove)
            restore.runJobOk()
            assertEquals(1, restore.restoredCount)
            assertUnit(image)
            val companions = recipes.filesFor(image.toPath()).values.toList()
            val delete = AnalysisFileJob(storage.path, listOf(scanned()), setOf(image.path))
            delete.runJobOk()
            assertEquals(setOf(image.path), delete.removed)
            assertFalse(image.exists())
            assertTrue(companions.none { it.toFile().exists() })
            delete.resultShown()
        }
    }

    @Test
    fun pictureEditedAfterPreviewOnEitherSideCannotBeTrashedOrDeleted() {
        for (permanent in listOf(false, true)) for (editKeeper in listOf(false, true)) {
            val parent = dir("late-edit-$permanent-$editKeeper", storage)
            val original = file("a.jpg", "picture", parent)
            val copy = file("b.jpg", "picture", parent)
            val groups = StorageAnalysis.duplicates(StorageAnalysis.scan(parent, { false }) {})
            val selection = me.zhanghai.android.files.analysis.DuplicateSelection(storage.path, groups, setOf(copy.path))
            assertEquals(1, selection.outgoing.size)
            val changed = if (editKeeper) original else copy
            val recipe = recipes.privateSidecarFor(changed.toPath()).toFile()
            recipe.parentFile!!.mkdirs()
            recipe.writeBytes(edit)
            val job = DuplicateFileJob(selection, if (permanent) setOf(copy.path) else emptySet())
            job.runJobOk()
            assertEquals(setOf(copy.path), job.skipped)
            assertTrue(job.entries.isEmpty())
            assertTrue(original.exists() && copy.exists())
            assertArrayEquals(edit, recipe.readBytes())
        }
    }
}

/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.document

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.MessageDigest
import java8.nio.file.DirectoryNotEmptyException
import java8.nio.file.Path
import java8.nio.file.StandardCopyOption
import me.zhanghai.android.files.compat.NioUtilsCompat
import me.zhanghai.android.files.editor.image.ImageFileUnits
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.filejob.WriteVersion
import me.zhanghai.android.files.filejob.writeForeignReplacing
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.ForeignCopyMove
import me.zhanghai.android.files.provider.common.createDirectory
import me.zhanghai.android.files.provider.common.FileSnapshot
import me.zhanghai.android.files.provider.common.ProgressCopyOption
import me.zhanghai.android.files.provider.common.putBackReplacedFiles
import me.zhanghai.android.files.provider.common.delete
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.provider.common.newDirectoryStream
import me.zhanghai.android.files.provider.common.newOutputStream
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.testing.startJournalsAgain
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A folder of another app: replacing and moving never lose the only copy, whatever that app answers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DocumentMoveTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var root: File
    private lateinit var provider: FolderProvider
    private lateinit var tree: Path

    @Before
    fun setUp() {
        useRobolectricApplication()
        root = folder.newFolder("root")
        provider = Robolectric.buildContentProvider(FolderProvider::class.java).create(
            ProviderInfo().apply {
                authority = AUTHORITY
                exported = true
                grantUriPermissions = true
            }
        ).get()
        provider.root = root
        tree = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "/").createDocumentTreeRootPath()
        file("a/song.txt", "new")
        file("b/song.txt", "old")
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun file(path: String, text: String) = File(root, path).apply {
        parentFile!!.mkdirs()
        writeText(text)
    }

    private fun path(path: String) = path.split('/').fold(tree) { parent, name -> parent.resolve(name) }

    /** Every file with its content. */
    private fun state() = root.walkTopDown().filter { it.isFile }
        .associate { it.relativeTo(root).path to it.readText() }

    @Test
    fun replacingTheSourceAfterCopyKeepsBothDocuments() {
        for (refresh in listOf(false, true)) {
            val name = "move-$refresh.txt"
            val original = file("a/$name", "old")
            val time = original.lastModified()
            val source = path("a/$name")
            val replace = ProgressCopyOption(60_000) {
                assertTrue(original.delete())
                provider.replaced = file("a/$name", "new").apply { assertTrue(setLastModified(time)) }
                if (refresh) path("a").newDirectoryStream().use { it.toList() }
            }
            assertThrows(IOException::class.java) { source.moveTo(path("b/$name"), replace) }
            assertEquals("new", original.readText())
            assertEquals("old", File(root, "b/$name").readText())
        }
    }

    @Test
    fun aFailedQueryDropsTheOldIdForTheNextRead() {
        val source = path("a").newDirectoryStream().use { it.single() }
        val before = FileSnapshot.read(source)
        provider.replaced = file("a/song.txt", "replacement")
        assertThrows(IOException::class.java) { FileSnapshot.read(source) }
        assertFalse(before.sameIdentity(source, FileSnapshot.read(source)))
    }

    @Test
    fun aCachedDocumentIdCannotAuthorizeDeletingARenamedSource() {
        val server = NioTestFileSystem()
        val target = folder.newFolder("server").resolve("song.txt")
        server.afterMove = { provider.reportedName = "renamed.txt" }
        assertThrows(me.zhanghai.android.files.provider.common.FileInUseException::class.java) {
            path("a/song.txt").moveTo(server.path(target))
        }
        assertEquals("new", File(root, "a/song.txt").readText())
        assertEquals("new", target.readText())
    }

    @Test
    fun copyingListedPicturesDoesNotRelistForMissingRecipes() {
        val server = NioTestFileSystem()
        for (count in listOf(12, 24)) {
            val name = "album-$count"
            repeat(count) { file("$name/$it.jpg", "picture-$it") }
            file("$name/0.jpg.ordo-edit.json", "edit")
            val destination = folder.newFolder(name)
            ImageFileUnits.reporting({ _, error -> throw error }) {
                val album = path(name)
                val children = album.newDirectoryStream().use { it.toList() }
                provider.listings = 0
                for (picture in children) {
                    val fileName = picture.fileName.toString()
                    if (fileName.endsWith(".jpg")) picture.copyTo(server.path(File(destination, fileName)))
                }
                assertEquals(album.toString(), 0, provider.listings)
            }
            repeat(count) { assertEquals("picture-$it", File(destination, "$it.jpg").readText()) }
            assertEquals("edit", File(destination, "0.jpg.ordo-edit.json").readText())
        }
    }

    @Test
    fun individuallySelectedPicturesListTheirParentOncePerJob() {
        for (operation in listOf("copy", "move", "delete")) for (count in listOf(12, 24)) {
            val name = "$operation-$count"
            repeat(count) { file("$name/$it.jpg", "picture-$it") }
            val server = NioTestFileSystem()
            val destination = folder.newFolder(name)
            val album = path(name)
            val children = album.newDirectoryStream().use { it.toList() }
            provider.listings = 0
            ImageFileUnits.reporting({ _, error -> throw error }) {
                for (child in children) {
                    val target = server.path(File(destination, child.fileName.toString()))
                    when (operation) {
                        "move" -> child.moveTo(target)
                        "copy" -> child.copyTo(target)
                        else -> child.delete()
                    }
                }
            }
            // Once per job. The remembered names are weak, as above: a garbage collection costs one more look, never one per file.
            assertTrue("$album: ${provider.listings}", provider.listings in 1..3 && provider.listings < count)
            assertEquals(if (operation == "copy") count else 0, File(root, name).list()!!.size)
            if (operation != "delete") repeat(count) {
                assertEquals("picture-$it", File(destination, "$it.jpg").readText())
            }
        }
    }

    @Test
    fun aRecipeAddedAfterListingStillProtectsAMove() {
        file("album/photo.jpg", "picture")
        val errors = mutableListOf<IOException>()
        ImageFileUnits.reporting({ _, error -> errors.add(error) }) {
            val album = path("album")
            val picture = album.newDirectoryStream().use { it.single() }
            file("album/photo.jpg.ordo-edit.json", "edit")
            provider.refuseWrite = File(root, "b/photo.jpg.ordo-edit.json")
            picture.moveTo(path("b/photo.jpg"))
        }
        assertEquals(1, errors.size)
        assertEquals("picture", state()["b/photo.jpg"])
        assertEquals("edit", state()["album/photo.jpg.ordo-edit.json"])
    }

    @Test
    fun manyMovesUseFreshRowsWithoutRelistingTheFolderOrItsParents() {
        val count = 48
        repeat(count) { file("a/deep/album/$it.txt", "content-$it") }
        val destination = folder.newFolder("server")
        val server = NioTestFileSystem()
        var targetStats = 0
        var targetWrites = 0
        server.beforeReadAttributes = { ++targetStats }
        server.beforeCreate = { ++targetWrites }
        server.beforeMove = { _, _ -> ++targetWrites }
        server.beforeSetTimes = { ++targetWrites }
        server.beforeList = { error("Unexpected target listing") }
        server.beforeRead = { error("Unexpected download") }
        val album = path("a/deep/album")
        val children = album.newDirectoryStream().use { it.toList() }
        provider.listings = 0
        provider.rows = 0
        for (child in children) {
            val name = child.fileName.toString()
            val target = File(destination, name)
            child.moveTo(server.path(target))
            assertEquals("content-" + name.removeSuffix(".txt"), target.readText())
        }
        assertEquals(count, children.size)
        // The cache of document IDs is weak: a garbage collection costs one more look at the parents, but never one per file.
        assertTrue("listings: ${provider.listings}", provider.listings < count)
        // The third look is the delete's: a folder goes another way than a file.
        assertEquals(3 * count, provider.rows)
        // Target and part existence, the closed part's size and the published file: the source goes next.
        assertTrue("target stats: $targetStats", targetStats <= 4 * count)
        assertEquals(3 * count, targetWrites)
        assertTrue(album.newDirectoryStream().use { it.none() })
    }

    @Test
    fun replacingADocumentDuringTheTypeCheckKeepsTheNewTarget() {
        provider.beforeDocumentQuery = {
            if (it == File(root, "a/song.txt")) file("b/song.txt", "a different document")
        }
        assertThrows(IOException::class.java) {
            path("a/song.txt").copyTo(path("b/song.txt"), StandardCopyOption.REPLACE_EXISTING)
        }
        assertEquals(mapOf("a/song.txt" to "new", "b/song.txt" to "a different document"), state())
    }

    @Test
    fun replacingWorksForCopyAndMove() {
        path("a/song.txt").copyTo(path("b/song.txt"), StandardCopyOption.REPLACE_EXISTING)
        assertEquals(mapOf("a/song.txt" to "new", "b/song.txt" to "new"), state())
        file("b/song.txt", "old")
        path("a/song.txt").moveTo(path("b/song.txt"), StandardCopyOption.REPLACE_EXISTING)
        assertEquals(mapOf("b/song.txt" to "new"), state())
    }

    /** FileSystemProvider.renameDocument of Android 9 looks for the old name after the rename and throws. */
    private fun androidNine(file: File): Unit = throw FileNotFoundException("Missing file for $file")

    @Test
    fun aRenameThatThrowsAfterwardsIsDone() {
        provider.afterRename = ::androidNine
        path("a/song.txt").copyTo(path("b/song.txt"), StandardCopyOption.REPLACE_EXISTING)
        assertEquals(mapOf("a/song.txt" to "new", "b/song.txt" to "new"), state())
        file("b/song.txt", "old")
        path("a/song.txt").moveTo(path("b/song.txt"), StandardCopyOption.REPLACE_EXISTING)
        assertEquals(mapOf("b/song.txt" to "new"), state())
        path("b/song.txt").moveTo(path("b/renamed.txt"), StandardCopyOption.ATOMIC_MOVE)
        path("b").moveTo(path("c"), StandardCopyOption.ATOMIC_MOVE)
        assertEquals(mapOf("c/renamed.txt" to "new"), state())
    }

    @Test
    fun aMoveThatThrowsAfterwardsIsDone() {
        provider.canMove = true
        provider.afterRename = ::androidNine
        file("a/only.txt", "only")
        path("a/only.txt").moveTo(path("b/other.txt"))
        path("a").moveTo(path("b/a"), StandardCopyOption.ATOMIC_MOVE)
        assertEquals(mapOf("b/a/song.txt" to "new", "b/other.txt" to "only", "b/song.txt" to "old"), state())
    }

    @Test
    fun aRenameThatFailsBeforehandChangesNothing() {
        provider.canMove = true
        provider.beforeRename = ::androidNine
        val before = state()
        assertThrows(IOException::class.java) {
            path("a/song.txt").copyTo(path("b/song.txt"), StandardCopyOption.REPLACE_EXISTING)
        }
        assertThrows(IOException::class.java) {
            path("a/song.txt").moveTo(path("a/renamed.txt"), StandardCopyOption.ATOMIC_MOVE)
        }
        assertThrows(IOException::class.java) { path("a").moveTo(path("b/a"), StandardCopyOption.ATOMIC_MOVE) }
        assertEquals(before, state())
    }

    /** Whether the rename worked cannot be told: the old file must not stay under the name only Ordo knows. */
    @Test
    fun anUnclearRenameGivesTheOldFileItsNameBack() {
        provider.afterRename = {
            provider.afterRename = {}
            // The answer is lost, and the next look into the folder fails as well.
            provider.failNextListing = true
            androidNine(it)
        }
        assertThrows(IOException::class.java) {
            path("a/song.txt").copyTo(path("b/song.txt"), StandardCopyOption.REPLACE_EXISTING)
        }
        assertEquals(mapOf("a/song.txt" to "new", "b/song.txt" to "old"), state())
    }

    /** Another file took the new name while the old one went: that is not the renamed file. */
    @Test
    fun aDifferentFileUnderTheNewNameIsNoRename() {
        provider.beforeRename = {
            assertTrue(it.delete())
            file("a/renamed.txt", "somebody else's")
            androidNine(it)
        }
        assertThrows(IOException::class.java) {
            path("a/song.txt").moveTo(path("a/renamed.txt"), StandardCopyOption.ATOMIC_MOVE)
        }
    }

    /** The provider deletes a folder with all it holds; whoever deletes one here has seen that it is empty. */
    @Test
    fun aFileThatComesIntoAnEmptyFolderSurvivesItsDelete() {
        val folder = File(root, "empty").apply { mkdirs() }
        // Another app is quicker than the rename, or has the folder open still.
        for (after in listOf(false, true)) {
            provider.beforeRename = { if (!after && it == folder) file("empty/photo-$after.jpg", "photo") }
            provider.afterRename = { if (after && it == folder) File(root, folderBeside()).resolve("photo-$after.jpg").writeText("photo") }
            assertThrows(DirectoryNotEmptyException::class.java) { path("empty").delete() }
            assertEquals("photo", File(folder, "photo-$after.jpg").readText())
            assertEquals(setOf("a", "b", "empty"), root.list()!!.toSet())
            assertTrue(File(folder, "photo-$after.jpg").delete())
        }
        provider.beforeRename = {}
        // It made the folder anew meanwhile: neither of the two is lost or hidden.
        provider.afterRename = {
            if (it == folder) {
                File(root, folderBeside()).resolve("one.jpg").writeText("one")
                file("empty/two.jpg", "two")
            }
        }
        assertThrows(IOException::class.java) { path("empty").delete() }
        assertEquals("two", File(folder, "two.jpg").readText())
        assertEquals("one", File(root, "empty (2)/one.jpg").readText())
    }

    private fun folderBeside() = root.list()!!.single { it.endsWith(".ORD") || ".ordo-bak-" in it }

    @Test
    fun anEmptyFolderIsDeletedAlsoWhenTheRenameThrowsAfterwards() {
        provider.afterRename = ::androidNine
        File(root, "empty").mkdirs()
        path("empty").delete()
        assertEquals(setOf("a", "b"), root.list()!!.toSet())
        assertThrows(DirectoryNotEmptyException::class.java) { path("a").delete() }
        assertEquals("new", File(root, "a/song.txt").readText())
    }

    @Test
    fun aFolderThatCannotStepAsideStays() {
        File(root, "empty").mkdirs()
        provider.beforeRename = { throw IllegalStateException("Card trouble") }
        assertThrows(IOException::class.java) { path("empty").delete() }
        assertEquals(setOf("a", "b", "empty"), root.list()!!.toSet())
    }

    /** Ordo ends between the rename and the delete: the next start gives the folder its name back. */
    @Test
    fun aFolderHasItsNameBackAfterAKill() {
        runCatching { java8.nio.file.spi.FileSystemProvider.installProvider(DocumentFileSystemProvider) }
        startJournalsAgain()
        File(root, "empty").mkdirs()
        provider.afterRename = { throw ThreadDeath() }
        assertThrows(ThreadDeath::class.java) { path("empty").delete() }
        provider.afterRename = {}
        File(root, folderBeside()).resolve("photo.jpg").writeText("photo")
        startJournalsAgain()
        putBackReplacedFiles()
        assertEquals("photo", File(root, "empty/photo.jpg").readText())
        assertEquals(setOf("a", "b", "empty"), root.list()!!.toSet())
    }

    private fun setUpJournals() {
        runCatching { java8.nio.file.spi.FileSystemProvider.installProvider(DocumentFileSystemProvider) }
        startJournalsAgain()
    }

    /** The card comes out right after the folder stepped aside: its record is the only thing that leads back. */
    @Test
    fun aCardThatIsOutDoesNotLoseTheFolder() {
        setUpJournals()
        File(root, "empty").mkdirs()
        provider.afterRename = { provider.isOut = true }
        assertThrows(IOException::class.java) { path("empty").delete() }
        provider.afterRename = {}
        startJournalsAgain()
        // Not yet: the next start without the card.
        putBackReplacedFiles()
        provider.isOut = false
        startJournalsAgain()
        putBackReplacedFiles()
        assertEquals(setOf("a", "b", "empty"), root.list()!!.toSet())
    }

    @Test
    fun aFolderWhoseNameIsTakenAfterAKillGetsASimilarOne() {
        setUpJournals()
        File(root, "empty").mkdirs()
        provider.afterRename = { throw ThreadDeath() }
        assertThrows(ThreadDeath::class.java) { path("empty").delete() }
        provider.afterRename = {}
        File(root, folderBeside()).resolve("photo.jpg").writeText("photo")
        file("empty/other.jpg", "other")
        startJournalsAgain()
        putBackReplacedFiles()
        assertEquals("photo", File(root, "empty (2)/photo.jpg").readText())
        assertEquals("other", File(root, "empty/other.jpg").readText())
        assertEquals(setOf("a", "b", "empty", "empty (2)"), root.list()!!.toSet())
    }

    /** A kill before the first step: the record says where the folder would have been, and later another app has one there. */
    @Test
    fun aStrangeFolderAtAPlaceOnTheWayStays() {
        setUpJournals()
        provider.canMove = true
        File(root, "a/empty").mkdirs()
        provider.beforeRename = { throw ThreadDeath() }
        assertThrows(ThreadDeath::class.java) { path("a/empty").moveTo(path("b/other")) }
        provider.beforeRename = {}
        for (name in listOf("a/other", "b/empty", "b/2 other", "a/2 other")) file("$name/photo.jpg", name)
        val before = state()
        startJournalsAgain()
        putBackReplacedFiles()
        assertEquals(before, state())
        assertTrue(File(root, "a/empty").isDirectory)
        assertFalse(File(root, "b/other").exists())
    }

    /** The file is found and edited under the travelling name before the next start: it still goes home. */
    @Test
    fun anEditedFileComesBackFromItsWay() {
        setUpJournals()
        provider.canMove = true
        provider.afterRename = { throw ThreadDeath() }
        assertThrows(ThreadDeath::class.java) { path("a/song.txt").moveTo(path("b/other.txt")) }
        provider.afterRename = {}
        val away = File(root, "a").listFiles()!!.single()
        away.writeText("edited meanwhile")
        assertTrue(away.setLastModified(1_600_000_000_000))
        startJournalsAgain()
        putBackReplacedFiles()
        assertEquals(mapOf("a/song.txt" to "edited meanwhile", "b/song.txt" to "old"), state())
    }

    /** The provider adds an extension of its own to the name aside, and Ordo ends right then. */
    @Test
    fun aFolderUnderANameTheProviderChangedComesBack() {
        setUpJournals()
        File(root, "empty").mkdirs()
        provider.nameOf = { "$it.bin" }
        provider.afterRename = { throw ThreadDeath() }
        assertThrows(ThreadDeath::class.java) { path("empty").delete() }
        provider.afterRename = {}
        provider.nameOf = { it }
        startJournalsAgain()
        putBackReplacedFiles()
        assertEquals(setOf("a", "b", "empty"), root.list()!!.toSet())
    }

    /** The delete works, its answer is lost, and another app has put a file of that name there: the copy is the last one. */
    @Test
    fun aCopyStaysWhenAnotherFileHasThePlaceOfItsSource() {
        val source = File(root, "a/song.txt")
        provider.afterDelete = {
            provider.afterDelete = {}
            source.writeText("somebody else's")
            throw IllegalStateException("Card trouble")
        }
        assertThrows(IOException::class.java) { path("a/song.txt").moveTo(path("b/moved.txt")) }
        assertEquals("new", state()["b/moved.txt"])
        assertEquals("somebody else's", source.readText())
        val inner = folder.newFolder("inner").resolve("moved.txt")
        provider.afterDelete = {
            provider.afterDelete = {}
            source.writeText("a third one")
            throw IllegalStateException("Card trouble")
        }
        assertThrows(IOException::class.java) { path("a/song.txt").moveTo(NioTestFileSystem().path(inner)) }
        assertEquals("somebody else's", inner.readText())
        assertEquals("a third one", source.readText())
    }

    /**
     * The source is exchanged after the copy, so that size or time tell, or the delete works and its answer is lost, with
     * a file of the same size and time in its place: what was copied stays in every case.
     */
    @Test
    fun acceptance1AnExchangedSourceCostsNoCopy() {
        val source = File(root, "a/song.txt")
        val inner = folder.newFolder("acceptance1")
        for (isLost in listOf(false, true)) for (isCard in listOf(true, false)) {
            source.writeText("new")
            val time = source.lastModified()
            val name = "$isLost-$isCard.txt"
            fun exchange(text: String, at: Long) {
                source.writeText(text)
                assertTrue(source.setLastModified(at))
            }
            if (isLost) provider.afterDelete = {
                provider.afterDelete = {}
                exchange("NEW", time)
                throw IllegalStateException("Card trouble")
            }
            val update = ProgressCopyOption(60_000) { if (!isLost) exchange("NEW", time + 10_000) }
            val target = if (isCard) path("b/$name") else NioTestFileSystem().path(File(inner, name))
            assertThrows(IOException::class.java) { path("a/song.txt").moveTo(target, update) }
            provider.afterDelete = {}
            assertEquals(name, "new", (if (isCard) File(root, "b/$name") else File(inner, name)).readText())
            assertEquals(name, "NEW", source.readText())
        }
    }

    /** The same on a server that knows a file by its path alone (FTP, SFTP, WebDAV): the same path is not the same file. */
    @Test
    fun acceptance1AServerThatOnlyKnowsPathsCostsNoCopyEither() {
        val directory = folder.newFolder("server")
        val source = File(directory, "x.txt")
        val inner = folder.newFolder("inner")
        val server = NioTestFileSystem()
        server.wrapAttributes = { attributes ->
            object : java8.nio.file.attribute.BasicFileAttributes by attributes {
                override fun fileKey(): Any = server.path(source)
            }
        }
        fun attributes(file: File) = server.path(file)
            .readAttributes(java8.nio.file.attribute.BasicFileAttributes::class.java)
        for (isRefused in listOf(false, true)) for (isSameServer in listOf(false, true)) {
            source.writeText("copied")
            server.beforeDelete = {}
            server.afterDelete = {}
            val target = File(if (isSameServer) directory else inner, "$isRefused.txt")
            val failure = if (isRefused) java8.nio.file.AccessDeniedException(source.path) else IOException("Connection lost")
            if (isSameServer) {
                val first = me.zhanghai.android.files.provider.common.FileSnapshot.read(server.path(source)).verified(6)
                source.copyTo(target)
                val rollback = ForeignCopyMove.rollbackFor(server.path(source), server.path(target), first) { attributes(target) }
                if (!isRefused) source.writeText("another file")
                rollback(failure)
            } else {
                server.beforeDelete = { if (isRefused) throw failure }
                server.afterDelete = {
                    source.writeText("another file")
                    throw failure
                }
                assertThrows(IOException::class.java) { server.path(source).moveTo(NioTestFileSystem().path(target)) }
            }
            // A clear "no" from the server: the source is still the original, and the copy too many.
            assertEquals("$isRefused $isSameServer", if (isRefused) null else "copied", target.takeIf { it.exists() }?.readText())
            assertEquals(if (isRefused) "copied" else "another file", source.readText())
        }
    }

    /** An empty folder replaces another one; a kill at any step, a photo in what is hidden then, and two starts. */
    @Test
    fun acceptance3AFolderThatSteppedAsideHasOnlyOneWayBack() {
        setUpJournals()
        provider.canMove = true
        var step = 0
        do {
            ++step
            File(root, "a/empty").mkdirs()
            File(root, "b/empty").mkdirs()
            var count = 0
            fun die() { if (++count == step) throw ThreadDeath() }
            provider.onChange = { die() }
            val isKilled = try {
                path("a/empty").moveTo(path("b/empty"), StandardCopyOption.REPLACE_EXISTING)
                false
            } catch (e: ThreadDeath) {
                true
            }
            provider.onChange = {}
            val hidden = root.walk().filter { it.isDirectory && (".ordo-bak" in it.name || it.name.endsWith(".ORD")) }.toList()
            hidden.forEach { File(it, "photo.jpg").writeText("photo") }
            repeat(2) {
                startJournalsAgain()
                putBackReplacedFiles()
            }
            val names = root.walk().map { it.relativeTo(root).path }.toList()
            assertEquals("$step: $names", hidden.size, names.count { it.endsWith("photo.jpg") })
            assertTrue("$step: $names", names.none { ".ordo-bak" in it || ".ORD" in it })
            root.walk().filter { "empty" in it.name }.toList().forEach { it.deleteRecursively() }
        } while (isKilled)
        assertTrue("$step", step > 4)
    }

    /**
     * While the folder A is on its way, a record of B cannot be taken out for a read error; then a start without the card,
     * and two cleanups that read the same list: A comes back once, and what has its places later is left alone.
     */
    @Test
    fun acceptance5TheJournalSurvivesReadErrorsAndTwoCleanups() {
        setUpJournals()
        val journal = me.zhanghai.android.files.provider.common.replaceJournal!!
        val file = File(org.robolectric.RuntimeEnvironment.getApplication().noBackupFilesDir, "replaced-files")
        file.delete()
        File(root, "first").mkdirs()
        File(root, "empty").mkdirs()
        provider.afterRename = { throw ThreadDeath() }
        assertThrows(ThreadDeath::class.java) { path("first").delete() }
        assertThrows(ThreadDeath::class.java) { path("empty").delete() }
        provider.afterRename = {}
        val b = me.zhanghai.android.files.provider.common.PartFileJournal.replaceRecord(
            File(root, "b/x").path, File(root, "b/.x.ordo-bak").path
        )
        journal.recordRequired(b)
        assertEquals(3, file.readLines().size)
        assertTrue(file.setReadable(false))
        org.junit.Assume.assumeFalse("root reads everything", file.canRead())
        journal.forget(b)
        assertThrows(IOException::class.java) { journal.recordRequired(b) }
        file.setReadable(true)
        assertEquals(3, file.readLines().size)
        // Once the journal is readable, forgetting B in the same folder must really remove it.
        journal.recordRequired(b)
        journal.forget(b)
        assertEquals(2, file.readLines().size)
        startJournalsAgain()
        provider.isOut = true
        putBackReplacedFiles()
        provider.isOut = false
        val away = root.list()!!.filter { it !in listOf("a", "b") }
        assertEquals(2, away.size)
        var isFirst = true
        provider.onChange = {
            if (isFirst) {
                isFirst = false
                putBackReplacedFiles()
                assertTrue(File(root, "empty").isDirectory)
                // Later, others have the places of A.
                assertTrue(File(root, "empty").delete())
                away.filter { !File(root, it).exists() }.forEach { file("$it/photo.jpg", "strange") }
            }
        }
        putBackReplacedFiles()
        provider.onChange = {}
        assertTrue(File(root, "first").isDirectory)
        assertFalse(File(root, "empty").exists())
        val strange = root.list()!!.filter { it !in listOf("a", "b", "first") }
        assertEquals(1, strange.size)
        assertEquals("strange", File(root, "${strange[0]}/photo.jpg").readText())
    }

    /** Of a version before 1.5.3: both names are taken, and nothing tells whose file that is. */
    @Test
    fun anUnclearOldRecordIsKeptAndToldOnce() {
        setUpJournals()
        val journal = me.zhanghai.android.files.provider.common.replaceJournal!!
        file("b/.song.txt.ordo-bak", "older")
        fun uri(name: String) = path(name).toUri().toString()
        val record = me.zhanghai.android.files.provider.common.PartFileJournal
            .replaceRecord(uri("b/song.txt"), uri("b/.song.txt.ordo-bak"))
        journal.recordRequired(record)
        val before = state()
        val application = org.robolectric.RuntimeEnvironment.getApplication()
        val notifications = org.robolectric.Shadows.shadowOf(
            application.getSystemService(android.app.NotificationManager::class.java)
        )
        repeat(2) { start ->
            startJournalsAgain()
            putBackReplacedFiles()
            assertEquals(before, state())
            assertEquals(if (start == 0) 1 else 0, notifications.size())
            application.getSystemService(android.app.NotificationManager::class.java).cancelAll()
            assertTrue(record in File(application.noBackupFilesDir, "replaced-files").readLines())
        }
        // Its owner has decided.
        assertTrue(File(root, "b/song.txt").delete())
        startJournalsAgain()
        putBackReplacedFiles()
        assertEquals("older", state()["b/song.txt"])
        assertFalse(File(application.noBackupFilesDir, "replaced-files").readText().contains("song"))
    }

    /** Nobody could tell after a kill where such a file belongs: then it stays where it is. */
    @Test
    fun withoutItsRecordNothingStepsAside() {
        setUpJournals()
        File(root, "empty").mkdirs()
        val before = state()
        val journal = me.zhanghai.android.files.provider.common.replaceJournal!!
        val file = journal.javaClass.getDeclaredField("file").apply { isAccessible = true }
        val real = file.get(journal)
        file.set(journal, File(root, "no such folder/journal"))
        try {
            assertThrows(IOException::class.java) { path("empty").delete() }
            assertThrows(IOException::class.java) {
                path("a/song.txt").copyTo(path("b/song.txt"), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            file.set(journal, real)
        }
        assertEquals(before, state())
        assertEquals(setOf("a", "b", "empty"), root.list()!!.toSet())
    }

    /** Somebody takes the new name at the last moment, and the system makes ours "renamed (1).txt". */
    @Test
    fun aNameTheSystemChangedIsNotTakenForOurs() {
        provider.isStorage = true
        provider.onChange = { isBefore -> if (isBefore) file("a/renamed.txt", "somebody else's") }
        assertThrows(IOException::class.java) {
            path("a/song.txt").moveTo(path("a/renamed.txt"), StandardCopyOption.ATOMIC_MOVE)
        }
        assertThrows(IOException::class.java) { path("a/renamed.txt").createDirectory() }
        provider.onChange = {}
        assertEquals(mapOf("a/song.txt" to "new", "a/renamed.txt" to "somebody else's", "b/song.txt" to "old"), state())
        assertEquals(setOf("song.txt", "renamed.txt"), File(root, "a").list()!!.toSet())
    }

    @Test
    fun eachJobHasAPartFileOfItsOwn() {
        assertFalse(ForeignCopyMove.partFile(path("a/x.txt")) == ForeignCopyMove.partFile(path("a/x.txt")))
        assertFalse(ForeignCopyMove.backupFile(path("a/x.txt")) == ForeignCopyMove.backupFile(path("a/x.txt")))
    }

    /** The move of an empty folder is taken back; meanwhile another app has put a photo into the new one. */
    @Test
    fun takingAFolderBackKeepsWhatAnotherAppPutIntoIt() {
        val source = File(root, "empty").apply { mkdirs() }
        provider.beforeRename = {
            if (it == source) {
                file("b/empty/photo.jpg", "photo")
                throw IllegalStateException("Card trouble")
            }
        }
        assertThrows(IOException::class.java) { path("empty").moveTo(path("b/empty")) }
        assertEquals("photo", File(root, "b/empty/photo.jpg").readText())
        assertTrue(source.isDirectory)
    }

    @Test
    fun aFailedReplaceKeepsBothFiles() {
        provider.failWrites = true
        assertThrows(IOException::class.java) {
            path("a/song.txt").copyTo(path("b/song.txt"), StandardCopyOption.REPLACE_EXISTING)
        }
        assertThrows(IOException::class.java) {
            path("a/song.txt").moveTo(path("b/song.txt"), StandardCopyOption.REPLACE_EXISTING)
        }
        assertEquals(mapOf("a/song.txt" to "new", "b/song.txt" to "old"), state())
    }

    @Test
    fun stableDocumentUriWithLateTimeMovesToAnotherProvider() {
        val source = File(root, "a/song.txt")
        assertTrue(source.setLastModified(0))
        val server = NioTestFileSystem()
        val target = folder.newFolder("server").resolve("song.txt")
        server.afterMove = { assertTrue(source.setLastModified(1_600_000_000_000)) }
        var reads = 0
        server.beforeRead = { ++reads }
        path("a/song.txt").moveTo(server.path(target))
        assertEquals(1, reads)
        assertFalse(source.exists())
        assertEquals("new", target.readText())
    }

    @Test
    fun aDocumentCanSupplyItsTimeAndLengthAfterTransfer() {
        val source = File(root, "a/song.txt")
        assertTrue(source.setLastModified(0))
        provider.sizeOf = { if (it == source && it.lastModified() == 0L) 0L else it.length() }
        val update = ProgressCopyOption(60_000) { assertTrue(source.setLastModified(1_600_000_000_000)) }
        path("a/song.txt").moveTo(path("b/song.txt"), StandardCopyOption.REPLACE_EXISTING, update)
        assertEquals(mapOf("b/song.txt" to "new"), state())
    }

    @Test
    fun aChangedSourceDuringAReplacingMoveKeepsAllThree() {
        val source = File(root, "a/song.txt")
        val oldTime = source.lastModified()
        // Rewrite after the transfer. Rewriting before the first read would copy the new bytes.
        val update = ProgressCopyOption(60_000) {
            source.writeText("now")
            assertTrue(source.setLastModified(oldTime + 10_000))
        }
        assertThrows(IOException::class.java) {
            path("a/song.txt").moveTo(path("b/song.txt"), StandardCopyOption.REPLACE_EXISTING, update)
        }

        // The copy may be the last one of what was there before.
        assertEquals(mapOf("a/song.txt" to "now", "b/song.txt" to "new", "b/song (2).txt" to "old"), state())
    }

    /** Some cloud apps cannot rename: the old file is copied aside instead. */
    @Test
    fun replacingWorksWithoutRename() {
        provider.canRename = false
        path("a/song.txt").copyTo(path("b/song.txt"), StandardCopyOption.REPLACE_EXISTING)
        assertEquals(mapOf("a/song.txt" to "new", "b/song.txt" to "new"), state())
    }

    @Test
    fun aRefusedDeleteTakesTheCopyBack() {
        file("a/other.txt", "only")
        provider.beforeDelete = { throw UnsupportedOperationException("read only") }
        assertThrows(IOException::class.java) { path("a/other.txt").moveTo(path("b/other.txt")) }
        // The copy cannot be taken back either, but nothing is lost.
        assertEquals("only", state()["a/other.txt"])
    }

    /** A provider that cannot move: only the empty folder would arrive, and the delete would take its content. */
    @Test
    fun aFolderWithContentIsNotMovedByCopy() {
        file("a/album/one.txt", "one")
        assertThrows(IOException::class.java) { path("a/album").moveTo(path("b/album")) }
        assertEquals("one", state()["a/album/one.txt"])
        assertFalse(File(root, "b/album").exists())
    }

    @Test
    fun anEmptyFolderIsMovedByCopy() {
        File(root, "a/empty").mkdirs()
        path("a/empty").moveTo(path("b/empty"))
        assertTrue(File(root, "b/empty").isDirectory)
        assertFalse(File(root, "a/empty").exists())
    }

    /** The other app deleted the source and then failed: the copy is the only file left. */
    @Test
    fun aDeleteThatFailsAfterwardsKeepsTheCopy() {
        file("a/other.txt", "only")
        provider.afterDelete = { throw IllegalStateException("Connection lost") }
        assertThrows(IOException::class.java) { path("a/other.txt").moveTo(path("b/other.txt")) }
        assertEquals("only", state()["b/other.txt"])
    }

    @Test
    fun aFailedDeleteThatFreedTheNameForAnotherDocumentKeepsTheCopy() {
        file("a/other.txt", "only")
        provider.afterDelete = {
            provider.replaced = file("a/other.txt", "replacement")
            throw IllegalStateException("Connection lost")
        }
        assertThrows(IOException::class.java) { path("a/other.txt").moveTo(path("b/other.txt")) }
        assertEquals("replacement", state()["a/other.txt"])
        assertEquals("only", state()["b/other.txt"])
    }

    @Test
    fun aShortPictureReadNeverDeletesTheDocumentOnMoveOrReplace() {
        provider.shortReads = true
        for (replace in listOf(false, true)) for (edited in listOf(false, true)) {
            val name = "$replace-$edited.jpg"
            file("a/$name", "all of it")
            if (edited) file("a/$name.ordo-edit.json", "opaque")
            if (replace) {
                file("b/$name", "old")
                if (edited) file("b/$name.ordo-edit.json", "old edit")
            }
            val before = state()
            val options = if (replace) arrayOf(StandardCopyOption.REPLACE_EXISTING) else emptyArray()
            assertThrows(IOException::class.java) { path("a/$name").moveTo(path("b/$name"), *options) }
            assertEquals(before, state())
        }
    }

    @Test
    fun aShortCopyCannotReplaceAPictureWhoseEditWasSetAside() {
        file("a/photo.jpg", "all of it")
        file("b/photo.jpg", "original")
        file("b/photo.jpg.ordo-edit.json", "old recipe")
        val before = state()
        provider.shortReads = true
        assertThrows(IOException::class.java) {
            path("a/photo.jpg").copyTo(path("b/photo.jpg"), StandardCopyOption.REPLACE_EXISTING)
        }
        assertEquals(before, state())
    }

    @Test
    fun aShortForeignPartCannotReplaceAPictureWhoseEditWasSetAside() {
        val server = NioTestFileSystem()
        val source = folder.newFile("photo.jpg").apply { writeText("all of it") }
        file("b/photo.jpg", "original")
        file("b/photo.jpg.ordo-edit.json", "old recipe")
        val before = state()
        provider.beforeDocumentQuery = {
            if (".ordo-part" in it.name && it.exists()) it.writeText("all")
        }
        assertThrows(IOException::class.java) {
            server.path(source).copyTo(path("b/photo.jpg"), StandardCopyOption.REPLACE_EXISTING)
        }
        assertEquals(before, state())
        assertEquals("all of it", source.readText())
    }

    @Test
    fun aFailedRecipeUploadKeepsThatEditAtTheSource() {
        val recipe = "photo.jpg.ordo-edit.json"
        for (name in listOf("photo.jpg", recipe, "$recipe.bak")) {
            val from = "source-$name"
            val to = "target-$name"
            file("$from/photo.jpg", "picture")
            file("$from/$recipe", "edit")
            file("$from/$recipe.bak", "backup")
            File(root, to).mkdir()
            val before = state()
            provider.refuseWrite = File(root, "$to/$name")
            val errors = mutableListOf<IOException>()
            ImageFileUnits.reporting({ _, error -> errors.add(error) }) {
                if (name == "photo.jpg") {
                    assertThrows(IOException::class.java) { path("$from/photo.jpg").moveTo(path("$to/photo.jpg")) }
                    assertEquals(before, state())
                } else {
                    path("$from/photo.jpg").moveTo(path("$to/photo.jpg"))
                    assertEquals(1, errors.size)
                    assertEquals("picture", state()["$to/photo.jpg"])
                    assertFalse("$from/photo.jpg" in state())
                    assertEquals(before["$from/$name"], state()["$from/$name"])
                    val other = if (name == recipe) "$recipe.bak" else recipe
                    assertEquals(before["$from/$other"], state()["$to/$other"])
                }
            }
        }
    }

    @Test
    fun aMissingSizeQueryCannotEraseTheKnownLengthOnMove() {
        provider.shortReads = true
        provider.failNextSizeQuery = true
        file("a/other.txt", "all of it")
        val removed = mutableListOf<File>()
        provider.onDelete = { removed += it }
        assertThrows(IOException::class.java) { path("a/other.txt").moveTo(path("b/other.txt")) }
        assertFalse(File(root, "a/other.txt") in removed)
        assertEquals("all of it", state()["a/other.txt"])
        assertFalse("b/other.txt" in state())
    }

    @Test
    fun aShortStoredDocumentKeepsTheSourceEvenAfterAFullTransfer() {
        file("a/other.txt", "all of it")
        provider.beforeDocumentQuery = {
            if (it == File(root, "b/other.txt")) it.writeText("all")
        }
        assertThrows(IOException::class.java) { path("a/other.txt").moveTo(path("b/other.txt")) }
        assertEquals("all of it", state()["a/other.txt"])
    }

    @Test
    fun aShortStoredReplacementRestoresTheOriginalBeforeAndAfterRestart() {
        file("a/song.txt", "all of it")
        val before = state()
        provider.afterOpenWrite = { target ->
            provider.beforeDocumentQuery = {
                if (it == target && it.exists()) {
                    provider.beforeDocumentQuery = {}
                    it.writeText("all")
                }
            }
        }
        assertThrows(IOException::class.java) {
            path("a/song.txt").moveTo(path("b/song.txt"), StandardCopyOption.REPLACE_EXISTING)
        }
        assertEquals(before, state())
        putBackReplacedFiles()
        assertEquals(before, state())
    }

    @Test
    fun restartRemovesOnlyTheRecordedShortDocumentBeforeRestoring() {
        runCatching { java8.nio.file.spi.FileSystemProvider.installProvider(DocumentFileSystemProvider) }
        startJournalsAgain()
        for (changed in listOf(false, true)) {
            val name = "restart-$changed.txt"
            val source = file("a/$name", "all of it")
            val target = file("b/$name", "original")
            val before = state()
            provider.afterOpenWrite = {
                provider.beforeDocumentQuery = { file ->
                    if (file == target) {
                        provider.beforeDocumentQuery = {}
                        file.writeText("all")
                    }
                }
            }
            provider.beforeDelete = { throw IllegalStateException("Disconnected") }
            assertThrows(IOException::class.java) {
                path("a/$name").copyTo(path("b/$name"), StandardCopyOption.REPLACE_EXISTING)
            }
            assertEquals("all", target.readText())
            if (changed) {
                val time = target.lastModified()
                target.writeText("new")
                assertTrue(target.setLastModified(time))
            }
            provider.beforeDelete = {}
            startJournalsAgain()
            putBackReplacedFiles()
            assertEquals("all of it", source.readText())
            if (changed) {
                assertEquals("new", target.readText())
                // Not left under a name only Ordo knows.
                assertEquals("original", state()["b/restart-true (2).txt"])
            } else assertEquals(before, state())
        }
    }

    @Test
    fun knownSourceMovesAndReplacesWhenOnlyTheDestinationOmitsSize() {
        provider.sizeOf = { if (it.parentFile == File(root, "b")) null else it.length() }
        val source = path("a/song.txt")
        val target = path("b/song.txt")
        source.copyTo(target, StandardCopyOption.REPLACE_EXISTING)
        assertEquals(mapOf("a/song.txt" to "new", "b/song.txt" to "new"), state())
        file("b/song.txt", "old")
        source.moveTo(target, StandardCopyOption.REPLACE_EXISTING)
        assertEquals(mapOf("b/song.txt" to "new"), state())

        val server = NioTestFileSystem()
        val local = folder.newFile("local.txt").apply { writeText("from server") }
        server.path(local).moveTo(target, StandardCopyOption.REPLACE_EXISTING)
        assertFalse(local.exists())
        assertEquals(mapOf("b/song.txt" to "from server"), state())
    }

    @Test
    fun providerCopyWithoutTargetSizeUsesTheKnownSourceLength() {
        val target = File(root, "b/song.txt")
        provider.sizeOf = { if (it == target) null else it.length() }
        provider.copyDocument = { it.copyTo(target) }
        provider.refuseRead = File(root, "a/song.txt")
        path("a/song.txt").moveTo(path("b/song.txt"), StandardCopyOption.REPLACE_EXISTING)
        assertEquals(mapOf("b/song.txt" to "new"), state())
    }

    @Test
    fun missingTargetSizeCannotHideAShortOrUnreadableCopyOfAKnownSource() {
        val target = File(root, "b/song.txt")
        provider.sizeOf = { if (it == target) null else it.length() }
        provider.afterOpenWrite = {
            provider.beforeDocumentQuery = { file ->
                if (file == target) {
                    provider.beforeDocumentQuery = {}
                    file.writeText("ne")
                }
            }
        }
        assertThrows(IOException::class.java) {
            path("a/song.txt").moveTo(path("b/song.txt"), StandardCopyOption.REPLACE_EXISTING)
        }
        assertEquals(mapOf("a/song.txt" to "new", "b/song.txt" to "old"), state())

        provider.afterOpenWrite = {}
        val unreadable = File(root, "b/unreadable.txt")
        provider.sizeOf = { if (it == unreadable) null else it.length() }
        provider.refuseRead = unreadable
        assertThrows(IOException::class.java) { path("a/song.txt").moveTo(path("b/unreadable.txt")) }
        assertEquals("new", state()["a/song.txt"])
    }

    @Test
    fun zeroAndRoundedDestinationSizesAreCheckedAgainstTheStream() {
        val server = NioTestFileSystem()
        for (size in listOf(0L, 4096L)) {
            val name = "song-$size.txt"
            val local = folder.newFile(name).apply { writeText("complete") }
            provider.sizeOf = { if (".ordo-part" in it.name) size else it.length() }
            server.path(local).moveTo(path("b/$name"))
            assertFalse(local.exists())
            assertEquals("complete", state()["b/$name"])

            val target = File(root, "b/song.txt")
            provider.sizeOf = { if (it == target) size else it.length() }
            path("a/song.txt").copyTo(path("b/song.txt"), StandardCopyOption.REPLACE_EXISTING)
            assertEquals("new", target.readText())
        }
    }

    @Test
    fun aLongerConvertedCopyCanReplaceADocument() {
        provider.afterOpenWrite = { target ->
            provider.beforeDocumentQuery = {
                if (it == target) {
                    provider.beforeDocumentQuery = {}
                    it.appendText("!")
                }
            }
        }
        path("a/song.txt").copyTo(path("b/song.txt"), StandardCopyOption.REPLACE_EXISTING)
        assertEquals(mapOf("a/song.txt" to "new", "b/song.txt" to "new!"), state())
    }

    @Test
    fun savingTextRechecksTheDocumentWithOnlyTheLoadedDigest() {
        val target = File(root, "b/song.txt")
        val digest = MessageDigest.getInstance("SHA-256").digest(target.readBytes())
        val expected = WriteVersion(null, digest.toByteString())
        val content = "new".toByteArray()
        provider.unknownSize = true
        mockkObject(NioUtilsCompat) {
            every { NioUtilsCompat.newFileChannel(any(), any(), any()) } answers {
                ParcelFileDescriptor.AutoCloseOutputStream(firstArg<ParcelFileDescriptor>()).channel
            }
            assertThrows(WriteVersion.Changed::class.java) {
                writeForeignReplacing(path("b/song.txt"), content, expected) { part ->
                    part.newOutputStream().use { it.write(content) }
                    target.writeText("ext")
                }
            }
        }
        assertEquals(mapOf("a/song.txt" to "new", "b/song.txt" to "ext"), state())
    }

    @Test
    fun savingTextAcceptsTheVerifiedSizeAfterRename() {
        mockkObject(NioUtilsCompat)
        try {
            every { NioUtilsCompat.newFileChannel(any(), any(), any()) } answers {
                ParcelFileDescriptor.AutoCloseOutputStream(firstArg<ParcelFileDescriptor>()).channel
            }
            provider.sizeOf = { if (".ordo-part" in it.name) 0L else it.length() }
            val content = "new text".toByteArray()
            writeForeignReplacing(path("b/song.txt"), content) { part ->
                part.newOutputStream().use { it.write(content) }
            }
            assertEquals(mapOf("a/song.txt" to "new", "b/song.txt" to "new text"), state())
        } finally {
            unmockkObject(NioUtilsCompat)
        }
    }

    @Test
    fun aShortOrUnreadableTargetWithoutSizesKeepsTheSource() {
        provider.unknownSize = true
        val removed = mutableListOf<File>()
        provider.onDelete = { removed += it }
        for (unreadable in listOf(false, true)) {
            val name = "unknown-$unreadable.txt"
            val source = file("a/$name", "all of it")
            val target = File(root, "b/$name")
            provider.beforeDocumentQuery = {
                if (it == target && it.exists() && !unreadable) it.writeText("all")
            }
            provider.refuseRead = target.takeIf { unreadable }
            assertThrows(IOException::class.java) { path("a/$name").moveTo(path("b/$name")) }
            assertFalse(source in removed)
            assertEquals("all of it", source.readText())
        }
    }

    @Test
    fun aShortForeignPartWithoutSizesKeepsTheSource() {
        val server = NioTestFileSystem()
        val source = folder.newFile("unknown.txt").apply { writeText("all of it") }
        server.wrapAttributes = { attributes ->
            object : java8.nio.file.attribute.BasicFileAttributes by attributes,
                me.zhanghai.android.files.provider.common.ReportedFileMetadata {
                override val reportedSize: Long? = null
                override val hasLastModifiedTime = true
            }
        }
        provider.unknownSize = true
        provider.beforeDocumentQuery = {
            if (".ordo-part" in it.name && it.length() > 0) {
                provider.beforeDocumentQuery = {}
                it.writeText("all")
            }
        }
        assertThrows(IOException::class.java) { server.path(source).moveTo(path("b/unknown.txt")) }
        assertEquals("all of it", source.readText())
        assertFalse("b/unknown.txt" in state())
    }

    @Test
    fun aShortStoredPartCannotReplaceADocument() {
        val server = NioTestFileSystem()
        val source = folder.newFile("source.txt").apply { writeText("all of it") }
        provider.beforeDocumentQuery = {
            if (".ordo-part" in it.name) it.writeText("all")
        }
        assertThrows(IOException::class.java) {
            server.path(source).copyTo(path("b/song.txt"), StandardCopyOption.REPLACE_EXISTING)
        }
        assertEquals("old", state()["b/song.txt"])
        assertEquals("all of it", source.readText())
    }

    @Test
    fun savingTextRejectsAShortOrCorruptPartBeforeReplacingTheDocument() {
        // createFile opens a channel through Android's hidden java.nio.NioUtils.
        mockkObject(NioUtilsCompat)
        try {
            every { NioUtilsCompat.newFileChannel(any(), any(), any()) } answers {
                ParcelFileDescriptor.AutoCloseOutputStream(firstArg<ParcelFileDescriptor>()).channel
            }
            val content = "new text".toByteArray()
            val before = state()
            for (stored in listOf("new", "bad text", "new text!")) {
                provider.unknownSize = stored == "bad text"
                assertThrows(FileInUseException::class.java) {
                    writeForeignReplacing(path("b/song.txt"), content) { part ->
                        part.newOutputStream().use { it.write(content) }
                        File(root, "b/${part.fileName}").writeText(stored)
                    }
                }
                assertEquals(before, state())
            }
        } finally {
            unmockkObject(NioUtilsCompat)
        }
    }

    @Test
    fun documentsWithoutReportedSizesCanStillMove() {
        provider.unknownSize = true
        path("a/song.txt").moveTo(path("b/moved.txt"))
        assertEquals(mapOf("b/moved.txt" to "new", "b/song.txt" to "old"), state())
    }

    @Test
    fun aConvertedDocumentCanOnlyBeCopiedShortToANewName() {
        val server = NioTestFileSystem()
        val target = folder.newFolder("server").resolve("song.txt")
        file("a/song.txt", "all of it")
        provider.shortReads = true
        val source = path("a/song.txt")
        source.copyTo(server.path(target))
        assertEquals("all", target.readText())
        target.writeText("old")
        assertThrows(IOException::class.java) {
            source.copyTo(server.path(target), StandardCopyOption.REPLACE_EXISTING)
        }
        assertEquals("old", target.readText())
        source.copyTo(path("b/export.txt"))
        assertEquals("all", state()["b/export.txt"])
        assertThrows(IOException::class.java) {
            source.copyTo(path("b/song.txt"), StandardCopyOption.REPLACE_EXISTING)
        }
        assertEquals("old", state()["b/song.txt"])
        assertEquals("all of it", state()["a/song.txt"])
    }

    @Test
    fun aShortReadKeepsTheSource() {
        file("a/other.txt", "all of it")
        provider.shortReads = true
        assertThrows(IOException::class.java) { path("a/other.txt").moveTo(path("b/other.txt")) }
        assertEquals("all of it", state()["a/other.txt"])
        assertEquals(null, state()["b/other.txt"])
    }

    /** An unreadable folder must not look empty: a move would then delete it with everything inside. */
    @Test
    fun aFolderThatCannotBeListedIsNotEmpty() {
        provider.listError = "Offline"
        assertThrows(IOException::class.java) { tree.newDirectoryStream().use { it.toList() } }
    }

    /**
     * Speaks what DocumentsContract sends. Not a DocumentsProvider: Robolectric still calls the query that Android 8
     * replaced, and DocumentsProvider refuses that one.
     */
    class FolderProvider : ContentProvider() {
        lateinit var root: File
        var canRename = true
        /** Told after a rename or move is done: Android 9 then throws although the file has its new name. */
        var afterRename: (File) -> Unit = {}
        var beforeRename: (File) -> Unit = {}
        var canMove = false
        var returnNullOnMove: (File) -> Boolean = { false }
        /** As the system's storage: names in upper and lower case are one, and a taken one becomes "name (1)". */
        var isStorage = false
        /** The card was pulled out: the system answers everything with "not found". */
        var isOut = false
        /** Told before (true) and after every change, with the process still alive. */
        var onChange: (isBefore: Boolean) -> Unit = {}

        /** The name the provider gives when asked for one. */
        var nameOf: (String) -> String = { it }

        private fun freeName(asked: File): File {
            val file = File(asked.parentFile, nameOf(asked.name))
            if (!isStorage) return file
            fun isTaken(name: String) = file.parentFile!!.list().orEmpty().any { it.equals(name, true) }
            if (!isTaken(file.name)) return file
            val base = file.name.substringBeforeLast('.')
            val extension = file.name.removePrefix(base)
            return generateSequence(1) { it + 1 }.map { "$base ($it)$extension" }.first { !isTaken(it) }
                .let { File(file.parentFile, it) }
        }
        var failWrites = false
        var refuseWrite: File? = null
        var refuseRead: File? = null
        var shortReads = false
        var failNextSizeQuery = false
        var failNextListing = false
        var beforeDocumentQuery: (File) -> Unit = {}
        var onDelete: (File) -> Unit = {}
        var unknownSize = false
        var reportedSize: Long? = null
        var sizeOf: (File) -> Long? = { if (unknownSize) null else reportedSize ?: it.length() }
        var copyDocument: ((File) -> File)? = null
        var reportedName: String? = null
        var listError: String? = null
        var listings = 0
        var rows = 0
        var beforeDelete: () -> Unit = {}
        var afterDelete: () -> Unit = {}
        var afterOpenWrite: (File) -> Unit = {}

        var replaced: File? = null

        private fun fileOf(uri: Uri): File {
            val id = DocumentsContract.getDocumentId(uri)
            if (isOut) throw FileNotFoundException("No root for $id")
            val file = File(root, id.removePrefix("new:"))
            if (file == replaced && !id.startsWith("new:")) throw FileNotFoundException(id)
            return file
        }
        private fun uriOf(uri: Uri, file: File) =
            DocumentsContract.buildDocumentUriUsingTree(uri, "/" + file.relativeTo(root).path)

        override fun onCreate(): Boolean = true
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?): Int = 0

        override fun query(
            uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?
        ): Cursor {
            val file = fileOf(uri)
            val isChildren = uri.lastPathSegment == "children"
            if (isChildren) ++listings else ++rows
            if (isChildren && failNextListing) {
                failNextListing = false
                throw FileNotFoundException("Folder temporarily unavailable")
            }
            if (!isChildren) beforeDocumentQuery(file)
            if (failNextSizeQuery && projection?.singleOrNull() == Document.COLUMN_SIZE) {
                failNextSizeQuery = false
                throw FileNotFoundException("Size temporarily unavailable")
            }
            if (!file.exists()) throw FileNotFoundException(uri.toString())
            val cursor = object : MatrixCursor(
                arrayOf(
                    Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
                    Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS
                )
            ) {
                override fun getExtras() =
                    Bundle().apply { listError?.let { putString(DocumentsContract.EXTRA_ERROR, it) } }
            }
            val files = if (!isChildren) listOf(file) else if (listError == null) file.listFiles()!!.toList() else emptyList()
            for (child in files) {
                cursor.addRow(arrayOf<Any?>(
                    (if (child == replaced) "new:/" else "/") + child.relativeTo(root).path,
                    if (isChildren) child.name else reportedName ?: child.name,
                    if (child.isDirectory) Document.MIME_TYPE_DIR else "text/plain",
                    sizeOf(child), child.lastModified(), 0
                ))
            }
            return cursor
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            if ('w' in mode && failWrites) throw FileNotFoundException("No space")
            val file = fileOf(uri)
            if ('w' in mode && file == refuseWrite) throw FileNotFoundException("No space")
            if ('w' !in mode && file == refuseRead) throw FileNotFoundException("Unreadable")
            if ('w' !in mode && shortReads) {
                val short = File.createTempFile("short", null).apply { writeText(file.readText().take(3)) }
                return ParcelFileDescriptor.open(short, ParcelFileDescriptor.MODE_READ_ONLY)
            }
            if ('w' in mode) onChange(true)
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode)).also {
                if ('w' in mode) onChange(false)
                if ('w' in mode) afterOpenWrite(file)
            }
        }

        override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
            onChange(true)
            return change(method, extras).also { onChange(false) }
        }

        private fun change(method: String, extras: Bundle?): Bundle {
            @Suppress("DEPRECATION")
            val uri = extras!!.getParcelable<Uri>("uri")!!
            val file = fileOf(uri)
            val name = extras.getString(Document.COLUMN_DISPLAY_NAME)
            val result = when (method) {
                "android:copyDocument" -> copyDocument?.invoke(file) ?: throw UnsupportedOperationException(method)
                "android:createDocument" -> freeName(File(file, name!!)).also {
                    val isDirectory = extras.getString(Document.COLUMN_MIME_TYPE) == Document.MIME_TYPE_DIR
                    check(if (isDirectory) it.mkdir() else it.createNewFile())
                }
                "android:renameDocument" -> freeName(File(file.parentFile, name!!)).also {
                    if (!canRename) throw UnsupportedOperationException("Rename not supported")
                    beforeRename(file)
                    check(!it.exists() && file.renameTo(it))
                    afterRename(file)
                }
                "android:moveDocument" -> {
                    if (!canMove) throw UnsupportedOperationException(method)
                    if (returnNullOnMove(file)) return Bundle()
                    @Suppress("DEPRECATION")
                    val parent = fileOf(extras.getParcelable("android.content.extra.TARGET_URI")!!)
                    File(parent, file.name).also {
                        beforeRename(file)
                        check(!it.exists() && file.renameTo(it))
                        afterRename(file)
                    }
                }
                "android:deleteDocument" -> null.also {
                    onDelete(file)
                    beforeDelete()
                    check(file.deleteRecursively())
                    afterDelete()
                }
                else -> throw UnsupportedOperationException(method)
            }
            return Bundle().apply { result?.let { putParcelable("uri", uriOf(uri, it)) } }
        }
    }

    companion object {
        private const val AUTHORITY = "com.example.documents"
    }
}

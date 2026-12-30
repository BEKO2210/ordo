/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.ProviderInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Looper
import android.os.Process
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.system.OsConstants
import androidx.appcompat.app.AlertDialog
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.io.IOException
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import me.zhanghai.android.files.viewer.audio.TagField
import me.zhanghai.android.files.viewer.audio.TagChanges
import me.zhanghai.android.files.viewer.audio.SongTagIo
import me.zhanghai.android.files.viewer.audio.SongEdit
import me.zhanghai.android.files.trash.TrashEntry
import me.zhanghai.android.files.ftpserver.ProviderFtpFile
import me.zhanghai.android.files.editor.image.ExposureOperation
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.analysis.StorageAnalysis
import me.zhanghai.android.files.analysis.ScannedFile
import me.zhanghai.android.files.analysis.DuplicateSelection
import me.zhanghai.android.files.R
import me.zhanghai.android.files.compat.NioUtilsCompat
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.file.JavaFile
import me.zhanghai.android.files.home.HomeRepository
import me.zhanghai.android.files.navigation.StandardDirectoriesLiveData
import me.zhanghai.android.files.navigation.navigationItems
import me.zhanghai.android.files.navigation.standardDirectories
import me.zhanghai.android.files.provider.common.newDirectoryStream
import me.zhanghai.android.files.provider.common.cleanUpLeftOverPartFiles
import me.zhanghai.android.files.provider.common.copyTo
import me.zhanghai.android.files.provider.common.moveTo
import me.zhanghai.android.files.provider.common.putBackReplacedFiles
import me.zhanghai.android.files.provider.document.DocumentMoveTest
import me.zhanghai.android.files.provider.document.isDocumentPath
import me.zhanghai.android.files.provider.linux.SYSCALL_PACKAGE
import me.zhanghai.android.files.provider.linux.ShadowFolderSync
import me.zhanghai.android.files.provider.linux.ShadowSyscall
import me.zhanghai.android.files.provider.linux.SyscallLog
import me.zhanghai.android.files.provider.linux.syscall.SyscallException
import me.zhanghai.android.files.provider.root.RootStrategy
import me.zhanghai.android.files.provider.root.RootablePath
import me.zhanghai.android.files.settings.FolderColors
import me.zhanghai.android.files.settings.HiddenFromView
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.storage.DocumentTree
import me.zhanghai.android.files.storage.StorageVolumeListLiveData
import me.zhanghai.android.files.storage.VolumeAccess
import me.zhanghai.android.files.storage.VolumeAccessDialogActivity
import me.zhanghai.android.files.storage.VolumeAccessRequiredException
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.startJournalsAgain
import me.zhanghai.android.files.vault.Vault
import me.zhanghai.android.files.vault.VaultSession
import me.zhanghai.android.files.vault.clearVault
import me.zhanghai.android.files.viewer.audio.PlaylistStore
import me.zhanghai.android.files.viewer.deleteViewerFile
import me.zhanghai.android.files.viewer.video.VideoResumeStore
import org.apache.ftpserver.usermanager.impl.BaseUser
import org.apache.ftpserver.usermanager.impl.WritePermission
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowMediaScannerConnection
import org.robolectric.shadows.ShadowToast
import org.robolectric.shadows.StorageVolumeBuilder

/**
 * An SD card on Android 7 to 10 (#619): the direct path is there to read, and every change goes through the document tree
 * the user allows once. The card's own folder refuses the app here as on a device; the folders in it do not, so each
 * test also looks at what the system's provider was asked to do.
 */
@Config(
    sdk = [24, 28, 29], shadows = [ShadowSyscall::class, ShadowFolderSync::class],
    instrumentedPackages = [SYSCALL_PACKAGE]
)
class SdCardFileJobTest : FileJobTestBase() {
    private val context get() = RuntimeEnvironment.getApplication()
    private lateinit var card: File
    private lateinit var provider: DocumentMoveTest.FolderProvider

    /** Below Android 13 the volume list registers its receiver with this permission, before any @Before of this class. */
    @get:Rule
    val receiverPermission = object : ExternalResource() {
        override fun before() =
            shadowOf(context).grantPermissions(
                "${context.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE
            )
    }

    private val written = mutableListOf<String>()
    private val deleted = mutableListOf<String>()
    private val renamed = mutableListOf<String>()

    @Before
    fun insertCard() {
        SyscallLog.reset()
        // Files are opened through Android's hidden java.nio classes.
        mockkObject(NioUtilsCompat)
        every { NioUtilsCompat.newFileChannel(any(), any(), any()) } answers {
            val descriptor = secondArg<FileDescriptor>()
            if (thirdArg<Int>() and OsConstants.O_ACCMODE == OsConstants.O_RDONLY) FileInputStream(descriptor).channel
            else FileOutputStream(descriptor).channel
        }
        // The provider's document id of the card is also the name of its folder: see FolderProvider.fileOf().
        val storage = dir("storage")
        card = dir(ROOT_ID, storage)
        provider = Robolectric.buildContentProvider(DocumentMoveTest.FolderProvider::class.java).create(
            ProviderInfo().apply {
                authority = AUTHORITY
                exported = true
                grantUriPermissions = true
            }
        ).get()
        provider.root = storage
        provider.afterOpenWrite = { written += it.name }
        // A folder steps aside before it goes, see DocumentFileSystemProvider.deleteDirectory().
        provider.onDelete = { deleted += if ((it.name.endsWith(".ORD") || ".ordo-bak-" in it.name) && it.isDirectory) renamed.lastOrNull() ?: it.name else it.name }
        provider.afterRename = { renamed += it.name }
        file("DCIM/old.jpg", "old", card)
        assertTrue(card.setWritable(false))
        assumeLocked(card.canWrite())
        // Asked in the background too, while a test unlocks the folder to put something on the card.
        VolumeAccess.canWrite = { it != card && it.canWrite() }
        insertVolume()
    }

    private fun insertVolume() {
        val volume = StorageVolumeBuilder("public:179,1", card, "SD card", Process.myUserHandle(), Environment.MEDIA_MOUNTED)
            .setIsPrimary(false).setIsRemovable(true).setFsUuid(UUID).build()
        shadowOf(context.getSystemService(StorageManager::class.java)).addStorageVolume(volume)
        reloadVolumes()
    }

    @After
    fun removeCard() {
        VolumeAccess.canWrite = File::canWrite
        unmockkObject(NioUtilsCompat)
        Settings.ROOT_STRATEGY.putValue(RootStrategy.AUTOMATIC)
        shadowOf(context.getSystemService(StorageManager::class.java)).resetStorageVolumeList()
        reloadVolumes()
    }

    private fun reloadVolumes() {
        StorageVolumeListLiveData::class.java.getDeclaredMethod("loadValue").apply { isAccessible = true }
            .invoke(StorageVolumeListLiveData)
    }

    private fun allow() = context.contentResolver.takePersistableUriPermission(
        TREE, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    )

    /** The path the home screen, the gallery and the music library use. */
    private fun direct(path: String = ""): Path = Paths.get(File(card, path).path)

    private fun question(): Intent {
        val notifications = shadowOf(context.getSystemService(NotificationManager::class.java))
        var intent: Intent? = null
        idleMainUntil {
            intent = notifications.allNotifications.firstNotNullOfOrNull { notification ->
                notification.contentIntent?.let { shadowOf(it).savedIntent }
                    ?.takeIf { it.component?.className == VolumeAccessDialogActivity::class.java.name }
            }
            intent != null
        }
        return intent!!
    }

    @Test
    fun theCardNeedsNoRootAndCanBeListed() {
        for (path in listOf(direct(), direct("DCIM"), direct("DCIM/old.jpg"))) {
            assertFalse((path as RootablePath).isRootRequired(false, false))
            assertFalse((path as RootablePath).isRootRequired(true, true))
        }
        assertEquals(listOf("DCIM"), direct().newDirectoryStream().use { it.map { path -> path.fileName.toString() } })
        assertTrue((Paths.get("/data/system") as RootablePath).isRootRequired(false, false))
    }

    /** As a USB stick below /mnt/media_rw, which no app may even look into. */
    @Test
    fun aStickHiddenFromAppsNeedsNoRootEither() {
        val storage = card.parentFile!!
        assertTrue(storage.setExecutable(false))
        try {
            assertFalse((direct() as RootablePath).isRootRequired(false, false))
            assertFalse((direct("DCIM") as RootablePath).isRootRequired(true, true))
            assertThrows(java8.nio.file.AccessDeniedException::class.java) { direct().newDirectoryStream() }
            allow()
            assertTrue(VolumeAccess.systemPath(direct())!!.isDocumentPath)
        } finally {
            storage.setExecutable(true)
        }
    }

    @Test
    fun onlyTheCardGoesThroughTheSystem() {
        assertThrows(VolumeAccessRequiredException::class.java) { VolumeAccess.writablePath(direct("DCIM")) }
        assertNull(VolumeAccess.systemPath(direct("DCIM")))
        allow()
        assertTrue(VolumeAccess.writablePath(direct("DCIM/a.jpg")).isDocumentPath)
        assertEquals("/DCIM/a.jpg", VolumeAccess.writablePath(direct("DCIM/a.jpg")).toString())
        assertEquals("/", VolumeAccess.writablePath(direct()).toString())
        // Ordo's own folder on the card, the internal storage and a card it may write to stay as they are.
        val own = direct("Android/data/${context.packageName}/files/a")
        assertEquals(own, VolumeAccess.writablePath(own))
        val internal = Paths.get(Environment.getExternalStorageDirectory().path + "/a")
        assertEquals(internal, VolumeAccess.writablePath(internal))
        Settings.ROOT_STRATEGY.putValue(RootStrategy.ALWAYS)
        assertEquals(direct("DCIM"), VolumeAccess.writablePath(direct("DCIM")))
        Settings.ROOT_STRATEGY.putValue(RootStrategy.AUTOMATIC)
        // What was found out stays until the card goes. Inserted again, it is looked at again.
        card.setWritable(true)
        VolumeAccess.canWrite = File::canWrite
        shadowOf(context.getSystemService(StorageManager::class.java)).resetStorageVolumeList()
        reloadVolumes()
        insertVolume()
        idleMainUntil { VolumeAccess.volumeOf(direct("DCIM")) == null }
        assertEquals(direct("DCIM"), VolumeAccess.writablePath(direct("DCIM")))
    }

    @Test
    @Config(sdk = [33])
    fun fromAndroid11OnNothingChanges() {
        assertNull(VolumeAccess.volumeOf(direct("DCIM")))
        assertEquals(direct("DCIM"), VolumeAccess.writablePath(direct("DCIM")))
    }

    @Test
    fun copyingFromTheCardNeedsNoPermission() {
        val target = dir("target")
        CopyFileJob(listOf(direct("DCIM/old.jpg")), target.path()).runJobOk()
        assertEquals(mapOf("old.jpg" to "old"), tree(target))
    }

    @Test
    fun copyingToTheCardWritesThroughTheSystem() {
        allow()
        CopyFileJob(listOf(file("new.txt", "new").path()), direct("DCIM")).runJobOk()
        assertEquals(mapOf("DCIM" to "/", "DCIM/old.jpg" to "old", "DCIM/new.txt" to "new"), tree(card))
        assertTrue("$written", written.isNotEmpty())
    }

    @Test
    fun replacingOnTheCardKeepsTheOldFileUntilTheNewOneIsWhole() {
        allow()
        val source = file("src/old.jpg", "new picture")
        val prompts = ScriptedPrompts().apply { answerConflicts(FileJobConflictAction.MERGE_OR_REPLACE) }
        provider.failWrites = true
        prompts.answerErrors(FileJobErrorAction.NEGATIVE)
        CopyFileJob(listOf(source.path()), direct("DCIM")).runJob(prompts)
        assertEquals("old", File(card, "DCIM/old.jpg").readText())
        provider.failWrites = false
        CopyFileJob(listOf(source.path()), direct("DCIM")).runJobOk(prompts)
        // The part file of the failed try is this provider's: it was made but could not be opened, so nobody but the
        // journal knows it is Ordo's; the next start removes it.
        assertEquals(
            mapOf("DCIM" to "/", "DCIM/old.jpg" to "new picture"), tree(card).filterKeys { ".ordo-part" !in it }
        )
        // Never into the old file itself.
        assertFalse("$written", "old.jpg" in written)
    }

    /** Android 9 renames and then throws (FileSystemProvider.renameDocument): every job must see what happened. */
    @Test
    fun aRenameAndroidNineReportsAsFailedIsNoFailure() {
        allow()
        provider.afterRename = { throw FileNotFoundException("Missing file for $it") }
        val prompts = ScriptedPrompts().apply { answerConflicts(FileJobConflictAction.MERGE_OR_REPLACE) }
        file("DCIM/sub/a.jpg", "old", card)
        CopyFileJob(listOf(file("src/a.jpg", "new picture").path()), direct("DCIM/sub")).runJobOk(prompts)
        assertEquals(mapOf("a.jpg" to "new picture"), tree(File(card, "DCIM/sub")))
        RenameFileJob(direct("DCIM/sub/a.jpg"), "renamed.jpg").runJobOk()
        RenameFileJob(direct("DCIM/sub"), "Photos").runJobOk()
        val photos = File(card, "DCIM/Photos")
        assertEquals(mapOf("renamed.jpg" to "new picture"), tree(photos))
        clearVault()
        VaultSession.unlock {}
        try {
            MoveToVaultJob(listOf(direct("DCIM/Photos/renamed.jpg"))).runJobOk()
            RestoreVaultJob(Vault.store.entries()).runJobOk()
            assertEquals(emptyList<Any>(), Vault.store.entries())
        } finally {
            VaultSession.lock()
            clearVault()
        }
        assertEquals(mapOf("renamed.jpg" to "new picture"), tree(photos))
        val target = dir("target")
        MoveFileJob(listOf(direct("DCIM/Photos")), target.path()).runJobOk()
        assertEquals(mapOf("Photos" to "/", "Photos/renamed.jpg" to "new picture"), tree(target))
        assertEquals(mapOf("DCIM" to "/", "DCIM/old.jpg" to "old"), tree(card))
    }

    @Test
    fun aFolderIsNotCopiedIntoItself() {
        allow()
        file("DCIM/sub/a.txt", "a", card)
        val prompts = ScriptedPrompts().apply { answerErrors(FileJobErrorAction.NEGATIVE) }
        CopyFileJob(listOf(direct("DCIM")), direct("DCIM/sub")).runJob(prompts)
        assertEquals(1, prompts.errors.size)
        assertEquals(mapOf("DCIM" to "/", "DCIM/old.jpg" to "old", "DCIM/sub" to "/", "DCIM/sub/a.txt" to "a"), tree(card))
    }

    @Test
    fun movingRenamingCreatingAndDeletingGoThroughTheSystem() {
        allow()
        val target = dir("target")
        file("DCIM/move.txt", "move", card)
        MoveFileJob(listOf(direct("DCIM/move.txt")), target.path()).runJobOk()
        assertEquals(mapOf("move.txt" to "move"), tree(target))
        MoveFileJob(listOf(File(target, "move.txt").path()), direct("DCIM")).runJobOk()
        assertEquals(emptyMap<String, String>(), tree(target))
        RenameFileJob(direct("DCIM/move.txt"), "renamed.txt").runJobOk()
        CreateFileJob(direct("DCIM/folder"), true).runJobOk()
        assertEquals(
            mapOf("DCIM" to "/", "DCIM/old.jpg" to "old", "DCIM/renamed.txt" to "move", "DCIM/folder" to "/"), tree(card)
        )
        assertEquals(listOf("move.txt"), deleted)
        DeleteFileJob(listOf(direct("DCIM/renamed.txt"), direct("DCIM/folder")), true).runJobOk()
        assertEquals(mapOf("DCIM" to "/", "DCIM/old.jpg" to "old"), tree(card))
        assertEquals(listOf("move.txt", "renamed.txt", "folder"), deleted)
    }

    @Test
    fun aLinkFileIsMadeAndGetsANewTargetThroughTheSystem() {
        allow()
        val link = direct("DCIM/a.ordolink")
        WriteLinkJob(link, direct("DCIM/old.jpg"), false).runJobOk()
        // The address of the card itself, not that of the provider it was written through.
        assertEquals("ordo-link 1\n${direct("DCIM/old.jpg").toUri()}\n", File(card, "DCIM/a.ordolink").readText())
        assertTrue("$written", written.isNotEmpty())
        written.clear()
        WriteLinkJob(link, direct("DCIM"), true).runJobOk()
        assertEquals(direct("DCIM"), me.zhanghai.android.files.filelist.OrdoLink.read(link))
        assertEquals(setOf("old.jpg", "a.ordolink"), File(card, "DCIM").list()!!.toSet())
        assertTrue("$written", written.isNotEmpty() && "a.ordolink" !in written)
    }

    @Test
    fun savingATextReplacesItThroughTheSystem() {
        allow()
        val note = file("DCIM/note.txt", "before", card)
        var saved: Boolean? = null
        WriteFileJob(direct("DCIM/note.txt"), "after".toByteArray(), { saved = it }).runJobOk()
        idleMainUntil { saved != null }
        assertEquals(true, saved)
        assertEquals("after", note.readText())
        assertFalse("$written", "note.txt" in written)
    }

    @Test
    fun theFirstChangeAsksAndGoesOnWithThePermission() {
        FileJobService.copy(listOf(file("new.txt", "new").path()), direct("DCIM"), context)
        val activity = Robolectric.buildActivity(VolumeAccessDialogActivity::class.java, question()).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        val continueButton = dialog.getButton(DialogInterface.BUTTON_POSITIVE)
        continueButton.performClick()
        var request = shadowOf(activity).nextStartedActivityForResult
        assertEquals(
            if (Build.VERSION.SDK_INT >= 29) Intent.ACTION_OPEN_DOCUMENT_TREE
            else "android.os.storage.action.OPEN_EXTERNAL_DIRECTORY",
            request.intent.action
        )
        // Refused, or refused for good: the dialog stays, and the next try is the file picker everywhere.
        shadowOf(activity).receiveResult(request.intent, Activity.RESULT_CANCELED, null)
        assertTrue(dialog.isShowing)
        continueButton.performClick()
        request = shadowOf(activity).nextStartedActivityForResult
        assertEquals(Intent.ACTION_OPEN_DOCUMENT_TREE, request.intent.action)
        // Only a folder of the card is not enough.
        val folder = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "$UUID:DCIM")
        shadowOf(activity).receiveResult(request.intent, Activity.RESULT_OK, Intent().setData(folder))
        assertTrue(dialog.isShowing)
        assertEquals(1, FileJobService.runningJobCount)
        continueButton.performClick()
        request = shadowOf(activity).nextStartedActivityForResult
        shadowOf(activity).receiveResult(request.intent, Activity.RESULT_OK, Intent().setData(TREE))
        assertTrue(activity.isFinishing)
        idleMainUntil { FileJobService.runningJobCount == 0 }
        assertEquals("new", File(card, "DCIM/new.txt").readText())
        assertTrue(context.contentResolver.persistedUriPermissions.single().run { uri == TREE && isWritePermission })
        // For good: the next change asks nothing.
        ShadowToast.reset()
        CreateFileJob(direct("DCIM/folder"), true).runJobOk()
        assertTrue(File(card, "DCIM/folder").isDirectory)
    }

    @Test
    fun refusingLeavesEverythingAsItWas() {
        val source = file("new.txt", "new")
        FileJobService.move(listOf(source.path()), direct("DCIM"), context)
        Robolectric.buildActivity(VolumeAccessDialogActivity::class.java, question()).setup()
        shadowOf(Looper.getMainLooper()).idle()
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        idleMainUntil { FileJobService.runningJobCount == 0 }
        assertEquals("new", source.readText())
        assertEquals(mapOf("DCIM" to "/", "DCIM/old.jpg" to "old"), tree(card))
    }

    /** A film in a folder of the card with everything Ordo remembers about both under the direct path. */
    private fun rememberedFilm(name: String = "film.mp4"): File {
        val film = file("DCIM/sub/$name", "film", card)
        FolderColors.set(listOf(direct("DCIM/sub")), "blue")
        HiddenFromView.add(listOf(direct("DCIM/sub/$name")))
        idleMainUntil { FolderColors.get(direct("DCIM/sub")) != null && HiddenFromView.contains(direct("DCIM/sub/$name")) }
        PlaylistStore.video().write(LIST, listOf(film.path))
        resumePlaces.edit().clear().putString("${direct("DCIM/sub/$name").toUri()}|4|0", "1:2").commit()
        return film
    }

    private val resumePlaces get() = context.getSharedPreferences(VideoResumeStore.PREFERENCES_NAME, Context.MODE_PRIVATE)

    private val editStore by lazy { EditRecipeStore(File(context.noBackupFilesDir, "image-edit-recipes").toPath()) }

    /** The editor cannot write beside a picture on the card, so the edit is in Ordo's own folder. */
    private fun edited(path: String): File {
        val picture = file(path, "picture", card)
        val edit = editStore.privateSidecarFor(picture.toPath()).toFile()
        edit.parentFile!!.mkdirs()
        edit.writeText(EDIT)
        EditRecipeStore.invalidateLookup()
        return edit
    }

    private fun assertForgotten(film: File) {
        assertEquals(emptyList<String>(), PlaylistStore.video().read(LIST))
        assertEquals(emptyMap<String, Any>(), resumePlaces.all)
        assertTrue(film.path in ShadowMediaScannerConnection.getSavedPaths())
    }

    @Test
    fun deletingAFolderForgetsEverythingAboutTheFilesInIt() {
        allow()
        val film = rememberedFilm()
        val edit = edited("DCIM/sub/photo.jpg")
        DeleteFileJob(listOf(direct("DCIM/sub")), true).runJobOk()
        assertEquals(mapOf("DCIM" to "/", "DCIM/old.jpg" to "old"), tree(card))
        assertForgotten(film)
        assertFalse("the edit of the deleted picture", edit.exists())
        idleMainUntil { FolderColors.get(direct("DCIM/sub")) == null && !HiddenFromView.contains(direct("DCIM/sub/film.mp4")) }
    }

    @Test
    fun renamingAFolderTakesItsColourTheHiddenFilesAndTheEditsAlong() {
        allow()
        rememberedFilm()
        val edit = edited("DCIM/sub/photo.jpg")
        RenameFileJob(direct("DCIM/sub"), "new").runJobOk()
        idleMainUntil { FolderColors.get(direct("DCIM/new")) != null && HiddenFromView.contains(direct("DCIM/new/film.mp4")) }
        assertNull(FolderColors.get(direct("DCIM/sub")))
        assertFalse(HiddenFromView.contains(direct("DCIM/sub/film.mp4")))
        assertFalse(edit.exists())
        assertEquals(EDIT, editStore.filesFor(File(card, "DCIM/new/photo.jpg").toPath()).values.single().toFile().readText())
        assertTrue("${card.path}/DCIM/new" in ShadowMediaScannerConnection.getSavedPaths())
    }

    /** A stick only the system reaches: the direct path names the edits, but nothing may be read through it. */
    @Test
    fun aFolderIsRenamedWhereOnlyTheSystemReachesTheFiles() {
        allow()
        // Any edit in Ordo's folder makes a folder rename look for those that must follow it.
        val edit = edited("DCIM/photo.jpg")
        file("DCIM/sub/a.jpg", "a", card)
        SyscallLog.before = { call ->
            if (card.path in call) throw SyscallException(call, OsConstants.EACCES)
        }
        RenameFileJob(direct("DCIM/sub"), "new").runJobOk()
        assertEquals("a", File(card, "DCIM/new/a.jpg").readText())
        assertFalse(File(card, "DCIM/sub").exists())
        assertTrue(edit.exists())
    }

    /** Another job can get the permission while the question of this one is still open. */
    @Test
    fun cancelKeepsTheFileAlthoughThePermissionCameFromElsewhere() {
        val result = CoroutineScope(Dispatchers.IO).async {
            runCatching { deleteViewerFile(direct("DCIM/old.jpg"), true) }
        }
        val intent = question()
        allow()
        Robolectric.buildActivity(VolumeAccessDialogActivity::class.java, intent).setup()
        shadowOf(Looper.getMainLooper()).idle()
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        idleMainUntil { result.isCompleted }
        assertTrue(runBlocking { result.await() }.exceptionOrNull() is VolumeAccessRequiredException)
        assertEquals("old", File(card, "DCIM/old.jpg").readText())
        assertEquals(emptyList<String>(), deleted)
    }

    @Test
    fun movingAndRenamingAPictureTakeItsEditAlong() {
        allow()
        val edit = edited("DCIM/photo.jpg")
        RenameFileJob(direct("DCIM/photo.jpg"), "renamed.jpg").runJobOk()
        assertFalse(edit.exists())
        val renamed = File(card, "DCIM/renamed.jpg")
        assertEquals(EDIT, editStore.filesFor(renamed.toPath()).values.single().toFile().readText())
        val target = File(context.filesDir, "moved").apply { deleteRecursively(); mkdirs() }
        MoveFileJob(listOf(direct("DCIM/renamed.jpg")), Paths.get(target.path)).runJobOk()
        assertEquals(EDIT, editStore.filesFor(File(target, "renamed.jpg").toPath()).values.single().toFile().readText())
        assertEquals(mapOf("DCIM" to "/", "DCIM/old.jpg" to "old"), tree(card))
        assertTrue(renamed.path in ShadowMediaScannerConnection.getSavedPaths())
    }

    @Test
    fun theVaultTakesAFileFromTheCardWithAllTracesAndGivesItBack() {
        allow()
        clearVault()
        VaultSession.unlock {}
        try {
            val film = rememberedFilm()
            val edit = edited("DCIM/photo.jpg")
            MoveToVaultJob(listOf(direct("DCIM/sub/film.mp4"), direct("DCIM/photo.jpg"))).runJobOk()
            assertEquals(mapOf("DCIM" to "/", "DCIM/old.jpg" to "old", "DCIM/sub" to "/"), tree(card))
            // Here the folder itself would let Ordo delete; on a card only the system may.
            assertEquals(listOf("film.mp4", "photo.jpg"), deleted)
            assertForgotten(film)
            assertFalse("the edit of the hidden picture", edit.exists())
            RestoreVaultJob(Vault.store.entries()).runJobOk()
            assertEquals(emptyList<Any>(), Vault.store.entries())
            assertEquals("film", film.readText())
            assertEquals("picture", File(card, "DCIM/photo.jpg").readText())
            assertEquals(listOf(film.path), PlaylistStore.video().read(LIST))
            assertEquals(
                EDIT, editStore.filesFor(File(card, "DCIM/photo.jpg").toPath()).values.single().toFile().readText()
            )
        } finally {
            VaultSession.lock()
            clearVault()
        }
    }

    @Test
    fun aRefusedPermissionLeavesTheFileOutOfTheVault() {
        clearVault()
        FileJobService.moveToVault(listOf(direct("DCIM/old.jpg")), context)
        Robolectric.buildActivity(VolumeAccessDialogActivity::class.java, question()).setup()
        shadowOf(Looper.getMainLooper()).idle()
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        idleMainUntil { FileJobService.runningJobCount == 0 }
        assertEquals("old", File(card, "DCIM/old.jpg").readText())
        assertEquals(emptyList<Any>(), Vault.store.entries())
    }

    /** Android moves a document with its name and refuses one that is taken in the target. */
    @Test
    fun keepingBothWorksWithinTheCard() {
        allow()
        provider.canMove = true
        file("DCIM/a/x.jpg", "moved", card)
        file("DCIM/b/x.jpg", "there", card)
        // The name it gets is taken where it comes from: neither name is free in both folders.
        file("DCIM/a/both.jpg", "bystander", card)
        val prompts = ScriptedPrompts().apply { answerConflicts(FileJobConflictAction.RENAME, name = "both.jpg") }
        MoveFileJob(listOf(direct("DCIM/a/x.jpg")), direct("DCIM/b")).runJobOk(prompts)
        assertEquals(mapOf("both.jpg" to "bystander"), tree(File(card, "DCIM/a")))
        assertEquals(mapOf("x.jpg" to "there", "both.jpg" to "moved"), tree(File(card, "DCIM/b")))
    }

    @Test
    fun aMoveWithinTheCardThatFailsHalfwayGoesBack() {
        allow()
        provider.canMove = true
        file("DCIM/a/x.jpg", "moved", card)
        file("DCIM/b/x.jpg", "there", card)
        for (failing in 1..2) {
            var change = 0
            provider.beforeRename = { if (++change == failing) throw FileNotFoundException("Card trouble") }
            val prompts = ScriptedPrompts().apply {
                answerConflicts(FileJobConflictAction.RENAME, name = "both.jpg")
                answerErrors(FileJobErrorAction.NEGATIVE)
            }
            MoveFileJob(listOf(direct("DCIM/a/x.jpg")), direct("DCIM/b")).runJob(prompts)
            assertEquals("$failing", mapOf("x.jpg" to "moved"), tree(File(card, "DCIM/a")))
            assertEquals("$failing", mapOf("x.jpg" to "there"), tree(File(card, "DCIM/b")))
        }
    }

    private fun scanned(path: String): ScannedFile = File(card, path).let {
        ScannedFile(it.path, it.length(), it.lastModified(), StorageAnalysis.identity(it, it.isDirectory))
    }

    @Test
    fun theAnalysisCleansUpOnTheCardThroughTheSystem() {
        allow()
        file("DCIM/big.bin", "big", card)
        dir("DCIM/empty", card)
        val file = scanned("DCIM/big.bin")
        AnalysisFileJob(card.path, listOf(file), setOf(file.path)).runJobOk()
        val folder = scanned("DCIM/empty")
        AnalysisFileJob(card.path, listOf(folder), setOf(folder.path), folders = true).runJobOk()
        assertEquals(mapOf("DCIM" to "/", "DCIM/old.jpg" to "old"), tree(card))
        assertEquals(listOf("big.bin", "empty"), deleted)
    }

    // Robolectric's lstat for Android 7 knows no inodes, by which the analysis tells copies from links.
    @Test
    @Config(sdk = [28, 29])
    fun aCopyOnTheCardGoesAndComesBackThroughTheSystem() {
        allow()
        startJournalsAgain()
        val content = "the same content ".repeat(100)
        file("DCIM/one.txt", content, card)
        file("DCIM/two.txt", content, card)
        val group = StorageAnalysis.duplicates(StorageAnalysis.scan(card, { false }) {}).single()
        val gone = File(card, "DCIM/two.txt")
        // FAT times are too coarse to trust: the copy steps aside before the last look.
        val selection = DuplicateSelection(card.path, listOf(group), setOf(gone.path)) { false }
        val job = DuplicateFileJob(selection, setOf(gone.path))
        job.runJobOk()
        assertFalse(gone.exists())
        assertEquals(1, deleted.size)
        assertEquals(1, renamed.size)
        UndoAnalysisFileJob(job).runJobOk()
        assertEquals(content, gone.readText())
        assertTrue("$written", written.isNotEmpty())
        assertEquals(setOf("DCIM", "DCIM/old.jpg", "DCIM/one.txt", "DCIM/two.txt"), tree(card).keys)
    }

    /** A card that was in a newer Android brings its own trash along. */
    @Test
    fun aTrashOnTheCardGivesItsFilesBackThroughTheSystem() {
        allow()
        provider.canMove = true
        val entry = TrashEntry("1700000000000-abcd", card.path, "${card.path}/DCIM/back.jpg", 1_700_000_000_000)
        file(".OrdoTrash/files/${entry.id}", "back", card.also { it.setWritable(true) })
        file(".OrdoTrash/info/${entry.id}.info", "path=x", card)
        assertTrue(card.setWritable(false))
        RestoreTrashJob(listOf(entry)).runJobOk()
        assertEquals("back", File(card, "DCIM/back.jpg").readText())
        assertFalse(entry.file.exists())
        assertFalse(entry.infoFile.exists())
        assertTrue("$renamed", entry.id in renamed)
        assertEquals(listOf("${entry.id}.info"), deleted)
    }

    /** Emptied folders are the clean-up, a photo that arrives meanwhile is not. */
    @Test
    fun aFolderOnTheCardThatFillsUpMeanwhileStays() {
        allow()
        val user = BaseUser().apply { name = "u"; authorities = listOf(WritePermission()) }
        val folder = dir("DCIM/empty", card)
        fun analysis() = scanned("DCIM/empty").let { AnalysisFileJob(card.path, listOf(it), setOf(it.path), folders = true) }
        provider.beforeRename = { throw FileNotFoundException("Card trouble") }
        assertEquals(1, analysis().apply { runJob() }.failures)
        assertFalse(ProviderFtpFile(direct("DCIM/empty"), Paths.get("DCIM/empty"), user).delete())
        assertTrue(folder.isDirectory)
        provider.beforeRename = { if (it == folder) File(folder, "photo.jpg").writeText("photo") }
        val job = analysis()
        job.runJob()
        assertEquals(emptySet<String>(), job.removed)
        assertEquals(mapOf("photo.jpg" to "photo"), tree(folder))
        assertTrue(File(folder, "photo.jpg").delete())
        assertFalse(ProviderFtpFile(direct("DCIM/empty"), Paths.get("DCIM/empty"), user).delete())
        assertEquals(mapOf("photo.jpg" to "photo"), tree(folder))
        assertTrue(File(folder, "photo.jpg").delete())
        DeleteFileJob(listOf(direct("DCIM/empty")), true).runJob()
        assertEquals(mapOf("photo.jpg" to "photo"), tree(folder))
    }

    @Test
    @Config(sdk = [28, 29])
    fun songInfoOnTheCardIsSavedAndUndoneThroughTheSystem() {
        allow()
        val song = File(card, "DCIM/song.mp3")
        javaClass.getResourceAsStream("/tags/song.mp3")!!.use { input -> song.outputStream().use { input.copyTo(it) } }
        val before = song.readBytes()
        val backup = SongTagIo.write(song, TagChanges(mapOf(TagField.TITLE to "New")), File(context.cacheDir, "tag-backups"))
        assertEquals("New", SongTagIo.read(song)[TagField.TITLE])
        assertTrue("$written", written.isNotEmpty())
        assertFalse("song.mp3" in written)
        written.clear()
        SongTagIo.restore(SongEdit(song, backup))
        assertArrayEquals(before, song.readBytes())
        assertTrue("$written", written.isNotEmpty())
        // A card that breaks down keeps the song as it was.
        provider.failWrites = true
        assertThrows(IOException::class.java) {
            SongTagIo.write(song, TagChanges(mapOf(TagField.TITLE to "Lost")), File(context.cacheDir, "tag-backups"))
        }
        assertArrayEquals(before, song.readBytes())
    }

    @Test
    fun theFtpServerChangesTheCardOnlyWithThePermission() {
        val user = BaseUser().apply { name = "u"; authorities = listOf(WritePermission()) }
        fun ftp(path: String) = ProviderFtpFile(direct(path), Paths.get(path), user)
        assertFalse(ftp("DCIM/old.jpg").isWritable)
        assertFalse(ftp("DCIM/old.jpg").isRemovable)
        assertThrows(IOException::class.java) { ftp("DCIM/up.txt").createOutputStream(0) }
        allow()
        ftp("DCIM/up.txt").createOutputStream(0).use { it.write("up".toByteArray()) }
        assertEquals("up", File(card, "DCIM/up.txt").readText())
        assertEquals(listOf("up.txt"), written)
        assertTrue(ftp("DCIM/dir").mkdir())
        assertTrue(ftp("DCIM/up.txt").move(ftp("DCIM/renamed.txt")))
        assertFalse(ftp("DCIM/renamed.txt").setLastModified(0))
        assertTrue(ftp("DCIM/renamed.txt").delete())
        assertTrue(ftp("DCIM/dir").delete())
        assertEquals(listOf("renamed.txt", "dir"), deleted)
        assertEquals(mapOf("DCIM" to "/", "DCIM/old.jpg" to "old"), tree(card))
    }

    /** The editor keeps its changes apart from a picture it cannot write beside: nothing to ask for. */
    @Test
    fun editingAPictureOnTheCardNeedsNoPermission() {
        val folder = File(card, "DCIM")
        assertTrue(folder.setWritable(false))
        val picture = File(folder, "old.jpg").toPath()
        val recipe = EditRecipe(listOf(ExposureOperation(1f)))
        editStore.save(picture, recipe)
        assertEquals(recipe, editStore.load(picture)!!.recipe)
        assertTrue(folder.setWritable(true))
        assertEquals(mapOf("DCIM" to "/", "DCIM/old.jpg" to "old"), tree(card))
    }

    /** On Android 7 to 10 the menu and the home screen list the folders of messengers that are there: a disk look. */
    @Test
    fun messengerFoldersAreNeverLookedForOnTheMainThread() {
        val looks = java.util.Collections.synchronizedList(mutableListOf<Boolean>())
        mockkObject(JavaFile)
        try {
            every { JavaFile.isDirectory(any()) } answers {
                looks += Looper.myLooper() == Looper.getMainLooper()
                firstArg<String>().endsWith("/MicroMsg/Download")
            }
            fun folders(): List<String> = standardDirectories.map { it.relativePath }.filter { "MicroMsg" in it }
            navigationItems.size
            folders()
            kotlin.concurrent.thread { HomeRepository(context).loadQuickAccess() }.join()
            assertTrue(looks.isNotEmpty())
            assertEquals(emptyList<Boolean>(), looks.filter { it })
            assertEquals(listOf("Android/data/com.tencent.mm/MicroMsg/Download"), folders())
            // The menu follows, and the next start knows it from the beginning.
            idleMainUntil { StandardDirectoriesLiveData.value!!.any { "MicroMsg" in it.relativePath } }
        } finally {
            unmockkObject(JavaFile)
        }
    }

    private fun recoverAsANewProcess() {
        startJournalsAgain()
        val resolver = Class.forName("me.zhanghai.android.files.provider.document.resolver.DocumentResolver")
        for (cache in listOf("pathDocumentIdCache", "directoryCursorCache")) {
            (resolver.getDeclaredField(cache).apply { isAccessible = true }.get(null) as MutableMap<*, *>).clear()
        }
        // As old as after a real kill: only then a part file is nobody's any more.
        folder.root.walkTopDown().filter { ".ordo-part" in it.name }.forEach { it.setLastModified(0) }
        putBackReplacedFiles()
        cleanUpLeftOverPartFiles()
    }

    private class Snapshot(private val roots: List<File>) {
        private val copies = roots.map { java.nio.file.Files.createTempDirectory("snapshot").toFile() }

        init {
            roots.zip(copies).forEach { (root, copy) -> copy(root, copy) }
        }

        private fun copy(from: File, to: File) = from.walkTopDown().filter { it != from }.forEach {
            val target = File(to, it.relativeTo(from).path)
            if (it.isDirectory) target.mkdirs()
            else java.nio.file.Files.copy(it.toPath(), target.toPath(),
                java.nio.file.StandardCopyOption.COPY_ATTRIBUTES, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }

        fun delete() = copies.forEach { it.deleteRecursively() }

        fun putBack() = roots.zip(copies).forEach { (root, copy) ->
            root.walkTopDown().forEach { it.setWritable(true) }
            root.listFiles()!!.forEach { it.deleteRecursively() }
            copy(copy, root)
        }
    }

    /**
     * Runs [run] and puts the disk back as it was before and after every single change the system made for it: the process
     * may end at each. After the next start every one of [contents] must be there, whole, and nothing may have a name
     * that is not in [names] (or one of them with " (2)"). [check] says what else is wrong then. Then the same again, and
     * by chance, before the next start another app puts a file or a folder at one of those names, or somebody edits a
     * file, or the card is out: nothing may be missing then either, and what is not Ordo's stays as it is.
     */
    private fun killAtEveryChange(
        names: Set<String>, contents: Set<String>, check: (Map<String, String>) -> String? = { null }, run: () -> Unit
    ) {
        startJournalsAgain()
        val roots = listOf(folder.root, context.noBackupFilesDir)
        val snapshots = mutableListOf<Pair<String, Snapshot>>()
        var step = 0
        provider.onChange = { isBefore -> snapshots += "${if (isBefore) "before" else "after"} ${++step / 2}" to Snapshot(roots) }
        run()
        provider.onChange = {}
        snapshots += "end" to Snapshot(roots)
        assertTrue("Only ${snapshots.size} moments", snapshots.size > 2)
        val number = Regex(""" \([23]\)(?=(\.[^./]*)?(/|$))""")
        fun numbered(name: String): String {
            val dot = name.lastIndexOf('.').takeIf { it > name.lastIndexOf('/') } ?: name.length
            return name.substring(0, dot) + " (2)" + name.substring(dot)
        }
        val problems = mutableListOf<String>()
        for ((at, snapshot) in snapshots) {
            for (seed in 0..6) {
                snapshot.putBack()
                val random = java.util.Random(at.hashCode() * 31L + seed)
                var moment = "$at/$seed"
                var strange = emptyMap<String, String>()
                var isEdited = false
                if (seed > 0) when (random.nextInt(4)) {
                    0, 1 -> {
                        val name = (names + names.map(::numbered)).sorted()
                            .filter { !File(card, it).exists() && File(card, it).parentFile!!.isDirectory }
                            .let { if (it.isEmpty()) null else it[random.nextInt(it.size)] }
                        val before = tree(card)
                        if (name != null && random.nextBoolean()) File(card, name).writeText("strange")
                        else if (name != null) file("$name/strange.txt", "strange", card)
                        strange = tree(card) - before.keys
                        moment += " with ${strange.keys}"
                    }
                    2 -> {
                        val files = card.walk().filter { it.isFile && ".ordo-part" !in it.name }.sorted().toList()
                        files[random.nextInt(files.size)].apply {
                            appendText(" edited")
                            moment += " edited $name"
                        }
                        isEdited = true
                    }
                    3 -> {
                        provider.isOut = true
                        recoverAsANewProcess()
                        provider.isOut = false
                        moment += " without the card"
                    }
                }
                recoverAsANewProcess()
                val all = tree(card)
                (strange - all.filter { strange[it.key] == it.value }.keys).mapTo(problems) { "$moment: $it was touched: $all" }
                val files = (all - strange.keys).mapValues { it.value.removeSuffix(" edited") }
                (contents - files.values.toSet()).mapTo(problems) { "$moment: \"$it\" is gone from $all" }
                files.keys.filter { it.replace(number, "") !in names }.mapTo(problems) { "$moment: nobody knows $it" }
                if (strange.isEmpty()) check(files)?.let { problems += "$moment: $it in $all" }
            }
            snapshot.putBack()
            snapshot.delete()
        }
        assertEquals(problems.take(10).joinToString("\n"), 0, problems.size)
    }

    private fun prepareForKills() {
        allow()
        runCatching {
            java8.nio.file.spi.FileSystemProvider
                .installProvider(me.zhanghai.android.files.provider.document.DocumentFileSystemProvider)
        }
        provider.canMove = true
        provider.isStorage = true
        assertTrue(File(card, "DCIM/old.jpg").delete())
        file("DCIM/a/x.txt", "the new content", card)
        file("DCIM/b/x.txt", "the old content", card)
    }

    private val folders = setOf("DCIM", "DCIM/a", "DCIM/b")

    private fun oldOrNew(files: Map<String, String>): String? =
        "no whole x.txt".takeIf { files["DCIM/b/x.txt"] !in listOf("the new content", "the old content") }

    private fun replace() = ScriptedPrompts().apply { answerConflicts(FileJobConflictAction.MERGE_OR_REPLACE) }

    @Test
    @Config(sdk = [28])
    fun aKillWhileReplacingWithinTheCardLeavesTheOldOrTheNewFile() {
        prepareForKills()
        killAtEveryChange(folders + setOf("DCIM/a/x.txt", "DCIM/b/x.txt"), setOf("the new content"), ::oldOrNew) {
            CopyFileJob(listOf(direct("DCIM/a/x.txt")), direct("DCIM/b")).runJobOk(replace())
        }
    }

    @Test
    @Config(sdk = [28])
    fun aKillWhileReplacingFromTheInternalStorageLeavesTheOldOrTheNewFile() {
        prepareForKills()
        val source = file("src/x.txt", "the new content")
        killAtEveryChange(folders + setOf("DCIM/a/x.txt", "DCIM/b/x.txt"), emptySet(), ::oldOrNew) {
            CopyFileJob(listOf(source.path()), direct("DCIM/b")).runJobOk(replace())
        }
    }

    /** As from another app's folder or a second card: the system cannot move there, the bytes are copied. */
    @Test
    @Config(sdk = [28])
    fun aKillWhileMovingByCopyLeavesNoHalfFile() {
        prepareForKills()
        provider.canMove = false
        for (name in listOf("x.txt", "new.txt")) {
            file("DCIM/a/$name", "the new content", card)
            killAtEveryChange(
                folders + setOf("DCIM/a/x.txt", "DCIM/a/new.txt", "DCIM/b/x.txt", "DCIM/b/new.txt"),
                setOf("the new content"),
                { files ->
                    "a half file".takeIf { (files - folders).values.any { it !in listOf("the new content", "the old content") } }
                }
            ) { MoveFileJob(listOf(direct("DCIM/a/$name")), direct("DCIM/b")).runJobOk(replace()) }
        }
    }

    @Test
    @Config(sdk = [28])
    fun aKillWhileMovingOverAFileLosesNeither() {
        prepareForKills()
        killAtEveryChange(folders + setOf("DCIM/a/x.txt", "DCIM/b/x.txt"), setOf("the new content"), ::oldOrNew) {
            MoveFileJob(listOf(direct("DCIM/a/x.txt")), direct("DCIM/b")).runJobOk(replace())
        }
    }

    @Test
    @Config(sdk = [28])
    fun aKillWhileKeepingBothLeavesNoTravellingName() {
        prepareForKills()
        file("DCIM/a/both.txt", "bystander", card)
        killAtEveryChange(
            folders + setOf("DCIM/a/x.txt", "DCIM/a/both.txt", "DCIM/b/x.txt", "DCIM/b/both.txt"),
            setOf("the new content", "the old content", "bystander")
        ) {
            val prompts = ScriptedPrompts().apply { answerConflicts(FileJobConflictAction.RENAME, name = "both.txt") }
            MoveFileJob(listOf(direct("DCIM/a/x.txt")), direct("DCIM/b")).runJobOk(prompts)
        }
    }

    @Test
    @Config(sdk = [28])
    fun aKillWhileDeletingFoldersLeavesNoForeignName() {
        prepareForKills()
        file("DCIM/a/sub/deep/1.txt", "one", card)
        dir("DCIM/a/empty", card)
        killAtEveryChange(
            folders + setOf("DCIM/a/x.txt", "DCIM/b/x.txt", "DCIM/a/sub", "DCIM/a/sub/deep", "DCIM/a/sub/deep/1.txt",
                "DCIM/a/empty"),
            setOf("the old content")
        ) { DeleteFileJob(listOf(direct("DCIM/a")), true).runJobOk() }
    }

    @Test
    @Config(sdk = [28])
    fun aKillWhileRestoringFromTheTrashOfTheCardKeepsTheFile() {
        prepareForKills()
        val entry = TrashEntry("1700000000000-abcd", card.path, "${card.path}/DCIM/a/back.jpg", 1_700_000_000_000)
        val files = ".OrdoTrash/files/${entry.id}"
        val info = ".OrdoTrash/info/${entry.id}.info"
        assertTrue(card.setWritable(true))
        file(files, "back", card)
        file(info, "path=x", card)
        assertTrue(card.setWritable(false))
        killAtEveryChange(
            folders + setOf("DCIM/a/x.txt", "DCIM/b/x.txt", "DCIM/a/back.jpg", ".OrdoTrash", ".OrdoTrash/files",
                ".OrdoTrash/info", files, info),
            setOf("the new content", "the old content", "back")
        ) { RestoreTrashJob(listOf(entry)).runJobOk() }
    }

    /** A user's file with a name as Ordo's own on the way, and strangers with the same and similar names at the target. */
    @Test
    @Config(sdk = [28])
    fun acceptance2AUserFileWithSuchANameTakesNoStrangerWithIt() {
        prepareForKills()
        val name = ".ordo-bak-0123456789abcdef"
        assertTrue(File(card, "DCIM/b/x.txt").delete())
        file("DCIM/a/$name", "mine", card)
        val strangers = mapOf(
            "DCIM/b/$name" to "/", "DCIM/b/$name/photo.jpg" to "photo", "DCIM/b/copy of $name.jpg" to "a copy",
            "DCIM/a/copy of $name.jpg" to "another"
        )
        strangers.filterValues { it != "/" }.forEach { (path, text) -> file(path, text, card) }
        killAtEveryChange(
            folders + strangers.keys + setOf("DCIM/a/x.txt", "DCIM/a/$name", "DCIM/b/mine.txt"),
            setOf("mine", "photo", "a copy", "another"),
            { files -> strangers.filter { files[it.key] != it.value }.keys.takeIf { it.isNotEmpty() }?.let { "$it changed" } }
        ) {
            VolumeAccess.systemPath(direct("DCIM/a/$name"))!!.moveTo(VolumeAccess.systemPath(direct("DCIM/b/mine.txt"))!!)
        }
        assertEquals("mine", File(card, "DCIM/b/mine.txt").readText())
    }

    /** The provider gives another name than asked for, on the way or at the end, and the way back fails as well. */
    @Test
    @Config(sdk = [28])
    fun acceptance4ANameTheProviderChangedHidesNothing() {
        for (isAtTheEnd in listOf(false, true)) for (isUndone in listOf(true, false)) {
            prepareForKills()
            killAtEveryChange(
                folders + setOf("DCIM/a/x.txt", "DCIM/b/x.txt", "DCIM/b/both.txt", "DCIM/b/both (1).txt"),
                setOf("the new content", "the old content")
            ) {
                provider.nameOf = {
                    if (isAtTheEnd) it.replace("both.txt", "both (1).txt")
                    else if (it.startsWith(".ordo-bak") || it.startsWith("2 ")) "$it (1)" else it
                }
                provider.beforeRename = {
                    if (!isUndone && "(1)" in it.name) throw IllegalStateException("Card trouble")
                }
                assertThrows(java.io.IOException::class.java) {
                    VolumeAccess.systemPath(direct("DCIM/a/x.txt"))!!
                        .moveTo(VolumeAccess.systemPath(direct("DCIM/b/both.txt"))!!)
                }
                provider.nameOf = { it }
                provider.beforeRename = {}
            }
            File(card, "DCIM").listFiles()!!.forEach { it.deleteRecursively() }
            file("DCIM/old.jpg", "old", card)
        }
    }

    @Test
    @Config(sdk = [24])
    fun acceptance4ANullMoveBackKeepsBothRecordsUntilRestart() {
        prepareForKills()
        startJournalsAgain()
        val destination = File(card, "DCIM/b")
        var refused = false
        provider.beforeRename = { if (it.parentFile == destination) throw IllegalStateException("Rename failed") }
        provider.returnNullOnMove = {
            refused = it.parentFile == destination
            refused
        }
        assertThrows(IOException::class.java) {
            VolumeAccess.systemPath(direct("DCIM/a/x.txt"))!!
                .moveTo(VolumeAccess.systemPath(direct("DCIM/b/both.txt"))!!)
        }
        assertTrue(refused)
        val journal = File(context.noBackupFilesDir, "replaced-files")
        assertEquals(2, journal.readLines().size)
        provider.beforeRename = {}
        provider.returnNullOnMove = { false }
        recoverAsANewProcess()
        assertEquals(mapOf("x.txt" to "the old content", "both.txt" to "the new content"), tree(destination))
        assertTrue(journal.readText().isEmpty())
    }

    /** A second kill after the first recipe has its number must not split the picture and its edits. */
    @Test
    @Config(sdk = [28])
    fun aReplacedPictureAndBothEditsRecoverUnderOneFreeName() {
        prepareForKills()
        startJournalsAgain()
        val destination = File(card, "DCIM/b")
        val edit = EditRecipeStore.SUFFIX
        val journal = File(context.noBackupFilesDir, "replaced-files")
        file("DCIM/a/photo.jpg", "incoming picture", card)
        file("photo.jpg", "old picture", destination)
        file("photo.jpg$edit", "old edit", destination)
        file("photo.jpg$edit.bak", "older edit", destination)
        provider.afterRename = { if (it.name == "photo.jpg$edit.bak") throw ThreadDeath() }
        assertThrows(ThreadDeath::class.java) {
            VolumeAccess.systemPath(direct("DCIM/a/photo.jpg"))!!.copyTo(
                VolumeAccess.systemPath(direct("DCIM/b/photo.jpg"))!!, java8.nio.file.StandardCopyOption.REPLACE_EXISTING
            )
        }
        assertFalse(File(destination, "photo.jpg").exists())
        file("photo.jpg", "new occupant", destination)
        file("photo (2).jpg$edit", "unrelated", destination)
        provider.afterRename = { if (it.name.endsWith(edit)) throw ThreadDeath() }
        assertThrows(ThreadDeath::class.java) { recoverAsANewProcess() }
        assertTrue(journal.readText().isNotEmpty())
        provider.afterRename = {}
        repeat(2) { recoverAsANewProcess() }
        assertEquals(mapOf(
            "x.txt" to "the old content", "photo.jpg" to "new occupant", "photo (2).jpg$edit" to "unrelated",
            "photo (3).jpg" to "old picture", "photo (3).jpg$edit" to "old edit", "photo (3).jpg$edit.bak" to "older edit"
        ), tree(destination))
        assertTrue(journal.readText().isEmpty())
    }

    /** The user agreed to replace the file that was there, not the one that came while Ordo looked at the types. */
    @Test
    fun aFileThatComesBeforeTheCopyIsNotReplaced() {
        prepareForKills()
        val target = File(card, "DCIM/b/x.txt")
        var isSeen = false
        provider.beforeDocumentQuery = {
            if (it == target) isSeen = true
            else if (isSeen && it == File(card, "DCIM/a/x.txt")) {
                provider.beforeDocumentQuery = {}
                target.writeText("somebody else's, much longer")
            }
        }
        assertThrows(java.io.IOException::class.java) {
            VolumeAccess.systemPath(direct("DCIM/a/x.txt"))!!.copyTo(
                VolumeAccess.systemPath(direct("DCIM/b/x.txt"))!!, java8.nio.file.StandardCopyOption.REPLACE_EXISTING
            )
        }
        assertEquals("somebody else's, much longer", target.readText())
        assertEquals(setOf("x.txt"), target.parentFile!!.list()!!.toSet())
    }

    /** No name for the part file, no file: neither half of one nor a part file of a part file of a part file. */
    @Test
    fun aCopyEndsWhenTheSystemRefusesEveryRename() {
        prepareForKills()
        provider.canRename = false
        val before = tree(card)
        for (name in listOf("x.txt", "new.txt")) {
            assertThrows(java.io.IOException::class.java) {
                VolumeAccess.systemPath(direct("DCIM/a/x.txt"))!!.copyTo(
                    VolumeAccess.systemPath(direct("DCIM/b/$name"))!!, java8.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            }
            assertEquals(before, tree(card))
        }
    }

    @Test
    fun aFileWithTheNameOfAPartFileIsNotWrittenUnderItEither() {
        prepareForKills()
        val name = ".x.ordo-part-12"
        file("DCIM/a/$name", "a user's own", card)
        VolumeAccess.systemPath(direct("DCIM/a/$name"))!!.copyTo(VolumeAccess.systemPath(direct("DCIM/b/$name"))!!)
        assertEquals("a user's own", File(card, "DCIM/b/$name").readText())
        assertFalse("$written", name in written)
    }

    /** On a card "x.txt" and "X.TXT" are one file; the system would make the second one "X (1).TXT". */
    @Test
    @Config(sdk = [28])
    fun aKillWhileOnlyTheCaseChangesKeepsTheFile() {
        prepareForKills()
        killAtEveryChange(
            folders + setOf("DCIM/a/x.txt", "DCIM/a/X.TXT", "DCIM/b/x.txt"), setOf("the new content", "the old content")
        ) { RenameFileJob(direct("DCIM/a/x.txt"), "X.TXT").runJobOk() }
        assertEquals("the new content", File(card, "DCIM/a/X.TXT").readText())
    }

    @Test
    fun aNameInOtherCaseIsAConflict() {
        prepareForKills()
        val source = file("src/X.TXT", "the new content")
        assertEquals(listOf("X.TXT"), CopyFileJob(listOf(source.path()), direct("DCIM/b")).runJobOk(replace()).conflicts)
        assertEquals(mapOf("X.TXT" to "the new content"), tree(File(card, "DCIM/b")))
    }

    /** The user cancels while the system is busy with the first of three steps. */
    @Test
    fun aCancelledMoveStopsBetweenItsStepsAndGoesBack() {
        prepareForKills()
        file("DCIM/a/both.txt", "bystander", card)
        val before = tree(card)
        val prompts = ScriptedPrompts().apply { answerConflicts(FileJobConflictAction.RENAME, name = "both.txt") }
        provider.afterRename = {
            provider.afterRename = {}
            Thread.currentThread().interrupt()
        }
        MoveFileJob(listOf(direct("DCIM/a/x.txt")), direct("DCIM/b")).runJob(prompts)
        Thread.interrupted()
        assertEquals(before, tree(card))
    }

    /** What Ordo remembers about a file is found under the direct path again. */
    @Test
    fun theWayBackFromTheSystemLeadsToTheDirectPath() {
        allow()
        for (path in listOf("", "DCIM", "DCIM/a/x.jpg")) {
            assertEquals(direct(path), VolumeAccess.directPath(VolumeAccess.systemPath(direct(path))!!))
        }
        assertTrue(File(VolumeAccess.directPath(VolumeAccess.systemPath(direct("DCIM/old.jpg"))!!).toString()).isFile)
    }

    @Test
    fun theSideMenuShowsTheCardOnce() {
        fun cards() = navigationItems.count { it?.getTitle(context) == context.getString(R.string.storage_volume_sd) }
        assertEquals(1, cards())
        val storages = Settings.STORAGES.value!!
        Settings.STORAGES.putValue(storages + DocumentTree(null, null, me.zhanghai.android.files.file.DocumentTreeUri(TREE)))
        try {
            assertEquals(1, cards())
        } finally {
            Settings.STORAGES.putValue(storages)
        }
    }

    companion object {
        private const val AUTHORITY = "com.android.externalstorage.documents"
        private const val LIST = "sd-card-test.m3u8"
        private const val EDIT = "{\"version\":1,\"operations\":[]}"
        private const val UUID = "1234-5678"
        private const val ROOT_ID = "$UUID:"
        private val TREE: Uri = DocumentsContract.buildTreeDocumentUri(AUTHORITY, ROOT_ID)
    }
}

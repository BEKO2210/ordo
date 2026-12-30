/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.GravityCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.children
import androidx.drawerlayout.widget.DrawerLayout
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.contentResolver
import me.zhanghai.android.files.design.Look
import me.zhanghai.android.files.design.NewDesignScreens
import me.zhanghai.android.files.file.DocumentTreeUri
import me.zhanghai.android.files.file.ExternalStorageUri
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.provider.ftp.client.Authority as FtpAuthority
import me.zhanghai.android.files.provider.ftp.client.Mode
import me.zhanghai.android.files.provider.ftp.client.Protocol as FtpProtocol
import me.zhanghai.android.files.provider.sftp.client.Authority as SftpAuthority
import me.zhanghai.android.files.provider.sftp.client.PasswordAuthentication as SftpPassword
import me.zhanghai.android.files.provider.smb.client.Authority as SmbAuthority
import me.zhanghai.android.files.provider.webdav.client.Authority as WebDavAuthority
import me.zhanghai.android.files.provider.webdav.client.PasswordAuthentication as WebDavPassword
import me.zhanghai.android.files.provider.webdav.client.Protocol as WebDavProtocol
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.util.valueCompat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

/** #620: an FTP server could only be removed inside its edit form; nobody looks for it there. */
class StorageRemovalTest : NewDesignScreens() {
    private val treeUri = Uri.parse("content://com.android.externalstorage.documents/tree/1234-5678%3AFotos")
    private val device = PrimaryStorageVolume(null, true)
    private val ftp = FtpServer(
        11, "Tab@Tab", FtpAuthority(FtpProtocol.FTP, "ftp.example", 21, "u", Mode.PASSIVE, "UTF-8"), "secret", ""
    )
    private val sftp = SftpServer(12, "SFTP", SftpAuthority("sftp.example", 22, "u"), SftpPassword("secret"), "")
    private val smb = SmbServer(13, "SMB", SmbAuthority("smb.example", 445, "u", null), "secret", "")
    private val webDav = WebDavServer(
        14, "WebDAV", WebDavAuthority(WebDavProtocol.DAVS, "dav.example", 443, "u"), WebDavPassword("secret"), ""
    )
    private val tree = DocumentTree(15, "Fotos", DocumentTreeUri(treeUri))
    private val shortcut = ExternalStorageShortcut(16, "Android/data", ExternalStorageUri("primary", "Android/data"))
    private val added = listOf(ftp, sftp, smb, webDav, tree, shortcut)
    private val application get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        Settings.STORAGES.putValue(listOf(device) + added)
    }

    @After
    fun tearDown() {
        StorageRemoval.offer.value?.let { StorageRemoval.finish(it) }
        Settings.STORAGES.putValue(emptyList())
        Settings.STORAGES.awaitStored()
    }

    private fun text(id: Int) = application.getString(id)

    private fun ids() = Settings.STORAGES.valueCompat.map { it.id }

    private fun View.all(): Sequence<View> =
        sequenceOf(this) + ((this as? ViewGroup)?.children?.flatMap { it.all() } ?: emptySequence())

    private fun Activity.row(storage: Storage): View {
        val list = findViewById<RecyclerView>(R.id.recyclerView)
        list.scrollToPosition(ids().indexOf(storage.id))
        settle(this)
        return list.children.first { it.findViewById<TextView>(R.id.nameText).text == storage.customName }
    }

    private fun popup(): ListView =
        shadowOf(application).latestPopupWindow.contentView.all().filterIsInstance<ListView>().first()

    private fun menuTitles(): List<String> = if (Settings.isNewDesign) {
        (ShadowDialog.getLatestDialog() as BottomSheetDialog).findViewById<ViewGroup>(R.id.sheetList)!!.all()
            .filter { it.id == R.id.actionTitle }.map { (it as TextView).text.toString() }.toList()
    } else {
        popup().adapter.let { items -> (0 until items.count).map { (items.getItem(it) as MenuItem).title.toString() } }
    }

    private fun choose(titleRes: Int) {
        val title = text(titleRes)
        if (Settings.isNewDesign) {
            val label = (ShadowDialog.getLatestDialog() as BottomSheetDialog).findViewById<ViewGroup>(R.id.sheetList)!!.all()
                .first { it.id == R.id.actionTitle && (it as TextView).text == title }
            assertTrue(generateSequence(label) { it.parent as? View }.first { it.hasOnClickListeners() }.performClick())
        } else {
            val position = menuTitles().indexOf(title)
            popup().performItemClick(popup(), position, position.toLong())
        }
        ShadowLooper.idleMainLooper()
    }

    private fun question() = ShadowDialog.getLatestDialog() as AlertDialog

    private fun answer(button: Int) {
        question().getButton(button).performClick()
        ShadowLooper.idleMainLooper()
    }

    private fun Activity.undoButton(): Button? =
        window.decorView.all().firstOrNull { it.id == com.google.android.material.R.id.snackbar_action } as Button?

    private fun hasAccess() = contentResolver.persistedUriPermissions.any { it.uri == treeUri }

    @Test
    fun everyAddedStorageIsRemovedAndComesBackInBothDesigns() {
        for (design in listOf("classic", "golden")) {
            Settings.DESIGN.putValue(design)
            val activity = launch<StorageListActivity>()
            for (storage in added) {
                val name = "$design, ${storage.customName}"
                val before = ids()
                assertTrue(name, activity.row(storage).findViewById<View>(R.id.menuButton).performClick())
                ShadowLooper.idleMainLooper()
                assertEquals(name, listOf(R.string.edit, R.string.remove).map(::text), menuTitles())
                choose(R.string.remove)
                assertEquals(name, before, ids())
                val isFolder = storage is DocumentTree || storage is ExternalStorageShortcut
                assertEquals(
                    name, text(if (isFolder) R.string.storage_remove_folder_message else R.string.storage_remove_server_message),
                    question().findViewById<TextView>(android.R.id.message)!!.text
                )
                answer(AlertDialog.BUTTON_NEGATIVE)
                assertEquals(name, before, ids())

                activity.row(storage).findViewById<View>(R.id.menuButton).performClick()
                ShadowLooper.idleMainLooper()
                choose(R.string.remove)
                answer(AlertDialog.BUTTON_POSITIVE)
                assertEquals(name, before - storage.id, ids())
                assertTrue("$name: access goes only when undo is over", hasAccess())
                activity.undoButton()!!.performClick()
                ShadowLooper.idleMainLooper()
                assertEquals(name, before, ids())
                assertEquals(name, storage, Settings.STORAGES.valueCompat.first { it.id == storage.id })
                assertNull(StorageRemoval.offer.value)
            }
            assertTrue(hasAccess())
            closeAll()
        }
    }

    @Test
    fun theDevicesOwnStorageIsHiddenNotRemoved() {
        for (design in listOf("classic", "golden")) {
            Settings.DESIGN.putValue(design)
            Settings.STORAGES.putValue(listOf(PrimaryStorageVolume("Intern", true), ftp))
            val activity = launch<StorageListActivity>()
            val shown = PrimaryStorageVolume("Intern", true)
            activity.row(shown).findViewById<View>(R.id.menuButton).performClick()
            ShadowLooper.idleMainLooper()
            assertEquals(listOf(R.string.edit, R.string.hide).map(::text), menuTitles())
            choose(R.string.hide)
            assertFalse(Settings.STORAGES.valueCompat.first().isVisible)
            activity.row(shown).findViewById<View>(R.id.menuButton).performClick()
            ShadowLooper.idleMainLooper()
            assertEquals(listOf(R.string.edit, R.string.show).map(::text), menuTitles())
            closeAll()
        }
    }

    @Test
    fun longPressInTheSideMenuOffersEditAndRemove() {
        val root = Environment.getExternalStorageDirectory().apply { mkdirs() }
        for (design in listOf("classic", "golden")) {
            Settings.DESIGN.putValue(design)
            val activity = launch<FileListActivity>(FileListActivity.createViewIntent(Paths.get(root.path)))
            settle(activity)
            activity.window.decorView.all().filterIsInstance<DrawerLayout>().first().openDrawer(GravityCompat.START, false)
            val list = activity.findViewById<View>(R.id.navigationFragment).findViewById<RecyclerView>(R.id.recyclerView)
            fun row(): View? = list.children.firstOrNull { it.findViewById<TextView>(R.id.titleText)?.text == "Tab@Tab" }
            for (position in 0 until list.adapter!!.itemCount) {
                if (row() != null) break
                list.scrollToPosition(position)
                settle(activity)
            }
            val item = row()!!.findViewById<View>(R.id.itemLayout)
            val info = AccessibilityNodeInfoCompat.wrap(item.createAccessibilityNodeInfo())
            assertEquals(
                text(R.string.video_more_button),
                info.actionList.first { it.id == AccessibilityNodeInfoCompat.ACTION_LONG_CLICK }.label
            )
            shadowOf(application).clearNextStartedActivities()
            assertTrue(item.performLongClick())
            ShadowLooper.idleMainLooper()
            assertEquals(design, listOf(R.string.edit, R.string.remove).map(::text), menuTitles())
            assertNull(shadowOf(application).nextStartedActivity)
            choose(R.string.remove)
            answer(AlertDialog.BUTTON_POSITIVE)
            assertFalse(ftp.id in ids())
            idleMainUntil { row() == null }
            activity.undoButton()!!.performClick()
            assertTrue(ftp.id in ids())
            closeAll()
        }
    }

    @Test
    fun theEditScreensAskTooAndTheListBehindOffersUndo() {
        val list = launch<StorageListActivity>()
        val form = launch<EditFtpServerActivity>(ftp.createEditIntent())
        form.findViewById<View>(R.id.removeOrAddButton).performClick()
        ShadowLooper.idleMainLooper()
        assertTrue(ftp.id in ids())
        answer(AlertDialog.BUTTON_NEGATIVE)
        assertFalse(form.isFinishing)
        form.findViewById<View>(R.id.removeOrAddButton).performClick()
        ShadowLooper.idleMainLooper()
        answer(AlertDialog.BUTTON_POSITIVE)
        assertFalse(ftp.id in ids())
        assertTrue(form.isFinishing)
        settle(list)
        assertNotNull(list.undoButton())

        val dialog = launch<EditDocumentTreeDialogActivity>(tree.createEditIntent())
        ShadowLooper.idleMainLooper()
        val edit = question()
        answer(AlertDialog.BUTTON_NEUTRAL)
        assertTrue("the edit dialog waits behind the question", edit.isShowing && edit !== question())
        answer(AlertDialog.BUTTON_POSITIVE)
        assertFalse(tree.id in ids())
        assertTrue(dialog.isFinishing)
    }

    @Test
    fun accessToAFolderIsGivenBackWhenUndoIsOver() {
        launch<StorageListActivity>()
        StorageRemoval.remove(tree)
        ShadowLooper.idleMainLooper()
        assertTrue(hasAccess())
        controllers.single().pause().stop()
        assertNull(StorageRemoval.offer.value)
        assertFalse(hasAccess())
    }

    @Test
    fun turningTheDeviceKeepsTheUndo() {
        launch<StorageListActivity>()
        StorageRemoval.remove(ftp)
        ShadowLooper.idleMainLooper()
        val offer = StorageRemoval.offer.value!!
        controllers.single().recreate()
        ShadowLooper.idleMainLooper()
        assertEquals(offer, StorageRemoval.offer.value)
        (controllers.single().get()).undoButton()!!.performClick()
        assertTrue(ftp.id in ids())
    }

    @Test
    fun aSecondRemovalEndsTheFirstUndoAndNothingComesBackTwice() {
        StorageRemoval.remove(tree)
        val first = StorageRemoval.offer.value!!
        StorageRemoval.remove(tree)
        assertEquals(first, StorageRemoval.offer.value)
        StorageRemoval.remove(ftp)
        assertFalse(hasAccess())
        StorageRemoval.undo(first)
        assertFalse(tree.id in ids())
        val second = StorageRemoval.offer.value!!
        StorageRemoval.undo(second)
        StorageRemoval.undo(second)
        assertEquals(1, ids().count { it == ftp.id })
    }

    @Test
    fun rowsHaveRoomAndTheMenuButtonIsNamedAndLargeEnough() {
        for (design in listOf("classic", "golden")) {
            onEach(Look.DARK, Look.PHONE_320, Look.LARGE, Look.TABLET, Look.LANDSCAPE, Look.RTL) { look ->
                Settings.DESIGN.putValue(design)
                val activity = launch<StorageListActivity>()
                // The floating button may lie over the last rows, which scroll out from under it.
                shoot(activity, "storage-remove-$design", look, floating = "fab")
                val button = activity.row(ftp).findViewById<View>(R.id.menuButton)
                val least = 48 * activity.resources.displayMetrics.density
                assertTrue("$design, $look", button.width >= least && button.height >= least)
                assertEquals(activity.getString(R.string.music_more_options, "Tab@Tab"), button.contentDescription)
                button.performClick()
                ShadowLooper.idleMainLooper()
                if (design == "golden") {
                    shoot(activity, "storage-remove-sheet", look, ShadowDialog.getLatestDialog().window, sound = look != Look.LANDSCAPE)
                    choose(R.string.remove)
                    shoot(activity, "storage-remove-question", look, question().window)
                }
            }
        }
    }
}

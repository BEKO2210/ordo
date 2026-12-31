/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.vault

import android.app.KeyguardManager
import android.content.Intent
import android.os.Looper
import android.view.View
import android.widget.CheckBox
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import androidx.core.content.getSystemService
import androidx.lifecycle.ViewModelProvider
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filelist.FileListOrigin
import me.zhanghai.android.files.filelist.ShortcutTasks
import me.zhanghai.android.files.provider.content.ContentFileSystemProvider
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.viewer.image.ImageViewerLaunches
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.fakes.RoboMenuItem
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast
import org.robolectric.annotation.Config

/** The vault screen: what it shows locked and unlocked, and what selection, delete, restore and lock do. */
@RunWith(RobolectricTestRunner::class)
class VaultFragmentTest {
    private lateinit var controller: ActivityController<VaultActivity>

    private val activity: VaultActivity
        get() = controller.get()

    private val fragment: VaultFragment
        get() = activity.supportFragmentManager.fragments.filterIsInstance<VaultFragment>().single()

    private val viewModel: VaultViewModel
        get() = ViewModelProvider(fragment)[VaultViewModel::class.java]

    private val list: RecyclerView
        get() = fragment.requireView().findViewById(R.id.recyclerView)

    @Before
    fun setUp() {
        useRobolectricApplication()
        clearVault()
    }

    @After
    fun tearDown() {
        if (::controller.isInitialized) {
            controller.pause().stop().destroy()
        }
        VaultProvider.revokeAll()
        clearVault()
        // No entries any more, so clearVault() leaves them for the next test.
        damagedEntries.forEach { Vault.store.delete(it) }
    }

    private val damagedEntries = mutableListOf<VaultEntry>()

    /** Overwrites the entry's info, and its content too when [content] is set. */
    private fun damage(entry: VaultEntry, content: Boolean = false) {
        damagedEntries += entry
        File(vaultDirectory(), "${entry.id}.info").writeText("damaged")
        if (content) {
            File(vaultDirectory(), entry.id).writeBytes(ByteArray(500))
        }
    }

    private fun add(name: String, addedAt: Long): VaultEntry =
        Vault.store.add("/storage/emulated/0/Download/$name", ByteArray(3000).inputStream(), addedAt)

    private fun launch(secure: Boolean = false) {
        controller = Robolectric.buildActivity(VaultActivity::class.java).create()
        shadowOf(activity.getSystemService<KeyguardManager>()).setIsDeviceSecure(secure)
        controller.start().resume().visible()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun unlock(expectedCount: Int) {
        viewModel.unlock()
        idleMainUntil { viewModel.isLoading.value == false && viewModel.items.value?.size == expectedCount }
        layOut()
    }

    private fun layOut() {
        shadowOf(Looper.getMainLooper()).idle()
        list.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY)
        )
        list.layout(0, 0, 1080, 4000)
    }

    private fun <T : View> view(id: Int): T = fragment.requireView().findViewById(id)

    private fun isShown(id: Int): Boolean = view<View>(id).visibility == View.VISIBLE

    // Position 0 is the notice about device-only storage.
    private fun row(index: Int): View = list.findViewHolderForAdapterPosition(index + 1)!!.itemView

    private fun menuItemVisible(id: Int): Boolean =
        view<Toolbar>(R.id.toolbar).menu.findItem(id).isVisible

    @Test
    fun withoutScreenLockTheVaultSendsToTheSecuritySettings() {
        add("a.txt", 1)
        launch(secure = false)
        assertTrue(isShown(R.id.lockedView))
        assertFalse(isShown(R.id.swipeRefreshLayout))
        assertEquals(activity.getString(R.string.vault_no_screen_lock_title), view<TextView>(R.id.lockedTitle).text)
        assertEquals(activity.getString(R.string.vault_open_settings_action), view<TextView>(R.id.unlockButton).text)
        assertFalse(viewModel.hasPrompted)
        view<View>(R.id.unlockButton).performClick()
        assertEquals(
            android.provider.Settings.ACTION_SECURITY_SETTINGS, shadowOf(activity).nextStartedActivity?.action
        )
        // Nothing of the content shows while locked.
        assertEquals(emptyList<VaultEntry>(), viewModel.items.value)
        assertFalse(menuItemVisible(R.id.action_lock))
    }

    @Test
    fun withScreenLockTheVaultAsksOnceAndStaysLocked() {
        launch(secure = true)
        assertTrue(viewModel.hasPrompted)
        assertTrue(isShown(R.id.lockedView))
        assertEquals(activity.getString(R.string.vault_locked_title), view<TextView>(R.id.lockedTitle).text)
        assertEquals(activity.getString(R.string.vault_unlock_action), view<TextView>(R.id.unlockButton).text)
        assertEquals(false, viewModel.isUnlocked.value)
    }

    @Test
    fun unlockedEmptyVaultSaysSo() {
        launch()
        unlock(0)
        assertFalse(isShown(R.id.lockedView))
        assertTrue(isShown(R.id.emptyView))
        assertEquals(activity.getString(R.string.vault_empty), view<TextView>(R.id.emptyView).text)
        // No notice row without files.
        assertEquals(0, list.adapter!!.itemCount)
        assertTrue(menuItemVisible(R.id.action_lock))
        assertFalse(menuItemVisible(R.id.action_select_all))
    }

    @Test
    fun homeLocksTheVaultEvenIfItsWindowRemainsVisible() {
        launch()
        unlock(0)
        assertTrue(menuItemVisible(R.id.action_home))
        assertTrue(activity.onOptionsItemSelected(RoboMenuItem(R.id.action_home)))
        assertEquals(false, viewModel.isUnlocked.value)
        assertFalse(VaultSession.isValid())
        idleMainUntil { shadowOf(activity).peekNextStartedActivity() != null }
        assertEquals(me.zhanghai.android.files.home.HomeNavigationActivity::class.java.name,
            shadowOf(activity).nextStartedActivity.component!!.className)
    }

    @Test
    fun aFileThatLostItsInfoIsListedFirstAndStillOpens() {
        add("whole.txt", 2)
        val damaged = Vault.store.add("/storage/emulated/0/DCIM/a.pdf", "%PDF-1.7 text".toByteArray().inputStream(), 1)
        damage(damaged)
        launch()
        unlock(2)
        assertEquals("Recovered file.pdf", row(0).findViewById<TextView>(R.id.nameText).text)
        val description = row(0).findViewById<TextView>(R.id.descriptionText).text.toString()
        assertTrue(description, description.endsWith("Name and folder are missing. Restoring puts it in Download."))
        assertEquals("whole.txt", row(1).findViewById<TextView>(R.id.nameText).text)
        row(0).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val intent = shadowOf(activity).nextStartedActivity!!
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("application/pdf", intent.type)
    }

    @Test
    @Config(sdk = [25])
    fun aVaultPdfIsNotHandedToTheBrokenAndroid7ProxyDescriptor() {
        add("paper.pdf", 1)
        launch()
        unlock(1)

        row(0).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertNull(shadowOf(activity).nextStartedActivity)
        assertEquals(
            activity.getString(R.string.vault_pdf_android7_unsupported),
            ShadowToast.getTextOfLatestToast()
        )
    }

    @Test
    fun aFileThatCannotBeReadSaysSoAndIsOnlySelected() {
        val damaged = add("gone.txt", 1)
        damage(damaged, content = true)
        launch()
        unlock(1)
        assertEquals("Damaged file", row(0).findViewById<TextView>(R.id.nameText).text)
        val description = row(0).findViewById<TextView>(R.id.descriptionText).text.toString()
        assertTrue(description, description.endsWith("Can’t be restored. You can only delete this file."))
        row(0).performClick()
        assertEquals(setOf(damaged.id), viewModel.selectedIds)
        assertNull(shadowOf(activity).nextStartedActivity)
        // Deleting is what is left; restoring it would only fail.
        assertFalse(view<View>(R.id.restoreButton).isEnabled)
        assertTrue(view<View>(R.id.deletePermanentlyButton).isEnabled)
    }

    @Test
    fun unlockedVaultListsFilesBelowTheNotice() {
        add("old.txt", 1)
        add("new.pdf", 2)
        launch()
        unlock(2)
        assertFalse(isShown(R.id.emptyView))
        assertEquals(3, list.adapter!!.itemCount)
        assertEquals("new.pdf", row(0).findViewById<TextView>(R.id.nameText).text)
        assertEquals("old.txt", row(1).findViewById<TextView>(R.id.nameText).text)
        val description = row(1).findViewById<TextView>(R.id.descriptionText).text.toString()
        assertTrue(description, description.endsWith("From /storage/emulated/0/Download"))
        assertTrue(menuItemVisible(R.id.action_select_all))
    }

    @Test
    fun checkBoxAndLongPressSelectAndTheLockActionHidesMeanwhile() {
        add("a.txt", 1)
        add("b.txt", 2)
        launch()
        unlock(2)
        row(0).findViewById<CheckBox>(R.id.checkBox).performClick()
        layOut()
        assertEquals(1, viewModel.selectedIds.size)
        assertEquals(activity.getString(R.string.trash_selected_format, 1), activity.title.toString())
        assertFalse(menuItemVisible(R.id.action_lock))
        assertTrue(isShown(R.id.restoreDeleteBar))
        // With a selection, a tap selects instead of opening.
        row(1).performClick()
        layOut()
        assertEquals(2, viewModel.selectedIds.size)
        row(1).performLongClick()
        layOut()
        assertEquals(1, viewModel.selectedIds.size)
        assertEquals(null, viewModel.openedFile.value)
    }

    @Test
    fun foreignViewerRequiresConfirmationAndAnAppChoice() {
        val entry = add("data.bin", 1)
        launch()
        unlock(1)
        viewModel.open(entry)
        assertNull(shadowOf(activity).nextStartedActivity)
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(shadowOf(activity).nextStartedActivity)
        viewModel.open(entry)
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Intent.ACTION_CHOOSER, shadowOf(activity).nextStartedActivity.action)
    }

    @Test
    fun separateWindowsNeverApplyToTheVaultAndPrivateStartsStillWork() {
        if (FileSystemProvider.installedProviders().none { it.scheme == "content" }) {
            FileSystemProvider.installProvider(ContentFileSystemProvider)
        }
        val entry = add("notes.txt", 1)
        launch()
        unlock(1)
        Settings.OPEN_FILES_IN_OWN_WINDOW.putValue(true)
        try {
            for (name in listOf("private.jpg", "private.pdf", "private.txt")) {
                viewModel.open(VaultEntry(entry.id, name, entry.size, entry.addedAt))
                val intent = shadowOf(activity).nextStartedActivity!!
                assertEquals("${activity.packageName}.vault", intent.data!!.authority)
                assertEquals(0, intent.flags and (Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_NEW_TASK))
                assertFalse(intent.hasExtra(ShortcutTasks.EXTRA_KEY))
                if (name.endsWith(".jpg")) assertTrue(ImageViewerLaunches.acceptsPathExtras(intent))
                if (name.endsWith(".pdf")) assertTrue(FileListOrigin.admit(intent).second)
            }
        } finally {
            Settings.OPEN_FILES_IN_OWN_WINDOW.putValue(false)
        }
    }

    @Test
    fun everyTextEndingStaysInsideTheVault() {
        val entry = add("notes.txt", 1)
        launch()
        unlock(1)
        for (ending in me.zhanghai.android.files.viewer.text.home.TextKind.endings) {
            val name = "notes.$ending"
            viewModel.open(VaultEntry(entry.id, name, entry.size, entry.addedAt))
            val intent = shadowOf(activity).nextStartedActivity
            assertEquals(name, me.zhanghai.android.files.viewer.text.TextEditorInternalActivity::class.java.name,
                intent?.component?.className)
        }
    }

    @Test
    fun tapOpensATextFileInOrdosEditorThroughTheVaultProvider() {
        val entry = add("notes.txt", 1)
        launch()
        unlock(1)
        row(0).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val intent = shadowOf(activity).nextStartedActivity!!
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("${activity.packageName}.vault", intent.data!!.authority)
        assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertTrue(intent.component!!.className.endsWith("TextEditorInternalActivity"))
        // A viewer is on top: stopping the vault now keeps it unlocked.
        assertEquals(null, viewModel.openedFile.value)
        viewModel.onStop()
        assertEquals(true, viewModel.isUnlocked.value)
        assertTrue(entry.id !in viewModel.selectedIds)
    }

    // Rotating the phone stops and restarts the screen: the vault must stay unlocked and keep listing its files.
    @Test
    fun rotationKeepsTheVaultUnlockedAndListed() {
        add("a.txt", 1)
        launch()
        unlock(1)
        controller.recreate()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(true, viewModel.isUnlocked.value)
        assertEquals(1, viewModel.items.value?.size)
        assertFalse(isShown(R.id.lockedView))
    }

    @Test
    fun deleteAsksAndThenRemovesOnlyTheSelectedFiles() {
        add("kept.txt", 1)
        add("gone.txt", 2)
        launch()
        unlock(2)
        row(0).findViewById<CheckBox>(R.id.checkBox).performClick()
        view<View>(R.id.deletePermanentlyButton).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertEquals(
            activity.resources.getQuantityString(R.plurals.trash_delete_message_format, 1, 1),
            dialog.findViewById<TextView>(android.R.id.message)!!.text.toString()
        )
        assertEquals(2, Vault.store.entries().size)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idleMainUntil { viewModel.items.value?.size == 1 }
        assertEquals(listOf("kept.txt"), Vault.store.entries().map { it.name })
    }

    @Test
    fun aFileThatCannotBeDeletedStaysListedAndSaysSo() {
        val entry = add("stays.txt", 1)
        launch()
        unlock(1)
        vaultDirectory().setWritable(false)
        try {
            assumeFalse(vaultDirectory().canWrite())
            viewModel.delete(listOf(entry))
            idleMainUntil { ShadowToast.getTextOfLatestToast() != null }
            assertEquals(activity.getString(R.string.file_job_delete_error_title), ShadowToast.getTextOfLatestToast())
            idleMainUntil { viewModel.isLoading.value == false }
            assertEquals(listOf(entry.id), viewModel.items.value!!.map { it.id })
        } finally {
            vaultDirectory().setWritable(true)
        }
    }

    @Test
    fun permanentDeleteConfirmationSurvivesRotationOnlyWhileUnlocked() {
        add("gone.txt", 1)
        launch()
        unlock(1)
        row(0).findViewById<CheckBox>(R.id.checkBox).performClick()
        view<View>(R.id.deletePermanentlyButton).performClick()
        val before = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(before.isShowing)

        controller.recreate()
        shadowOf(Looper.getMainLooper()).idle()
        val restored = ShadowDialog.getLatestDialog() as AlertDialog
        assertTrue(restored.isShowing)
        viewModel.lock()
        assertFalse(restored.isShowing)
    }

    @Test
    fun selectAllThenRestoreHandsTheFilesToAJob() {
        add("a.txt", 1)
        add("b.txt", 2)
        launch()
        unlock(2)
        @Suppress("DEPRECATION")
        fragment.onOptionsItemSelected(RoboMenuItem(R.id.action_select_all))
        assertEquals(2, viewModel.selectedIds.size)
        view<View>(R.id.restoreButton).performClick()
        assertEquals(
            FileJobService::class.java.name, shadowOf(activity.application).nextStartedService?.component?.className
        )
        assertTrue(viewModel.selectedIds.isEmpty())
        // The files stay in the vault until the job has written them out.
        assertEquals(2, Vault.store.entries().size)
    }

    @Test
    fun restoreLeavesAFileThatCannotBeReadSelectedAndSaysSo() {
        add("whole.txt", 2)
        val damaged = add("gone.txt", 1)
        damage(damaged, content = true)
        launch()
        unlock(2)
        @Suppress("DEPRECATION")
        fragment.onOptionsItemSelected(RoboMenuItem(R.id.action_select_all))
        assertTrue(view<View>(R.id.restoreButton).isEnabled)
        view<View>(R.id.restoreButton).performClick()
        assertEquals(setOf(damaged.id), viewModel.selectedIds)
        assertFalse(view<View>(R.id.restoreButton).isEnabled)
        assertEquals(activity.getString(R.string.vault_restore_damaged_skipped), ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun lockActionHidesTheFilesAgain() {
        add("a.txt", 1)
        launch()
        unlock(1)
        @Suppress("DEPRECATION")
        fragment.onOptionsItemSelected(RoboMenuItem(R.id.action_lock))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(false, viewModel.isUnlocked.value)
        assertTrue(isShown(R.id.lockedView))
        assertFalse(isShown(R.id.swipeRefreshLayout))
    }

    @Test
    fun leavingTheScreenLocksIt() {
        add("a.txt", 1)
        launch()
        unlock(1)
        controller.pause().stop()
        assertEquals(false, viewModel.isUnlocked.value)
        controller.start().resume()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(isShown(R.id.lockedView))
    }

    @Test
    fun upNavigationClosesTheScreen() {
        launch()
        @Suppress("DEPRECATION")
        assertTrue(fragment.onOptionsItemSelected(RoboMenuItem(android.R.id.home)))
        assertTrue(activity.isFinishing)
    }
}

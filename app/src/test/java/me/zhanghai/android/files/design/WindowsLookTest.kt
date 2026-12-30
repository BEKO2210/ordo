/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.app.Dialog
import android.content.Intent
import android.os.Environment
import android.widget.EditText
import androidx.appcompat.widget.Toolbar
import androidx.core.view.GravityCompat
import androidx.core.view.children
import androidx.drawerlayout.widget.DrawerLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.net.URI
import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import com.leinardi.android.speeddial.SpeedDialView
import me.zhanghai.android.files.R
import me.zhanghai.android.files.about.AboutActivity
import me.zhanghai.android.files.ai.CommandPlan
import me.zhanghai.android.files.ai.CommandSheetFragment
import me.zhanghai.android.files.file.loadFileItem
import me.zhanghai.android.files.filejob.CopyMoveType
import me.zhanghai.android.files.filejob.FileJobConflictDialogActivity
import me.zhanghai.android.files.filejob.FileJobConflictDialogFragment
import me.zhanghai.android.files.filejob.FileJobErrorDialogActivity
import me.zhanghai.android.files.filejob.FileJobErrorDialogFragment
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.fileproperties.FilePropertiesDialogFragment
import me.zhanghai.android.files.ftpserver.FtpServerActivity
import me.zhanghai.android.files.legal.LegalActivity
import me.zhanghai.android.files.settings.BookmarkDirectoryListActivity
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.settings.SettingsActivity
import me.zhanghai.android.files.settings.StandardDirectoryListActivity
import me.zhanghai.android.files.storage.EditSmbServerActivity
import me.zhanghai.android.files.storage.EditSmbServerFragment
import me.zhanghai.android.files.storage.StorageListActivity
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.viewer.pdf.PdfViewerActivity
import me.zhanghai.android.files.viewer.text.TextEditorActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowDialog

/** What opens above a screen, and the small pages, in the new design. */
class WindowsLookTest : NewDesignScreens() {
    @get:Rule
    val temp = TemporaryFolder()

    private fun latest(): Dialog = ShadowDialog.getLatestDialog()

    private fun preference(activity: SettingsActivity, key: Int) {
        val fragment = activity.supportFragmentManager.fragments.single().childFragmentManager.fragments.first()
            as androidx.preference.PreferenceFragmentCompat
        fragment.onDisplayPreferenceDialog(fragment.findPreference(activity.getString(key))!!)
    }

    @Test
    fun dialogs() = onEach { look ->
        val appearance = launch<SettingsActivity>(SettingsActivity.createIntent(SettingsActivity.SECTION_APPEARANCE))
        preference(appearance, R.string.pref_key_night_mode)
        settle(appearance)
        shoot(appearance, "dialog-choice", look, latest().window)
        latest().dismiss()
        MaterialAlertDialogBuilder(appearance).setTitle(R.string.trash_empty_action)
            .setMessage(appearance.resources.getQuantityString(R.plurals.trash_delete_message_format, 4, 4))
            .setPositiveButton(R.string.trash_delete_permanently_action, null)
            .setNegativeButton(android.R.string.cancel, null).show().markDeletion()
        shoot(appearance, "dialog-question", look, latest().window)
        latest().dismiss()
        ColourWorldSheet.show(appearance)
        shoot(appearance, "sheet-colours", look, latest().window)
        latest().dismiss()
    }

    @Test
    fun assistant() {
        val root = Environment.getExternalStorageDirectory()
        for (name in listOf("Rechnung März.pdf", "Handbuch.pdf", "Steuer 2025.pdf", "Fahrplan.pdf")) {
            File(root, "Download/$name").apply { parentFile!!.mkdirs() }.writeText(name)
        }
        File(root, "Documents").mkdirs()
        reportMemory(3_700_000_000L)
        onEach { look ->
            val activity = launch<AboutActivity>()
            CommandSheetFragment().show(activity.supportFragmentManager, "setup")
            settle(activity)
            shoot(activity, "assistant-setup", look, latest().window)
            latest().dismiss()
            val sheet = CommandSheetFragment.withPlan(
                "Verschiebe die PDFs aus Download nach Dokumente",
                CommandPlan("move", "Download", "Documents", extensions = listOf("pdf"))
            )
            sheet.show(activity.supportFragmentManager, CommandSheetFragment.TAG)
            idleMainUntil { sheet.view?.findViewById<android.view.View>(R.id.previewCard)?.isShown == true }
            // Robolectric keeps the places from before the change.
            sheet.requireView().findViewById<android.view.View>(R.id.previewCard).requestLayout()
            shoot(activity, "assistant-preview", look, latest().window)
        }
    }

    @Test
    fun jobs() = onEach(Look.DARK, Look.LIGHT, Look.LARGE) { look ->
        val activity = launch<FileJobErrorDialogActivity>(
            FileJobErrorDialogActivity::class.createIntent().putArgs(
                FileJobErrorDialogFragment.Args(
                    "Kopieren fehlgeschlagen", "Urlaub 2026.mp4 konnte nicht kopiert werden: kein Platz mehr auf dem USB-Stick.",
                    null, true, "Erneut versuchen", "Überspringen", "Abbrechen"
                ) { _, _ -> }
            )
        )
        settle(activity)
        shoot(activity, "job-error", look, latest().window)
        closeAll()
        val fs = NioTestFileSystem()
        fun item(folder: String) = fs.path(File(temp.newFolder("$folder-$look"), "Urlaub 2026.mp4").apply { writeText(folder) }).loadFileItem()
        val conflict = launch<FileJobConflictDialogActivity>(
            FileJobConflictDialogActivity::class.createIntent().putArgs(
                FileJobConflictDialogFragment.Args(item("Kamera"), item("USB-Stick"), CopyMoveType.COPY) { _, _, _ -> }
            )
        )
        settle(conflict)
        shoot(conflict, "job-conflict", look, latest().window)
    }

    @Test
    fun storages() = onEach { look ->
        shoot(launch<StorageListActivity>(), "storages", look)
        shoot(launch<BookmarkDirectoryListActivity>(), "bookmarks", look)
        shoot(launch<EditSmbServerActivity>(EditSmbServerActivity::class.createIntent().putArgs(EditSmbServerFragment.Args())), "server", look)
    }

    /** "More" opens and closes, and an error in one of its fields opens it. */
    @Test
    fun serverForm() = onEach { look ->
        val activity = launch<EditSmbServerActivity>(EditSmbServerActivity::class.createIntent().putArgs(EditSmbServerFragment.Args()))
        settle(activity)
        val port = activity.findViewById<EditText>(R.id.portEdit)
        assertFalse(port.isShown)
        activity.findViewById<android.view.View>(R.id.serverFormMore).performClick()
        settle(activity)
        assertTrue(port.isShown)
        for (id in listOf(R.id.pathEdit, R.id.domainEdit, R.id.nameEdit, R.id.usernameEdit, R.id.passwordEdit, R.id.hostEdit)) {
            assertTrue(activity.findViewById<EditText>(id).isShown)
        }
        shoot(activity, "server-more", look, floating = "Button")
        activity.findViewById<android.view.View>(R.id.serverFormMore).performClick()
        assertFalse(port.isShown)
        activity.findViewById<EditText>(R.id.hostEdit).setText("nas.local")
        port.setText("999999")
        activity.findViewById<android.view.View>(R.id.removeOrAddButton).performClick()
        settle(activity)
        assertTrue(port.isShown)
    }

    @Test
    fun drawer() = onEach(Look.DARK, Look.LIGHT, Look.LARGE, Look.PHONE_360) { look ->
        val activity = launch<FileListActivity>(FileListActivity.createViewIntent(Paths.get(Environment.getExternalStorageDirectory().apply { mkdirs() }.path)))
        settle(activity)
        fun find(view: android.view.View): DrawerLayout? = view as? DrawerLayout
            ?: (view as? android.view.ViewGroup)?.children?.firstNotNullOfOrNull(::find)
        val drawer = find(activity.window.decorView) ?: error("no drawer")
        drawer.openDrawer(GravityCompat.START, false)
        settle(activity)
        activity.findViewById<android.view.View>(R.id.navigationFragment)
            .findViewById<androidx.recyclerview.widget.RecyclerView>(R.id.recyclerView).scrollToPosition(0)
        // It lies over the folder.
        shoot(activity, "drawer", look, sound = false)
    }

    /** What "+" offers, the link file (#617) with it, each with its whole name, in both designs. */
    @Test
    fun plus() {
        for (design in listOf("golden", "classic")) {
            Settings.DESIGN.putValue(design)
            onEach { look ->
                val folder = Environment.getExternalStorageDirectory().apply { mkdirs() }
                val activity = launch<FileListActivity>(FileListActivity.createViewIntent(Paths.get(folder.path)))
                settle(activity)
                val dial = activity.findViewById<SpeedDialView>(R.id.speedDialView)
                dial.visibility = android.view.View.VISIBLE
                dial.open(false)
                settle(activity)
                shoot(activity, "plus-$design", look, sound = false)
                val label = dial.findViewById<android.view.View>(R.id.action_create_link)
                    .findViewById<android.widget.TextView>(com.leinardi.android.speeddial.R.id.sd_label)
                assertEquals(activity.getString(R.string.file_list_action_create_link), label.text.toString())
                val visible = android.graphics.Rect()
                assertTrue("$design, $look", label.getGlobalVisibleRect(visible))
                assertEquals("$design, $look", label.width, visible.width())
                val layout = label.layout
                assertEquals("$design, $look", label.text.length, layout.getLineEnd(layout.lineCount - 1))
                assertEquals("$design, $look", 0, layout.getEllipsisCount(layout.lineCount - 1))
                assertTrue("$design, $look", layout.height <= label.height - label.compoundPaddingTop - label.compoundPaddingBottom)
            }
        }
    }

    @Test
    fun smallPages() = onEach { look ->
        shoot(launch<AboutActivity>(), "about", look)
        shoot(launch<LegalActivity>(), "legal", look)
        shoot(launch<FtpServerActivity>(), "ftp", look)
        shoot(launch<StandardDirectoryListActivity>(), "folders", look)
        shoot(launch<PdfViewerActivity>(), "pdf-error", look)
    }

    @Test
    fun textEditorAndProperties() {
        if (FileSystemProvider.installedProviders().none { it.scheme == SCHEME }) {
            FileSystemProvider.installProvider(NioTestFileSystem().provider())
        }
        val file = File(temp.newFolder("Dokumente"), "Einkaufsliste Wochenende.txt")
        file.writeText("Einkauf für Samstag\n\n- Milch\n- Brot vom Bäcker\n- Tomaten, Basilikum, Mozzarella\n\nNicht vergessen: Pfand mitnehmen.\n")
        val path = Paths.get(URI.create("$SCHEME://${file.absolutePath.replace(" ", "%20")}"))
        onEach { look ->
            val intent = Intent(RuntimeEnvironment.getApplication(), TextEditorActivity::class.java)
            intent.extraPath = path
            TextEditorActivity.markInternal(intent)
            val activity = launch<TextEditorActivity>(intent)
            idleMainUntil { activity.findViewById<EditText>(R.id.textEdit)?.isShown == true }
            shoot(activity, "text", look)
            if (look == Look.DARK || look == Look.TABLET) {
                activity.findViewById<EditText>(R.id.textEdit).append("- Hefe\n")
                settle(activity)
                val toolbar = activity.findViewById<Toolbar>(R.id.toolbar)
                assertEquals(activity.getString(R.string.text_editor_unsaved), toolbar.subtitle)
                assertEquals("Einkaufsliste Wochenende.txt", activity.title.toString())
                assertTrue(toolbar.findViewById<android.view.View>(R.id.action_save).isShown)
                shoot(activity, "text-unsaved", look)
            }
            val fragment = activity.supportFragmentManager.fragments.first()
            FilePropertiesDialogFragment.show(path.loadFileItem(), fragment)
            settle(activity)
            shoot(activity, "properties", look, latest().window)
        }
    }

    private companion object {
        /** The scheme [NioTestFileSystem] serves. */
        const val SCHEME = "nio-test"
    }
}

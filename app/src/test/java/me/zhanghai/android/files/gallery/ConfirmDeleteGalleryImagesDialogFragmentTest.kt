/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.gallery

import android.os.Looper
import android.os.Parcel
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.net.URI
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import kotlinx.parcelize.parcelableCreator
import me.zhanghai.android.files.R
import me.zhanghai.android.files.provider.content.ContentFileSystemProvider
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.trash.DeleteOffer
import me.zhanghai.android.files.trash.Trash
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
class ConfirmDeleteGalleryImagesDialogFragmentTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var local: Path
    private lateinit var uriOnly: Path
    private lateinit var host: Host

    @Before
    fun setUp() {
        useRobolectricApplication()
        runCatching { FileSystemProvider.installProvider(ContentFileSystemProvider) }
        local = Paths.get("/storage/emulated/0/Pictures/a.jpg")
        uriOnly = Paths.get(URI.create("content://media/external/images/media/2"))
        mockkObject(Trash)
        every { Trash.isEnabled } returns true
        every { Trash.canTrash(any()) } answers { firstArg<Path>() == local }
        every { Trash.deleteOffer(any()) } returns DeleteOffer.TRASH_OR_PERMANENT
        controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(R.style.Theme_MaterialFiles)
        val activity = controller.setup().get()
        host = Host()
        activity.supportFragmentManager.beginTransaction().add(android.R.id.content, host).commitNow()
    }

    @After
    fun tearDown() {
        if (::controller.isInitialized) controller.pause().stop().destroy()
        unmockkObject(Trash)
    }

    @Test
    fun localImagesDefaultToTrashAndDoubleClickStartsOnlyOneJob() {
        val dialog = show(local)
        assertEquals(host.getString(R.string.trash_move_action), dialog.getButton(AlertDialog.BUTTON_POSITIVE).text)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(listOf(local) to false), host.requests)
    }

    @Test
    fun uriOnlyImagesRequireAnExplicitPermanentDeleteConfirmation() {
        val dialog = show(uriOnly)
        assertTrue(message(dialog).contains(host.getString(R.string.trash_not_supported_message)))
        assertEquals(host.getString(R.string.trash_delete_permanently_action),
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).text)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(listOf(uriOnly) to true), host.requests)
    }

    @Test
    fun mixedSelectionWarnsAboutPermanentPartButKeepsLocalImagesTrashable() {
        val dialog = show(local, uriOnly)
        assertTrue(message(dialog).contains(host.resources.getQuantityString(R.plurals.trash_move_message_multiple_format, 1, 1)))
        assertTrue(message(dialog).contains(host.resources.getQuantityString(R.plurals.trash_delete_message_format, 1, 1)))
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(listOf(local, uriOnly) to false), host.requests)
    }

    @Test
    fun disabledTrashRequiresPermanentConfirmationAndCancelDoesNothing() {
        every { Trash.isEnabled } returns false
        val dialog = show(local)
        assertEquals(host.getString(R.string.trash_delete_permanently_action),
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).text)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(host.requests.isEmpty())
    }

    /** Android ends the app when a saved state passes about 1 MB; thousands of pictures are more than that. */
    @Test
    fun aLargeSelectionStaysInTheProcessWhenItIsSaved() {
        fun restored(args: ConfirmDeleteGalleryImagesDialogFragment.Args): Pair<Int, List<Path>> {
            val parcel = Parcel.obtain()
            args.writeToParcel(parcel, 0)
            val size = parcel.dataSize()
            parcel.setDataPosition(0)
            val copy = parcelableCreator<ConfirmDeleteGalleryImagesDialogFragment.Args>().createFromParcel(parcel)
            parcel.recycle()
            return size to copy.paths
        }
        val few = List(3) { Paths.get("/tmp/picture $it.jpg") }
        assertEquals(few, restored(ConfirmDeleteGalleryImagesDialogFragment.Args(few)).second)
        val many = List(3_000) { Paths.get("/tmp/picture $it.jpg") }
        val (size, copy) = restored(ConfirmDeleteGalleryImagesDialogFragment.Args(many))
        assertTrue("$size bytes", size < 1_000)
        assertEquals(many, copy)
        // The process has been ended since: nothing is there, and nothing must be deleted by accident.
        val parcel = Parcel.obtain().apply { writeString("a token of another process") }
        parcel.setDataPosition(0)
        assertTrue(parcelableCreator<ConfirmDeleteGalleryImagesDialogFragment.Args>().createFromParcel(parcel).paths.isEmpty())
        parcel.recycle()
    }

    private fun show(vararg paths: Path): AlertDialog {
        ConfirmDeleteGalleryImagesDialogFragment.show(paths.toList(), host)
        shadowOf(Looper.getMainLooper()).idle()
        return ShadowDialog.getLatestDialog() as AlertDialog
    }

    private fun message(dialog: AlertDialog) = dialog.findViewById<TextView>(android.R.id.message)!!.text.toString()

    class Host : Fragment(), ConfirmDeleteGalleryImagesDialogFragment.Listener {
        val requests = mutableListOf<Pair<List<Path>, Boolean>>()
        override fun deleteGalleryImages(paths: List<Path>, permanently: Boolean) {
            requests += paths to permanently
        }
    }
}

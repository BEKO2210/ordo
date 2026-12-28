/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.os.TransactionTooLargeException
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.RadioGroup
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import io.mockk.coEvery
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.File
import java8.nio.file.Paths
import kotlinx.coroutines.CompletableDeferred
import me.zhanghai.android.files.R
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ExposureOperation
import me.zhanghai.android.files.editor.image.ImageExportFormat
import me.zhanghai.android.files.editor.image.ImageExportOptions
import me.zhanghai.android.files.editor.image.ImageExportSize
import me.zhanghai.android.files.editor.image.exportEditedPicture
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
class EditedShareDialogTest {
    @get:Rule val folder = TemporaryFolder()
    private lateinit var controller: ActivityController<AppCompatActivity>
    private val activity get() = controller.get()
    private val fragment get() = activity.supportFragmentManager.findFragmentByTag("share") as ShareFragment
    private val dialog get() = ShadowDialog.getLatestDialog() as AlertDialog

    @Before fun setUp() {
        useRobolectricApplication()
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addOrUpdateActivity(android.content.pm.ActivityInfo().apply {
            packageName = app.packageName
            name = AppCompatActivity::class.java.name
            theme = R.style.Theme_MaterialFiles
        })
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        activity.supportFragmentManager.beginTransaction().add(android.R.id.content, ShareFragment(), "share").commitNow()
    }

    @After fun tearDown() {
        controller.pause().stop().destroy()
        shadowOf(Looper.getMainLooper()).idle()
        unmockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
    }

    @Test fun rotationKeepsTheChoiceOptionsAndRenderAndDeliversOnlyOnce() {
        val source = folder.newFile("private.png")
        File(source.path + EditRecipeStore.SUFFIX).writeText(EditRecipe(listOf(ExposureOperation(1f))).toJson())
        val path = Paths.get(source.path)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var written: File? = null
        mockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
        coEvery { exportEditedPicture(any(), any(), any(), any(), any(), any(), any(), any()) } coAnswers {
            assertNotEquals(Looper.getMainLooper(), Looper.myLooper())
            assertEquals(ImageExportOptions(ImageExportFormat.PNG, ImageExportSize.EDGE_1080, false), arg<ImageExportOptions>(4))
            arg<(Float) -> Unit>(6)(.5f)
            entered.complete(Unit)
            release.await()
            arg<(String) -> Sequence<File>>(5)("png").first().apply { writeText("rendered"); written = this }
        }
        fragment.shareFiles(listOf(path), listOf(MimeType("image/png")))
        idleMainUntil { fragment.editedShareModel.state.value == EditedShareViewModel.State.Choice }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, dialog.listView.checkedItemPosition)
        dialog.listView.performItemClick(null, 1, 1)
        val model = fragment.editedShareModel
        controller.recreate()
        idleMainUntil { dialog.isShowing }
        assertSame(model, fragment.editedShareModel)
        assertEquals(1, dialog.listView.checkedItemPosition)
        assertNull(shadowOf(activity).nextStartedActivity)
        dialog.listView.performItemClick(null, 0, 0)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        idleMainUntil { fragment.editedShareModel.state.value == EditedShareViewModel.State.Options }
        shadowOf(Looper.getMainLooper()).idle()
        dialog.findViewById<RadioGroup>(R.id.imageExportFormat)!!.check(R.id.imageExportPng)
        dialog.findViewById<RadioGroup>(R.id.imageExportSize)!!.check(R.id.imageExport1080)
        dialog.findViewById<CheckBox>(R.id.imageExportStripMetadata)!!.isChecked = false
        controller.recreate()
        idleMainUntil { dialog.isShowing }
        assertEquals(R.id.imageExportPng, dialog.findViewById<RadioGroup>(R.id.imageExportFormat)!!.checkedRadioButtonId)
        assertEquals(R.id.imageExport1080, dialog.findViewById<RadioGroup>(R.id.imageExportSize)!!.checkedRadioButtonId)
        assertFalse(dialog.findViewById<CheckBox>(R.id.imageExportStripMetadata)!!.isChecked)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        try {
            idleMainUntil { entered.isCompleted }
            controller.recreate()
            idleMainUntil { dialog.findViewById<ProgressBar>(android.R.id.progress)?.progress == 50 }
            assertNull(shadowOf(activity).nextStartedActivity)
        } finally {
            release.complete(Unit)
        }
        var chooser: Intent? = null
        idleMainUntil { chooser = chooser ?: shadowOf(activity).nextStartedActivity; chooser != null }
        assertEquals(Paths.get(written!!.path).fileProviderUri, chooser!!.clipData!!.getItemAt(0).uri)
        assertNotEquals(path.fileProviderUri, chooser!!.clipData!!.getItemAt(0).uri)
        assertTrue(written!!.isFile)
        controller.recreate()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(fragment.editedShareModel.state.value)
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    @Test fun aFailedChooserLaunchReportsTheErrorAndRemovesTheRenderedCopy() {
        val source = folder.newFile("private.png")
        File(source.path + EditRecipeStore.SUFFIX).writeText(EditRecipe(listOf(ExposureOperation(1f))).toJson())
        var written: File? = null
        mockkStatic("me.zhanghai.android.files.editor.image.ImageEditorViewModelKt")
        coEvery { exportEditedPicture(any(), any(), any(), any(), any(), any(), any(), any()) } coAnswers {
            arg<(String) -> Sequence<File>>(5)("png").first().apply { writeText("rendered"); written = this }
        }
        for ((failure, message) in listOf(
            ActivityNotFoundException() to R.string.activity_not_found,
            SecurityException("Grant refused") to R.string.file_open_unavailable,
            RuntimeException(TransactionTooLargeException()) to R.string.too_many_files
        )) {
            fragment.launchFailure = failure
            written = null
            fragment.shareFiles(listOf(Paths.get(source.path)), listOf(MimeType("image/png")))
            idleMainUntil {
                (ShadowDialog.getLatestDialog() as? AlertDialog)?.let {
                    it.isShowing && it.listView?.adapter?.count == 2
                } == true
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            idleMainUntil { dialog.isShowing && dialog.findViewById<RadioGroup>(R.id.imageExportFormat) != null }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            idleMainUntil {
                written != null && !written!!.exists() && fragment.editedShareModel.state.value == null &&
                    ShadowToast.getTextOfLatestToast() == activity.getString(message)
            }
            assertNull(shadowOf(activity).nextStartedActivity)
            assertTrue(source.isFile)
        }
    }

    @Test fun restoringAfterProcessDeathDoesNotResumeTheShare() {
        val source = folder.newFile("pending.png")
        File(source.path + EditRecipeStore.SUFFIX).writeText(EditRecipe(listOf(ExposureOperation(1f))).toJson())
        fragment.shareFiles(listOf(Paths.get(source.path)), listOf(MimeType("image/png")))
        idleMainUntil { fragment.editedShareModel.state.value == EditedShareViewModel.State.Choice }
        val oldModel = fragment.editedShareModel
        val saved = Bundle()
        controller.saveInstanceState(saved).pause().stop().destroy()
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create(saved).start().resume().visible()
        assertNotSame(oldModel, fragment.editedShareModel)
        assertNull(fragment.editedShareModel.state.value)
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(shadowOf(activity).nextStartedActivity)
        assertFalse(ShadowDialog.getLatestDialog()?.isShowing == true)
    }

    class ShareFragment : Fragment() {
        var launchFailure: RuntimeException? = null

        override fun startActivity(intent: Intent, options: Bundle?) {
            launchFailure?.let { throw it }
            super.startActivity(intent, options)
        }

        override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View = FrameLayout(requireContext())
        override fun onViewCreated(view: View, state: Bundle?) { bindFileSharing() }
    }
}

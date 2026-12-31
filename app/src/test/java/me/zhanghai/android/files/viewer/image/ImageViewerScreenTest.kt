/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.image

import me.zhanghai.android.files.editor.image.EditRecipeClipboard
import me.zhanghai.android.files.editor.image.RotateOperation
import me.zhanghai.android.files.editor.image.CropOperation
import android.graphics.Bitmap
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import coil.Coil
import coil.ImageLoader
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.Toolbar
import androidx.lifecycle.ViewModelProvider
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.textfield.TextInputLayout
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.unmockkObject
import io.mockk.unmockkStatic
import java.io.File
import java.net.URI
import java.time.Duration
import java8.nio.file.Path
import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import com.github.chrisbanes.photoview.PhotoView
import me.zhanghai.android.files.R
import me.zhanghai.android.files.about.rateHintSuccesses
import me.zhanghai.android.files.coil.initializeCoil
import me.zhanghai.android.files.editor.image.EditRecipe
import me.zhanghai.android.files.editor.image.EditRecipeStore
import me.zhanghai.android.files.editor.image.ExposureOperation
import me.zhanghai.android.files.editor.image.ImageEditorActivity
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filejob.NioTestFileSystem
import me.zhanghai.android.files.testing.assertActions
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.testing.openMore
import me.zhanghai.android.files.testing.tapAction
import org.robolectric.shadows.ShadowToast
import me.zhanghai.android.files.testing.busyWorkers
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.trash.TrashEntry
import me.zhanghai.android.files.testing.ZOOMED_PHONE
import me.zhanghai.android.files.testing.layoutProblems
import me.zhanghai.android.files.testing.resetFileJobService
import me.zhanghai.android.files.testing.resetSnackbarManager
import me.zhanghai.android.files.testing.runStartedFileJobs
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.viewer.MediaWindow
import me.zhanghai.android.files.viewer.text.TextMemory
import me.zhanghai.android.files.vault.VaultTraces
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/**
 * The image viewer on real files (read through [NioTestFileSystem]): the launch token, paging, the bottom bar, share,
 * delete down to the last picture, a recreate after a delete, and launches from other apps.
 */
@RunWith(RobolectricTestRunner::class)
open class ImageViewerScreenTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val controllers = mutableListOf<ActivityController<ImageViewerActivity>>()

    @Before
    fun setUp() {
        useRobolectricApplication()
        resetSnackbarManager()
        NightModeHelper.initialize(RuntimeEnvironment.getApplication())
        if (FileSystemProvider.installedProviders().none { it.scheme == SCHEME }) {
            FileSystemProvider.installProvider(NioTestFileSystem().provider())
        }
    }

    @After
    fun tearDown() {
        try {
            controllers.forEach { runCatching { it.pause().stop().destroy() } }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            resetFileJobService()
        } finally {
            resetSnackbarManager()
            unmockkObject(Trash)
            unmockkStatic(Paths::class)
            unmockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
        }
    }

    protected fun waitFor(what: String, condition: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < end) { "timed out: $what\n${busyWorkers()}" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(5)
        }
    }

    private fun nio(file: File): Path = Paths.get(URI.create("$SCHEME://${file.absolutePath}"))

    /** A 1x1 PNG: a real picture header for the size probe. */
    private fun picture(name: String): File = temp.newFile(name).apply { writeBytes(PNG) }

    private fun intent() = Intent(RuntimeEnvironment.getApplication(), ImageViewerActivity::class.java)

    private fun launch(intent: Intent): ActivityController<ImageViewerActivity> =
        Robolectric.buildActivity(ImageViewerActivity::class.java, intent).setup().also { controllers += it }

    protected fun launchPictures(vararg files: File, position: Int = 0): ImageViewerActivity {
        val intent = intent().also { ImageViewerActivity.putExtras(it, files.map(::nio), position) }
        val activity = launch(intent).get()
        waitFor("the pages") { activity.pager()?.adapter?.itemCount == files.size }
        return activity
    }

    protected fun ImageViewerActivity.pager(): ViewPager2? = findViewById(R.id.viewPager)
    protected fun ImageViewerActivity.toolbar(): Toolbar = findViewById(R.id.toolbar)

    private fun ImageViewerActivity.page(position: Int): View? =
        ((pager()!!.getChildAt(0) as androidx.recyclerview.widget.RecyclerView)
            .findViewHolderForAdapterPosition(position))?.itemView

    private fun latestDialog(): AlertDialog = ShadowDialog.getLatestDialog() as AlertDialog

    @Test
    fun vaultMoveClosesEveryViewerOfARenamedPicture() {
        val secret = picture("secret.png")
        val other = picture("other.png")
        val first = launchPictures(secret)
        val second = launchPictures(other, secret, position = 1)
        val unrelated = launchPictures(other)
        val renamed = nio(secret).resolveSibling("new.png")
        TextMemory.moved(nio(secret), renamed)
        VaultTraces(renamed).remove()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(first.isFinishing)
        assertTrue(second.isFinishing)
        assertFalse(unrelated.isFinishing)
    }

    @Test
    fun vaultDetailsProtectTheWindowAndShowCoordinatesWithoutAMapAction() {
        val file = picture("secret.png")
        androidx.exifinterface.media.ExifInterface(file).apply {
            setLatLong(52.52, 13.405)
            saveAttributes()
        }
        val activity = launchPictures(file)
        val secure = android.view.WindowManager.LayoutParams.FLAG_SECURE
        activity.window.addFlags(secure)
        val provider = me.zhanghai.android.files.vault.VaultProvider
        mockkObject(provider)
        try {
            every { provider.isVault(any()) } returns true
            activity.toolbar().openMore().apply {
                assertActions(R.id.action_details)
                assertTrue(window!!.attributes.flags and secure != 0)
                dismiss()
            }
            val dialog = activity.openDetails()
            assertTrue(dialog.window!!.attributes.flags and secure != 0)
            val rows = dialog.findViewById<ViewGroup>(R.id.rows)
            fun coordinates() = (0 until rows.childCount).map(rows::getChildAt).firstOrNull {
                it.findViewById<TextView>(R.id.label).text == activity.getString(R.string.file_properties_media_coordinates)
            }
            waitFor("coordinates") { coordinates() != null }
            assertFalse(coordinates()!!.isClickable)
            assertFalse(coordinates()!!.performClick())
        } finally {
            unmockkObject(provider)
        }
    }

    @Test
    fun theTokenOpensTheListAtTheChosenPicture() {
        val files = arrayOf(picture("a.png"), picture("b.png"), picture("c.png"))
        val activity = launchPictures(*files, position = 1)
        assertEquals(1, activity.pager()!!.currentItem)
        assertEquals("b.png", activity.title.toString())
        assertEquals("2/3", activity.toolbar().subtitle.toString())
        activity.pager()!!.setCurrentItem(2, false)
        waitFor("the third title") { activity.title.toString() == "c.png" }
        assertEquals("3/3", activity.toolbar().subtitle.toString())
    }

    @Test
    fun doneInTheEditorClosesTheViewerWithoutPagingToTheCopy() {
        val activity = launchPictures(picture("a.png"), picture("b.png"), position = 1)
        activity.findViewById<View>(R.id.editButton).performClick()
        val editor = shadowOf(activity).nextStartedActivityForResult
        shadowOf(activity).receiveResult(editor.intent, android.app.Activity.RESULT_OK,
            Intent().putExtra(ImageEditorActivity.RETURN_TO_LIST, true))
        waitFor("return to list") { activity.isFinishing }
        assertEquals(1, activity.pager()!!.currentItem)
        assertEquals(2, activity.pager()!!.adapter!!.itemCount)
    }

    @Test
    fun aSinglePictureHasNoCounter() {
        val activity = launchPictures(picture("only.png"))
        assertEquals("only.png", activity.title.toString())
        assertNull(activity.toolbar().subtitle)
    }

    @Test
    fun theBottomBarSharesAndDeletesButEditsOnlyLocalFiles() {
        val activity = launchPictures(picture("a.png"))
        assertTrue(activity.findViewById<View>(R.id.bottomBar).isShown)
        assertTrue(activity.findViewById<View>(R.id.shareButton).isShown)
        assertTrue(activity.findViewById<View>(R.id.deleteButton).isShown)
        // Not a Linux path: the editor writes next to the file and cannot.
        assertFalse(activity.findViewById<View>(R.id.editButton).isShown)
        activity.toolbar().openMore().apply {
            assertActions(R.id.action_details, R.id.action_share, R.id.action_delete, R.id.action_show_in_folder)
            dismiss()
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = ZOOMED_PHONE)
    fun aZoomedPhoneWithALargeFontKeepsTheBottomBarOneRow() {
        RuntimeEnvironment.setFontScale(1.3f)
        val activity = launchPictures(picture("a.png"))
        settleLayout(activity)
        val bar = activity.findViewById<ViewGroup>(R.id.bottomBar)
        assertEquals("", layoutProblems(bar).joinToString("\n"))
        val share = activity.findViewById<View>(R.id.shareButton)
        val delete = activity.findViewById<View>(R.id.deleteButton)
        assertTrue(share.isShown && share.width > 0)
        assertTrue(delete.isShown && delete.width > 0)
        // One row: the buttons and the bar's 6 dp above and below, not twice that with an empty half.
        assertTrue("bar ${bar.height} px", bar.height <= share.height + 13 * activity.resources.displayMetrics.density)
        assertTrue(bar.left >= 0 && bar.right <= (bar.parent as View).width)
    }

    @Test
    fun shareHandsTheOriginalToAChooser() {
        val activity = launchPictures(picture("a.png"))
        activity.findViewById<View>(R.id.shareButton).performClick()
        var started: Intent? = null
        idleMainUntil { started = started ?: shadowOf(activity).nextStartedActivity; started != null }
        val chooser = started!!
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        @Suppress("DEPRECATION")
        val stream = send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals("content", stream.scheme)
        assertTrue(stream.toString(), stream.toString().contains("a.png"))
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertNotNull(send.clipData)
    }

    @Test
    fun anEditedPictureSharesTheOriginalOnlyAfterAnExplicitChoice() {
        val file = picture("private.png")
        File(file.path + EditRecipeStore.SUFFIX).writeText(EditRecipe(listOf(ExposureOperation(1f))).toJson())
        val activity = launchPictures(file)
        mockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
        every { any<Path>().isLinuxPath } returns true
        activity.findViewById<View>(R.id.shareButton).performClick()
        idleMainUntil { (ShadowDialog.getLatestDialog() as? AlertDialog)?.listView?.adapter?.count == 2 }
        assertNull(shadowOf(activity).nextStartedActivity)
        val dialog = latestDialog()
        assertEquals(0, dialog.listView.checkedItemPosition)
        dialog.listView.performItemClick(null, 1, 1)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        var chooser: Intent? = null
        idleMainUntil { chooser = chooser ?: shadowOf(activity).nextStartedActivity; chooser != null }
        assertEquals(nio(file).fileProviderUri, chooser!!.clipData!!.getItemAt(0).uri)
    }

    @Test
    fun anUnreadableRecipeReportsFailureWithoutSharing() {
        val file = picture("damaged.png")
        File(file.path + EditRecipeStore.SUFFIX).writeText("damaged recipe")
        val activity = launchPictures(file)
        mockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
        every { any<Path>().isLinuxPath } returns true
        activity.findViewById<View>(R.id.shareButton).performClick()
        idleMainUntil { ShadowToast.getTextOfLatestToast() == activity.getString(R.string.image_viewer_share_edited_error) }
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    @Test
    fun deletingWalksTheListDownAndTheLastOneCloses() {
        val first = picture("a.png")
        val second = picture("b.png")
        val activity = launchPictures(first, second)
        activity.findViewById<View>(R.id.deleteButton).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = latestDialog()
        assertTrue(dialog.isShowing)
        val message = dialog.findViewById<TextView>(android.R.id.message)!!.text.toString()
        assertTrue(message, message.contains("a.png"))
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        waitFor("the first file gone") { !first.exists() && activity.title.toString() == "b.png" }
        assertTrue(second.exists())
        assertNull(activity.toolbar().subtitle)

        activity.findViewById<View>(R.id.deleteButton).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        latestDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        waitFor("the viewer closed") { activity.isFinishing }
        assertFalse(second.exists())
        assertNull(activity.findViewById<View>(com.google.android.material.R.id.snackbar_action))
    }

    private fun enableTrash(file: File): TrashEntry {
        mockkObject(Trash)
        every { Trash.isEnabled } returns true
        every { Trash.canTrash(any()) } returns true
        val entry = TrashEntry("viewer-action", temp.root.path, file.path, 1)
        every { Trash.moveToTrashEntry(nio(file), null) } answers {
            entry.file.parentFile!!.mkdirs()
            entry.infoFile.parentFile!!.mkdirs()
            check(file.renameTo(entry.file))
            entry.infoFile.writeText("info")
            entry
        }
        return entry
    }

    @Test
    fun lastTrashedPictureKeepsUndoAfterRotationAndDisplaysTheRestoredConflictName() {
        val file = picture("last.png")
        val entry = enableTrash(file)
        val activity = launchPictures(file)
        val fragment = activity.supportFragmentManager.fragments.filterIsInstance<ImageViewerFragment>().single()
        fragment.delete(nio(file), permanently = false)
        waitFor("empty viewer with undo") {
            activity.pager()?.adapter?.itemCount == 0 &&
                activity.findViewById<View>(com.google.android.material.R.id.snackbar_action)?.isShown == true
        }
        assertFalse(activity.isFinishing)
        assertFalse(activity.findViewById<View>(R.id.bottomBar).isShown)
        val controller = controllers.last()
        controller.recreate()
        val recreated = controller.get()
        waitFor("undo after rotation") {
            recreated.findViewById<View>(com.google.android.material.R.id.snackbar_action)?.isShown == true
        }
        assertFalse(recreated.isFinishing)
        file.writeText("new occupant")
        // The conflict name contains a space. Passing it through nio()'s raw URI.create
        // throws before RestoreTrashJob can move the file; use the filesystem directly.
        val fileSystem = nio(file).fileSystem
        mockkStatic(Paths::class)
        every { Paths.get(any<String>(), *anyVararg<String>()) } answers { fileSystem.getPath(firstArg()) }
        val recreatedFragment = recreated.supportFragmentManager.fragments.filterIsInstance<ImageViewerFragment>().single()
        val model = ViewModelProvider(recreatedFragment)[ImageViewerPathsViewModel::class.java]
        assertTrue(recreated.findViewById<View>(com.google.android.material.R.id.snackbar_action).performClick())
        assertEquals(1, model.trashUndo.state.value!!.restoring)
        runStartedFileJobs()
        waitFor("restored page") { recreated.title.toString() == "last (1).png" }
        assertEquals(1, recreated.pager()!!.adapter!!.itemCount)
        assertFalse(recreated.isFinishing)
        assertTrue(recreated.findViewById<View>(R.id.bottomBar).isShown)
        assertEquals("new occupant", file.readText())
        assertTrue(File(temp.root, "last (1).png").readBytes().contentEquals(PNG))
        assertFalse(entry.file.exists())
        assertFalse(entry.infoFile.exists())
        assertFalse(model.trashUndo.state.value!!.keepsViewerOpen)
    }

    @Test
    fun lastTrashedPictureClosesWhenTheSnackbarExpires() {
        val file = picture("last.png")
        val entry = enableTrash(file)
        val activity = launchPictures(file)
        activity.supportFragmentManager.fragments.filterIsInstance<ImageViewerFragment>().single()
            .delete(nio(file), permanently = false)
        waitFor("undo") {
            activity.findViewById<View>(com.google.android.material.R.id.snackbar_action)?.isShown == true
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(10))
        assertTrue(activity.isFinishing)
        assertTrue(entry.file.exists())
        assertFalse(file.exists())
    }

    @Test
    fun cancellingTheDeleteKeepsThePicture() {
        val file = picture("a.png")
        val activity = launchPictures(file, picture("b.png"))
        activity.toolbar().openMore().tapAction(R.id.action_delete)
        shadowOf(Looper.getMainLooper()).idle()
        latestDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        assertTrue(file.exists())
        assertEquals("1/2", activity.toolbar().subtitle.toString())
    }

    @Test
    fun aRecreateAfterADeleteKeepsTheShorterList() {
        val activity = launchPictures(picture("a.png"), picture("b.png"), picture("c.png"))
        activity.findViewById<View>(R.id.deleteButton).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        latestDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        waitFor("two left") { activity.toolbar().subtitle?.toString() == "1/2" }
        val controller = controllers.last()
        controller.recreate()
        val recreated = controller.get()
        waitFor("the recreated pages") { recreated.pager()?.adapter?.itemCount == 2 }
        assertEquals("b.png", recreated.title.toString())
        assertEquals("1/2", recreated.toolbar().subtitle.toString())
    }

    // #485: behind Home the viewer kept the pictures of its pages, 48 MB each for 12 megapixels.
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theViewerGivesItsPicturesUpWhileItIsNotOnScreenAndLoadsThemAgain() {
        val application = RuntimeEnvironment.getApplication()
        initializeCoil()
        Coil.setImageLoader(Coil.imageLoader(application).newBuilder().allowHardware(false).build())
        try {
            val activity = launchPictures(picture("a.png"), picture("b.png"))
            fun shown(position: Int) = activity.page(position)?.findViewById<ImageView>(R.id.image)?.drawable
            waitFor("both pictures") { shown(0) != null && shown(1) != null }
            val first = activity.page(0)!!.findViewById<PhotoView>(R.id.image)
            first.setScale(2f, false)

            controllers.last().pause().stop()
            assertNull(shown(0))
            assertNull(shown(1))

            controllers.last().start().resume()
            waitFor("the pictures again") { shown(0) != null && shown(1) != null }
            // Zoomed as it was left, not back at the whole picture.
            assertEquals(2f, first.scale, 0.01f)
        } finally {
            Coil.setImageLoader(ImageLoader(application))
        }
    }

    // With the app's own image loader, decoding for real: the default loader of these tests cannot read a path, so
    // with it no picture ever shows.
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aPictureThatShowsCountsOnceForTheRatingHintAndAFailedOneNever() {
        val application = RuntimeEnvironment.getApplication()
        initializeCoil()
        Coil.setImageLoader(Coil.imageLoader(application).newBuilder().allowHardware(false).build())
        try {
            val activity = launchPictures(picture("a.png"), picture("b.png"), File(temp.root, "gone.png"))
            waitFor("the first picture") { rateHintSuccesses() == 1 }
            // The second page has loaded beside the first; it counts when it is looked at.
            activity.pager()!!.setCurrentItem(1, false)
            waitFor("the second picture") { rateHintSuccesses() == 2 }
            activity.pager()!!.setCurrentItem(0, false)
            activity.pager()!!.setCurrentItem(2, false)
            waitFor("the error") { activity.page(2)?.findViewById<TextView>(R.id.errorText)?.isShown == true }
            Thread.sleep(200)
            assertEquals(2, rateHintSuccesses())
        } finally {
            Coil.setImageLoader(ImageLoader(application))
        }
    }

    @Test
    fun aPictureThatCannotBeReadShowsWhy() {
        val missing = File(temp.root, "gone.png")
        val activity = launchPictures(missing)
        waitFor("the error") { activity.page(0)?.findViewById<TextView>(R.id.errorText)?.isShown == true }
        val error = activity.page(0)!!.findViewById<TextView>(R.id.errorText).text.toString()
        // A missing picture says so in plain words, not with the raw exception.
        assertEquals(activity.getString(R.string.file_open_unavailable), error)
    }

    @Test
    fun editedLocalImageKeepsBothRecipeActions() {
        val file = picture("edited.png")
        val recipe = EditRecipe(listOf(ExposureOperation(1f)))
        File(file.path + EditRecipeStore.SUFFIX).writeText(recipe.toJson())
        // Recipe loading checks the path when the viewer opens, before the menu is created.
        mockkStatic("me.zhanghai.android.files.provider.linux.LinuxPathKt")
        every { any<Path>().isLinuxPath } returns true
        mockkObject(EditRecipeClipboard)
        try {
            every { EditRecipeClipboard.load() } returns recipe
            val activity = launchPictures(file)
            waitFor("the local recipe") {
                val sheet = activity.toolbar().openMore()
                val ready = sheet.findViewById<View>(R.id.action_copy_image_settings) != null
                if (ready) sheet.assertActions(
                    R.id.action_edit_image, R.id.action_copy_image_settings, R.id.action_paste_image_settings,
                    R.id.action_details, R.id.action_share, R.id.action_delete, R.id.action_show_in_folder
                )
                sheet.dismiss()
                ready
            }
        } finally {
            unmockkObject(EditRecipeClipboard)
        }
    }

    @Test
    fun anEditedPictureShowsTheEditAndHoldingShowsTheOriginal() {
        val file = picture("a.png")
        EditRecipeStore(temp.newFolder("recipes").toPath()).save(file.toPath(), EditRecipe(listOf(ExposureOperation(1f))))
        val activity = launchPictures(file)
        val chip = { activity.page(0)?.findViewById<View>(R.id.editedChip) }
        waitFor("the edit") { chip()?.isShown == true }
        val edited = activity.page(0)!!.findViewById<View>(R.id.editedImage)
        assertEquals(1f, edited.alpha)
        val down = android.os.SystemClock.uptimeMillis()
        edited.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, 10f, 10f, 0))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
        assertEquals(0f, edited.alpha)
        assertFalse(chip()!!.isShown)
        edited.dispatchTouchEvent(MotionEvent.obtain(down, down + 400, MotionEvent.ACTION_UP, 10f, 10f, 0))
        assertEquals(1f, edited.alpha)
        assertTrue(chip()!!.isShown)
        // The original file is untouched: the edit is only a recipe beside it.
        assertTrue(file.readBytes().contentEquals(PNG))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aCroppedOrTurnedPictureKeepsItsShape() {
        // 400 x 300: its left half is 200 x 300, turned it is 300 x 400. Stretched to the original both were 4:3.
        val shapes = mapOf(
            CropOperation(0f, 0f, .5f, 1f) to 200f / 300f, RotateOperation(1) to 300f / 400f
        )
        for ((operation, shape) in shapes) {
            val file = temp.newFile("shape-${operation.javaClass.simpleName}.png")
            file.outputStream().use {
                Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            EditRecipeStore(temp.newFolder().toPath()).save(file.toPath(), EditRecipe(listOf(operation)))
            val activity = launchPictures(file)
            waitFor("the edit") { activity.page(0)?.findViewById<View>(R.id.editedChip)?.isShown == true }
            val shown = activity.page(0)!!.findViewById<ImageView>(R.id.editedImage).drawable
            assertEquals("$operation", shape, shown.intrinsicWidth.toFloat() / shown.intrinsicHeight, .01f)
            // The original below is larger than the crop and must not look out around it.
            val behind = activity.page(0)!!.findViewById<ImageView>(R.id.editedImage).background
            assertEquals(255, (behind as android.graphics.drawable.ColorDrawable).alpha)
        }
    }

    @Test
    fun aSmallCropIsCutFromALargerPicture() {
        assertEquals(2048, editedDecodeEdge(EditRecipe(listOf(ExposureOperation(1f)))))
        assertEquals(4096, editedDecodeEdge(EditRecipe(listOf(CropOperation(0f, 0f, .5f, .5f)))))
        assertEquals(4096, editedDecodeEdge(EditRecipe(listOf(CropOperation(0f, 0f, .01f, .01f)))))
    }

    @Test
    fun aPanoramaGoesToTheTiledViewAndAFailureThereShowsWhy() {
        // 9000 x 1000: too wide for one bitmap at full size, so the tiled decoder takes it (and here cannot read it).
        val file = temp.newFile("wide.png").apply { writeBytes(pngHeader(9000, 1000)) }
        val activity = launchPictures(file)
        waitFor("the error") { activity.page(0)?.findViewById<TextView>(R.id.errorText)?.isShown == true }
        assertFalse(activity.page(0)!!.findViewById<View>(R.id.image).isShown)
    }

    /** A PNG signature and header chunk claiming [width] x [height]; no pixel data. */
    private fun pngHeader(width: Int, height: Int): ByteArray {
        val chunk = java.nio.ByteBuffer.allocate(17).put("IHDR".toByteArray()).putInt(width).putInt(height)
            .put(8).put(6).put(0).put(0).put(0).array()
        val crc = java.util.zip.CRC32().apply { update(chunk) }.value.toInt()
        return java.nio.ByteBuffer.allocate(8 + 4 + 17 + 4)
            .put(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
            .putInt(13).put(chunk).putInt(crc).array()
    }

    private fun ImageViewerActivity.detailsSheet(): ImageDetailsSheet? =
        (supportFragmentManager.fragments.single { it is ImageViewerFragment } as ImageViewerFragment)
            .childFragmentManager.findFragmentByTag(ImageDetailsSheet.TAG) as ImageDetailsSheet?

    protected fun ImageViewerActivity.openDetails(): android.app.Dialog {
        toolbar().openMore().tapAction(R.id.action_details)
        waitFor("the details") { detailsSheet()?.dialog?.isShowing == true }
        return detailsSheet()!!.dialog!!
    }

    private fun android.app.Dialog.nameLayout(): TextInputLayout = findViewById(R.id.nameLayout)

    private fun android.app.Dialog.renameTo(base: String) {
        findViewById<TextView>(R.id.nameEdit).text = base
        nameLayout().findViewById<View>(com.google.android.material.R.id.text_input_end_icon).performClick()
    }

    private fun ImageViewerActivity.renamePicture(base: String): File {
        (detailsSheet()?.dialog ?: openDetails()).renameTo(base)
        val result = File(temp.root, "$base.png")
        waitFor("renamed to ${result.name}") { title == result.name && result.exists() }
        return result
    }

    private fun File.renameInList(name: String): File {
        FileJobService.rename(nio(this), name, RuntimeEnvironment.getApplication())
        runStartedFileJobs()
        return File(temp.root, name).also { assertTrue(it.exists()) }
    }

    private fun vault(file: File) {
        val traces = VaultTraces(nio(file))
        assertTrue(file.delete())
        traces.remove()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun vaultRenameBackInDetailsClosesBothViewers() {
        val a = picture("a.png")
        val second = launchPictures(a)
        val first = launchPictures(a)
        first.renamePicture("b")
        vault(first.renamePicture("a"))
        assertTrue(first.isFinishing)
        assertTrue(second.isFinishing)
    }

    @Test
    fun vaultRenameBackInFileListClosesBothViewers() {
        val a = picture("a.png")
        val first = launchPictures(a)
        val second = launchPictures(a)
        vault(a.renameInList("b.png").renameInList("a.png"))
        assertTrue(first.isFinishing)
        assertTrue(second.isFinishing)
    }

    @Test
    fun vaultRenameInFileListAlsoChecksThePathTheViewerCanReload() {
        val a = picture("a.png")
        val original = launchPictures(a)
        val b = a.renameInList("b.png")
        val onlyB = launchPictures(b)
        val fresh = picture("a.png")
        val replacement = launchPictures(fresh)
        vault(fresh)
        // The original still has A in its list and could reload it after a rotation.
        assertTrue(original.isFinishing)
        assertTrue(replacement.isFinishing)
        assertFalse(onlyB.isFinishing)
    }

    @Test
    fun vaultRenameChainAcrossWindowsLeavesTheReplacementAlone() {
        val a = picture("a.png")
        val second = launchPictures(a)
        val first = launchPictures(a)
        val b = first.renamePicture("b")
        val replacement = launchPictures(picture("a.png"))
        vault(b.renameInList("c.png"))
        assertTrue(first.isFinishing)
        assertTrue(second.isFinishing)
        assertFalse(replacement.isFinishing)
    }

    // Hold the actual hand-off, whichever handler or dispatcher backs it.
    private fun holdMedia(move: () -> Unit): () -> Unit {
        val pending = java.util.concurrent.ConcurrentLinkedQueue<() -> Unit>()
        mockkObject(MediaWindow.Companion) {
            every { MediaWindow.dispatch(any()) } answers { pending += firstArg<() -> Unit>() }
            move()
        }
        assertTrue("no media callback intercepted", pending.isNotEmpty())
        return { pending.forEach { it() } }
    }

    @Test
    fun vaultRenameBehindLayoutBarrierKeepsTheReplacementOpen() {
        val a = picture("a.png")
        val second = launchPictures(a)
        val first = launchPictures(a)
        val deliver = holdMedia { first.renamePicture("b") }
        val replacement = launchPictures(picture("a.png"))
        deliver()
        assertFalse(replacement.isFinishing)
        vault(File(temp.root, "b.png").renameInList("c.png"))
        assertTrue(first.isFinishing)
        assertTrue(second.isFinishing)
        assertFalse("the replacement must stay open", replacement.isFinishing)
    }

    @Test
    fun vaultRenameBehindLayoutBarrierClosesTheRenamedReplacement() {
        val a = picture("a.png")
        val original = launchPictures(a)
        val first = launchPictures(a)
        val deliver = holdMedia { first.renamePicture("b") }
        val replacement = launchPictures(picture("a.png"))
        deliver()
        assertFalse(replacement.isFinishing)
        vault(a.renameInList("d.png"))
        assertTrue(replacement.isFinishing)
        assertTrue(original.isFinishing) // It can still reload A.
        assertFalse(first.isFinishing)
    }

    @Test
    fun vaultBeforeRenameDeliveryAlsoClosesTheRecreatedViewer() {
        val a = picture("a.png")
        launchPictures(a)
        val second = controllers.last()
        val first = launchPictures(a)
        val deliver = holdMedia { first.renamePicture("b") }
        val close = holdMedia { vault(File(temp.root, "b.png")) }
        picture("b.png").renameInList("c.png")
        second.recreate()
        close()
        assertTrue(second.get().isFinishing)
        assertTrue(first.isFinishing)
        deliver()
    }

    @Test
    fun vaultFollowsTheSecondMoveBeforeDetailsPublishTheFirst() {
        val a = picture("a.png")
        val b = File(temp.root, "b.png")
        val c = File(temp.root, "c.png")
        val first = launchPictures(a)
        val from = nio(a)
        val to = nio(b)
        mockkObject(TextMemory) {
            every { TextMemory.moved(from, to) } answers {
                callOriginal()
                check(b.renameTo(c))
                TextMemory.moved(to, nio(c))
            }
            first.openDetails().renameTo("b")
            waitFor("B published after C") { first.title == "b.png" && c.exists() }
        }
        vault(c)
        assertTrue(first.isFinishing)
    }

    @Test
    fun vaultRenameThenCopyAtTheOldNameClosesTheViewerContainingTheCopy() {
        val first = launchPictures(picture("a.png"))
        val b = first.renamePicture("b")
        val onlyB = launchPictures(b)
        val copy = picture("a.png")
        val fragment = first.supportFragmentManager.fragments.filterIsInstance<ImageViewerFragment>().single()
        ViewModelProvider(fragment)[ImageViewerPathsViewModel::class.java].showCopy(nio(b), nio(copy))
        waitFor("the copy") { first.pager()!!.adapter!!.itemCount == 2 }
        vault(copy)
        assertTrue(first.isFinishing)
        assertFalse(onlyB.isFinishing)
    }

    @Test
    fun vaultRenameBackInDetailsForgetsTheIntermediateName() {
        val first = launchPictures(picture("a.png"))
        first.renamePicture("b")
        first.renamePicture("a")
        vault(picture("b.png"))
        assertFalse(first.isFinishing)
    }

    @Test
    fun theDetailsItemShowsTheNameWithoutItsExtensionAndTheSize() {
        val dialog = launchPictures(picture("a.png")).openDetails()
        assertEquals("a", dialog.findViewById<TextView>(R.id.nameEdit).text.toString())
        assertEquals(".png", dialog.nameLayout().suffixText.toString())
        val rows = dialog.findViewById<ViewGroup>(R.id.rows)
        waitFor("the rows") { rows.childCount > 0 }
        val texts = (0 until rows.childCount).map { i ->
            rows.getChildAt(i).findViewById<TextView>(R.id.value).text.toString()
        }
        assertTrue(texts.toString(), texts.any { it.startsWith("1 × 1") })
    }

    @Test
    fun aSwipeUpOpensTheDetailsAndASidewaysDragDoesNot() {
        val activity = launchPictures(picture("a.png"), picture("b.png"))
        val down = android.os.SystemClock.uptimeMillis()
        fun drag(toX: Float, toY: Float) {
            activity.dispatchTouchEvent(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, 150f, 400f, 0))
            activity.dispatchTouchEvent(MotionEvent.obtain(down, down + 50, MotionEvent.ACTION_MOVE, toX, toY, 0))
            activity.dispatchTouchEvent(MotionEvent.obtain(down, down + 100, MotionEvent.ACTION_UP, toX, toY, 0))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        }
        drag(250f, 350f)
        assertNull(activity.detailsSheet())
        drag(155f, 250f)
        waitFor("the details") { activity.detailsSheet()?.dialog?.isShowing == true }
    }

    @Test
    fun renamingInTheDetailsKeepsThePictureAndRetitlesIt() {
        val file = picture("a.png")
        val activity = launchPictures(picture("first.png"), file, position = 1)
        activity.openDetails().renameTo("Holiday")
        waitFor("the new title") { activity.title.toString() == "Holiday.png" }
        assertFalse(file.exists())
        assertTrue(File(temp.root, "Holiday.png").exists())
        assertEquals(1, activity.pager()!!.currentItem)
        assertEquals("2/2", activity.toolbar().subtitle.toString())
        // The sheet follows the new path.
        val dialog = activity.detailsSheet()!!.dialog!!
        assertEquals("Holiday", dialog.findViewById<TextView>(R.id.nameEdit).text.toString())
        assertFalse(dialog.nameLayout().isEndIconVisible)
    }

    @Test
    fun aNameThatIsTakenShowsAnErrorAndKeepsTheOldName() {
        val file = picture("a.png")
        val other = picture("b.png")
        val activity = launchPictures(file)
        val dialog = activity.openDetails()
        dialog.renameTo("b")
        waitFor("the error") { dialog.nameLayout().error != null }
        assertEquals(
            activity.getString(R.string.file_name_error_already_exists), dialog.nameLayout().error.toString()
        )
        assertTrue(file.exists())
        assertTrue(other.readBytes().contentEquals(PNG))
        assertEquals("a.png", activity.title.toString())
        dialog.renameTo("")
        assertEquals(activity.getString(R.string.file_name_error_empty), dialog.nameLayout().error.toString())
    }

    @Test
    fun pathExtrasFromAnotherAppAreIgnored() {
        // Without the token from this process the list a foreign app names is dropped; nothing is left to show.
        val intent = intent().also { ImageViewerActivity.putExtras(it, listOf(nio(picture("a.png"))), 0) }
        ImageViewerLaunches.release(intent)
        val controller = launch(intent)
        waitFor("the viewer closed") { controller.get().isFinishing }
        assertNull(controller.get().pager()?.adapter)
    }

    @Test
    fun aForeignFileUriIntoTheAppDataCloses() {
        val context = RuntimeEnvironment.getApplication()
        val private = Uri.fromFile(File(context.applicationInfo.dataDir, "shared_prefs/secret.xml"))
        val controller = launch(intent().setData(private))
        waitFor("the viewer closed") { controller.get().isFinishing }
        assertTrue(controller.get().supportFragmentManager.fragments.isEmpty())
    }

    companion object {
        private const val SCHEME = "nio-test"

        private val PNG = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNkYAAAAAYAAjCB0C8AAAAASUVORK5CYII="
        )
    }
}

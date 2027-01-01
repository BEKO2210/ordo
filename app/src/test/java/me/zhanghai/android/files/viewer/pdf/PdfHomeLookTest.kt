/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Environment
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.widget.SearchView
import androidx.appcompat.widget.Toolbar
import androidx.core.view.children
import androidx.core.view.descendants
import me.zhanghai.android.files.testing.assertLibrary
import org.robolectric.shadows.ShadowDialog
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import java.io.File
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.design.Look
import me.zhanghai.android.files.design.NewDesignScreens
import me.zhanghai.android.files.home.HomeRepositoryLoadTest.FakeMedia
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.saveScreenshot
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.viewer.FilePlaceStore
import me.zhanghai.android.files.viewer.pdf.home.PdfLauncherActivity
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

class PdfHomeLookTest : NewDesignScreens() {
    private val context get() = RuntimeEnvironment.getApplication()
    private val shelf get() = PdfShelf(context)
    private val PdfLauncherActivity.list get() = findViewById<RecyclerView>(R.id.recyclerView)
    private val PdfLauncherActivity.chips get() = findViewById<ViewGroup>(R.id.kinds).children.filterIsInstance<Chip>().toList()
    private val PdfLauncherActivity.toolbar get() = findViewById<Toolbar>(R.id.toolbar)
    private val PdfLauncherActivity.names get() = list.children.mapNotNull { it.findViewById<TextView>(R.id.nameText)?.text?.toString() }.toList()

    @Before fun seed() {
        Robolectric.buildContentProvider(FakeMedia::class.java).create("media")
        val docs = listOf("Reisen/Fahrplan.pdf", "Documents/Handbuch.pdf", "Reisen/Stadtplan.pdf",
            "Download/Rechnung.pdf", "Documents/Projekt/Quartalsbericht mit allen Anlagen.pdf", "Download/Rezepte.pdf",
            "Reisen/Reservierung.pdf", "Download/Leseliste.pdf", "Documents/Protokoll.pdf", "Download/Ideen.pdf")
        @Suppress("DEPRECATION")
        val files = docs.map { name -> File(Environment.getExternalStorageDirectory(), name).apply {
            parentFile!!.mkdirs()
            writeText("a".repeat(docs.indexOf(name) + 1))
        } }
        FakeMedia.rows = files.mapIndexed { i, file -> arrayOf(i + 1L, file.path, file.name, "application/pdf", 327680L + 25000 * i, 1_798_500_000L - (if (i == 1) 20 else i)) }
        fun uri(index: Int) = Paths.get(files[index].path).toUri().toString()
        Settings.PDF_REMEMBER.putValue(true)
        shelf.leave(uri(0), 0, 3)
        shelf.leave(uri(1), 16, 92)
        shelf.pin(listOf(uri(2)), true)
        FilePlaceStore.drain()
        defaultSharedPreferences.edit().putBoolean("key_pdf_previews", true).remove("offered_icon_PDF").commit()
        defaultSharedPreferences.edit().remove("key_pdf_view").commit()
        val sheets = docs.mapIndexed { i, path -> samplePage(i, path.substringAfterLast('/').removeSuffix(".pdf")) }
        var index = -1
        val fake = FakePdf().apply {
            selectDocument = { input -> index = files.indexOfFirst { it.length() == input.statSize }.coerceAtLeast(0) }
        }
        useFakePdfService(picture = { sheets[index] }, more = fake) {
            listOf(3, 92, 1, 2, 48, 16, 2, 4, 9, 8)[index]
        }
    }

    @After fun reset() {
        closeAll()
        PdfPreviews.clear()
        resetFakePdfService()
    }

    private fun open(): PdfLauncherActivity = launch<PdfLauncherActivity>().also { activity ->
        idleMainUntil {
            settleLayout(activity)
            "Handbuch.pdf" in activity.names
        }
        settle(activity)
    }

    @Test fun homeInBothDesignsAndColours() {
        for (design in listOf("golden", "classic")) {
            Settings.DESIGN.putValue(design)
            for ((size, look) in listOf("handy" to Look.PHONE_360, "quer" to Look.LANDSCAPE, "tablet" to Look.TABLET, "tablet-hoch" to Look.TABLET_UP)) {
                for (mode in listOf("hell", "dunkel")) {
                    RuntimeEnvironment.setQualifiers(look.qualifiers.replace("-notnight-", "-night-")
                        .let { if (mode == "hell") it.replace("-night-", "-notnight-") else it })
                    val activity = open()
                    if (activity.findViewById<View>(R.id.iconOffer).isShown) {
                        saveScreenshot(activity, "pdf-erststart")
                        activity.findViewById<View>(R.id.dismissOffer).performClick()
                    }
                    settle(activity)
                    idleMainUntil {
                        val covers = activity.list.children.mapNotNull { it.findViewById<android.widget.ImageView>(R.id.iconImage) }
                        covers.any() && covers.all { it.drawable is android.graphics.drawable.BitmapDrawable }
                    }
                    settle(activity)
                    saveScreenshot(activity, "pdf-$design-$size-$mode")
                    assertEquals(4, activity.chips.size)
                    assertEquals(1, activity.chips.map { it.top }.distinct().size)
                    for (chip in activity.chips) {
                        val fill = chip.chipBackgroundColor!!.getColorForState(chip.drawableState, 0)
                        assertTrue("$design $mode ${chip.text}", androidx.core.graphics.ColorUtils.calculateContrast(chip.currentTextColor, fill) >= 4.5)
                        assertEquals(chip.text.toString(), 0, chip.layout.getEllipsisCount(0))
                        assertTrue(chip.right <= (chip.parent as View).width)
                    }
                    val info = activity.list.children.first { it.findViewById<TextView>(R.id.nameText) != null }
                        .findViewById<TextView>(R.id.descriptionText)
                    assertTrue(info.text.toString(), info.text.startsWith("Seite 17 von 92"))
                    assertEquals(1, activity.list.children.count { it.findViewById<View>(R.id.readProgress)?.isShown == true })
                    closeAll()
                }
            }
        }
    }

    @Test fun libraryMenuAndAppearance() {
        for (mode in listOf("night", "notnight")) {
            RuntimeEnvironment.setQualifiers("de-w360dp-h780dp-port-$mode-xhdpi")
            val activity = open()
            activity.findViewById<View>(R.id.dismissOffer).performClick()
            settle(activity)
            saveScreenshot(activity, "pdf-home-$mode")
            assertTrue(activity.toolbar.menu.performIdentifierAction(R.id.pdf_more, 0))
            settle(activity)
            val dialog = ShadowDialog.getLatestDialog()
            saveScreenshot(activity, "bibliothek-$mode", dialog.window)
            dialog.assertLibrary(R.string.launcher_pdf_label)
            val labels = (dialog.window!!.decorView as ViewGroup).descendants.filterIsInstance<TextView>().toList()
            for (text in labels.filter { it.isShown && it.text.isNotEmpty() }) {
                val rect = android.graphics.Rect()
                assertTrue("${text.text} outside the sheet", text.getLocalVisibleRect(rect) && rect.height() == text.height)
            }
            val color = labels.first { it.text == activity.getString(R.string.pdf_tool_colour) }
            generateSequence<View>(color) { it.parent as? View }.first { it.isClickable }.performClick()
            val settings = launch<me.zhanghai.android.files.settings.SettingsActivity>(shadowOf(activity).nextStartedActivity)
            settle(settings)
            saveScreenshot(settings, "aussehen-$mode")
            val grid = settings.findViewById<ViewGroup>(R.id.swatches)
            val rows = grid.children.groupBy { it.top }.values
            assertEquals(13, grid.childCount)
            val columns = rows.first().map { it.left }
            for (row in rows) assertEquals(columns.take(row.size), row.map { it.left })
            assertTrue(settings.findViewById<Toolbar>(R.id.toolbar).menu.findItem(R.id.action_home)?.isVisible != true)
            closeAll()
        }
    }

    @Test fun selectingFromMoreKeepsTheNextTapInTheLibrary() {
        RuntimeEnvironment.setQualifiers(Look.PHONE_360.qualifiers)
        val activity = open()
        activity.findViewById<View>(R.id.dismissOffer).performClick()
        fun choose(name: Int) {
            assertTrue(activity.toolbar.menu.performIdentifierAction(R.id.pdf_more, 0))
            settle(activity)
            val root = ShadowDialog.getLatestDialog().window!!.decorView as ViewGroup
            val label = root.descendants.filterIsInstance<TextView>().first { it.text == activity.getString(name) }
            generateSequence<View>(label) { it.parent as? View }.first { it.isClickable }.performClick()
            settle(activity)
        }
        choose(R.string.select)
        val book = activity.list.children.first { it.findViewById<TextView>(R.id.nameText) != null }
        book.performClick()
        settle(activity)
        assertTrue(activity.findViewById<View>(R.id.selectionBar).isShown)
        assertNull(shadowOf(activity).nextStartedActivity)
        choose(R.string.select_all)
        assertTrue(activity.title != activity.getString(R.string.trash_selected_format, 1))
        activity.onBackPressedDispatcher.onBackPressed()
        assertFalse(activity.findViewById<View>(R.id.selectionBar).isShown)
    }

    @Test fun listAndGridHaveAChoiceOfTheirOwnAndNoPreviewDefaultsToList() {
        RuntimeEnvironment.setQualifiers(Look.PHONE_360.qualifiers)
        val activity = open()
        val manager = activity.list.layoutManager as androidx.recyclerview.widget.GridLayoutManager
        assertEquals(2, manager.spanCount)
        activity.findViewById<View>(R.id.dismissOffer).performClick()
        assertTrue(activity.toolbar.menu.performIdentifierAction(R.id.pdf_more, 0))
        settle(activity)
        val dialog = ShadowDialog.getLatestDialog()
        saveScreenshot(activity, "start-mehr", dialog.window)
        val label = (dialog.window!!.decorView as ViewGroup).descendants.filterIsInstance<TextView>()
            .first { it.text == activity.getString(R.string.file_list_action_view_list) }
        generateSequence<View>(label) { it.parent as? View }.first { it.isClickable }.performClick()
        idleMainUntil {
            settleLayout(activity)
            manager.spanCount == 1 && activity.list.children.count { it.findViewById<View>(R.id.cover) != null } > 1
        }
        settle(activity)
        saveScreenshot(activity, "pdf-liste")
        closeAll()
        assertEquals(1, (open().list.layoutManager as androidx.recyclerview.widget.GridLayoutManager).spanCount)
        closeAll()
        defaultSharedPreferences.edit().remove("key_pdf_view").putBoolean("key_pdf_previews", false).commit()
        val plain = open()
        assertEquals(1, (plain.list.layoutManager as androidx.recyclerview.widget.GridLayoutManager).spanCount)
        saveScreenshot(plain, "pdf-ohne-vorschau")
    }

    @Test fun narrowPhonesKeepFourCompleteFiltersAndLabelledActions() {
        for (locale in listOf("de", "en", "zh-rCN", "zh-rTW", "bn", "es", "fr", "hi", "in", "ja", "pt", "ru")) {
            RuntimeEnvironment.setQualifiers(Look.PHONE_320.qualifiers.replaceFirst("de-", "$locale-"))
            val activity = open()
            val chips = activity.chips
            assertEquals(4, chips.size)
            assertEquals(1, chips.map { it.top }.distinct().size)
            for (chip in chips) {
                assertTrue("$locale ${chip.text}", chip.right <= (chip.parent as View).width)
                assertEquals("$locale ${chip.text}", 0, chip.layout.getEllipsisCount(0))
            }
            activity.list.children.first { it.findViewById<TextView>(R.id.nameText) != null }.performLongClick()
            settle(activity)
            for (id in listOf(R.id.selectionCopyButton, R.id.selectionMoveButton, R.id.selectionShareButton,
                R.id.selectionDeleteButton, R.id.selectionMoreButton)) {
                val button = activity.findViewById<TextView>(id)
                assertTrue(button.isShown && button.text.isNotBlank())
                assertEquals("$locale ${button.text}", 0, button.layout.getEllipsisCount(0))
            }
            closeAll()
        }
    }

    @Test fun pinRecentFolderSearchSelectionAndReader() {
        RuntimeEnvironment.setQualifiers(Look.DARK.qualifiers)
        val activity = open()
        val menu = activity.toolbar.menu
        assertTrue(menu.performIdentifierAction(R.id.pdf_more, 0))
        val sheet = ShadowDialog.getLatestDialog()
        assertTrue((sheet.window!!.decorView as ViewGroup).descendants.filterIsInstance<TextView>()
            .any { it.text == activity.getString(R.string.text_open_ordo) })
        sheet.dismiss()
        val offer = activity.findViewById<View>(R.id.iconOffer)
        assertTrue(offer.isShown)
        activity.findViewById<View>(R.id.dismissOffer).performClick()
        assertFalse(offer.isShown)
        fun waitFor(vararg names: String) = idleMainUntil {
            settleLayout(activity)
            activity.names == names.toList()
        }
        activity.chips[1].performClick()
        waitFor("Stadtplan.pdf")
        activity.chips[2].performClick()
        waitFor("Handbuch.pdf", "Fahrplan.pdf")
        fun row(name: String) = activity.list.children.first { it.findViewById<TextView>(R.id.nameText)?.text == name }
        row("Handbuch.pdf").performLongClick()
        row("Fahrplan.pdf").performClick()
        settle(activity)
        assertTrue(activity.findViewById<View>(R.id.selectionBar).isShown)
        assertEquals(activity.getString(R.string.trash_selected_format, 2), activity.title)
        saveScreenshot(activity, "pdf-auswahl")
        activity.onBackPressedDispatcher.onBackPressed()
        activity.chips[3].performClick()
        waitFor("Documents", "Download", "Projekt", "Reisen")
        row("Reisen").performClick()
        waitFor("Fahrplan.pdf", "Stadtplan.pdf", "Reservierung.pdf")
        val search = activity.toolbar.menu.findItem(R.id.action_search)
        search.expandActionView()
        (search.actionView as SearchView).setQuery("handbuch", false)
        waitFor("Handbuch.pdf")
        row("Handbuch.pdf").performClick()
        idleMainUntil { shadowOf(activity).peekNextStartedActivity() != null }
        assertEquals(PdfViewerActivity::class.java.name, shadowOf(activity).nextStartedActivity.component!!.className)
        closeAll()
        assertFalse(open().findViewById<View>(R.id.iconOffer).isShown)
    }

    /** Nothing happened: the page never listened for the prepared files (01.01.2027). */
    @Test fun shareOpensTheChooserWithEveryChosenPdf() {
        RuntimeEnvironment.setQualifiers(Look.DARK.qualifiers)
        val activity = open()
        fun row(name: String) = activity.list.children.first { it.findViewById<TextView>(R.id.nameText)?.text == name }
        row("Handbuch.pdf").performLongClick()
        row("Fahrplan.pdf").performClick()
        settle(activity)
        activity.findViewById<View>(R.id.selectionShareButton).performClick()
        idleMainUntil { shadowOf(activity).peekNextStartedActivity() != null }
        val chooser = shadowOf(activity).nextStartedActivity
        assertEquals(android.content.Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val send = chooser.getParcelableExtra<android.content.Intent>(android.content.Intent.EXTRA_INTENT)!!
        assertEquals("application/pdf", send.type)
        assertEquals(2, send.clipData!!.itemCount)
    }

    @Test fun theOfferTurnsOnTheRealAliasAndDoesNotReturn() {
        RuntimeEnvironment.setQualifiers(Look.PHONE_360.qualifiers)
        val activity = open()
        val app = me.zhanghai.android.files.launcher.BuiltInApp.PDF
        assertFalse(me.zhanghai.android.files.launcher.LauncherIcons.isEnabled(context, app))
        activity.findViewById<View>(R.id.offerButton).performClick()
        assertTrue(me.zhanghai.android.files.launcher.LauncherIcons.isEnabled(context, app))
        assertFalse(activity.findViewById<View>(R.id.iconOffer).isShown)
        closeAll()
        me.zhanghai.android.files.launcher.LauncherIcons.setEnabled(context, app, false)
        assertFalse(open().findViewById<View>(R.id.iconOffer).isShown)
    }

    @Test fun quietEmptyState() {
        FakeMedia.rows = emptyList()
        RuntimeEnvironment.setQualifiers(Look.PHONE_360.qualifiers)
        val activity = launch<PdfLauncherActivity>()
        idleMainUntil { activity.findViewById<View>(R.id.emptyText).isShown }
        settle(activity)
        assertEquals(activity.getString(R.string.pdf_empty), activity.findViewById<TextView>(R.id.emptyText).text)
        assertTrue(activity.findViewById<View>(R.id.emptyIcon).isShown)
        assertEquals(activity.getString(R.string.text_open_ordo), activity.findViewById<TextView>(R.id.accessButton).text)
        saveScreenshot(activity, "pdf-leer")
    }
}

internal fun samplePage(i: Int, title: String): Bitmap {
    val sheet = Bitmap.createBitmap(320, 448, Bitmap.Config.ARGB_8888)
    Canvas(sheet).apply {
        drawColor(Color.WHITE)
        val accent = Color.parseColor(listOf("#186656", "#15366C", "#BC4D28", "#62449B", "#205979", "#B04065")[i % 6])
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        if (i == 1) {
            drawColor(accent)
            paint.color = Color.rgb(52, 94, 182)
            drawCircle(210f, 354f, 179f, paint)
            paint.color = Color.rgb(132, 205, 241)
            drawCircle(312f, 272f, 94f, paint)
            paint.color = Color.WHITE
        } else {
            drawRect(0f, 0f, 320f, 12f, paint)
            drawRect(20f, 99f, 300f, 102f, paint)
        }
        paint.textSize = 14f
        drawText("ORDO   /   2026", 20f, 42f, paint)
        paint.textSize = 28f
        paint.isFakeBoldText = true
        drawText(title.substringBefore(" mit"), 20f, 81f, paint)
        if (i == 1) return sheet
        if (i % 3 == 2) {
            paint.color = 0xffe6f4ea.toInt()
            drawRect(20f, 128f, 300f, 400f, paint)
            paint.color = accent
            paint.strokeWidth = 6f
            repeat(6) { drawLine(20f + it * 48, 128f, 44f + it * 48, 400f, paint) }
            paint.color = 0xff70baea.toInt()
            paint.strokeWidth = 24f
            drawLine(20f, 340f, 300f, 190f, paint)
        } else {
            repeat(8) { line ->
                paint.color = if (line % 2 == 0) 0xffe6eaf0.toInt() else Color.WHITE
                drawRect(20f, 120f + line * 31, 300f, 151f + line * 31, paint)
                paint.color = accent
                drawRect(26f, 132f + line * 31, 64f, 139f + line * 31, paint)
                paint.color = 0xff778597.toInt()
                drawRect(82f, 132f + line * 31, 272f - (line * 17 % 88), 139f + line * 31, paint)
            }
            paint.color = accent
            drawRect(181f, 388f, 300f, 401f, paint)
        }
    }
    return sheet
}

/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.text.home

import android.app.AppOpsManager
import android.content.Intent
import android.graphics.Rect
import android.os.Environment
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.descendants
import androidx.core.view.isVisible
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
import me.zhanghai.android.files.testing.assertLibrary
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.saveScreenshot
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.testing.showSystemBars
import me.zhanghai.android.files.viewer.FilePlaceStore
import me.zhanghai.android.files.viewer.text.TextDraft
import me.zhanghai.android.files.viewer.text.TextDrafts
import me.zhanghai.android.files.viewer.text.TextEditorActivity
import me.zhanghai.android.files.viewer.text.TextOrigin
import me.zhanghai.android.files.viewer.text.TextPlaceStore
import me.zhanghai.android.files.viewer.text.nameOf
import me.zhanghai.android.files.viewer.text.textGrid
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowEnvironment

/** The first page of Ordo Text on every device, with a draft, a text written on, and texts of every kind. */
class TextHomeLookTest : NewDesignScreens() {
    @Suppress("DEPRECATION")
    private val storage get() = Environment.getExternalStorageDirectory()
    private lateinit var draft: File
    private lateinit var edited: File

    @Before
    fun setUp() {
        Robolectric.buildContentProvider(FakeMedia::class.java).create("media")
        val texts = listOf(
            "Documents/Einkaufszettel.md" to "Milch\nMehl", "Download/Bericht Quartal vier.txt" to "Text", "Documents/Projekt/build.gradle" to "a = 1",
            "Documents/Projekt/main.kt" to "fun main() = println()", "Download/geraet.log" to "ok\n".repeat(4000), "notiz.txt" to "kurz",
            "Documents/Urlaub/Ordo-Funktionen-und-Einstellungen-Uebersicht-2026-12-30-endgueltige-Fassung.md" to "# Ordo"
        ).map { (name, text) -> File(storage, name).apply { parentFile!!.mkdirs(); writeText(text) } }
        FakeMedia.rows = texts.mapIndexed { i, file -> arrayOf(i + 1L, file.path, file.name, null, file.length(), 1_700_000_000L - i) }
        draft = texts[0]
        edited = texts[1]
        TextPlaceStore(RuntimeEnvironment.getApplication()).clear()
        TextPlaceStore.leave(Paths.get(edited.path), edited = true) { 41 }
        TextPlaceStore.leave(Paths.get(draft.path), edited = true) { 1 }
        TextDrafts.keep("d", askedAtMs = System.currentTimeMillis() + 60_000) { TextDraft(TextOrigin(nameOf(Paths.get(draft.path)), null, null, 0, null), "UTF-8", 2, "Milch\nMehl\nEier") }
        FilePlaceStore.drain()
    }

    @After
    fun tearDown() { TextDrafts.forget("d"); textGrid = true }

    private fun open(): TextLauncherActivity = launch<TextLauncherActivity>().also { await(it) { texts(it).any { "geraet.log" in it } } }

    private fun await(activity: TextLauncherActivity, done: () -> Boolean) = idleMainUntil {
        settleLayout(activity)
        done()
    }

    private fun list(activity: TextLauncherActivity) = activity.findViewById<RecyclerView>(R.id.recyclerView)

    /** Each row as one text. */
    private fun texts(activity: TextLauncherActivity): List<String> = list(activity).run {
        val adapter = adapter ?: return emptyList()
        (0 until adapter.itemCount).map { i ->
            val holder = adapter.createViewHolder(this, adapter.getItemViewType(i))
            adapter.bindViewHolder(holder, i)
            val view = holder.itemView
            view.findViewById<TextView>(R.id.headerTitle)?.let { "# ${it.text}" }
                ?: listOf(R.id.nameText, R.id.descriptionText).joinToString(" | ") { view.findViewById<TextView>(it).text }
        }
    }

    private fun row(activity: TextLauncherActivity, name: String): View = list(activity).children.first {
        it.findViewById<TextView>(R.id.nameText)?.text?.toString() == name
    }

    private fun choose(activity: TextLauncherActivity, label: Int) {
        activity.findViewById<ViewGroup>(R.id.kinds).children
            .first { (it as Chip).text == activity.getString(label) }.performClick()
        settleLayout(activity)
    }

    @Test
    fun pinningAndUnpinningReturnToTheLibrary() {
        Settings.DESIGN.putValue("golden")
        RuntimeEnvironment.setQualifiers("de-w360dp-h780dp-port-notnight-xxhdpi")
        val activity = open()
        val pins = TextPins()
        try {
            for (pinned in listOf(true, false)) {
                assertTrue(row(activity, edited.name).performLongClick())
                settleLayout(activity)
                val pin = activity.findViewById<TextView>(R.id.selectionMoveButton)
                assertEquals(activity.getString(if (pinned) R.string.pdf_pin else R.string.pdf_unpin), pin.text)
                assertTrue(pin.isShown && pin.performClick())
                await(activity) {
                    !activity.findViewById<View>(R.id.selectionBar).isVisible &&
                        row(activity, edited.name).findViewById<View>(R.id.pinned).isVisible == pinned
                }
                assertEquals(pinned, pins.read(nameOf(Paths.get(edited.path))) != null)
            }
        } finally {
            pins.clear()
        }
    }

    @Test
    fun textLibrarySheets() {
        Settings.DESIGN.putValue("golden")
        defaultSharedPreferences.edit().putBoolean("offered_icon_TEXT", true).apply()
        val files = listOf(
            "Hamburg.md" to "# Wochenende\n\nFreitag um **16 Uhr**\nzum Bahnhof.\n\n- [x] Fahrkarten\n- [ ] Hotel buchen",
            "Route.kt" to "fun route() {\n  val city = \"Hamburg\"\n  val day = 12\n  // Elbbrücken\n  stop(city, day)\n}",
            "Markt.md" to "# Einkauf\n- [x] Tomaten\n- [ ] Basilikum\n- [ ] Zitrone\n- [ ] Olivenöl",
            "Atelier.md" to "# Ideen\nEin Plakat mit zwei Farben.\n\n**Blau und Ocker**"
        ).map { (name, body) -> File(storage, "Documents/$name").apply { writeText(body) } }
        FakeMedia.rows = files.mapIndexed { i, file -> arrayOf(i + 1L, file.path, file.name, null, file.length(), System.currentTimeMillis() / 1000 - i) }
        TextPlaceStore(RuntimeEnvironment.getApplication()).clear()
        TextDrafts.keep("d") {
            TextDraft(TextOrigin(nameOf(Paths.get(draft.path)), null, null, 0, null), "UTF-8", 3,
                "# Abendessen\n- [x] Kartoffeln\n- [x] Rosmarin\n- [ ] Feta\n- [ ] Trauben\n\n**Für vier**")
        }
        TextDrafts.drain()
        // The S21 showed just the generic file icon on returning with a missing original.
        assertTrue(draft.delete())
        for (mode in listOf("notnight", "night")) {
            RuntimeEnvironment.setQualifiers("de-w360dp-h780dp-port-$mode-xxhdpi")
            textGrid = true
            val activity = launch<TextLauncherActivity>()
            fun loaded() = list(activity).children.flatMap { (it as ViewGroup).descendants }
                .filterIsInstance<TextView>().count { it.text.contains("Kartoffeln") || it.text.contains("route()") } == 2
            showSystemBars(activity)
            await(activity) { loaded() }
            saveScreenshot(activity, "raster-$mode")
            assertTrue(activity.findViewById<Toolbar>(R.id.toolbar).menu.performIdentifierAction(R.id.pdf_more, 0))
            settleLayout(activity)
            val dialog = ShadowDialog.getLatestDialog()
            saveScreenshot(activity, "mehr-$mode", dialog.window)
            dialog.assertLibrary(R.string.ordo_text_title)
            val views = (dialog.window!!.decorView as ViewGroup).descendants
            val paper = me.zhanghai.android.files.viewer.text.TextPaper.current(activity)
            assertTrue(views.filterIsInstance<TextView>().any { it.text == activity.getString(paper.label) })
            val scroll = views.filterIsInstance<androidx.core.widget.NestedScrollView>().first()
            assertTrue(scroll.paddingBottom >= 21 * activity.resources.displayMetrics.density - 1)
            views.first {
                it.contentDescription == activity.getString(R.string.file_list_action_view_list)
            }.performClick()
            await(activity) { !textGrid && (list(activity).layoutManager as androidx.recyclerview.widget.GridLayoutManager).spanCount == 1 && loaded() }
            saveScreenshot(activity, "liste-$mode")
            activity.findViewById<View>(R.id.newButton).performClick()
            settleLayout(activity)
            val create = ShadowDialog.getLatestDialog()
            saveScreenshot(activity, "neu-$mode", create.window)
            create.dismiss()
            closeAll()
        }
        textGrid = true
    }

    @Test
    fun thePageFitsEveryDevice() {
        for (design in listOf("golden", "classic")) {
            Settings.DESIGN.putValue(design)
            onEach { look ->
                val activity = open()
                shoot(activity, "text-home-$design", look, floating = "newButton")
                val dp = activity.resources.displayMetrics.density
                val kinds = activity.findViewById<ViewGroup>(R.id.kinds)
                assertEquals(4, kinds.childCount)
                fun bounds(view: View) = Rect().also { view.getGlobalVisibleRect(it) }
                val before = kinds.children.map { bounds(it) }.toList()
                assertEquals(1, before.map { it.centerY() }.distinct().size)
                for (chip in kinds.children.filterIsInstance<Chip>()) {
                    val visible = bounds(chip)
                    assertEquals("$look: ${chip.text}", chip.width to chip.height, visible.width() to visible.height())
                    assertTrue("$look: ${chip.text}", chip.width >= 48 * dp - 1 && chip.height >= 48 * dp - 1)
                    assertEquals(0, chip.layout.getEllipsisCount(0))
                    val fill = chip.chipBackgroundColor!!.getColorForState(chip.drawableState, 0)
                    assertTrue(ColorUtils.calculateContrast(chip.currentTextColor, fill) >= 4.5)
                }
                list(activity).scrollBy(0, (200 * dp).toInt())
                settleLayout(activity)
                assertEquals(before, kinds.children.map { bounds(it) }.toList())
                assertTrue(bounds(kinds).bottom <= bounds(list(activity)).top)
                if (look == Look.PHONE_360) {
                    assertTrue(list(activity).canScrollVertically(-1))
                    val create = activity.findViewById<TextView>(R.id.newButton)
                    assertFalse(create.isShown)
                    shoot(activity, "text-home-scrolled-$design", look, sound = false)
                    list(activity).scrollBy(0, -50)
                    settleLayout(activity)
                    assertTrue(create.isShown)
                    val accessibility = shadowOf(activity.getSystemService(AccessibilityManager::class.java))
                    accessibility.setTouchExplorationEnabled(true)
                    try {
                        list(activity).scrollBy(0, 10000)
                        settleLayout(activity)
                        assertTrue(create.isShown)
                        val last = list(activity).findViewHolderForAdapterPosition(list(activity).adapter!!.itemCount - 1)!!.itemView
                        assertTrue(bounds(last).bottom <= bounds(create).top)
                    } finally {
                        accessibility.setTouchExplorationEnabled(false)
                    }
                    list(activity).scrollBy(0, -10000)
                    settleLayout(activity)
                    assertTrue(create.isShown)
                    assertTrue(create.text.isNotEmpty())
                }
            }
        }
    }

    @Test
    fun homeInBothDesignsAndColours() {
        ShadowEnvironment.setExternalStoragePublicDirectory(storage.toPath())
        val folder = File(RuntimeEnvironment.getApplication().noBackupFilesDir, "text-drafts").apply { mkdirs() }
        TextDrafts.drain()
        File(folder, "trip.draft").writeText("Am Freitag nach Hamburg")
        File(folder, "list.draft").writeText("Brot und Milch besorgen")
        TextDrafts.startAgain()
        try {
            for (design in listOf("classic", "golden")) {
                Settings.DESIGN.putValue(design)
                for ((size, look) in listOf("360" to Look.PHONE_360, "412" to Look.DARK, "tablet" to Look.TABLET)) {
                    for (mode in listOf("light", "dark")) {
                        RuntimeEnvironment.setQualifiers(if (mode == "dark") look.qualifiers else look.qualifiers.replace("-night-", "-notnight-"))
                        val activity = open()
                        settle(activity)
                        assertTrue(texts(activity).any { it.startsWith("Am Freitag") })
                        saveScreenshot(activity, "text-home-$design-$size-$mode")
                        closeAll()
                    }
                }
            }
        } finally {
            TextDrafts.forget("trip")
            TextDrafts.forget("list")
        }
    }

    @Test
    fun allLanguagesFitAtLargerType() {
        textGrid = false
        val path = "Documents/Ordo/Projekte/Unterlagen/Dateien/Berichte/Archiv"
        val file = File(storage, "$path/test.txt").apply { parentFile!!.mkdirs(); writeText("x".repeat(123456)) }
        FakeMedia.rows.first().apply { this[1] = file.path; this[2] = file.name; this[4] = file.length() }
        for (locale in listOf("de", "en", "fr", "es", "pt", "ru", "in", "ja", "bn", "hi", "zh-rCN", "zh-rTW")) {
            RuntimeEnvironment.setQualifiers(Look.PHONE_360.qualifiers.replaceFirst("de-", "$locale-"))
            RuntimeEnvironment.setFontScale(1.3f)
            val activity = open()
            settle(activity)
            val kinds = activity.findViewById<ViewGroup>(R.id.kinds)
            val chips = kinds.children.filterIsInstance<Chip>().toList()
            val first = list(activity).findViewHolderForAdapterPosition(1)!!.itemView
            assertEquals(locale, activity.getString(R.string.text_editor_unsaved),
                (first as ViewGroup).descendants.filterIsInstance<TextView>().first { it.text == activity.getString(R.string.text_editor_unsaved) }.text)
            list(activity).scrollToPosition(5)
            settleLayout(activity)
            val info = list(activity).findViewHolderForAdapterPosition(5)!!.itemView.findViewById<TextView>(R.id.descriptionText)
            assertTrue(info.text.toString(), info.text.endsWith(path))
            assertTrue(locale, info.lineCount <= 2)
            if (locale == "de") {
                saveScreenshot(activity, "text-home-360-130")

            }
            assertEquals(locale, 4, chips.size)
            assertEquals(locale, 1, chips.map { it.textSize }.distinct().size)
            for (chip in chips) {
                assertTrue("$locale ${chip.text}: ${chip.right} / ${kinds.width}", chip.right <= kinds.width && chip.left >= 0)
                assertEquals(locale, 1, chip.lineCount)
                assertEquals("$locale ${chip.text}", 0, chip.layout.getEllipsisCount(0))
            }
            closeAll()
        }
    }

    @Test
    fun emptyCategoriesKeepTheirFilters() {
        RuntimeEnvironment.setQualifiers(Look.PHONE_360.qualifiers)
        FakeMedia.rows = emptyList()
        TextDrafts.forget("d")
        TextPlaceStore(RuntimeEnvironment.getApplication()).clear()
        val activity = launch<TextLauncherActivity>()
        val empty = activity.findViewById<TextView>(R.id.emptyText)
        await(activity) { empty.isShown && empty.text == activity.getString(R.string.text_home_empty) }
        for ((key, message) in listOf(R.string.text_home_notes to R.string.text_home_no_notes,
            R.string.text_home_code to R.string.text_home_no_code, R.string.text_home_folders to R.string.text_home_no_folders,
            R.string.text_home_all to R.string.text_home_empty)) {
            choose(activity, key)
            await(activity) { empty.isShown && empty.text == activity.getString(message) }
            assertTrue(activity.findViewById<View>(R.id.kinds).isShown)
            assertTrue(texts(activity).isEmpty())
        }
    }

    @Test
    fun whatIsNotSavedComesFirstThenTheLastEditedThenAll() {
        RuntimeEnvironment.setQualifiers(Look.DARK.qualifiers)
        val activity = open()
        val rows = texts(activity)
        assertEquals("# " + activity.getString(R.string.text_tool_continue), rows[0])
        assertTrue(rows[1], rows[1].startsWith("Einkaufszettel.md | Zeile 3 · "))
        assertEquals("# " + activity.getString(R.string.text_home_edited), rows[2])
        assertTrue(rows[3], rows[3].startsWith("Bericht Quartal vier.txt | Zeile 42 · ") && rows[3].endsWith(" · Download"))
        assertEquals("# Alle Texte · 7", rows[4])
        assertEquals("two shortcuts, three headings and all seven files", 5 + 7, rows.size)

        // The rows are put together in the background.
        fun shows(expected: List<String>, headings: Int = 1) {
            await(activity) { texts(activity).drop(headings).map { it.substringBefore(" | ") }.sorted() == expected }
        }
        choose(activity, R.string.text_home_code)
        shows(listOf("build.gradle", "geraet.log", "main.kt"))
        choose(activity, R.string.text_home_folders)
        shows(listOf("Documents", "Download", "Interner Speicher", "Projekt", "Urlaub"))
        row(activity, "Projekt").performClick()
        shows(listOf("build.gradle", "main.kt"), headings = 0)
        assertEquals("Projekt", activity.title.toString())
        activity.onBackPressedDispatcher.onBackPressed()
        shows(listOf("Documents", "Download", "Interner Speicher", "Projekt", "Urlaub"))
        assertEquals("Ordo Text", activity.title.toString())
        assertFalse(activity.isFinishing)
        activity.onBackPressedDispatcher.onBackPressed()
        assertTrue(activity.isFinishing)
    }

    @Test
    fun showAllAndSortOnlyChangeTheirOwnSection() {
        RuntimeEnvironment.setQualifiers(Look.PHONE_360.qualifiers)
        for (i in 1..4) {
            val file = File(storage, "new$i.txt").apply { writeText("x") }
            TextPlaceStore.leave(Paths.get(file.path), edited = true) { i }
        }
        FilePlaceStore.drain()
        val activity = open()
        fun button(title: Int) = list(activity).children.first {
            it.findViewById<TextView>(R.id.headerTitle)?.text?.startsWith(activity.getString(title)) == true
        }.findViewById<TextView>(R.id.headerButton)
        fun allAt() = texts(activity).indexOf("# Alle Texte · 7")
        assertEquals(6, allAt())
        button(R.string.text_home_edited).performClick()
        await(activity) { allAt() == 8 }
        button(R.string.text_home_edited).performClick()
        await(activity) { allAt() == 6 }
        val shortcuts = texts(activity).take(6)
        button(R.string.text_home_all_texts).performClick()
        val dialog = ShadowDialog.getLatestDialog()
        assertTrue(dialog.isShowing)
        assertFalse(dialog.findViewById<View>(R.id.sheetViewTitle).isShown)
        dialog.findViewById<View>(R.id.action_sort_by_size).performClick()
        await(activity) { texts(activity)[7].startsWith("geraet.log |") }
        dialog.findViewById<View>(R.id.action_sort_order_ascending).performClick()
        await(activity) { texts(activity).last().startsWith("geraet.log |") }
        assertEquals(shortcuts, texts(activity).take(6))
        dialog.dismiss()
    }

    @Test
    fun aSearchLooksIntoTheTexts() {
        RuntimeEnvironment.setQualifiers(Look.DARK.qualifiers)
        val activity = open()
        val item = activity.findViewById<Toolbar>(R.id.toolbar).menu.findItem(R.id.action_search)
        item.expandActionView()
        (item.actionView as androidx.appcompat.widget.SearchView).setQuery("mehl", false)
        await(activity) { texts(activity).map { it.substringBefore(" | ") } == listOf("Einkaufszettel.md") }
        (item.actionView as androidx.appcompat.widget.SearchView).setQuery("gibt es nicht", false)
        await(activity) { activity.findViewById<View>(R.id.emptyText).isVisible }
        assertEquals(activity.getString(R.string.text_editor_no_match), activity.findViewById<TextView>(R.id.emptyText).text)
        activity.onBackPressedDispatcher.onBackPressed()
        await(activity) { texts(activity).size == 12 }
    }

    /** Each text has a card of its own; the same one again comes back to its card. */
    @Test
    fun aTextOpensAsADocumentOfItsOwn() {
        RuntimeEnvironment.setQualifiers(Look.DARK.qualifiers)
        val activity = open()
        row(activity, edited.name).performClick()
        shadowOf(activity).nextStartedActivity.run {
            assertEquals(TextEditorActivity::class.java.name, component!!.className)
            assertTrue(flags and Intent.FLAG_ACTIVITY_NEW_DOCUMENT != 0)
            assertEquals(0, flags and Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            assertTrue("$data tells the documents apart", data != null)
        }
    }

    /** Nothing happened: the page never listened for the prepared files (01.01.2027). */
    @Test
    fun shareOpensTheChooser() {
        RuntimeEnvironment.setQualifiers(Look.DARK.qualifiers)
        val activity = open()
        assertTrue(row(activity, edited.name).performLongClick())
        await(activity) { activity.findViewById<View>(R.id.selectionShareButton).isShown }
        activity.findViewById<View>(R.id.selectionShareButton).performClick()
        await(activity) { shadowOf(activity).peekNextStartedActivity() != null }
        assertEquals(Intent.ACTION_CHOOSER, shadowOf(activity).nextStartedActivity.action)
    }

    @Test
    fun aWebPageInOrdoTextOpensInTheEditor() {
        RuntimeEnvironment.setQualifiers(Look.DARK.qualifiers)
        val page = File(storage, "Download/page.html").apply { writeText("<h1>Ordo</h1>") }
        FakeMedia.rows = listOf(arrayOf(1L, page.path, page.name, "text/html", page.length(), 1_700_000_000L))
        val activity = launch<TextLauncherActivity>()
        await(activity) { texts(activity).any { page.name in it } }
        row(activity, page.name).performClick()
        assertEquals(TextEditorActivity::class.java.name, shadowOf(activity).nextStartedActivity.component?.className)
    }

    @Test
    fun withoutAccessThePageAsksForIt() {
        RuntimeEnvironment.setQualifiers(Look.DARK.qualifiers)
        val application = RuntimeEnvironment.getApplication()
        shadowOf(application.getSystemService(AppOpsManager::class.java)).setMode(
            "android:manage_external_storage", application.applicationInfo.uid, application.packageName, AppOpsManager.MODE_ERRORED
        )
        TextDrafts.forget("d")
        TextPlaceStore(application).clear()
        FakeMedia.rows = emptyList()
        val activity = launch<TextLauncherActivity>()
        await(activity) { activity.findViewById<View>(R.id.accessButton).isShown }
        assertEquals(activity.getString(R.string.text_home_access), activity.findViewById<TextView>(R.id.emptyText).text)
        assertFalse(activity.findViewById<View>(R.id.newButton).isShown)
    }

    /** From edge to edge, whatever the phone keeps for its back gesture, and all of it on the one line that the title begins on. */
    @Test
    fun theListIsFlushWithTheTitle() {
        for (design in listOf("golden", "classic")) for (qualifiers in listOf("de-w360dp-h740dp-port-xxhdpi", "de-w412dp-h915dp-port-xxhdpi")) {
            Settings.DESIGN.putValue(design)
            RuntimeEnvironment.setQualifiers(qualifiers)
            val activity = open()
            val dp = activity.resources.displayMetrics.density
            ViewCompat.dispatchApplyWindowInsets(activity.window.decorView, WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.systemGestures(), Insets.of((30 * dp).toInt(), 0, (24 * dp).toInt(), 0)).build())
            settleLayout(activity)
            fun bounds(view: View) = Rect().also { view.getGlobalVisibleRect(it) }
            val width = activity.window.decorView.width
            val margin = (16 * dp).toInt()
            val title = activity.findViewById<Toolbar>(R.id.toolbar).children.filterIsInstance<TextView>().first()
            assertEquals("$design: the title", margin.toFloat(), (bounds(title).left + title.paddingLeft).toFloat(), 1f)
            assertTrue(activity.findViewById<Toolbar>(R.id.toolbar).menu.findItem(R.id.pdf_more).isVisible)
            val first = list(activity).findViewHolderForAdapterPosition(1)!!.itemView
            assertEquals("$design: continue", margin to width - margin, bounds(first).let { it.left to it.right })
            val next = list(activity).findViewHolderForAdapterPosition(3)!!.itemView
            assertEquals("$design: the recent row", margin to width - margin, bounds(next).let { it.left to it.right })
            assertTrue(bounds(first.findViewById(R.id.nameText)).left > bounds(next.findViewById(R.id.nameText)).left)
            val kinds = activity.findViewById<ViewGroup>(R.id.kinds)
            assertEquals("$design: the kinds", margin.toFloat(), bounds(kinds.children.first()).left.toFloat(), 1f)
            closeAll()
        }
    }
}

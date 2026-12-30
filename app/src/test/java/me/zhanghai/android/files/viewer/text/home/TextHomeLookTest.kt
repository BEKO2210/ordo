/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.viewer.text.home

import android.app.AppOpsManager
import android.content.Intent
import android.graphics.Rect
import android.os.Environment
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.widget.Toolbar
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.chip.Chip
import java.io.File
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.Look
import me.zhanghai.android.files.design.NewDesignScreens
import me.zhanghai.android.files.home.HomeRepositoryLoadTest.FakeMedia
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.testing.settleLayout
import me.zhanghai.android.files.viewer.FilePlaceStore
import me.zhanghai.android.files.viewer.text.TextDraft
import me.zhanghai.android.files.viewer.text.TextDrafts
import me.zhanghai.android.files.viewer.text.TextEditorActivity
import me.zhanghai.android.files.viewer.text.TextOrigin
import me.zhanghai.android.files.viewer.text.TextPlaceStore
import me.zhanghai.android.files.viewer.text.nameOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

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
            "Documents/Projekt/main.kt" to "fun main() = println()", "Download/geraet.log" to "ok\n".repeat(4000), "notiz.txt" to "kurz"
        ).map { (name, text) -> File(storage, name).apply { parentFile!!.mkdirs(); writeText(text) } }
        FakeMedia.rows = texts.mapIndexed { i, file -> arrayOf(i + 1L, file.path, file.name, null, file.length(), 1_700_000_000L - i) }
        draft = texts[0]
        edited = texts[1]
        TextPlaceStore(RuntimeEnvironment.getApplication()).clear()
        TextPlaceStore.leave(Paths.get(edited.path), edited = true) { 41 }
        TextPlaceStore.leave(Paths.get(draft.path), edited = true) { 1 }
        TextDrafts.keep("d") { TextDraft(TextOrigin(nameOf(Paths.get(draft.path)), null, null, 0, null), "UTF-8", 2, "Milch\nMehl\nEier") }
        FilePlaceStore.drain()
    }

    @After
    fun tearDown() = TextDrafts.forget("d")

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
            when (val view = holder.itemView) {
                is TextView -> "# ${view.text}"
                else -> listOf(R.id.nameText, R.id.descriptionText).mapNotNull { view.findViewById<TextView>(it)?.text }.joinToString(" | ")
            }
        }
    }

    private fun row(activity: TextLauncherActivity, name: String): View = list(activity).children.first {
        it.findViewById<TextView>(R.id.nameText)?.text?.toString() == name
    }

    private fun choose(activity: TextLauncherActivity, label: Int) {
        list(activity).children.firstNotNullOf { it.findViewById<ViewGroup>(R.id.kinds) }.children
            .first { (it as Chip).text == activity.getString(label) }.performClick()
        settleLayout(activity)
    }

    @Test
    fun thePageFitsEveryDevice() {
        for (design in listOf("golden", "classic")) {
            Settings.DESIGN.putValue(design)
            onEach { look -> shoot(open(), "text-home-$design", look, floating = "newButton") }
        }
    }

    @Test
    fun whatIsNotSavedComesFirstThenTheLastEditedThenAll() {
        RuntimeEnvironment.setQualifiers(Look.DARK.qualifiers)
        val activity = open()
        val rows = texts(activity)
        assertEquals("# " + activity.getString(R.string.text_editor_unsaved), rows[0])
        assertTrue(rows[1], rows[1].startsWith("Einkaufszettel.md | Zeile 3 · "))
        assertEquals("# " + activity.getString(R.string.text_home_edited), rows[2])
        assertTrue(rows[3], rows[3].startsWith("Bericht Quartal vier.txt | Zeile 42 · ") && rows[3].endsWith(" · Download"))
        assertEquals("the draft is named once above, then the kinds, then every text", 5 + 6, rows.size)

        // The rows are put together in the background.
        fun shows(expected: List<String>, headings: Int = 3) {
            await(activity) { texts(activity).drop(headings).map { it.substringBefore(" | ") }.sorted() == expected }
        }
        choose(activity, R.string.text_home_logs)
        shows(listOf("geraet.log"))
        choose(activity, R.string.text_home_folders)
        shows(listOf("Documents", "Download", "Interner Speicher", "Projekt"))
        row(activity, "Projekt").performClick()
        shows(listOf("build.gradle", "main.kt"), headings = 0)
        assertEquals("Projekt", activity.title.toString())
        activity.onBackPressedDispatcher.onBackPressed()
        shows(listOf("Documents", "Download", "Interner Speicher", "Projekt"))
        assertEquals("Ordo Text", activity.title.toString())
        assertFalse(activity.isFinishing)
        activity.onBackPressedDispatcher.onBackPressed()
        assertTrue(activity.isFinishing)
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
        await(activity) { texts(activity).size == 11 }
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

    @Test
    fun rowsKeepOutOfTheBackGesture() {
        for (design in listOf("golden", "classic")) {
            Settings.DESIGN.putValue(design)
            RuntimeEnvironment.setQualifiers("de-w412dp-h915dp-port-xxhdpi")
            val activity = open()
            val dp = activity.resources.displayMetrics.density
            ViewCompat.dispatchApplyWindowInsets(activity.window.decorView, WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.systemGestures(), Insets.of((30 * dp).toInt(), 0, (24 * dp).toInt(), 0)).build())
            settleLayout(activity)
            val shown = Rect().also { row(activity, draft.name).getGlobalVisibleRect(it) }
            assertTrue("$design: ${shown.left / dp}", shown.left >= (30 * dp).toInt())
            assertTrue("$design: ${shown.right / dp}", shown.right <= activity.window.decorView.width - (24 * dp).toInt())
            closeAll()
        }
    }
}

/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.ui

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.view.children
import androidx.core.view.descendants
import androidx.core.view.isVisible
import androidx.core.widget.NestedScrollView
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.HomeFragmentBinding
import me.zhanghai.android.files.databinding.PdfViewerActivityBinding
import me.zhanghai.android.files.databinding.VideoPlayerActivityBinding
import me.zhanghai.android.files.design.Kind
import me.zhanghai.android.files.design.LibrarySheet
import me.zhanghai.android.files.design.keepHeadline
import me.zhanghai.android.files.design.pageMargin
import me.zhanghai.android.files.design.roundButtons
import me.zhanghai.android.files.design.shrinkWordsInto
import me.zhanghai.android.files.design.LibrarySheet.Action
import me.zhanghai.android.files.editor.image.Tool
import me.zhanghai.android.files.editor.image.studio.STUDIO_TOOLS
import me.zhanghai.android.files.editor.image.studio.StripScrollView
import me.zhanghai.android.files.editor.image.studio.StudioToolView
import me.zhanghai.android.files.editor.image.studio.outline
import me.zhanghai.android.files.editor.image.studio.plainName
import me.zhanghai.android.files.gallery.galleryChoices
import me.zhanghai.android.files.home.CategorySummary
import me.zhanghai.android.files.home.GoldenHome
import me.zhanghai.android.files.home.HomeCategory
import me.zhanghai.android.files.home.HomeState
import me.zhanghai.android.files.home.HomeTile
import me.zhanghai.android.files.home.HomeTiles
import me.zhanghai.android.files.home.StorageAdapter
import me.zhanghai.android.files.home.StorageSummary
import me.zhanghai.android.files.home.TileAdapter
import me.zhanghai.android.files.home.homeCategoryColumns
import me.zhanghai.android.files.home.homeGoldenColumns
import me.zhanghai.android.files.home.setUpMoreButton
import me.zhanghai.android.files.home.storagePercentLabel
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.audio.KlangSheet
import me.zhanghai.android.files.viewer.document.documentTool
import me.zhanghai.android.files.viewer.pdf.PdfChoice
import me.zhanghai.android.files.viewer.pdf.PdfTools
import me.zhanghai.android.files.viewer.pdf.pdfChoice
import me.zhanghai.android.files.viewer.text.TextEditorKind
import me.zhanghai.android.files.viewer.text.TextEditorToolBar
import me.zhanghai.android.files.viewer.text.TextPaper
import me.zhanghai.android.files.viewer.text.writing
import me.zhanghai.android.files.viewer.video.GlassBar
import me.zhanghai.android.files.viewer.video.VideoMoreTiles
import me.zhanghai.android.files.viewer.video.VideoPlayerLook
import me.zhanghai.android.files.viewer.video.VideoSheetLook
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers

/** Real Android line breaks. One host per locale, without opening files or starting players. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LongWordsTest {
    private lateinit var activity: AppCompatActivity
    private val inflater get() = activity.layoutInflater
    private val golden get() = Settings.isNewDesign
    private fun dp(value: Int) = activity.dpToDimensionPixelSize(value)
    private var width = 0
    private lateinit var case: String
    private val errors = mutableListOf<String>()

    @Test fun wholeLabels() {
        useRobolectricApplication()
        val design = Settings.DESIGN.valueCompat
        val oldScale = RuntimeEnvironment.getApplication().resources.configuration.fontScale
        val languages = TranslationLanguages.folders.keys.map { it.removePrefix("values-") } +
            listOf("de", "zh-rCN", "zh-rTW", "en")
        try {
            for (language in languages) {
                RuntimeEnvironment.setQualifiers("$language-w360dp-h800dp-xxhdpi")
                val host = Robolectric.buildActivity(AppCompatActivity::class.java)
                activity = host.get()
                activity.setTheme(R.style.Theme_MaterialFiles_Material3)
                host.setup()
                val expected = java.util.Locale.forLanguageTag(language.replace("-r", "-"))
                val actual = activity.resources.configuration.locales[0]
                check(actual.language == expected.language && (expected.country.isEmpty() || actual.country == expected.country)) {
                    "$language loaded as $actual"
                }
                try {
                    for (scale in listOf(1f, 1.3f)) for (w in listOf(360, 320, 411)) {
                        RuntimeEnvironment.setQualifiers("$language-sw${w}dp-w${w}dp-h800dp-xxhdpi")
                        RuntimeEnvironment.setFontScale(scale)
                        val res = activity.resources
                        check(res.configuration.screenWidthDp == w && res.configuration.fontScale == scale) { res.configuration }
                        width = dp(w)
                        check(width == res.displayMetrics.widthPixels)
                        for (look in listOf("classic", "golden")) {
                            Settings.DESIGN.putValue(look)
                            check(golden == (look == "golden"))
                            case = "$language $look $w $scale"
                            home(w, scale)
                            bars()
                            headers()
                            sheets()
                        }
                    }
                } finally {
                    host.pause().stop().destroy()
                }
            }
        } finally {
            Settings.DESIGN.putValue(design)
            RuntimeEnvironment.setFontScale(oldScale)
        }
        if (errors.isNotEmpty()) throw AssertionError(errors.take(50).joinToString("\n", "${errors.size} failures\n"))
    }

    private fun measure(root: View, room: Int = width, height: Int = 0) {
        // An onLayout fit can invalidate a child while the parent is still inside layout().
        // Detached rows have no ViewRootImpl to schedule that second pass.
        repeat(3) {
            root.measure(View.MeasureSpec.makeMeasureSpec(room, View.MeasureSpec.EXACTLY), height)
            root.layout(0, 0, room, root.measuredHeight)
            if (root is ViewGroup) {
                val changed = root.descendants.filterIsInstance<TextView>().filter { it.isVisible && it.layout == null }
                for (label in changed) {
                    var child: View = label
                    while (child !== root) {
                        child.forceLayout()
                        child = child.parent as View
                    }
                    root.forceLayout()
                }
            }
        }
    }

    private fun inspect(place: String, root: View) {
        fun visit(view: View) {
            if (!view.isVisible) return
            if (view is ViewGroup) view.children.forEach(::visit)
            if (view !is TextView || view.text.isEmpty()) return
            val l = view.layout
            val room = view.width - view.compoundPaddingLeft - view.compoundPaddingRight
            val height = view.height - view.compoundPaddingTop - view.compoundPaddingBottom
            val reason = when {
                l == null || l.lineCount == 0 -> "missing"
                (0 until l.lineCount).any { l.getEllipsisCount(it) > 0 } -> "ellipsis"
                view.maxLines in 1 until l.lineCount || l.getLineEnd(l.lineCount - 1) < l.text.length -> "lines"
                WordBreaks.midWord(l.text, IntArray(l.lineCount - 1) { l.getLineEnd(it) }).isNotEmpty() -> "split"
                (0 until l.lineCount).any { l.getLineMax(it) > room + 1 } -> "width"
                l.height > height && (l.lineCount > 1 || ink(view).let {
                    it.top < view.compoundPaddingTop || it.bottom > view.height - view.compoundPaddingBottom
                }) -> "height"
                clipped(view, root) -> "parent"
                else -> return
            }
            errors += "$case $place $reason ${view.text} [$room x $height, ${l?.height}, ${view.textSize}]"
        }
        visit(root)
    }

    private fun ink(view: TextView) = Rect().apply {
        val text = view.layout.text.toString()
        view.paint.getTextBounds(text, 0, text.length, this)
        offset(0, view.baseline)
    }

    private fun clipped(text: TextView, root: View): Boolean {
        val top = text.baseline - text.layout.getLineBaseline(0)
        val bounds = Rect(text.compoundPaddingLeft, top, text.width - text.compoundPaddingRight, top + text.layout.height)
        if (text.lineCount == 1 && text.layout.height > text.height - text.compoundPaddingTop - text.compoundPaddingBottom) {
            val ink = ink(text)
            bounds.top = ink.top
            bounds.bottom = ink.bottom
        }
        var child: View = text
        while (child !== root) {
            val parent = child.parent as ViewGroup
            bounds.offset(child.x.toInt(), child.y.toInt())
            if (parent.clipChildren && (bounds.left < 0 || bounds.top < 0 ||
                    bounds.right > parent.width || bounds.bottom > parent.height)) {
                return true
            }
            child = parent
        }
        return false
    }

    private fun home(w: Int, scale: Float) {
        val b = HomeFragmentBinding.inflate(inflater)
        b.setUpMoreButton {}
        b.assistantButton.isVisible = true
        measure(b.toolbarBlur)
        inspect("Suche", b.searchCard)
        val newHome = if (golden) GoldenHome(b, {}, {}) else null
        measure(b.toolCards)
        inspect("Tresor", b.vaultCard)
        inspect("Cloud", b.cloudCard)
        val storage = StorageSummary(activity.getString(R.string.home_storage_internal), Paths.get("/"),
            32_560_000_000L, 113_000_000_000L, R.drawable.device_icon_white_24dp)
        if (newHome != null) {
            newHome.bindStorages(HomeState(storages = listOf(storage), categories = HomeCategory.entries.map {
                CategorySummary(it, 39, 123_000_000L)
            }))
            measure(b.goldenStorages)
            inspect("Speicher", b.goldenStorages)
        } else {
            b.storageList.layoutManager = LinearLayoutManager(activity)
            b.storageList.adapter = StorageAdapter({}, {}).apply { items = listOf(storage) }
            measure(b.storageList)
            b.storageList.findViewById<TextView>(R.id.percentText).text = storagePercentLabel(storage.used, storage.total)
            measure(b.storageList)
            inspect("Speicher", b.storageList)
        }
        val tiles = HomeTiles.SIGNS.filter { golden || it.key !in listOf(HomeTiles.VAULT, HomeTiles.CLOUD) }.map {
            val title = if (it.key == HomeTiles.ANALYSIS) R.string.home_tile_analysis_short else it.titleRes
            val summary = when (it.key) {
                HomeTiles.FTP, HomeTiles.PDF, HomeTiles.TEXT -> null
                HomeTiles.APPS -> activity.resources.getQuantityString(R.plurals.home_apps_summary, 39, 39)
                HomeTiles.ANALYSIS -> activity.getString(R.string.home_storage)
                HomeTiles.VAULT -> activity.getString(R.string.home_vault_summary_short)
                HomeTiles.CLOUD -> activity.getString(R.string.home_cloud_summary_short)
                else -> activity.resources.getQuantityString(R.plurals.home_category_summary, 39, 39, "14,78 MB")
            }
            HomeTile(it.iconRes, title, it.colorRes, summary) {}
        }
        val adapter = TileAdapter()
        adapter.columns = if (golden) homeGoldenColumns(9, w, scale) else homeCategoryColumns(w, scale)
        adapter.items = tiles
        b.categoryList.layoutManager = adapter.createLayoutManager(activity)
        b.categoryList.adapter = adapter
        measure(b.categoryList)
        check(b.categoryList.childCount == tiles.size)
        inspect("Kacheln", b.categoryList)
    }

    private fun bars() {
        val pdf = PdfViewerActivityBinding.inflate(inflater)
        pdf.darkButton.isVisible = true
        pdf.searchButton.isVisible = true
        val container = if (golden) {
            PdfTools(pdf, {}, {}).loaded(10)
            pdf.darkButton.parent.parent as ViewGroup
        } else pdf.toolbar
        measure(container)
        inspect("PDF", container)
        val editing = LinearLayout(activity)
        val panel = NestedScrollView(activity).apply { addView(LinearLayout(activity)) }
        val toolsBar = TextEditorToolBar(editing, panel, false, { _, _ -> }, {}, {})
        for (file in listOf("note.md", "plain.txt", "source.kt")) {
            toolsBar.show(TextEditorKind(file), file.endsWith(".kt"))
            measure(editing)
            // Run the sizing posted by keepWordsWhole on this detached row.
            editing.children.filterIsInstance<TextView>().forEach {
                it.shrinkWordsInto(it.width - it.totalPaddingLeft - it.totalPaddingRight, it.textSize)
            }
            measure(editing)
            inspect("Texteditor", editing)
        }
        if (golden) documentBar()
        val video = VideoPlayerActivityBinding.inflate(inflater)
        if (golden) VideoPlayerLook(video)
        measure(video.bottomBar)
        inspect("Video", video.bottomBar)
        val audio = inflater.inflate(if (golden) R.layout.audio_player_studio else R.layout.audio_player_activity, null)
        val queue = activity.getString(R.string.music_queue_next, 12)
        val row = if (golden) {
            audio.findViewById<View>(R.id.lyricsChip).isVisible = true
            audio.findViewById<TextView>(R.id.queueChip).text = queue
            audio.findViewById<LinearLayout>(R.id.dock)
        } else {
            val parent = audio.findViewById<View>(R.id.artist).parent as LinearLayout
            WordRow(activity).also { row ->
                parent.addView(row, -1, -2)
                for (name in listOf(activity.getString(R.string.music_lyrics), queue)) {
                    row.addView(MaterialButton(activity, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                        text = name
                        maxLines = 1
                        isAllCaps = false
                        iconSize = dp(21)
                        setIconResource(R.drawable.queue_music_icon_white_24dp)
                    }, LinearLayout.LayoutParams(-2, -2).apply { if (row.childCount == 0) marginEnd = dp(8) })
                }
            }
        }
        measure(row.parent as View)
        inspect("Musik", row)
        val tools = if (golden) STUDIO_TOOLS.map {
            StudioToolView(activity, activity.getString(it.plainName), activity.getDrawable(it.outline)!!, Kind.IMAGE.tone(activity))
        } else Tool.entries.map {
            BarActionButton(activity, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                setText(it.label)
                isAllCaps = false
                isSingleLine = true
                textSize = 12f
                letterSpacing = 0f
                setIconResource(it.icon)
                iconGravity = MaterialButton.ICON_GRAVITY_TOP
                iconPadding = dp(4)
                insetTop = 0
                insetBottom = 0
                minWidth = dp(64)
                minHeight = dp(72)
                setPadding(dp(4), dp(6), dp(4), dp(6))
            }
        }
        val cell = tools.maxOf {
            if (it is StudioToolView) it.leastWidth else maxOf(dp(64), (it as MaterialButton).paint.measureText(it.text.toString()).toInt() + dp(12))
        }
        val strip = LinearLayout(activity)
        tools.forEach { strip.addView(it, cell, -2) }
        if (golden) {
            val scroll = StripScrollView(activity)
            scroll.leastCell = cell
            scroll.addView(strip)
            measure(scroll)
        } else measure(strip, cell * tools.size)
        inspect("Bildeditor", strip)
    }

    private fun documentBar() {
        val text = WordRow(activity).apply { isBaselineAligned = false }
        for (label in listOf(R.string.text_editor_line, R.string.pdf_tool_find, R.string.text_tool_paper, R.string.file_list_selection_more)) {
            val button = inflater.inflate(R.layout.pdf_tool, text, false) as MaterialButton
            button.setText(label)
            button.setIconResource(R.drawable.document_icon_white_24dp)
            button.documentTool()
            text.addView(button)
        }
        measure(text, width - 2 * dp(13))
        inspect("Text", text)
    }

    private fun headers() {
        fun header(app: String, menu: Int, title: Int) {
            val bar = if (app == "Musik" || app == "Video") com.google.android.material.appbar.MaterialToolbar(activity)
                else Toolbar(activity)
            bar.fitLibraryHeader()
            bar.setTitle(title)
            if (app == "Musik") {
                bar.setNavigationIcon(R.drawable.menu_icon_control_normal_24dp)
                if (golden) bar.setTitleTextAppearance(activity, R.style.TextAppearance_Ordo_Display_Music)
            }
            if (app == "Bilder") bar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
            bar.inflateMenu(menu)
            if (app == "Musik" && !golden) bar.title = null // CollapsingToolbarLayout owns it.
            if (app == "Bilder" && !golden) {
                bar.menu.findItem(R.id.action_settings).isVisible = false
                bar.menu.findItem(R.id.action_show_as_list).isVisible = false
            }
            measure(bar)
            if (golden) {
                bar.roundButtons()
                measure(bar)
                when (app) {
                    "Musik" -> bar.keepHeadline(pageMargin(activity), 24f, oneLine = true)
                    "Video" -> GlassBar(bar, 24f).overFilm = false
                    else -> bar.keepHeadline(pageMargin(activity), 24f)
                }
                measure(bar)
            }
            val height = android.util.TypedValue()
            activity.theme.resolveAttribute(androidx.appcompat.R.attr.actionBarSize, height, true)
            val px = height.getDimension(activity.resources.displayMetrics).toInt()
            measure(bar, width, View.MeasureSpec.makeMeasureSpec(px, View.MeasureSpec.EXACTLY))
            inspect("Kopf-$app", bar)
        }
        header("PDF", R.menu.pdf_home, R.string.launcher_pdf_label)
        header("Text", R.menu.pdf_home, R.string.ordo_text_title)
        header("Bilder", if (golden) R.menu.gallery_design else R.menu.gallery, R.string.home_category_images)
        header("Musik", R.menu.music_library, R.string.launcher_music_start_title)
        header("Video", R.menu.video_library, R.string.launcher_video_label)
    }

    /** Put the groups in one sheet. Each card gets exactly the same width as in its own app. */
    private fun sheets() {
        val sheet = LibrarySheet(activity, compactPairs = true)
        val frame = ReflectionHelpers.getField<KlangSheet>(sheet, "sheet")
        val grid = ReflectionHelpers.getField<ViewGroup>(sheet, "grid")
        val cards = mutableListOf<String>()
        val icon = R.drawable.settings_line_icon_24dp
        fun action(label: Int) = Action(label, icon) {}
        fun group(app: String, title: Int, vararg labels: Int, shortcut: Int? = null, rows: (LibrarySheet.Group.() -> Unit)? = null) {
            cards += app
            sheet.group(title, icon, labels.map(::action), shortcut?.let(::action), rows)
        }
        group("Ordo", R.string.home_title, R.string.home_action_customize, R.string.refresh) {
            for (label in listOf(R.string.home_quick_access, R.string.file_list_action_show_hidden_files)) {
                add(MaterialSwitch(activity).apply {
                    setText(label)
                    textSize = 14f
                    setPaddingRelative(dp(8), 0, dp(8), 0)
                })
            }
        }
        group("Ordo", R.string.home_recent) {
            val names = listOf(R.string.home_recent_view_grid, R.string.home_recent_view_row, R.string.home_recent_view_hidden)
            pictures(names, names.first(), { it }, { View(activity) }, height = 48) {}
        }
        group("Ordo", R.string.settings_section_appearance) {
            if (golden) row(R.string.colour_world_title, icon, preview(100)) {}
            row(R.string.settings_design_title, icon) {}
        }
        group("Ordo", R.string.app_name, R.string.settings_title, R.string.home_action_legal)
        group("Bibliothek", R.string.pdf_tool_library, R.string.select, R.string.pdf_tool_sort) {
            pdfChoice(activity, PdfChoice.VIEW, true) {}
        }
        group("Bibliothek", R.string.settings_section_appearance) {
            row(R.string.pdf_tool_colour, icon, preview(100)) {}
            row(R.string.pdf_tool_icon, icon, preview(71)) {}
        }
        group("Text", R.string.settings_section_appearance) {
            val paper = me.zhanghai.android.files.viewer.text.home.paperPreview(activity, TextPaper.current(activity))
            row(R.string.text_tool_paper, icon, paper) {}
        }
        for (app in builtInApps) group("Bibliothek", app, R.string.settings_title, R.string.text_open_ordo)
        group("Bilder", R.string.pdf_tool_library, R.string.select, R.string.gallery_show_as_list) {
            galleryChoices(activity, "", "", {}, {})
        }
        group("Musik", R.string.pdf_tool_library, R.string.gallery_show_as_list, R.string.settings_music_extra_folders_title,
            R.string.music_playlist_new)
        group("Musik", R.string.pdf_tool_library, R.string.music_edit_tags_all, R.string.rename, R.string.playlist_reorder,
            R.string.music_playlist_delete)
        group("Video", R.string.pdf_tool_library, R.string.gallery_show_as_list, R.string.pdf_tool_sort,
            R.string.video_play_as_music, R.string.video_add_to_music_playlist)
        group("PDF", R.string.pdf_tool_reading, R.string.pdf_tool_find, R.string.pdf_viewer_outline, shortcut = R.string.pdf_tool_fullscreen) {
            pdfChoice(activity, PdfChoice.READING, true) {}
            pdfChoice(activity, PdfChoice.PAPER, true) {}
        }
        group("PDF", R.string.video_more_file, R.string.pdf_pin, R.string.share, R.string.pdf_tool_folder)
        for (start in listOf(R.string.pdf_tool_start, R.string.text_tool_start)) {
            group("Öffnen", R.string.apps_open, R.string.pdf_tool_open_with, start, R.string.settings_title, R.string.text_open_ordo)
        }
        cards += listOf("Text", "Text")
        sheet.writing(activity, TextEditorKind("note.md"), true, "write", {}, { 16 }, {}, {})
        group("Text", R.string.video_more_file, R.string.pdf_unpin, R.string.share, R.string.pdf_tool_folder,
            R.string.pdf_tool_find, R.string.text_editor_go_to_line, shortcut = R.string.edit)
        group("Player", R.string.video_more_playback, R.string.music_queue, R.string.music_lyrics)
        group("Player", R.string.video_more_file, R.string.music_edit_tags, R.string.file_action_show_in_folder, R.string.delete)
        group("Bild", R.string.image_editor_tools, R.string.edit, R.string.image_recipe_copy, R.string.image_recipe_paste)
        group("Bild", R.string.video_more_file, R.string.image_viewer_details, R.string.share, R.string.delete)
        group("Bild", R.string.apps_open, R.string.file_action_show_in_folder)
        val menu = android.widget.PopupMenu(activity, grid).also { it.inflate(R.menu.video_player_more) }.menu
        for (name in listOf(R.string.video_seek_chapters, R.string.video_seek_frame_mode, R.string.video_seek_ab_set_a)) {
            menu.add(R.id.groupVideoPlayback, View.generateViewId(), 42, name)
        }
        menu.add(R.id.groupVideoFile, R.id.actionVideoSnapshot, 59, R.string.video_seek_snapshot)
        val items = List(menu.size()) { menu.getItem(it) }
        val groups = listOf(R.string.video_more_picture_sound, R.string.video_more_playback, R.string.video_more_file)
        items.groupBy { it.groupId }.values.forEachIndexed { index, entries ->
            cards += "Videoplayer"
            val card = frame.card(icon, null, parent = grid)
            frame.section(card, icon, activity.getString(groups[index]))
            if (golden) VideoMoreTiles.add(frame, card, entries, VideoMoreTiles.columns(frame, items)) {}
            else for (item in entries) frame.row(card, item.icon, item.title!!, null, if (item.isCheckable) MaterialSwitch(activity) else null) {}
        }
        val root = frame.body.rootView
        if (golden) VideoSheetLook(activity).dress(root)
        measure(root)
        inspect("Mehr-Titel", root.findViewById(R.id.sheetTitle))
        check(grid.childCount == cards.size)
        grid.children.forEachIndexed { index, card -> inspect("Mehr-" + cards[index], card) }
    }

    private val builtInApps = me.zhanghai.android.files.launcher.BuiltInApp.entries.map { it.labelRes }
    private fun preview(w: Int) = View(activity).apply { layoutParams = LinearLayout.LayoutParams(dp(w), dp(62)) }
}

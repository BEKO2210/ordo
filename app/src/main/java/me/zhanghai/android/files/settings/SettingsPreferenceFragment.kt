/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.settings

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.graphics.drawable.VectorDrawable
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceGroup
import androidx.vectordrawable.graphics.drawable.VectorDrawableCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java8.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.about.AboutActivity
import me.zhanghai.android.files.about.RateOrdo
import me.zhanghai.android.files.ai.CommandDesign
import me.zhanghai.android.files.ai.CommandModel
import me.zhanghai.android.files.ai.CommandSheetFragment
import me.zhanghai.android.files.backup.BackupActivity
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.ftpserver.FtpServerActivity
import me.zhanghai.android.files.gallery.HiddenAlbumsDialogFragment
import me.zhanghai.android.files.gallery.albumName
import me.zhanghai.android.files.gallery.hiddenGalleryAlbums
import me.zhanghai.android.files.gallery.setGalleryAlbumHidden
import me.zhanghai.android.files.home.HomeCustomizeDialogFragment
import me.zhanghai.android.files.home.HomeTiles
import me.zhanghai.android.files.filelist.OpenWith
import me.zhanghai.android.files.filelist.OpenWithDialogFragment
import me.zhanghai.android.files.home.HomeTilesDialogFragment
import me.zhanghai.android.files.home.OnboardingActivity
import me.zhanghai.android.files.legal.LegalActivity
import me.zhanghai.android.files.provider.linux.isLinuxPath
import me.zhanghai.android.files.theme.custom.CustomThemeHelper
import me.zhanghai.android.files.theme.custom.ThemeColor
import me.zhanghai.android.files.theme.night.NightMode
import me.zhanghai.android.files.theme.night.NightModeHelper
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.ui.PreferenceFragmentCompat
import me.zhanghai.android.files.ui.ScrollingViewOnApplyWindowInsetsListener
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.showOnce
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.video.background.VideoBackground
import me.zhanghai.android.files.viewer.video.background.VideoBackgroundRules.PipAvailability
import me.zhanghai.android.files.viewer.pdf.PdfChoice
import me.zhanghai.android.files.viewer.pdf.PdfPreviews
import me.zhanghai.android.files.viewer.pdf.PdfShelf
import me.zhanghai.android.files.viewer.text.TextPlaceStore
import me.zhanghai.android.files.viewer.text.TextViewStore

open class SettingsPreferenceFragment : PreferenceFragmentCompat() {
    private var localePreference: LocalePreference? = null
    private var iconSettleCount = 0
    private var musicFoldersDialog: androidx.appcompat.app.AlertDialog? = null
    private val musicFolderLauncher =
        registerForActivityResult(FileListActivity.OpenDirectoryContract(), ::onMusicFolderPicked)

    private val section: String?
        get() = (requireActivity() as SettingsActivity).section

    // Design, accent, folders, light and dark, the home screen, movement, language: what belongs together lies on one card.
    override val cardStarts: Set<String>
        get() = listOf(
            R.string.pref_key_wallpaper_colors, R.string.pref_key_folder_color,
            R.string.pref_key_night_mode, R.string.pref_key_home_header_position, R.string.pref_key_motion, R.string.pref_key_locale
        ).mapTo(mutableSetOf(), ::getString)

    override fun onCreatePreferencesFix(savedInstanceState: Bundle?, rootKey: String?) {
        addPreferencesFromResource(SettingsActivity.xmlRes(section))

        localePreference = preferenceScreen.findPreference(getString(R.string.pref_key_locale))
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            localePreference?.setApplicationLocalesPre33 = { locales ->
                val activity = requireActivity() as SettingsActivity
                activity.setApplicationLocalesPre33(locales)
            }
        }
        if (section == SettingsActivity.SECTION_MUSIC) {
            bindMusicFolders()
            preferenceScreen.findPreference<Preference>("music_icon_colors")?.setOnPreferenceClickListener {
                startActivitySafe(SettingsActivity.createIntent(SettingsActivity.SECTION_LAUNCHER_ICONS))
                true
            }
        }
        if (section == SettingsActivity.SECTION_VIDEO) bindVideo()
        if (section == SettingsActivity.SECTION_PICTURES) bindHiddenAlbums()
        if (section == SettingsActivity.SECTION_PDF) {
            val preview = preferenceScreen.findPreference<AppAccentPreference>(getString(R.string.pref_key_pdf_accent))
            val mode = preferenceScreen.findPreference<androidx.preference.ListPreference>(getString(R.string.pref_key_pdf_view))
            // Showing the default must not turn it into an explicit choice.
            mode?.apply {
                isPersistent = false
                value = PdfPreviews.viewMode
                setOnPreferenceChangeListener { _, choice ->
                    defaultSharedPreferences.edit().putString(key, choice as String).apply()
                    preview?.updatePdfGrid(choice == "grid")
                    PdfShelf.changed()
                    true
                }
            }
            preferenceScreen.findPreference<androidx.preference.SwitchPreferenceCompat>(getString(R.string.pref_key_pdf_previews))?.apply {
                isChecked = PdfPreviews.enabled
                setOnPreferenceChangeListener { _, enabled ->
                    if (mode != null && !defaultSharedPreferences.contains(mode.key)) {
                        mode.value = if (enabled == true) "grid" else "list"
                        preview?.updatePdfGrid(mode.value == "grid")
                    }
                    PdfPreviews.clear()
                    PdfShelf.changed()
                    true
                }
            }
            preferenceScreen.findPreference<Preference>(getString(R.string.pref_key_pdf_remember))
                ?.setOnPreferenceChangeListener { _, remembers ->
                    if (remembers == false) PdfShelf(requireContext()).clearHistory()
                    true
                }
            for ((key, choice, option) in listOf(
                Triple(R.string.pref_key_pdf_dark_pages, PdfChoice.PAPER, Settings.PDF_DARK_PAGES),
                Triple(R.string.pref_key_pdf_continuous, PdfChoice.READING, Settings.PDF_CONTINUOUS)
            )) {
                preferenceScreen.findPreference<Preference>(getString(key))?.apply {
                    setSummary(choice.label(option.valueCompat))
                    setOnPreferenceClickListener {
                        choice.show(requireActivity(), option.valueCompat) { enabled ->
                            option.putValue(enabled)
                            setSummary(choice.label(enabled))
                        }
                        true
                    }
                }
            }
            preferenceScreen.findPreference<Preference>("pdf_icon_colors")?.setOnPreferenceClickListener {
                startActivitySafe(SettingsActivity.createIntent(SettingsActivity.SECTION_LAUNCHER_ICONS, "launcher_pdf"))
                true
            }
        }
        if (section == SettingsActivity.SECTION_TEXT) {
            preferenceScreen.findPreference<Preference>(getString(R.string.pref_key_text_remember_edited))
                ?.setOnPreferenceChangeListener { _, remembers ->
                    if (remembers == false) for (store in listOf(TextPlaceStore(requireContext()), TextViewStore(requireContext()))) store.clear()
                    true
                }
        }
        if (section == SettingsActivity.SECTION_APPEARANCE) {
            bindHome()
            preferenceScreen.findPreference<Preference>("tour")?.setOnPreferenceClickListener {
                startActivitySafe(OnboardingActivity.createReplayIntent())
                true
            }
        }
        bindOpenWith()
        if (section == null) {
            bindOverview()
        } else {
            // Rows without an icon keep the same text start as rows that have one.
            reserveIconSpace(preferenceScreen)
        }
    }

    private fun bindMusicFolders() {
        val preference = preferenceScreen.findPreference<Preference>(
            getString(R.string.pref_key_music_extra_folders)
        ) ?: return
        Settings.MUSIC_EXTRA_FOLDERS.observe(this) { folders ->
            preference.summary = folders.sorted().joinToString("\n")
                .ifEmpty { getString(R.string.settings_music_extra_folders_none) }
        }
        preference.setOnPreferenceClickListener {
            showMusicFoldersDialog()
            true
        }
    }

    /** A compact list editor around Ordo's own path picker; no filesystem work happens on the UI thread. */
    private fun showMusicFoldersDialog() {
        musicFoldersDialog?.dismiss()
        val context = requireContext()
        val density = resources.displayMetrics.density
        val padding = (20 * density).toInt()
        val rows = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padding, 0, padding, padding)
        }
        Settings.MUSIC_EXTRA_FOLDERS.value.orEmpty().sorted().forEach { path ->
            rows.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                addView(TextView(context).apply {
                    text = path
                    setPadding(0, (8 * density).toInt(), (12 * density).toInt(), (8 * density).toInt())
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(Button(context).apply {
                    setText(R.string.settings_music_extra_folders_remove)
                    contentDescription = getString(R.string.settings_music_extra_folders_remove_named, path)
                    setOnClickListener {
                        Settings.MUSIC_EXTRA_FOLDERS.putValue(
                            Settings.MUSIC_EXTRA_FOLDERS.value.orEmpty() - path
                        )
                        showMusicFoldersDialog()
                    }
                })
            })
        }
        rows.addView(Button(context).apply {
            setText(R.string.settings_music_extra_folders_add)
            setOnClickListener { musicFolderLauncher.launch(null) }
        })
        val scroll = ScrollView(context).apply { addView(rows) }
        musicFoldersDialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.settings_music_extra_folders_title)
            .setView(scroll)
            .setPositiveButton(android.R.string.ok, null)
            .create().also { dialog ->
                dialog.setOnDismissListener { if (musicFoldersDialog === dialog) musicFoldersDialog = null }
                dialog.show()
            }
    }

    private fun onMusicFolderPicked(path: Path?) {
        path ?: return
        if (!path.isLinuxPath) {
            android.widget.Toast.makeText(
                requireContext(), R.string.settings_music_extra_folders_local_only,
                android.widget.Toast.LENGTH_LONG
            ).show()
            return
        }
        Settings.MUSIC_EXTRA_FOLDERS.putValue(
            Settings.MUSIC_EXTRA_FOLDERS.value.orEmpty() + path.toFile().absolutePath
        )
        showMusicFoldersDialog()
    }

    override fun onDestroyView() {
        musicFoldersDialog?.dismiss()
        musicFoldersDialog = null
        super.onDestroyView()
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val list = view.findViewById<RecyclerView>(androidx.preference.R.id.recycler_view)
        list.clipToPadding = false
        list.setOnApplyWindowInsetsListener(ScrollingViewOnApplyWindowInsetsListener(list))
        // Only on the way in from a search hit, not again after a rotation.
        if (savedInstanceState == null) {
            (requireActivity() as SettingsActivity).highlight?.let { highlightPreference(it) }
        }
    }

    private fun reserveIconSpace(group: PreferenceGroup) {
        for (i in 0 until group.preferenceCount) {
            when (val preference = group.getPreference(i)) {
                is PreferenceCategory -> reserveIconSpace(preference)
                else -> preference.isIconSpaceReserved = true
            }
        }
        group.tintIcons()
    }

    override fun onDisplayPreferenceDialog(preference: Preference) {
        if (preference is androidx.preference.ListPreference && preference.key == getString(R.string.pref_key_pdf_view)) {
            PdfChoice.VIEW.show(requireActivity(), preference.value == "grid") {
                val value = if (it) "grid" else "list"
                if (preference.callChangeListener(value)) preference.value = value
            }
        } else if (preference is androidx.preference.ListPreference &&
            preference.key == getString(R.string.pref_key_video_upscaler)) {
            showUpscalerSheet(preference)
        } else if (preference is VisualListPreference) {
            if (parentFragmentManager.findFragmentByTag(DIALOG_FRAGMENT_TAG) == null) {
                displayPreferenceDialog(VisualListPreferenceDialogFragment(), preference.key)
            }
        } else {
            super.onDisplayPreferenceDialog(preference)
        }
    }

    /** "Upscaling" in the Klang sheet frame of the video menus: a symbol and a short explanation per choice. */
    private fun showUpscalerSheet(preference: androidx.preference.ListPreference) {
        val sheet = me.zhanghai.android.files.viewer.audio.KlangSheet(
            requireContext(), R.drawable.video_enhance_icon_24dp, preference.title ?: ""
        )
        sheet.info(getString(R.string.video_settings_upscaler_info))
        val icons = listOf(
            R.drawable.video_upscale_standard_icon_24dp, R.drawable.video_upscale_film_icon_24dp,
            R.drawable.video_upscale_cartoon_icon_24dp, R.drawable.video_upscale_auto_icon_24dp
        )
        val summaries = resources.getStringArray(R.array.video_settings_upscaler_summaries)
        val card = sheet.card(R.drawable.video_enhance_icon_24dp, null)
        val values = preference.entryValues
        preference.entries.forEachIndexed { index, entry ->
            val value = values[index].toString()
            val chosen = value == preference.value
            sheet.row(card, icons.getOrElse(index) { 0 }, entry, summaries.getOrNull(index), sheet.check(chosen)) {
                if (preference.callChangeListener(value)) preference.value = value
                sheet.dialog.dismiss()
            }.isSelected = chosen
        }
        sheet.show()
    }

    /** "Open with other apps" (#497): the row says what is chosen, the dialog what a tick does. */
    private fun bindOpenWith() {
        preferenceScreen.findPreference<Preference>(getString(R.string.pref_key_open_in_other_apps))?.let { row ->
            row.setOnPreferenceClickListener {
                OpenWithDialogFragment().showOnce(this)
                true
            }
            Settings.OPEN_IN_OTHER_APPS.observe(this) { others ->
                val names = resources.getStringArray(R.array.settings_open_in_other_apps_entries)
                val chosen = OpenWith.KINDS.withIndex().filter { it.value.key in others }.map { names[it.index] }
                row.summary = if (chosen.isEmpty()) {
                    getString(R.string.settings_open_in_other_apps_none)
                } else {
                    getString(R.string.settings_open_in_other_apps_some, chosen.joinToString(", "))
                }
            }
        }
    }

    /** The home screen's sections and tiles: the dialogs of the home screen itself; the summary counts the tiles. */
    private fun bindHome() {
        preferenceScreen.findPreference<Preference>(getString(R.string.pref_key_home_customize))
            ?.setOnPreferenceClickListener {
                HomeCustomizeDialogFragment().showOnce(this)
                true
            }
        val tiles = preferenceScreen.findPreference<Preference>(getString(R.string.pref_key_home_hidden_tiles))
            ?: return
        tiles.setOnPreferenceClickListener {
            HomeTilesDialogFragment().showOnce(this)
            true
        }
        for (setting in listOf(Settings.HOME_HIDDEN_TILES, Settings.HOME_EXTRA_TILES)) {
            setting.observe(this) {
                val hidden = Settings.HOME_HIDDEN_TILES.valueCompat
                val extra = Settings.HOME_EXTRA_TILES.valueCompat
                tiles.summary = getString(
                    R.string.settings_home_tiles_summary, HomeTiles.KEYS.count { HomeTiles.isShown(it, hidden, extra) },
                    HomeTiles.KEYS.size
                )
            }
        }
    }

    /**
     * Ordo Video's page: the folders to hide come from the device's videos (read in the background), the summary
     * names the hidden ones; clearing "Continue watching" asks first.
     */
    private fun bindVideo() {
        val hidden = preferenceScreen.findPreference<androidx.preference.MultiSelectListPreference>(
            getString(R.string.pref_key_video_hidden_folders)
        )
        if (hidden != null) {
            hidden.summaryProvider = Preference.SummaryProvider<androidx.preference.MultiSelectListPreference> {
                it.values.map { path ->
                    // The storage root by its name, as in the folder chips (not "0").
                    me.zhanghai.android.files.viewer.video.VideoLibrary.folderName(
                        path, getString(R.string.home_storage_internal), getString(R.string.backup_target_sd)
                    )
                }.sorted().joinToString(", ")
                    .ifEmpty { getString(R.string.video_settings_hidden_folders_none) }
            }
            hidden.isEnabled = false
            val context = requireContext().applicationContext
            // Read while attached: the scan can outlast the page, and getString() then throws (Pixel 9, 14.12.2026).
            val internalName = getString(R.string.home_storage_internal)
            val sdName = getString(R.string.backup_target_sd)
            lifecycleScope.launch {
                val folders = withContext(Dispatchers.IO) {
                    // Every folder with videos, hidden ones included, so a hidden folder can be shown again.
                    me.zhanghai.android.files.viewer.video.VideoLibrary(
                        me.zhanghai.android.files.viewer.video.queryVideos(context), true,
                        java.text.Collator.getInstance(), me.zhanghai.android.files.viewer.video.VideoPrefs.Sort.NAME,
                        internalStorageName = internalName,
                        sdCardName = sdName
                    ).folders.sortedBy { it.name.lowercase() }
                }
                val paths = (folders.map { it.path } + hidden.values).distinct()
                hidden.entries = paths.map { path ->
                    val folder = folders.find { it.path == path }
                    if (folder != null) "${folder.name} (${folder.videos.size})" else path.substringAfterLast('/')
                }.toTypedArray()
                hidden.entryValues = paths.toTypedArray()
                hidden.isEnabled = paths.isNotEmpty()
            }
        }
        preferenceScreen.findPreference<Preference>("video_clear_history")?.setOnPreferenceClickListener {
            com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setMessage(R.string.video_settings_clear_history_confirm)
                .setPositiveButton(R.string.video_settings_clear_history_action) { _, _ ->
                    lifecycleScope.launch {
                        val context = requireContext().applicationContext
                        withContext(Dispatchers.IO) {
                            me.zhanghai.android.files.viewer.video.VideoResumeStore(context).clear()
                            me.zhanghai.android.files.viewer.video.subtitles.SubtitleStore.load(context).clearChoices()
                            me.zhanghai.android.files.viewer.video.picture.PictureAdjustStore.load(context).clear()
                        }
                        android.widget.Toast.makeText(
                            context, R.string.video_settings_clear_history_done, android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            true
        }
    }

    /** Ordo Images' page says how many albums are hidden and lists them below; a tap on one shows it again. */
    private fun bindHiddenAlbums() {
        val choose = preferenceScreen.findPreference<Preference>(getString(R.string.pref_key_gallery_hidden_albums))!!
        choose.setOnPreferenceClickListener {
            HiddenAlbumsDialogFragment().showOnce(this)
            true
        }
        val category = preferenceScreen.findPreference<PreferenceCategory>("pictures_hidden")!!
        Settings.GALLERY_HIDDEN_ALBUMS.observe(this) { stored ->
            val hidden = hiddenGalleryAlbums(stored)
            choose.summary = if (hidden.isEmpty()) getString(R.string.settings_pictures_hidden_none)
            else getString(R.string.settings_pictures_hidden_count, hidden.size)
            while (category.preferenceCount > 1) category.removePreference(category.getPreference(1))
            for ((key, name) in hidden.entries.sortedBy { it.value.lowercase() }) {
                category.addPreference(Preference(category.context).apply {
                    setIcon(R.drawable.visibility_icon_white_24dp)
                    title = albumName(context, name)
                    setSummary(R.string.settings_pictures_show_again)
                    setOnPreferenceClickListener {
                        setGalleryAlbumHidden(key, name, false)
                        true
                    }
                })
            }
            category.tintIcons()
        }
    }

    private fun bindOverview() {
        if (Settings.isNewDesign) {
            // One line each, so that the rows keep one rhythm.
            for ((key, summary) in listOf(
                "section_appearance" to R.string.page_settings_appearance, "section_launcher_icons" to R.string.page_settings_launcher_icons,
                "section_storage" to R.string.page_settings_storage, "section_trash" to R.string.page_settings_trash
            )) preferenceScreen.findPreference<Preference>(key)!!.setSummary(summary)
        }
        fun open(key: String, intent: () -> Intent) {
            preferenceScreen.findPreference<Preference>(key)!!.setOnPreferenceClickListener {
                startActivitySafe(intent())
                true
            }
        }
        SettingsActivity.SECTIONS.forEach { section -> open("section_$section") { SettingsActivity.createIntent(section) } }
        open("link_backup") { BackupActivity::class.createIntent() }
        open("link_ftp_server") { FtpServerActivity::class.createIntent() }
        fun onClick(key: String, action: (android.content.Context) -> Unit) {
            preferenceScreen.findPreference<Preference>(key)!!.setOnPreferenceClickListener {
                action(requireContext())
                true
            }
        }
        onClick("link_rate", RateOrdo::openStore)
        onClick("link_share", RateOrdo::share)
        onClick("link_feedback", RateOrdo::reportIssue)
        open("link_legal") { LegalActivity::class.createIntent() }
        open("link_about") { AboutActivity::class.createIntent() }
        preferenceScreen.findPreference<Preference>("link_about")!!.summary =
            getString(R.string.settings_about_summary, BuildConfig.VERSION_NAME)
    }

    // The model's state can change while this screen is open (a download in the sheet), so it is read on resume.
    private fun bindAiModel() {
        val preference = preferenceScreen.findPreference<Preference>("ai_model") ?: return
        preference.setOnPreferenceClickListener {
            if (childFragmentManager.findFragmentByTag(CommandSheetFragment.TAG) == null) {
                CommandSheetFragment().show(childFragmentManager, CommandSheetFragment.TAG)
            }
            true
        }
        val context = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val design = CommandDesign.current(context)
            val state = withContext(Dispatchers.IO) { CommandModel.state(context, design) }
            preference.summary = when (state) {
                CommandModel.State.Ready -> getString(R.string.settings_ai_model_ready,
                    CommandModel.parts(design).sumOf { it.size }.asFileSize().formatHumanReadable(context))
                is CommandModel.State.Downloading -> getString(R.string.settings_ai_model_downloading,
                    if (state.total > 0) (state.bytes * 100 / state.total).toInt() else 0)
                CommandModel.State.Verifying -> getString(R.string.settings_ai_model_verifying)
                is CommandModel.State.Failed -> getString(R.string.settings_ai_model_failed)
                CommandModel.State.Missing -> getString(R.string.settings_ai_model_missing)
            }
        }
    }

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)

        // Every tappable row gets Ordo's rounded, accent-tinted touch feedback instead of a full-width flash.
        // On sub-pages the first eight icons settle once (scale + fade); with motion off they simply stand.
        listView.addOnChildAttachStateChangeListener(object : RecyclerView.OnChildAttachStateChangeListener {
            override fun onChildViewAttachedToWindow(view: View) {
                if (view.isClickable && view.getTag(R.id.ordo_row_ripple) == null) {
                    view.background = ContextCompat.getDrawable(view.context, R.drawable.ordo_row_ripple)
                    view.setTag(R.id.ordo_row_ripple, true)
                }
                if (section != null) settleIcon(view)
            }

            override fun onChildViewDetachedFromWindow(view: View) {}
        })

        val viewLifecycleOwner = viewLifecycleOwner
        // The following may end up passing the same lambda instance to the observer because it has
        // no capture, and result in an IllegalArgumentException "Cannot add the same observer with
        // different lifecycles" if activity is finished and instantly started again. To work around
        // this, always use an instance method reference.
        // https://stackoverflow.com/a/27524543
        //Settings.THEME_COLOR.observe(viewLifecycleOwner) { CustomThemeHelper.sync() }
        //Settings.MATERIAL_DESIGN_3.observe(viewLifecycleOwner) { CustomThemeHelper.sync() }
        //Settings.NIGHT_MODE.observe(viewLifecycleOwner) { NightModeHelper.sync() }
        //Settings.BLACK_NIGHT_MODE.observe(viewLifecycleOwner) { CustomThemeHelper.sync() }
        Settings.THEME_COLOR.observe(viewLifecycleOwner, this::onThemeColorChanged)
        Settings.MATERIAL_DESIGN_3.observe(viewLifecycleOwner, this::onMaterialDesign3Changed)
        Settings.NIGHT_MODE.observe(viewLifecycleOwner, this::onNightModeChanged)
        Settings.BLACK_NIGHT_MODE.observe(viewLifecycleOwner, this::onBlackNightModeChanged)
        Settings.ACCENT.observe(viewLifecycleOwner, this::onAccentChanged)
        Settings.ACCENT_CUSTOM_COLOR.observe(viewLifecycleOwner, this::onAccentChanged)
        Settings.MUSIC_ACCENT_CUSTOM_COLOR.observe(viewLifecycleOwner, this::onAccentChanged)
        Settings.VIDEO_ACCENT_CUSTOM_COLOR.observe(viewLifecycleOwner, this::onAccentChanged)
        Settings.TEXT_ACCENT_CUSTOM_COLOR.observe(viewLifecycleOwner, this::onAccentChanged)
        Settings.GALLERY_ACCENT_CUSTOM_COLOR.observe(viewLifecycleOwner, this::onAccentChanged)
        Settings.PDF_ACCENT_CUSTOM_COLOR.observe(viewLifecycleOwner, this::onAccentChanged)
        Settings.WALLPAPER_COLORS.observe(viewLifecycleOwner, this::onWallpaperColorsChanged)
        Settings.MUSIC_ACCENT.observe(viewLifecycleOwner, this::onAccentChanged)
        Settings.VIDEO_ACCENT.observe(viewLifecycleOwner, this::onAccentChanged)
        Settings.TEXT_ACCENT.observe(viewLifecycleOwner, this::onAccentChanged)
        Settings.GALLERY_ACCENT.observe(viewLifecycleOwner, this::onAccentChanged)
        Settings.PDF_ACCENT.observe(viewLifecycleOwner, this::onAccentChanged)
        Settings.DESIGN.observe(viewLifecycleOwner, this::onAccentChanged)
        Settings.MUSIC_COVER_COLORS.observe(viewLifecycleOwner, this::onMusicCoverColorsChanged)
    }

    // The mini player picture above redraws with the choice (live preview).
    private fun onMusicCoverColorsChanged(coverColors: Boolean) {
        listView?.adapter?.notifyDataSetChanged()
    }

    private fun onAccentChanged(accent: String) {
        CustomThemeHelper.sync()
        // The swatch row and the "Custom colour" row below it describe one choice: redraw both.
        listView?.adapter?.notifyDataSetChanged()
    }

    private fun onWallpaperColorsChanged(wallpaperColors: Boolean) {
        CustomThemeHelper.sync()
    }

    private fun onThemeColorChanged(themeColor: ThemeColor) {
        CustomThemeHelper.sync()
    }

    private fun onMaterialDesign3Changed(isMaterialDesign3: Boolean) {
        CustomThemeHelper.sync()
    }

    private fun onNightModeChanged(nightMode: NightMode) {
        NightModeHelper.sync()
    }

    private fun onBlackNightModeChanged(blackNightMode: Boolean) {
        CustomThemeHelper.sync()
    }

    private fun settleIcon(row: View) {
        if (!Motion.any || iconSettleCount >= ICON_SETTLE_MAX) return
        val icon = row.findViewById<ImageView>(android.R.id.icon) ?: return
        if (icon.visibility != View.VISIBLE || icon.drawable == null) return
        if (icon.getTag(R.id.on_first_sight) != null) return
        val delay = iconSettleCount * ICON_SETTLE_STAGGER_MS
        iconSettleCount++
        icon.setTag(R.id.on_first_sight, true)
        icon.alpha = 0f
        icon.scaleX = 0.85f
        icon.scaleY = 0.85f
        icon.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setStartDelay(delay)
            .setDuration(ICON_SETTLE_DURATION_MS)
            .setInterpolator(EMPHASIZED)
            .start()
    }

    override fun onResume() {
        super.onResume()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Refresh locale preference summary because we aren't notified for an external change
            // between system default and the locale that's the current system default.
            localePreference?.notifyChanged()
        }
        if (section == SettingsActivity.SECTION_AI) bindAiModel()
        if (section == SettingsActivity.SECTION_VIDEO) bindVideoBackPip()
    }

    /** The "on Back" switch needs picture-in-picture; the user may switch it off for Ordo in the system settings. */
    private fun bindVideoBackPip() {
        val preference = preferenceScreen.findPreference<Preference>(getString(R.string.pref_key_video_back_pip))
            ?: return
        val availability = VideoBackground.pipAvailability(requireContext())
        preference.isEnabled = availability == PipAvailability.AVAILABLE
        preference.setSummary(
            when (availability) {
                PipAvailability.AVAILABLE -> R.string.video_settings_back_pip_summary
                PipAvailability.UNSUPPORTED -> R.string.video_settings_back_pip_unsupported
                PipAvailability.DISABLED_FOR_APP -> R.string.video_settings_back_pip_denied
            }
        )
    }

    companion object {
        // @see PreferenceFragmentCompat.DIALOG_FRAGMENT_TAG
        private const val DIALOG_FRAGMENT_TAG = "androidx.preference.PreferenceFragment.DIALOG"
        private const val ICON_SETTLE_MAX = 8
        private const val ICON_SETTLE_STAGGER_MS = 30L
        private const val ICON_SETTLE_DURATION_MS = 240L
        private val EMPHASIZED = PathInterpolator(0.2f, 0f, 0f, 1f)
    }
}

/**
 * The symbols of settings rows are white vectors; without a tint they vanish on the light theme. Pictures drawn in code
 * (night mode, black night mode) keep their own colours.
 */
fun PreferenceGroup.tintIcons() {
    val color = context.getColorByAttr(androidx.appcompat.R.attr.colorControlNormal)
    for (i in 0 until preferenceCount) {
        val preference = getPreference(i)
        if (preference is PreferenceGroup) {
            preference.tintIcons()
            continue
        }
        val icon = preference.icon ?: continue
        if (icon is VectorDrawable || icon is VectorDrawableCompat) {
            preference.icon = icon.mutate().apply { setTint(color) }
        }
    }
}

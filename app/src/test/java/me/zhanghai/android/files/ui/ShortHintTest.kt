/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.ShortHintBinding
import me.zhanghai.android.files.design.asPageHint
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.GraphicsMode

/** Actual Android text layout. A one-line ellipsis would also have lineCount == 1, so check the entire line. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShortHintTest {
    private fun View.layoutAt(dp: Int) {
        measure(View.MeasureSpec.makeMeasureSpec(context.dpToDimensionPixelSize(dp), View.MeasureSpec.EXACTLY), 0)
        layout(0, 0, measuredWidth, measuredHeight)
    }

    @Test
    fun shortInstructionsFitAt360dpInAllTwelveLanguages() {
        useRobolectricApplication()
        val problems = mutableListOf<String>()
        for (locale in listOf("en", "de", "bn", "es", "fr", "hi", "in", "ja", "pt", "ru", "zh-rCN", "zh-rTW")) {
            RuntimeEnvironment.setQualifiers("$locale-w360dp-h780dp-xxhdpi")
            RuntimeEnvironment.setFontScale(1f)
            val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_MaterialFiles_Material3)
            fun check(view: TextView, lines: Int = 1) {
                val layout = view.layout
                if (view.lineCount !in 1..lines || layout.getLineEnd(view.lineCount - 1) != view.text.length ||
                    (0 until view.lineCount).any { layout.getEllipsisCount(it) > 0 }) {
                    problems += "$locale ${view.width / 3} dp, ${view.lineCount} lines: ${view.text}"
                }
            }
            val hint = ShortHintBinding.inflate(LayoutInflater.from(context))
            for (id in listOf(R.string.ai_command_short, R.string.ai_setup_short, R.string.ai_ram_short,
                R.string.ai_space_short, R.string.ai_device_short, R.string.image_editor_ai_upscale_short,
                R.string.home_customize_short, R.string.home_tiles_short, R.string.open_with_short)) {
                hint.showHint(id, "Details")
                // Even the narrower customization dialogs have room for the info target.
                hint.root.layoutAt(254)
                check(hint.subtitleText)
                assertEquals(context.dpToDimensionPixelSize(48), hint.hintInfo.width)
                assertEquals(context.dpToDimensionPixelSize(48), hint.hintInfo.height)
            }
            hint.showHint(R.string.image_editor_ai_erase_short, "Details", context.getString(R.string.image_editor_ai_quality))
            hint.root.layoutAt(328)
            check(hint.subtitleText)
            check(hint.hintStatus)
            for ((full, short) in listOf(
                R.string.page_storages_hint to R.string.page_storages_short,
                R.string.page_bookmarks_hint to R.string.page_bookmarks_short
            )) {
                val page = TextView(context)
                page.asPageHint(full, short, empty = true)
                assertEquals(context.getString(full), page.text)
                page.asPageHint(full, short, empty = false)
                page.layoutAt(360)
                check(page)
                assertEquals(context.getString(full), page.contentDescription)
            }
            fun fit(dp: Int, sp: Int, vararg labels: Int, lines: Int = 1) {
                for (id in labels) {
                    val text = TextView(context)
                    text.textSize = sp.toFloat()
                    text.text = when (id) {
                        R.string.audio_sound_highs_found -> context.getString(id, 16.5)
                        R.string.headphones_correction_more -> context.getString(id, 30, 1234)
                        else -> context.getString(id)
                    }
                    text.layoutAt(dp)
                    check(text, lines)
                }
            }
            // Remaining column beside the file sizes and chevron, or beside Reset in the equalizer.
            fit(110, 12, R.string.analysis_mine_short, R.string.analysis_system_short, R.string.analysis_free_short,
                R.string.analysis_thumbnails_short)
            fit(145, 12, R.string.audio_sound_curve_hint, R.string.music_curve_hint, R.string.video_look_curve_hint)
            fit(174, 12, R.string.audio_sound_highs_found, R.string.audio_sound_highs_none)
            fit(225, 12, R.string.video_audio_sync_summary)
            fit(276, 12, R.string.video_subtitles_bitmap_note, R.string.video_subtitles_delay_text_only,
                R.string.video_picture_adjust_not_remembered, R.string.video_picture_adjust_unavailable,
                R.string.video_picture_deinterlace_detected_interlaced, R.string.video_picture_deinterlace_detected_progressive,
                R.string.video_picture_deinterlace_detected_unknown, R.string.video_sound_own_settings, R.string.video_sound_isolate_idle,
                R.string.audio_sound_bypassed, R.string.analysis_map_hint,
                R.string.analysis_files_subtitle, R.string.analysis_treemap_subtitle)
            fit(250, 14, R.string.image_editor_hint_tap, R.string.image_editor_hint_erase, R.string.image_editor_hint_curves,
                R.string.image_editor_hint_area, R.string.image_editor_hint_area_brush, R.string.image_editor_hint_heal)
            fit(296, 14, R.string.image_editor_add_local_hint, R.string.text_editor_rows_more,
                R.string.settings_accent_custom_note, R.string.colour_world_text, R.string.colour_world_enter_hint,
                R.string.launcher_icons_info, R.string.cast_effects_note, R.string.headphones_correction_more)
            fit(174, 12, R.string.audio_sound_normalization_summary, R.string.audio_sound_headphones_summary,
                R.string.audio_sound_bit_perfect_summary, R.string.audio_sound_bit_perfect_song_not,
                R.string.audio_sound_quiet_summary, R.string.video_subtitles_style_system_summary,
                R.string.video_subtitles_style_file_summary,
                R.string.headphones_virtual_surround_summary, R.string.headphones_entry_summary,
                R.string.video_look_isolate_summary, R.string.video_sound_dialog_summary, R.string.video_sound_level_summary,
                R.string.video_sound_isolate_summary, lines = 2)
            fit(276, 12, R.string.audio_sound_highs_summary, R.string.headphones_calibration_summary,
                R.string.headphones_correction_summary, R.string.video_sound_understand_summary,
                R.string.video_look_understand_summary, lines = 2)
            fit(223, 14, R.string.settings_section_appearance_summary, R.string.settings_section_launcher_icons_summary, lines = 2)
            fit(324, 12, R.string.image_editor_ai_unsupported)
            // Summary beside a preference icon and switch in the narrower design.
            fit(186, 14, R.string.video_settings_g_hold_summary, R.string.video_settings_ambient_gamma_summary,
                R.string.video_settings_remember_brightness_summary,
                R.string.video_settings_camera_names_summary, R.string.video_settings_pip_summary,
                R.string.video_settings_back_pip_summary, R.string.video_settings_back_pip_unsupported,
                R.string.video_settings_back_pip_denied, R.string.video_settings_subtitles_auto_summary,
                R.string.video_settings_subtitle_slow_down_summary, R.string.video_settings_subtitle_sounds_summary,
                R.string.video_settings_subtitle_speaker_colors_summary, R.string.settings_music_cover_colors_on,
                R.string.settings_music_cover_colors_off, R.string.settings_wallpaper_colors_summary,
                R.string.launcher_music_summary, R.string.launcher_images_summary, R.string.launcher_video_summary,
                R.string.launcher_text_summary, R.string.launcher_pdf_summary, lines = 2)
        }
        assertEquals(problems.joinToString("\n"), 0, problems.size)
    }

    @Test
    fun largeTypeCanWrapBesideTheInfoButton() {
        useRobolectricApplication()
        RuntimeEnvironment.setQualifiers("de-w360dp-h780dp-xxhdpi")
        RuntimeEnvironment.setFontScale(2f)
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_MaterialFiles_Material3)
        val hint = ShortHintBinding.inflate(LayoutInflater.from(context))
        val full = context.getString(R.string.ai_subtitle)
        hint.showHint(R.string.ai_command_short, full)
        hint.root.layoutAt(318)
        assertTrue(hint.subtitleText.lineCount > 1)
        assertEquals(full, hint.subtitleText.contentDescription)
        assertEquals(context.dpToDimensionPixelSize(48), hint.hintInfo.width)
    }
}

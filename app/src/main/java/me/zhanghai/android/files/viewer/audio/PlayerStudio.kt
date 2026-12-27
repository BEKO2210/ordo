/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.content.Context
import android.content.res.ColorStateList
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import com.google.android.material.button.MaterialButton
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.AudioPlayerActivityBinding
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.KindTone
import me.zhanghai.android.files.design.OrbDrawable
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/**
 * The music player's new look. Its layout (audio_player_studio) carries the ids of the classic one, so [AudioPlayerActivity]
 * drives both through the same binding; here is only what the classic player does not have: the glow and the size of the
 * cover, the glass, the orb and the buttons that left the toolbar.
 */
internal class PlayerStudio(private val binding: AudioPlayerActivityBinding) {
    private val context: Context = binding.root.context
    private val glow = binding.root.findViewById<CoverGlowView>(R.id.coverGlow)
    private val playingFrom = binding.root.findViewById<TextView>(R.id.playingFrom)
    private val waveform = binding.seekBar as WaveformSeekSlider
    val queuePill: MaterialButton = binding.root.findViewById(R.id.queueChip)
    val lyricsPill: MaterialButton = binding.root.findViewById(R.id.lyricsChip)

    init {
        binding.root.findViewById<View>(R.id.transport).background = GlassDrawable(context, context.dpToDimension(42f))
        // The same entries as in the classic toolbar: the menu keeps their actions, the buttons only stand elsewhere.
        for (id in listOf(R.id.actionCast, R.id.actionOutput, R.id.actionSound)) {
            binding.toolbar.menu.findItem(id).isVisible = false
            binding.root.findViewById<View>(id).apply {
                setOnClickListener { binding.toolbar.menu.performIdentifierAction(id, 0) }
                springOnTouch()
            }
        }
        listOf(queuePill, lyricsPill, binding.playPause, binding.previous, binding.next, binding.shuffle, binding.repeat)
            .forEach { it.springOnTouch() }
        ViewCompat.setAccessibilityHeading(binding.title, true)
        if (context.resources.configuration.fontScale > LARGE_FONT) stackDock()
    }

    /** Large letters need the full width for each pill. */
    private fun stackDock() {
        val dock = binding.root.findViewById<LinearLayout>(R.id.dock)
        dock.orientation = LinearLayout.VERTICAL
        for (pill in dock.children) {
            pill.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }

    /** The song: its bars, and its album above the cover, which then need not stand beside the artist as well. */
    fun showSong(mediaId: String?, artist: CharSequence, album: CharSequence?) {
        waveform.song = mediaId.orEmpty()
        playingFrom.isVisible = !album.isNullOrBlank()
        if (album.isNullOrBlank()) return
        playingFrom.text = context.getString(R.string.music_playing_from, album)
        binding.artist.text = artist
    }

    fun setPlaying(playing: Boolean) {
        glow.breathing = playing
    }

    fun setCasting(@ColorInt color: Int) {
        ImageViewCompat.setImageTintList(
            binding.root.findViewById<ImageButton>(R.id.actionCast), ColorStateList.valueOf(color)
        )
    }

    fun applyColors(@ColorInt accent: Int) {
        glow.color = accent
        binding.playPause.background = OrbDrawable(context, orbTone(accent), glow = true)
    }

    /** The cover takes what the controls leave of the height, so that nothing needs scrolling at the usual letter size. */
    fun coverSize(): Int {
        val pane = binding.artworkContainer.parent as ViewGroup
        val minimum = context.resources.getDimensionPixelSize(R.dimen.audio_player_artwork_min_size)
        val width = pane.width - pane.paddingLeft - pane.paddingRight - 2 * context.dpToDimensionPixelSize(COVER_INSET_DP)
        val scroll = binding.root.findViewById<View>(R.id.studioScroll)
        val controls = if (pane.parent === scroll) {
            pane.children.filter { it !== binding.artworkContainer && it.isVisible }.sumOf {
                val margins = it.layoutParams as ViewGroup.MarginLayoutParams
                it.height + margins.topMargin + margins.bottomMargin
            }
        } else 2 * context.dpToDimensionPixelSize(SPLIT_INSET_DP)
        val height = scroll.height - pane.paddingTop - pane.paddingBottom - controls
        return minOf(width, height).coerceAtLeast(minimum)
    }

    companion object {
        private const val LARGE_FONT = 1.3f
        private const val COVER_INSET_DP = 21
        private const val SPLIT_INSET_DP = 13

        fun orbTone(@ColorInt accent: Int) = KindTone(
            ColorUtils.blendARGB(accent, 0xFFFFFFFF.toInt(), 0.22f), ColorUtils.blendARGB(accent, 0xFF000000.toInt(), 0.12f)
        )
    }
}

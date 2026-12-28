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
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import androidx.core.widget.TextViewCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.AudioPlayerActivityBinding
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/**
 * The music player's new look. Its layout (audio_player_studio) carries the ids of the classic one, so [AudioPlayerActivity]
 * drives both through the same binding; here is only what the classic player does not have: the size of the cover, the neutral
 * play button and the buttons that left the toolbar.
 */
internal class PlayerStudio(private val binding: AudioPlayerActivityBinding) {
    private val context: Context = binding.root.context
    private val playingFrom = binding.root.findViewById<TextView>(R.id.playingFrom)
    private val heart = binding.root.findViewById<ImageButton>(R.id.actionFavorite)
    private val scroll = binding.root.findViewById<View>(R.id.studioScroll)
    private val coverPane = binding.artworkContainer.parent as ViewGroup
    /** The cover stands beside the controls and not above them. */
    private val isSplit = coverPane.parent !== scroll
    /** A phone on its side has no line to spare for the album: it stays beside the artist. */
    private val namesAlbumAbove = !isSplit || context.resources.configuration.screenHeightDp >= 480
    val queuePill: MaterialButton = binding.root.findViewById(R.id.queueChip)
    val lyricsPill: MaterialButton = binding.root.findViewById(R.id.lyricsChip)

    init {
        // The same entries as in the classic toolbar: the menu keeps their actions, the buttons only stand elsewhere.
        for (id in listOf(R.id.actionFavorite, R.id.actionCast, R.id.actionSound)) {
            binding.toolbar.menu.findItem(id).isVisible = false
            binding.root.findViewById<View>(id).setOnClickListener { binding.toolbar.menu.performIdentifierAction(id, 0) }
        }
        // One entry for every place the music can go to: the sheet behind it offers the system's outputs as well.
        binding.toolbar.menu.findItem(R.id.actionOutput).isVisible = false
        // Down, not away: the music plays on in the mini player.
        binding.toolbar.setNavigationIcon(R.drawable.expand_more_icon_24dp)
        if (context.resources.configuration.smallestScreenWidthDp >= 600) {
            binding.artist.textSize = 22f
            for (view in listOf(binding.shuffle, binding.previous, binding.next, binding.repeat, heart)) {
                view.scaleX = TABLET_SIGNS
                view.scaleY = TABLET_SIGNS
            }
        }
        binding.playPause.springOnTouch()
        ViewCompat.setAccessibilityHeading(binding.title, true)
        // The artist's name leads to the artist: a target of 48 dp that takes no more room than its line.
        binding.artist.apply {
            minHeight = context.dpToDimensionPixelSize(48)
            (layoutParams as ViewGroup.MarginLayoutParams).run {
                topMargin = -context.dpToDimensionPixelSize(9)
                bottomMargin = -context.dpToDimensionPixelSize(12)
            }
            setBackgroundResource(R.drawable.music_row_press)
            asButton()
        }
        val side = context.resources.getDimensionPixelSize(if (isSplit) R.dimen.phi_21 else R.dimen.music_player_side)
        binding.toolbar.alignButtons(side, startAirDp = 16, endAirDp = 12)
        if (context.resources.configuration.fontScale > LARGE_FONT) stackDock()
    }

    /** Large letters need the full width for each button. */
    private fun stackDock() {
        val dock = binding.root.findViewById<LinearLayout>(R.id.dock)
        dock.orientation = LinearLayout.VERTICAL
        for (button in dock.children.filterIsInstance<MaterialButton>()) {
            button.layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, context.dpToDimensionPixelSize(56)
            )
            button.iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
        }
    }

    /** The song: its bars, and its album above the cover, which then need not stand beside the artist as well. */
    fun showSong(mediaId: String?, artist: CharSequence, album: CharSequence?, onArtist: (() -> Unit)?) {
        (binding.seekBar as WaveformSeekSlider).song = mediaId.orEmpty()
        binding.artist.setOnClickListener(onArtist?.let { open -> View.OnClickListener { open() } })
        binding.artist.isClickable = onArtist != null
        binding.artist.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, if (onArtist != null) R.drawable.arrow_end_icon_white_24dp else 0, 0)
        playingFrom.isVisible = namesAlbumAbove && !album.isNullOrBlank()
        if (!playingFrom.isVisible) return
        playingFrom.text = context.getString(R.string.music_playing_from, album)
        binding.artist.text = artist
    }

    fun showFavorite(offered: Boolean, favorite: Boolean) {
        binding.toolbar.menu.findItem(R.id.actionFavorite)?.isVisible = false
        heart.isVisible = offered
        heart.setImageResource(if (favorite) R.drawable.favorite_icon_white_24dp else R.drawable.favorite_border_icon_white_24dp)
        heart.contentDescription =
            context.getString(if (favorite) R.string.music_favorite_remove else R.string.music_favorite_add)
    }

    /** The small row in the player's quiet text colour, which was measured on its backdrop; only casting shows the accent. */
    fun setQuietColor(@ColorInt color: Int) {
        playingFrom.setTextColor(color)
        TextViewCompat.setCompoundDrawableTintList(binding.artist, ColorStateList.valueOf(color))
        for (button in binding.root.findViewById<LinearLayout>(R.id.dock).children.filterIsInstance<MaterialButton>()) {
            button.setTextColor(color)
            button.iconTint = ColorStateList.valueOf(if (casting && button.id == R.id.actionCast) accent else color)
        }
        quiet = color
    }

    private var casting = false
    private var quiet = 0
    private var accent = 0

    fun setCasting(casting: Boolean) {
        this.casting = casting
        setQuietColor(quiet)
    }

    /** The accent marks what is played and what is switched on; everything to press stays neutral. */
    fun applyColors(@ColorInt accent: Int) {
        this.accent = accent
        if (casting) setQuietColor(quiet)
        binding.outputBadge.setTextColor(accent)
        ViewCompat.setBackgroundTintList(binding.playPause, null)
        ImageViewCompat.setImageTintList(
            binding.playPause, ContextCompat.getColorStateList(context, R.color.music_on_play)
        )
        val ink = MaterialColors.getColor(binding.root, com.google.android.material.R.attr.colorOnSurface)
        binding.seekBar.trackInactiveTintList = ColorStateList.valueOf(ColorUtils.setAlphaComponent(ink, 0x80))
    }

    /** The cover takes what the controls leave of the height, so that nothing needs scrolling at the usual letter size. */
    fun coverSize(): Int {
        val minimum = context.resources.getDimensionPixelSize(R.dimen.audio_player_artwork_min_size)
        val width = coverPane.width - coverPane.paddingLeft - coverPane.paddingRight
        val controls = if (isSplit) 0 else {
            coverPane.children.filter { it !== binding.artworkContainer && it.visibility != View.GONE }.sumOf {
                val params = it.layoutParams as LinearLayout.LayoutParams
                it.height + params.topMargin + params.bottomMargin
            }
        }
        val height = scroll.height - coverPane.paddingTop - coverPane.paddingBottom - controls
        return minOf(width, height).coerceAtLeast(minimum)
    }

    companion object {
        private const val LARGE_FONT = 1.3f
        private const val TABLET_SIGNS = 1.3f

        /** The one calm tone behind the player and an album: the cover's hue, deep in the dark and pale in the light. */
        @ColorInt
        fun tone(@ColorInt cover: Int, isLight: Boolean): Int {
            val hsl = FloatArray(3).also { ColorUtils.colorToHSL(cover, it) }
            hsl[1] = hsl[1].coerceAtMost(if (isLight) 0.38f else 0.34f)
            hsl[2] = if (isLight) 0.90f else 0.15f
            return ColorUtils.HSLToColor(hsl)
        }
    }
}

/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import me.zhanghai.android.files.R
import me.zhanghai.android.files.coil.SongCover
import me.zhanghai.android.files.databinding.MusicStartBinding
import me.zhanghai.android.files.databinding.MusicStartCoverBinding
import me.zhanghai.android.files.databinding.MusicStartRecentBinding
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.KindTone
import me.zhanghai.android.files.design.OrbDrawable
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.design.clipToRoundRect
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/**
 * What stands above the songs in the new design: the song to go on with, four ways into the library and the newest covers.
 * It only shows and reports taps; what they do stays in [MusicLauncherActivity].
 */
internal class MusicStart(private val context: Context, private val listener: Listener) {
    interface Listener {
        fun onOpenLast()
        fun onPlayLast()
        fun onOpenTile(tile: Tile)
        fun onPlayRecent(songs: List<MusicSong>, index: Int)
        fun onRecentMenu(anchor: View, song: MusicSong)
    }

    enum class Tile { FAVORITES, ALBUMS, ARTISTS, PLAYLISTS }

    /** The song on the card. [leftMs] is what remains of it, null when nobody knows. */
    data class Last(
        val title: CharSequence, val artist: CharSequence, val art: Any?, val coverName: String?, val showPlay: Boolean,
        val leftMs: Long?
    )

    private var top: MusicStartBinding? = null
    private var shownArt: Any? = null
    private val covers = CoverAdapter()

    var last: Last? = null
        set(value) {
            if (field == value) return
            field = value
            showLast()
        }

    var songs: List<MusicSong> = emptyList()
        set(value) {
            val newest = recentlyAdded(value)
            if (field == newest) return
            field = newest
            covers.notifyDataSetChanged()
        }

    fun createTop(parent: ViewGroup): MusicStartBinding =
        MusicStartBinding.inflate(LayoutInflater.from(context), parent, false).also { binding ->
            binding.hero.clipToRoundRect(context.resources.getDimension(R.dimen.music_cover_radius))
            binding.hero.setOnClickListener { listener.onOpenLast() }
            binding.hero.springOnTouch()
            binding.hero.asButton()
            val orange = StudioTone.ORANGE.tone()
            binding.heroLabel.setTextColor(ColorUtils.blendARGB(orange.light, 0xFFFFFFFF.toInt(), 0.2f))
            binding.heroPlay.background = OrbDrawable(context, orange, glow = true)
            binding.heroPlay.setColorFilter(ICON_ON_ORB)
            binding.heroPlay.setOnClickListener { listener.onPlayLast() }
            binding.heroPlay.springOnTouch()
            tile(binding.tileFavorites, StudioTone.RED, R.drawable.favorite_icon_white_24dp, Tile.FAVORITES)
            tile(binding.tileAlbums, StudioTone.VIOLET, R.drawable.album_icon_white_24dp, Tile.ALBUMS)
            tile(binding.tileArtists, StudioTone.CYAN, R.drawable.person_icon_white_24dp, Tile.ARTISTS)
            tile(binding.tilePlaylists, StudioTone.GREEN, R.drawable.queue_music_icon_white_24dp, Tile.PLAYLISTS)
            // The tile only has room for the short word.
            binding.tilePlaylists.contentDescription = context.getString(R.string.music_nav_playlists)
        }

    /** The list may hold more than one of these views for a moment; the one bound last is the one on screen. */
    fun bindTop(binding: MusicStartBinding, side: Int) {
        if (top !== binding) {
            top = binding
            shownArt = null
        }
        binding.root.setPaddingRelative(side, binding.root.paddingTop, side, binding.root.paddingBottom)
        showLast()
    }

    private fun tile(view: LinearLayout, tone: StudioTone, @DrawableRes icon: Int, tile: Tile) {
        val colours = tone.tone()
        view.background = GlassDrawable(context, glow = colours.deep)
        (view.getChildAt(0) as ImageView).setImageDrawable(
            OrbDrawable(context, KindTone(ColorUtils.blendARGB(colours.light, colours.deep, 0.35f), colours.deep),
                AppCompatResources.getDrawable(context, icon))
        )
        view.setOnClickListener { listener.onOpenTile(tile) }
        view.springOnTouch()
        view.asButton()
    }

    fun createRecent(parent: ViewGroup): MusicStartRecentBinding =
        MusicStartRecentBinding.inflate(LayoutInflater.from(context), parent, false).also {
            it.recentCovers.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            it.recentCovers.adapter = covers
        }

    /** [side]: the page's margin, 13 dp on phones, none where the whole column is already set in. */
    fun bindRecent(binding: MusicStartRecentBinding, side: Int) {
        val text = if (side == 0) 0 else side + context.dpToDimensionPixelSize(5)
        binding.recentTitle.setPaddingRelative(text, 0, text, 0)
        binding.songsTitle.setPaddingRelative(text, 0, text, 0)
        binding.recentCovers.setPaddingRelative(side, 0, side, 0)
    }

    private fun showLast() {
        val binding = top ?: return
        val last = last
        binding.hero.isVisible = last != null
        arrangeTiles(binding, beside = binding.root.orientation == LinearLayout.HORIZONTAL && last != null)
        if (last == null) return
        binding.heroTitle.text = last.title
        binding.heroInfo.text = last.leftMs?.let {
            context.getString(
                R.string.audio_player_artist_album_format, last.artist,
                context.getString(R.string.music_time_left, formatSongTime(it))
            )
        } ?: last.artist
        binding.hero.contentDescription = context.getString(R.string.music_now_playing, last.title, last.artist)
        binding.heroPlay.setImageResource(if (last.showPlay) R.drawable.play_icon_24dp else R.drawable.pause_icon_24dp)
        binding.heroPlay.contentDescription =
            context.getString(if (last.showPlay) R.string.audio_player_play else R.string.audio_player_pause)
        val art = last.art ?: last.coverName ?: ""
        if (art == shownArt) return
        shownArt = art
        binding.heroCover.loadCover(
            last.art, MusicPlaceholderDrawable(context, last.coverName, R.drawable.audio_icon_white_24dp)
        )
    }

    /** Four in a row; two over two beside the card and with large letters. */
    private fun arrangeTiles(binding: MusicStartBinding, beside: Boolean) {
        val stacked = beside || context.resources.configuration.fontScale > LARGE_FONT
        binding.tiles.orientation = if (stacked) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        for (pair in listOf(binding.tilesFirst, binding.tilesSecond)) {
            pair.layoutParams = if (stacked) {
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            } else {
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            }
        }
    }

    private inner class CoverAdapter : RecyclerView.Adapter<CoverHolder>() {
        override fun getItemCount(): Int = songs.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CoverHolder =
            CoverHolder(MusicStartCoverBinding.inflate(LayoutInflater.from(context), parent, false)).also { holder ->
                holder.binding.art.root.radius = context.resources.getDimension(R.dimen.music_cover_radius)
                holder.binding.art.root.strokeWidth = context.dpToDimension(1f).toInt()
                holder.binding.art.root.strokeColor = 0x24FFFFFF
                holder.binding.root.springOnTouch()
                holder.binding.root.asButton()
            }

        override fun onBindViewHolder(holder: CoverHolder, position: Int) {
            val song = songs[position]
            holder.binding.apply {
                title.text = song.title
                info.text = song.artist ?: context.getString(R.string.audio_player_unknown_artist)
                art.cover.loadCover(
                    SongCover(song.path, song.artUri, song.dateModifiedMs, song.sizeBytes),
                    MusicPlaceholderDrawable(context, song.title, R.drawable.audio_icon_white_24dp)
                )
                root.setOnClickListener { listener.onPlayRecent(songs, songs.indexOf(song)) }
                root.setOnLongClickListener {
                    listener.onRecentMenu(it, song)
                    true
                }
            }
        }
    }

    private class CoverHolder(val binding: MusicStartCoverBinding) : RecyclerView.ViewHolder(binding.root)

    private companion object {
        const val LARGE_FONT = 1.3f
        const val ICON_ON_ORB = 0xFF2A0E02.toInt()
    }
}

/** The newest songs, one per album, so the row shows different covers; songs without an album stand for themselves. */
internal fun recentlyAdded(songs: List<MusicSong>, limit: Int = 12): List<MusicSong> =
    songs.sortedByDescending { it.dateAddedMs }.distinctBy { if (it.album == null) it.path else it.albumId }.take(limit)

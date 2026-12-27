/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.content.Context
import android.graphics.Rect
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.children
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import me.zhanghai.android.files.R
import me.zhanghai.android.files.coil.SongCover
import me.zhanghai.android.files.databinding.MusicStartBinding
import me.zhanghai.android.files.databinding.MusicStartCoverBinding
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.ui.WordBreaks

/**
 * What stands above the songs in the new design: the newest covers and, where the tabs do not fit side by side, a plain list of
 * the ways into the library. It only shows and reports taps; what they do stays in [MusicLauncherActivity].
 */
internal class MusicStart(private val context: Context, private val listener: Listener) {
    interface Listener {
        fun onOpenArea(area: Area)
        fun onPlayRecent(songs: List<MusicSong>, index: Int)
        fun onRecentMenu(anchor: View, song: MusicSong)
    }

    enum class Area { FAVORITES, ALBUMS, ARTISTS, PLAYLISTS, FOLDERS }

    private val covers = CoverAdapter()

    var songs: List<MusicSong> = emptyList()
        set(value) {
            val newest = recentlyAdded(value)
            if (field == newest) return
            field = newest
            covers.notifyDataSetChanged()
        }

    fun createTop(parent: ViewGroup): MusicStartBinding =
        MusicStartBinding.inflate(LayoutInflater.from(context), parent, false).also { binding ->
            binding.recentCovers.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
            binding.recentCovers.adapter = covers
            binding.recentCovers.addItemDecoration(SideAir)
            binding.recentCovers.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = hideCutNames(recyclerView)
            })
            binding.recentCovers.addOnLayoutChangeListener { list, _, _, _, _, _, _, _, _ -> hideCutNames(list as RecyclerView) }
            // The order of the layout's rows; the wide layout has none.
            binding.areas?.children?.forEachIndexed { index, view ->
                view.setOnClickListener { listener.onOpenArea(Area.entries[index]) }
                view.asButton()
                WordBreaks.keepWordsWhole(view as TextView)
            }
        }

    /** [side]: the page's margin on phones, none where the whole column is already set in. */
    fun bindTop(binding: MusicStartBinding, side: Int) {
        binding.recentTitle.setPaddingRelative(side, 0, side, 0)
        SideAir.side = side
        binding.recentCovers.invalidateItemDecorations()
        binding.areas?.children?.forEach { it.setPaddingRelative(side, 0, side, 0) }
    }

    /** A cover that peeks in shows only its picture: half a word says nothing. */
    private fun hideCutNames(list: RecyclerView) {
        for (child in list.children) {
            val seen = (minOf(child.right, list.width) - maxOf(child.left, 0)) / child.width.coerceAtLeast(1).toFloat()
            val alpha = ((seen - 0.8f) / 0.2f).coerceIn(0f, 1f)
            child.findViewById<View>(R.id.title).alpha = alpha
            child.findViewById<View>(R.id.info).alpha = alpha
        }
    }

    private inner class CoverAdapter : RecyclerView.Adapter<CoverHolder>() {
        override fun getItemCount(): Int = songs.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CoverHolder =
            CoverHolder(MusicStartCoverBinding.inflate(LayoutInflater.from(context), parent, false)).also { holder ->
                holder.binding.art.root.radius = context.resources.getDimension(R.dimen.music_cover_radius)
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

    // The page's margin as part of the first and last cover: with padding the strip would fade before the screen's edge.
    private object SideAir : RecyclerView.ItemDecoration() {
        var side = 0

        override fun getItemOffsets(outRect: Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
            val position = parent.getChildAdapterPosition(view)
            val start = if (position == 0) side else 0
            val end = if (position == state.itemCount - 1) side else 0
            val rtl = parent.layoutDirection == View.LAYOUT_DIRECTION_RTL
            outRect.set(if (rtl) end else start, 0, if (rtl) start else end, 0)
        }
    }

    private class CoverHolder(val binding: MusicStartCoverBinding) : RecyclerView.ViewHolder(binding.root)
}

/** The newest songs, one per album, so the row shows different covers; songs without an album stand for themselves. */
internal fun recentlyAdded(songs: List<MusicSong>, limit: Int = 12): List<MusicSong> =
    songs.sortedByDescending { it.dateAddedMs }.distinctBy { if (it.album == null) it.path else it.albumId }.take(limit)

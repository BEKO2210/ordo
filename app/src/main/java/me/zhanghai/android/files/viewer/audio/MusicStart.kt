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
import android.widget.LinearLayout
import androidx.core.view.children
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import me.zhanghai.android.files.R
import me.zhanghai.android.files.coil.SongCover
import me.zhanghai.android.files.databinding.MusicStartBinding
import me.zhanghai.android.files.databinding.MusicStartCoverBinding
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.util.dpToDimensionPixelSize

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

    /** In the order of the layout's tiles. */
    enum class Area { FAVORITES, PLAYLISTS, ALBUMS, ARTISTS, RECENT, FOLDERS }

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
            // The wide layout has none.
            val pairs = binding.areas?.children.orEmpty().map { it as LinearLayout }
            pairs.flatMap { it.children }.forEachIndexed { index, view ->
                view.setOnClickListener { listener.onOpenArea(Area.entries[index]) }
                view.asButton()
            }
            if (context.resources.configuration.fontScale > LARGE_FONT) pairs.forEach(::stack)
        }

    /** Large letters need the full width for each name. */
    private fun stack(pair: LinearLayout) {
        pair.orientation = LinearLayout.VERTICAL
        for (tile in pair.children) tile.layoutParams = tile.layoutParams.apply { width = ViewGroup.LayoutParams.MATCH_PARENT }
    }

    /** [side]: the page's margin on phones, none where the whole column is already set in. */
    fun bindTop(binding: MusicStartBinding, side: Int) {
        binding.recentTitle.setPaddingRelative(side, 0, side, 0)
        SideAir.side = side
        binding.recentCovers.invalidateItemDecorations()
        binding.areas?.setPaddingRelative(side, 0, side, 0)
    }

    /** Whole covers beside each other with their names, and a glimpse of the next one. */
    private fun coverSize(width: Int): Int {
        val gap = context.resources.getDimensionPixelSize(R.dimen.phi_13)
        val room = width - SideAir.side - context.dpToDimensionPixelSize(PEEK_DP)
        val count = (room / (context.resources.getDimensionPixelSize(R.dimen.music_recent_size) + gap)).coerceAtLeast(2)
        return room / count - gap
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
        private var recycler: RecyclerView? = null

        override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
            recycler = recyclerView
        }

        override fun getItemCount(): Int = songs.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CoverHolder =
            CoverHolder(MusicStartCoverBinding.inflate(LayoutInflater.from(context), parent, false)).also { holder ->
                holder.binding.art.root.radius = context.resources.getDimension(R.dimen.music_cover_radius)
                holder.binding.root.springOnTouch()
                holder.binding.root.asButton()
            }

        override fun onBindViewHolder(holder: CoverHolder, position: Int) {
            val song = songs[position]
            val size = coverSize((recycler?.width ?: 0).takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels)
            holder.binding.apply {
                root.layoutParams = root.layoutParams.apply { width = size }
                art.root.layoutParams = art.root.layoutParams.apply { width = size; height = size }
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

    private companion object {
        const val LARGE_FONT = 1.3f
        const val PEEK_DP = 26
    }
}

/** The newest songs, one per album, so the row shows different covers; songs without an album stand for themselves. */
internal fun recentlyAdded(songs: List<MusicSong>, limit: Int = 12): List<MusicSong> =
    songs.sortedByDescending { it.dateAddedMs }.distinctBy { if (it.album == null) it.path else it.albumId }.take(limit)

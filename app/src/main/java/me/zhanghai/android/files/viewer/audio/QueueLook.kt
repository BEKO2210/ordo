/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.coil.SongCover
import me.zhanghai.android.files.databinding.MusicArtBinding
import me.zhanghai.android.files.databinding.MusicQueueRowBinding
import me.zhanghai.android.files.design.TitleCoverDrawable
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.getColorByAttr

/** The queue sheet in the new design: a neutral ground, its name in the display font, the playing song on a panel. */
internal object QueueLook {
    fun dress(sheet: LinearLayout) {
        val context = sheet.context
        sheet.background = ColorDrawable(ContextCompat.getColor(context, R.color.music_backdrop))
        sheet.addView(TextView(context).apply {
            setText(R.string.music_queue)
            androidx.core.widget.TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Display_Song)
            val side = resources.getDimensionPixelSize(R.dimen.phi_21)
            setPadding(side, 0, side, resources.getDimensionPixelSize(R.dimen.phi_13))
            translationY = -resources.getDimension(R.dimen.phi_8)
            ViewCompat.setAccessibilityHeading(this, true)
        })
    }

    /** The rows start where the title does, with the song's cover; the handle to drag stands at the end, where the thumb is. */
    fun dressRow(row: MusicQueueRowBinding) {
        val line = row.root
        line.removeView(row.handle)
        line.addView(row.handle)
        val art = MusicArtBinding.inflate(LayoutInflater.from(line.context), line, false)
        art.root.radius = line.resources.getDimension(R.dimen.music_cover_radius)
        line.addView(art.root, 0)
        line.setTag(R.id.art, art)
        val inner = line.resources.getDimensionPixelSize(R.dimen.phi_8)
        val air = line.resources.getDimensionPixelSize(R.dimen.phi_5)
        line.setPaddingRelative(inner, air, 0, air)
        val side = row.root.resources.getDimensionPixelSize(R.dimen.space_gutter)
        (row.root.layoutParams as ViewGroup.MarginLayoutParams).apply { marginStart = side; marginEnd = side }
    }

    fun showCover(row: MusicQueueRowBinding, song: MusicSong?, title: CharSequence) {
        val art = row.root.getTag(R.id.art) as MusicArtBinding
        art.cover.loadCover(
            song?.let { SongCover(it.path, it.artUri, it.dateModifiedMs, it.sizeBytes) },
            MusicPlaceholderDrawable(row.root.context, TitleCoverDrawable.nameOf(title.toString()), R.drawable.audio_icon_white_24dp)
        )
    }

    fun rowBackground(context: Context, playing: Boolean): Drawable {
        val radius = context.dpToDimension(14f)
        val mask = GradientDrawable().apply { cornerRadius = radius; setColor(Color.WHITE) }
        val highlight = ColorStateList.valueOf(context.getColorByAttr(androidx.appcompat.R.attr.colorControlHighlight))
        return RippleDrawable(highlight, if (playing) musicPanel(context, radius) else null, mask)
    }
}

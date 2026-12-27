/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.AmbientDrawable
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.getColorByAttr

/** The queue sheet in the new design: soft light, its name in the display font, the playing song on glass. */
internal object QueueLook {
    fun dress(sheet: LinearLayout) {
        val context = sheet.context
        sheet.background = AmbientDrawable(context)
        sheet.addView(TextView(context).apply {
            setText(R.string.music_queue)
            androidx.core.widget.TextViewCompat.setTextAppearance(this, R.style.TextAppearance_Ordo_Display_Song)
            val side = resources.getDimensionPixelSize(R.dimen.phi_21)
            setPadding(side, 0, side, resources.getDimensionPixelSize(R.dimen.phi_13))
            ViewCompat.setAccessibilityHeading(this, true)
        })
    }

    fun rowBackground(context: Context, playing: Boolean): Drawable {
        val radius = context.dpToDimension(21f)
        val mask = GradientDrawable().apply { cornerRadius = radius; setColor(Color.WHITE) }
        val highlight = ColorStateList.valueOf(context.getColorByAttr(androidx.appcompat.R.attr.colorControlHighlight))
        return RippleDrawable(highlight, if (playing) GlassDrawable(context, radius) else null, mask)
    }
}

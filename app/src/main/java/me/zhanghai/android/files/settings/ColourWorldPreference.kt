/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import android.content.Context
import android.util.AttributeSet
import androidx.preference.Preference
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.ColourWorld
import me.zhanghai.android.files.design.ColourWorldSheet

/** Opens the sheet with the million colour worlds; only the new design has them. */
class ColourWorldPreference(context: Context, attrs: AttributeSet?) : Preference(context, attrs) {
    init {
        isPersistent = false
        isVisible = Settings.isNewDesign
        summary = ColourWorld.current?.let { ColourWorldSheet.name(context, it.id) }
            ?: context.getString(R.string.colour_world_ordo)
    }

    override fun onClick() = ColourWorldSheet.show(context)
}

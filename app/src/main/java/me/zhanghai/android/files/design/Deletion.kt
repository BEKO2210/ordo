/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.content.res.ColorStateList
import androidx.appcompat.app.AlertDialog
import com.google.android.material.button.MaterialButton
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.getColorByAttr

/** The main button of a shown question that deletes for good is a tonal red in the new design, so it is not taken for a plain "yes". */
fun AlertDialog.markDeletion() {
    if (!Settings.isNewDesign) return
    val button = getButton(AlertDialog.BUTTON_POSITIVE) as? MaterialButton ?: return
    button.backgroundTintList = ColorStateList.valueOf(context.getColorByAttr(com.google.android.material.R.attr.colorErrorContainer))
    button.setTextColor(context.getColorByAttr(com.google.android.material.R.attr.colorOnErrorContainer))
}

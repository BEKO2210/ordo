/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import android.app.Dialog
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.google.android.material.R as MaterialR
import com.google.android.material.shape.MaterialShapeDrawable

/** The one spring of Ordo's menus, dialogs and sheets; ordo_spring.xml is its curve for window animations. */
fun ordoSpring(finalPosition: Float = 0f): SpringForce =
    SpringForce(finalPosition).setStiffness(158f).setDampingRatio(0.8f)

/**
 * A bottom sheet whose content changes glides to its new height instead of jumping there. A change that comes while it still
 * moves bends the movement. Call it once the dialog is shown.
 */
fun Dialog.glideSheetHeight() {
    val sheet = findViewById<View>(MaterialR.id.design_bottom_sheet) ?: return
    if (sheet.getTag(MaterialR.id.design_bottom_sheet) != null) return
    sheet.setTag(MaterialR.id.design_bottom_sheet, SheetGlide(sheet))
}

internal class SheetGlide(private val sheet: View) : View.OnLayoutChangeListener {
    private val spring = SpringAnimation(sheet, SpringAnimation.TRANSLATION_Y).setSpring(ordoSpring())

    // A sheet that got lower starts at its old height, so its lower edge hangs in the air until it has landed.
    private val below = ColorDrawable()

    init {
        sheet.addOnLayoutChangeListener(this)
        spring.addUpdateListener { _, _, _ -> fillBelow() }
        spring.addEndListener { _, _, _, _ -> (sheet.parent as? ViewGroup)?.overlay?.remove(below) }
    }

    override fun onLayoutChange(
        v: View, left: Int, top: Int, right: Int, bottom: Int, oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int
    ) {
        val oldHeight = oldBottom - oldTop
        val change = bottom - top - oldHeight
        // The first layout is the sheet coming in, another width is the screen turning.
        if (oldHeight == 0 || change == 0 || right - left != oldRight - oldLeft || !Motion.any || !sheet.isShown) return
        sheet.translationY += change
        val parent = sheet.parent as? ViewGroup ?: return
        below.color = when (val background = sheet.background) {
            is MaterialShapeDrawable -> background.fillColor?.defaultColor
            is GradientDrawable -> background.color?.defaultColor
            else -> null
        } ?: 0
        parent.overlay.remove(below)
        parent.overlay.add(below)
        fillBelow()
        spring.start()
    }

    private fun fillBelow() {
        val parent = sheet.parent as? ViewGroup ?: return
        val edge = (sheet.bottom + sheet.translationY).toInt()
        below.setBounds(sheet.left, minOf(edge, parent.height), sheet.right, parent.height)
        parent.invalidate()
    }
}

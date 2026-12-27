/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.studio

import android.view.View
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.ui.ordoSpring

/**
 * One number that follows its target on the kit's spring. A new target bends the running movement, so a second tap never
 * waits for the first. Without motion, or before [view] is on screen, it is there at once.
 */
internal class SpringValue(
    private val view: View, value: Float, visibleChange: Float, private val onChange: (Float) -> Unit
) {
    private val holder = FloatValueHolder(value)
    private val spring = SpringAnimation(holder).setSpring(ordoSpring(value)).apply {
        minimumVisibleChange = visibleChange
        addUpdateListener { _, now, _ -> onChange(now) }
    }
    var target = value
        private set
    val value: Float
        get() = holder.value

    init {
        // An animation must not outlive its view; the next screen starts at the target.
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) = jump(target)
        })
    }

    fun to(newTarget: Float, animate: Boolean = true) {
        if (newTarget == target && spring.isRunning) return
        if (newTarget == target && holder.value == target) return
        target = newTarget
        if (animate && Motion.any && view.isAttachedToWindow && view.isLaidOut) spring.animateToFinalPosition(newTarget)
        else jump(newTarget)
    }

    private fun jump(newTarget: Float) {
        spring.cancel()
        holder.value = newTarget
        onChange(newTarget)
    }
}

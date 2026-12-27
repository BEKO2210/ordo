/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.graphics.PointF
import android.view.MotionEvent
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.recyclerview.widget.RecyclerView
import java8.nio.file.Path
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.ui.ordoSpring
import me.zhanghai.android.files.util.valueCompat

/**
 * Going into a folder and out of it feels like depth: its content grows out of the row that was tapped, and on the way back
 * the list settles around the same place. Taps are never held up; without motion the list simply changes.
 */
class FolderMotion(private val list: RecyclerView) {
    private var shown: Path? = null
    private val touch = PointF()
    private val entrances = HashMap<Path, PointF>()
    private val springs = listOf(DynamicAnimation.SCALE_X, DynamicAnimation.SCALE_Y)
        .map { SpringAnimation(list, it).setSpring(ordoSpring(1f)) }

    init {
        list.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                if (e.actionMasked == MotionEvent.ACTION_DOWN) touch.set(e.x, e.y)
                return false
            }
        })
    }

    /** The content of [path] is in the list; a reload of the same folder moves nothing. */
    fun onListShown(path: Path) {
        val last = shown
        if (path == last) return
        shown = path
        if (last == null || !Motion.any || !Settings.FILE_LIST_ANIMATION.valueCompat) return
        val isDeeper = path.startsWith(last)
        val place = if (isDeeper) {
            PointF(touch.x, touch.y).also { entrances[last] = it }
        } else {
            entrances.remove(path) ?: PointF(list.width / 2f, list.height / 2f)
        }
        springs.forEach { it.cancel() }
        list.pivotX = place.x
        list.pivotY = place.y
        val from = if (isDeeper) 0.92f else 1.05f
        list.scaleX = from
        list.scaleY = from
        list.alpha = 0f
        list.animate().alpha(1f).setDuration(160).start()
        springs.forEach { it.start() }
    }
}

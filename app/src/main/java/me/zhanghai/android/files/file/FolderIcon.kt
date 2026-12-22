/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.file

import android.content.res.ColorStateList
import android.view.View
import android.widget.ImageView
import androidx.appcompat.content.res.AppCompatResources
import androidx.lifecycle.Observer
import java8.nio.file.Path
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.KindTileDrawable
import me.zhanghai.android.files.design.KindTone
import me.zhanghai.android.files.design.kind
import me.zhanghai.android.files.settings.FolderColors
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.valueCompat

/**
 * Updates only the tint, preserving thumbnails, selection, badges and the view's disabled alpha. With [tile] it sets
 * the image as well: that kind's icon on a tile in the colour.
 */
fun ImageView.bindFolderIcon(
    path: Path?,
    isDirectory: Boolean = true,
    themeTint: ColorStateList? = null,
    tile: MimeTypeIcon? = null,
    describe: ((String?) -> Unit)? = null
) {
    val binding = (getTag(R.id.folder_icon_binding) as? FolderIconBinding)
        ?: FolderIconBinding(this).also { setTag(R.id.folder_icon_binding, it) }
    binding.bind(path, isDirectory, themeTint, tile, describe)
}

private class FolderIconBinding(private val view: ImageView) : View.OnAttachStateChangeListener {
    private var path: Path? = null
    private var directory = false
    private var themeTint: ColorStateList? = null
    private var tile: MimeTypeIcon? = null
    private var describe: ((String?) -> Unit)? = null
    private val mapObserver = Observer<Long> { update() }
    private val defaultObserver = Observer<String> { update() }
    private var observing = false

    init { view.addOnAttachStateChangeListener(this) }

    fun bind(path: Path?, directory: Boolean, themeTint: ColorStateList?, tile: MimeTypeIcon?,
             describe: ((String?) -> Unit)?) {
        this.path = path
        this.directory = directory
        this.themeTint = themeTint
        this.tile = tile
        this.describe = describe
        if (!directory) stopObserving() else if (view.isAttachedToWindow) observe()
        update()
    }

    private fun update() {
        val tint = if (directory) view.context.folderIconTint(themeTint, path = path) else themeTint
        val tile = tile
        if (tile != null) {
            val tone = if (directory) {
                KindTone.of(
                    tint?.defaultColor ?: view.context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
                )
            } else {
                tile.kind.tone(view.context)
            }
            view.imageTintList = null
            view.setImageDrawable(KindTileDrawable(tone, AppCompatResources.getDrawable(view.context, tile.resourceId)))
        } else {
            view.imageTintList = tint
        }
        describe?.invoke(if (directory) view.context.getString(
            R.string.folder_color_description,
            view.context.getString(FolderColor.resolve(FolderColors.get(path), Settings.FOLDER_COLOR.valueCompat).labelRes)
        ) else null)
    }

    private fun observe() {
        if (observing || !directory) return
        observing = true
        FolderColors.changes.observeForever(mapObserver)
        Settings.FOLDER_COLOR.observeForever(defaultObserver)
    }

    override fun onViewAttachedToWindow(v: View) { observe() }
    override fun onViewDetachedFromWindow(v: View) { stopObserving() }

    private fun stopObserving() {
        if (!observing) return
        FolderColors.changes.removeObserver(mapObserver)
        Settings.FOLDER_COLOR.removeObserver(defaultObserver)
        observing = false
    }
}

/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.file

import android.content.res.ColorStateList
import android.view.View
import android.widget.ImageView
import androidx.lifecycle.Observer
import java8.nio.file.Path
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.FilePageDrawable
import me.zhanghai.android.files.design.FolderDrawable
import me.zhanghai.android.files.design.FolderLook
import me.zhanghai.android.files.design.folderSign
import me.zhanghai.android.files.filelist.name
import me.zhanghai.android.files.settings.FolderColors
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.valueCompat

/**
 * Updates only the tint, preserving thumbnails, selection, badges and the view's disabled alpha. In the new design it sets the
 * image as well: a folder is drawn as a [FolderDrawable] in its colour, except where [asGlyph] keeps the icon the view has,
 * and with [tile] a file becomes a page of that kind.
 */
fun ImageView.bindFolderIcon(
    path: Path?,
    isDirectory: Boolean = true,
    themeTint: ColorStateList? = null,
    tile: MimeTypeIcon? = null,
    asGlyph: Boolean = false,
    describe: ((String?) -> Unit)? = null
) {
    val binding = (getTag(R.id.folder_icon_binding) as? FolderIconBinding)
        ?: FolderIconBinding(this).also { setTag(R.id.folder_icon_binding, it) }
    binding.bind(path, isDirectory, themeTint, tile, asGlyph, describe)
}

/** A folder of the new design stands for itself: it needs no tinted circle behind it. */
fun ImageView.takeCircleAway() {
    if (!Settings.isNewDesign) return
    background = null
    setPadding(0, 0, 0, 0)
}

private class FolderIconBinding(private val view: ImageView) : View.OnAttachStateChangeListener {
    private var path: Path? = null
    private var directory = false
    private var themeTint: ColorStateList? = null
    private var tile: MimeTypeIcon? = null
    private var asGlyph = false
    private var describe: ((String?) -> Unit)? = null
    private val mapObserver = Observer<Long> { update() }
    private val defaultObserver = Observer<String> { update() }
    private var observing = false

    init { view.addOnAttachStateChangeListener(this) }

    fun bind(path: Path?, directory: Boolean, themeTint: ColorStateList?, tile: MimeTypeIcon?,
             asGlyph: Boolean, describe: ((String?) -> Unit)?) {
        // The pictures that peek out belong to the folder shown before.
        if (path != this.path) (view.drawable as? FolderDrawable)?.setPeek(null, false)
        this.asGlyph = asGlyph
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
        if (directory && !asGlyph && Settings.isNewDesign) {
            val look = FolderLook.of(view.context, view.context.folderIconTint(null, path = path)?.defaultColor)
            val sign = folderSign(path?.name)
            val shown = view.drawable as? FolderDrawable
            view.imageTintList = null
            if (shown?.looksLike(look, sign) != true) {
                val folder = FolderDrawable(view.context, look, sign)
                shown?.peek?.let { folder.setPeek(it, false) }
                view.setImageDrawable(folder)
            }
        } else if (tile != null) {
            view.imageTintList = null
            view.setImageDrawable(FilePageDrawable.of(view.context, path?.name.orEmpty(), tile))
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

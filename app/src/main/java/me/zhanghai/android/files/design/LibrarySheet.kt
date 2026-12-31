/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.design

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.ViewOutlineProvider
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.descendants
import androidx.core.view.doOnLayout
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import com.google.android.material.shape.MaterialShapeDrawable
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.WordRow
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.viewer.audio.KlangSheet
import me.zhanghai.android.files.viewer.video.VideoMoreTiles
import me.zhanghai.android.files.viewer.video.showVideoSheet

/** Music's sheet with Video's action grid. The library or reader supplies its groups in reading order. */
internal class LibrarySheet(
    private val activity: Activity,
    @StringRes title: Int = R.string.file_list_selection_more,
    @DrawableRes icon: Int = R.drawable.more_vertical_icon_white_24dp,
    private val compactPairs: Boolean = false
) {
    private val sheet = KlangSheet(activity, icon, title)
    private val grid = sheet.grid()
    private fun dp(value: Int) = activity.dpToDimensionPixelSize(value)

    init {
        // Keep clear of the gesture strip even when this sheet needs to scroll.
        val content = sheet.body.parent as ViewGroup
        val viewport = content.parent as NestedScrollView
        content.updatePadding(bottom = 0)
        viewport.updatePadding(bottom = dp(21))
        viewport.clipToPadding = true
        // A sheet has a window of its own. Protect it before adding any content to the screen.
        val secure = WindowManager.LayoutParams.FLAG_SECURE
        if (activity.window.attributes.flags and secure != 0) sheet.dialog.window?.addFlags(secure)
    }

    class Action private constructor(
        val id: Int, @DrawableRes val icon: Int, val label: (Activity) -> CharSequence, val run: () -> Unit
    ) {
        constructor(id: Int, @StringRes title: Int, @DrawableRes icon: Int, run: () -> Unit) :
            this(id, icon, { it.getString(title) }, run)
        constructor(@StringRes title: Int, @DrawableRes icon: Int, run: () -> Unit) :
            this(View.NO_ID, title, icon, run)
        constructor(item: android.view.MenuItem, @DrawableRes icon: Int, run: () -> Unit) :
            this(item.itemId, icon, { item.title ?: "" }, run)
    }

    fun group(
        @StringRes title: Int, @DrawableRes icon: Int, actions: List<Action> = emptyList(),
        shortcut: Action? = null, rows: (Group.() -> Unit)? = null
    ) {
        if (actions.isEmpty() && rows == null && shortcut == null) return
        val card = sheet.card(icon, null, parent = grid)
        val heading = sheet.section(card, icon, activity.getString(title))
        if (Settings.isNewDesign) {
            card.setPadding(dp(8), dp(6), dp(8), dp(6))
            heading.minHeight = dp(34)
            heading.setCompoundDrawablesRelative(null, null, null, null)
            heading.setPaddingRelative(dp(8), 0, 0, 0)
            if (actions.isNotEmpty()) tiles(card, actions)
        } else {
            heading.minHeight = dp(32)
            card.setPadding(dp(8), dp(3), dp(8), dp(3))
            val half = dp(5)
            (grid.layoutParams as ViewGroup.MarginLayoutParams).setMargins(-half, -half, -half, -half)
            ((card.parent as View).layoutParams as ViewGroup.MarginLayoutParams).setMargins(half, half, half, half)
            classicRows(card, actions)
        }
        if (shortcut != null) {
            card.removeView(heading)
            val line = LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
            }
            sheet.textButton(line, shortcut.label(activity).toString(), shortcut.icon) { choose(shortcut.run) }
                .apply { (layoutParams as LinearLayout.LayoutParams).topMargin = 0 }
            card.addView(line, 0)
        }
        rows?.invoke(Group(card))
    }

    /** Classic keeps the music sheet's icon-and-word rows. Give a long label a whole row. */
    private fun classicRows(card: LinearLayout, actions: List<Action>) {
        val label = TextView(activity, null, 0, R.style.Widget_Ordo_Klang_Title).apply { textSize = 12f }
        val wide = actions.any { label.paint.measureText(it.label(activity).toString()) > dp(98) }
        for (pair in actions.chunked(if (wide) 1 else 2)) {
            val line = WordRow(activity).apply { isBaselineAligned = false }
            for (action in pair) {
                val row = sheet.row(line, action.icon, action.label(activity).toString()) { choose(action.run) }
                row.id = action.id
                row.layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
                row.minimumHeight = dp(48)
                row.descendants.filterIsInstance<TextView>().first().textSize = if (wide) 14f else 12f
                if (action.icon == R.mipmap.launcher_icon) {
                    (row.getChildAt(0) as ImageView).apply {
                        imageTintList = null
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        roundLauncherIcon()
                    }
                }
            }
            card.addView(line, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun tiles(card: LinearLayout, actions: List<Action>) {
        val menu = PopupMenu(activity, card).menu
        val items = actions.mapIndexed { index, action ->
            // VideoMoreTiles recognises the player's Delete by id and gives it its own final row.
            menu.add(0, action.id.takeUnless { it == View.NO_ID } ?: index + 1, index, action.label(activity)).setIcon(action.icon)
        }
        val columns = VideoMoreTiles.columns(sheet, items)
        val count = items.count { it.itemId != R.id.actionDelete }.coerceAtLeast(1)
        val perRow = if (columns == 1) 1 else if (count == 4) 2 else minOf(columns, count)
        VideoMoreTiles.add(sheet, card, items, perRow) { choose(actions[items.indexOf(it)].run) }
        val ordered = actions.sortedBy { it.id == R.id.actionDelete }
        card.descendants.filterIsInstance<LinearLayout>().filter { it.isClickable }.forEachIndexed { index, tile ->
            tile.id = ordered[index].id
            val views = tile.descendants
            if (perRow == 2 && compactPairs && items.size == 2) {
                // Both rows of gallery choices still fit above the app group on a small phone.
                tile.setPadding(0, 0, 0, 0)
                views.filterIsInstance<ImageView>().first().layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            } else if (perRow == 2 && items.size == 4) {
                tile.orientation = LinearLayout.HORIZONTAL
                tile.gravity = Gravity.CENTER_VERTICAL
                tile.setPadding(0, 0, 0, 0)
                val picture = views.filterIsInstance<ImageView>().first()
                picture.layoutParams = LinearLayout.LayoutParams(dp(42), dp(48))
                views.filterIsInstance<TextView>().first().apply {
                    gravity = Gravity.START
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    setPaddingRelative(dp(4), 0, dp(2), 0)
                }
            }
            if (perRow > 1) views.filterIsInstance<TextView>().first().minLines = 1
            if (ordered[index].icon == R.mipmap.launcher_icon) {
                views.filterIsInstance<ImageView>().first().apply {
                    setImageResource(R.mipmap.launcher_icon)
                    setPadding(dp(6), dp(6), dp(6), dp(6))
                    roundLauncherIcon()
                }
            }
        }
    }

    fun choices(rows: Group.() -> Unit) = choices(wide = false, rows)

    fun choices(wide: Boolean, rows: Group.() -> Unit) {
        val card = sheet.card(0, null, parent = grid)
        if (wide) card.setPadding(dp(4), dp(6), dp(4), dp(6))
        Group(card).rows()
    }

    private fun choose(action: () -> Unit) {
        if (!sheet.dialog.isShowing) return
        sheet.dialog.dismiss()
        action()
    }

    inner class Group(private val card: LinearLayout) {
        fun row(@StringRes name: Int, icon: Int, picture: View? = null, id: Int = View.NO_ID, run: () -> Unit) {
            sheet.row(card, icon, activity.getString(name), end = picture) { choose(run) }.also {
                it.id = id
                it.minimumHeight = dp(48)
            }
        }

        /** Each choice is one talkable, keyboard-focusable control, including its whole example. */
        fun pair(selected: Boolean, label: (Boolean) -> Int, example: (Boolean) -> View, change: (Boolean) -> Unit) {
            pictures(listOf(false, true), selected, label, example, change = change)
        }

        fun add(view: View) = card.addView(view)

        fun <T> pictures(
            items: List<T>, selected: T?, label: (T) -> Int, example: (T) -> View,
            height: Int = if (Settings.isNewDesign) 80 else 75, stayOpen: Boolean = false, @StringRes description: Int = 0,
            actionId: (T) -> Int = { View.NO_ID }, change: (T) -> Unit
        ) {
            val line = WordRow(activity).apply { isBaselineAligned = false }
            val marks = mutableListOf<(T) -> Unit>()
            for (on in items) {
                val picked = on == selected
                val choice = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    id = actionId(on)
                    isSelected = picked
                    contentDescription = (if (description == 0) "" else activity.getString(description) + ", ") + activity.getString(label(on))
                    setPadding(dp(3), dp(3), dp(3), dp(6))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(16).toFloat()
                        setColor(neutralRaised(activity))
                    }
                    val parentTile = this
                    val picture = FrameLayout(activity).apply {
                        addView(example(on), FrameLayout.LayoutParams(-1, -1))
                        if (picked || stayOpen) {
                            val tick = sheet.check(true).apply {
                                background = GradientDrawable().apply {
                                    shape = GradientDrawable.OVAL
                                    setColor(sheet.primary())
                                }
                                setColorFilter(onTile(sheet.primary()))
                                scaleType = ImageView.ScaleType.FIT_CENTER
                                setPadding(dp(3), dp(3), dp(3), dp(3))
                            }
                            addView(tick, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.END))
                            marks += { value ->
                                val active = on == value
                                parentTile.isSelected = active
                                (parentTile.background as GradientDrawable).setStroke(if (active) dp(2) else 0, sheet.primary())
                                tick.visibility = if (active) View.VISIBLE else View.INVISIBLE
                            }
                        }
                    }
                    addView(picture, LinearLayout.LayoutParams(-1, dp(height)))
                    addView(TextView(activity, null, 0, R.style.Widget_Ordo_Klang_Text).apply {
                        setText(label(on))
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        textSize = 12f
                        gravity = Gravity.CENTER
                    })
                    isFocusable = true
                    setOnClickListener {
                        if (stayOpen) {
                            marks.forEach { it(on) }
                            change(on)
                        } else choose { change(on) }
                    }
                }
                line.addView(choice, LinearLayout.LayoutParams(0, -1, 1f).apply {
                    setMargins(dp(4), dp(4), dp(4), dp(4))
                })
            }
            if (selected != null) marks.forEach { it(selected) }
            card.addView(line, LinearLayout.LayoutParams(-1, -2))
        }
    }

    fun show(surfaceColor: Int? = null) {
        sheet.showVideoSheet()
        if (surfaceColor == null) return
        val surface = sheet.dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet) ?: return
        surface.doOnLayout {
            (it.background as? MaterialShapeDrawable)?.fillColor = ColorStateList.valueOf(surfaceColor)
        }
    }
}

/** The icon itself, with the same mask on the preview and on the way back to Ordo. */
internal fun ImageView.roundLauncherIcon() {
    outlineProvider = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            val side = minOf(view.width - view.paddingLeft - view.paddingRight, view.height - view.paddingTop - view.paddingBottom)
            val left = (view.width - side) / 2
            val top = (view.height - side) / 2
            outline.setRoundRect(left, top, left + side, top + side, side * .24f)
        }
    }
    clipToOutline = true
}

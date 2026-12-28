/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.design

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.children
import androidx.core.view.isInvisible
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.NumberFormat
import kotlin.random.Random
import me.zhanghai.android.files.R
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.theme.custom.ComboCatalogue
import me.zhanghai.android.files.theme.custom.CustomThemeHelper
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.layoutInflater
import me.zhanghai.android.files.util.valueCompat

/** Tries out colour worlds on small home tiles; the app only changes with "Use this". */
object ColourWorldSheet {
    private class Tile(val kind: Kind, @DrawableRes val icon: Int, @StringRes val title: Int)

    private val TILES = listOf(
        Tile(Kind.IMAGE, R.drawable.image_icon_white_24dp, R.string.home_category_images),
        Tile(Kind.VIDEO, R.drawable.video_icon_white_24dp, R.string.home_category_videos),
        Tile(Kind.AUDIO, R.drawable.audio_icon_white_24dp, R.string.home_category_audio),
        Tile(Kind.DOCUMENT, R.drawable.document_icon_white_24dp, R.string.home_category_documents),
        Tile(Kind.DOWNLOAD, R.drawable.download_icon_white_24dp, R.string.home_category_downloads),
        Tile(Kind.APP, R.drawable.android_icon_white_24dp, R.string.home_category_apks),
        Tile(Kind.ARCHIVE, R.drawable.archive_icon_white_24dp, R.string.home_category_archives),
        Tile(Kind.TOOLS, R.drawable.apps_icon_white_24dp, R.string.navigation_apps),
        Tile(Kind.OTHER, R.drawable.delete_icon_white_24dp, R.string.navigation_trash)
    )

    fun name(context: Context, id: Int): String =
        context.getString(R.string.colour_world_number, NumberFormat.getIntegerInstance().format(id))

    fun show(context: Context) {
        val dialog = BottomSheetDialog(context)
        val inflater = dialog.context.layoutInflater
        val sheet = inflater.inflate(R.layout.colour_world_sheet, null)
        val grid = sheet.findViewById<GridLayout>(R.id.worldTiles)
        for (tile in TILES) {
            val view = inflater.inflate(R.layout.home_golden_tile, grid, false)
            view.isClickable = false
            view.isFocusable = false
            view.minimumHeight = context.dpToDimensionPixelSize(76)
            view.findViewById<ImageView>(R.id.iconImage).setImageResource(tile.icon)
            // On the deep part of the tile, in the light mode too.
            view.findViewById<TextView>(R.id.nameText).run { setText(tile.title); setTextColor(Color.WHITE) }
            view.findViewById<View>(R.id.descriptionText).visibility = View.GONE
            view.layoutParams = GridLayout.LayoutParams(view.layoutParams).apply {
                width = 0
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                val margin = context.dpToDimensionPixelSize(4)
                setMargins(margin, margin, margin, margin)
            }
            grid.addView(view)
        }
        val number = sheet.findViewById<TextView>(R.id.worldNumber)
        val back = sheet.findViewById<MaterialButton>(R.id.worldBack)
        val shuffle = sheet.findViewById<MaterialButton>(R.id.worldShuffle)
        val apply = sheet.findViewById<MaterialButton>(R.id.worldApply)
        val reset = sheet.findViewById<View>(R.id.worldReset)
        val history = ArrayDeque<Int>()
        var shown = Settings.COLOUR_WORLD.valueCompat

        fun render(animate: Boolean) {
            // Null shows Ordo's own colours.
            val world = ColourWorld.of(shown)
            grid.children.forEachIndexed { index, view ->
                val tone = TILES[index].kind.tone(context, world)
                view.background = KindTileDrawable(tone, radius = context.dpToDimension(21f))
                if (animate && Motion.any) view.settle(index / 3 + index % 3)
            }
            number.text = if (world != null) name(context, shown) else context.getString(R.string.colour_world_ordo)
            number.contentDescription = context.getString(R.string.colour_world_number_description, number.text)
            back.isInvisible = history.isEmpty()
            reset.isInvisible = world == null
            // The button already wears the accent that the world would bring.
            val accent = world?.accent ?: context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
            apply.backgroundTintList = ColorStateList.valueOf(accent)
            apply.setTextColor(onTile(accent))
        }

        fun go(id: Int) {
            if (id == shown) return
            history.addLast(shown)
            shown = id
            render(animate = true)
        }

        back.setOnClickListener {
            shown = history.removeLast()
            render(animate = true)
        }
        shuffle.setOnClickListener {
            if (Motion.any) {
                shuffle.rotation = 0f
                shuffle.animate().rotation(360f).setDuration(377).setInterpolator(EASE).start()
            }
            go(Random.nextInt(1, ComboCatalogue.SIZE + 1))
            // Heard with TalkBack; the tiles are only a picture.
            number.announceForAccessibility(number.text)
        }
        number.setOnClickListener { askNumber(context) { go(it) } }
        val picks = sheet.findViewById<LinearLayout>(R.id.worldPicks)
        for (id in ColourWorld.PICKS) {
            val dot = ImageView(dialog.context)
            val inset = context.dpToDimensionPixelSize(8)
            dot.setPadding(0, inset, 0, inset)
            dot.setImageDrawable(WorldDotDrawable(checkNotNull(ColourWorld.of(id))))
            dot.contentDescription = name(context, id)
            dot.setBackgroundResource(R.drawable.selectable_item_background_oval)
            dot.setOnClickListener { go(id) }
            picks.addView(dot, LinearLayout.LayoutParams(0, context.dpToDimensionPixelSize(50), 1f))
        }
        fun use(id: Int) {
            dialog.dismiss()
            Settings.COLOUR_WORLD.putValue(id)
            // Every open screen takes the new colours.
            CustomThemeHelper.sync()
        }
        apply.setOnClickListener { use(shown) }
        reset.setOnClickListener { use(0) }
        render(animate = false)
        dialog.showSheet(context, sheet)
    }

    private fun askNumber(context: Context, onNumber: (Int) -> Unit) {
        val edit = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(7))
            setHint(R.string.colour_world_enter_hint)
            setSingleLine()
        }
        val gutter = context.dpToDimensionPixelSize(21)
        val frame = FrameLayout(context).apply {
            setPadding(gutter, gutter / 2, gutter, 0)
            addView(edit)
        }
        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.colour_world_enter)
            .setView(frame)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                edit.text.toString().toIntOrNull()?.takeIf { it in 1..ComboCatalogue.SIZE }?.let(onNumber)
            }
            .create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        edit.requestFocus()
    }

    private fun View.settle(step: Int) {
        animate().cancel()
        scaleX = 0.9f
        scaleY = 0.9f
        alpha = 0.4f
        animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(step * 34L).setDuration(233).setInterpolator(EASE).start()
    }

    private val EASE = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)
}

/** A round sample: the world's tones flowing from one to the other. */
private class WorldDotDrawable(private val world: ColourWorld) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun getIntrinsicWidth(): Int = 34
    override fun getIntrinsicHeight(): Int = 34

    override fun onBoundsChange(bounds: Rect) {
        paint.shader = LinearGradient(
            bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(),
            IntArray(ColourWorld.STEPS) { world.tone(it).at(0.25f) }, null, Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas) =
        canvas.drawCircle(bounds.exactCenterX(), bounds.exactCenterY(), minOf(bounds.width(), bounds.height()) / 2f, paint)

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

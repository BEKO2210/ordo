/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.colorpicker

import android.animation.ValueAnimator
import me.zhanghai.android.files.design.MediaLibrary
import me.zhanghai.android.files.gallery.TAB_ALBUMS
import me.zhanghai.android.files.gallery.galleryColumnsOfSize
import me.zhanghai.android.files.gallery.galleryStartTab
import me.zhanghai.android.files.util.valueCompat
import me.zhanghai.android.files.viewer.pdf.drawLibrary
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import android.view.animation.PathInterpolator
import androidx.annotation.ColorInt
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.graphics.ColorUtils
import com.google.android.material.R as MaterialR
import com.google.android.material.color.MaterialColors
import me.zhanghai.android.files.R
import me.zhanghai.android.files.design.FolderDrawable
import me.zhanghai.android.files.design.FolderLook
import me.zhanghai.android.files.design.KindTileDrawable
import me.zhanghai.android.files.design.KindTone
import me.zhanghai.android.files.design.tileRadius
import me.zhanghai.android.files.file.FolderColor
import me.zhanghai.android.files.file.folderIconTint
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.ui.onFirstSight
import me.zhanghai.android.files.util.getColorByAttr
import kotlin.math.min

/** An Ordo home screen miniature that previews a color without adding another accessibility target. */
class ColorPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private val density = resources.displayMetrics.density
    private val newDesign = Settings.isNewDesign
    private val windowBackground = context.getColorByAttr(android.R.attr.colorBackground)
    // The new design's page colour: its cards have the card colour, on which the miniature would have no edge.
    private val surface = if (newDesign) windowBackground else MaterialColors.getColor(
        context, MaterialR.attr.colorSurface, windowBackground
    )
    private val onSurface = MaterialColors.getColor(
        context, MaterialR.attr.colorOnSurface, Color.BLACK
    )
    private val raisedSurface = ColorUtils.blendARGB(surface, onSurface, 0.06f)
    private val outline = MaterialColors.getColor(
        context, MaterialR.attr.colorOutline, ColorUtils.blendARGB(surface, onSurface, 0.24f)
    )
    private val onSurfaceVariant = MaterialColors.getColor(
        context, MaterialR.attr.colorOnSurfaceVariant, onSurface
    )
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    @ColorInt
    private var oldAccent = context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
    @ColorInt
    private var accent = oldAccent
    private var accentMix = 1f
    private var storageFill = if (Motion.full) 0f else STORAGE_FILL
    private var colorAnimator: ValueAnimator? = null
    private var storageAnimator: ValueAnimator? = null
    private var folder: Drawable? = null
    private var accentTile = if (newDesign) KindTileDrawable(KindTone.of(accent)) else null
    private var oldAccentTile = accentTile

    /** The same drawable and nullable tint as FileListAdapter/FolderIconBinding, including the theme's own folder. */
    fun setFolderColor(color: FolderColor) {
        onFirstSight {}
        colorAnimator?.cancel()
        colorAnimator = null
        storageAnimator?.cancel()
        storageAnimator = null
        val tint = context.folderIconTint(value = color.value)
        folder = if (newDesign) {
            FolderDrawable(context, FolderLook.of(context, tint?.defaultColor), null)
        } else {
            requireNotNull(AppCompatResources.getDrawable(context, R.drawable.file_directory_icon)).mutate().apply {
                setTintList(tint)
            }
        }
        invalidate()
    }

    fun setAccent(@ColorInt color: Int, animate: Boolean = true) {
        if (folder != null) {
            folder = null
            invalidate()
        }
        if (color == accent && accentMix == 1f) return
        colorAnimator?.cancel()
        colorAnimator = null
        if (!animate || !Motion.any || width == 0) {
            oldAccent = color
            accent = color
            if (newDesign) accentTile = KindTileDrawable(KindTone.of(color))
            accentMix = 1f
            invalidate()
            return
        }
        oldAccent = displayedAccent()
        accent = color
        if (newDesign) {
            oldAccentTile = KindTileDrawable(KindTone.of(oldAccent))
            accentTile = KindTileDrawable(KindTone.of(color))
        }
        accentMix = 0f
        colorAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 200
            interpolator = EMPHASIZED
            addUpdateListener {
                accentMix = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun revealStorage(animate: Boolean = true, onReveal: () -> Unit = {}) {
        storageAnimator?.cancel()
        storageAnimator = null
        if (!animate || !Motion.full) {
            storageFill = STORAGE_FILL
            invalidate()
            onReveal()
            return
        }
        storageFill = 0f
        invalidate()
        onFirstSight {
            if (!Motion.full) {
                storageFill = STORAGE_FILL
                invalidate()
                onReveal()
            } else {
                onReveal()
                storageAnimator = ValueAnimator.ofFloat(0f, STORAGE_FILL).apply {
                    duration = 400
                    interpolator = EMPHASIZED
                    addUpdateListener {
                        storageFill = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            }
        }
    }

    override fun onDetachedFromWindow() {
        // Replace a reveal which is still waiting below the fold with a no-op before this view is recycled.
        onFirstSight {}
        colorAnimator?.cancel()
        colorAnimator = null
        storageAnimator?.cancel()
        storageAnimator = null
        super.onDetachedFromWindow()
    }

    internal var libraryTitle = "Ordo PDF"
    internal var pdfGrid: Boolean? = null
    internal var media: MediaLibrary? = null
    internal var videoGrid: Boolean? = null

    /** The same 89 × 55 sample in More and the swatch picker. No media or names from the library. */
    private fun drawMedia(canvas: Canvas, library: MediaLibrary, accent: Int) = with(canvas) {
        fun box(x: Float, y: Float, w: Float, h: Float, color: Int) {
            paint.color = color
            drawRoundRect(x, y, x + w, y + h, 2f, 2f, paint)
        }
        fun cover(x: Float, y: Float, w: Float, h: Float, n: Int) {
            box(x, y, w, h, ColorUtils.blendARGB(accent, surface, (n % 3) * .19f))
            paint.color = surface
            drawCircle(x + w * .68f, y + h * .33f, minOf(w, h) * .12f, paint)
            box(x + w * .16f, y + h * .67f, w * .58f, h * .13f, surface)
        }
        box(0f, 2f, 89f, 51f, surface)
        paint.color = onSurface
        paint.textSize = 6f
        paint.isFakeBoldText = true
        drawText(context.getString(library.app.labelRes), 7f, 12f, paint)
        paint.isFakeBoldText = false
        when (library) {
            MediaLibrary.IMAGES -> {
                val albums = galleryStartTab() == TAB_ALBUMS
                val count = if (albums) 2 else galleryColumnsOfSize(3)
                val width = 77f / count - 2
                val height = if (albums) 23f else 15f
                repeat(if (albums) count else count * 2) { i ->
                    val x = 7f + (width + 2) * (i % count)
                    cover(x, 16f + (height + 2) * (i / count), width, height, i)
                    if (albums) box(x, 42f, width * .7f, 2f, onSurface)
                }
            }
            MediaLibrary.MUSIC -> {
                repeat(4) { i ->
                    val x = 7f + 19.5f * i
                    cover(x, 16f, 16f, 16f, i)
                    box(x, 34f, 12f, 1.5f, onSurface)
                }
                repeat(2) { i ->
                    box(7f, 39f + 6 * i, 5f, 5f, accent)
                    box(15f, 40f + 6 * i, 45f - 9 * i, 2f, onSurface)
                }
            }
            MediaLibrary.VIDEO -> {
                val grid = videoGrid ?: (Settings.VIDEO_VIEW.valueCompat != "list")
                if (grid) {
                    cover(7f, 16f, 75f, 17f, 0)
                    box(10f, 29f, 19f, 1.5f, surface)
                    repeat(3) { i -> cover(7f + 26 * i, 36f, 23f, 12f, i + 1) }
                } else repeat(3) { i ->
                    cover(7f, 16f + 12 * i, 18f, 10f, i)
                    box(29f, 18f + 12 * i, 42f - 7 * i, 2f, onSurface)
                    box(29f, 22f + 12 * i, 21f, 1f, onSurfaceVariant)
                }
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return
        if (pdfGrid != null || media != null) {
            val scale = minOf(width / 89f, height / 55f)
            canvas.save()
            canvas.translate((width - scale * 89) / 2, (height - scale * 55) / 2)
            canvas.scale(scale, scale)
            val library = media
            if (library != null) drawMedia(canvas, library, displayedAccent())
            else canvas.drawLibrary(paint, pdfGrid == true, displayedAccent(), onSurface, libraryTitle)
            canvas.restore()
            return
        }

        val availableWidth = width - paddingLeft - paddingRight
        val availableHeight = height - paddingTop - paddingBottom
        val scale = min(
            availableWidth / (PREVIEW_WIDTH_DP * density),
            availableHeight / (PREVIEW_HEIGHT_DP * density)
        )
        if (scale <= 0f) return
        fun scaled(dp: Float) = dp * density * scale

        val inset = scaled(6f)
        val left = paddingLeft + inset
        val right = width - paddingRight - inset
        val top = paddingTop + scaled(4f)
        val bottom = height - paddingBottom - scaled(4f)
        if (right <= left || bottom <= top) return

        box.set(left, top, right, bottom)
        paint.color = surface
        val surfaceRadius = scaled(if (newDesign) 21f else 20f)
        canvas.drawRoundRect(box, surfaceRadius, surfaceRadius, paint)

        val contentLeft = left + scaled(10f)
        val contentRight = right - scaled(10f)
        val isRtl = layoutDirection == LAYOUT_DIRECTION_RTL
        folder?.let { drawable ->
            // Three real list icons, with room for their tab and shadow inside the shared surface.
            val gap = scaled(7f)
            val size = (contentRight - contentLeft - 2 * gap) / 3f
            val iconTop = (top + bottom - size) / 2f
            repeat(3) { index ->
                val iconLeft = contentLeft + index * (size + gap)
                drawable.setBounds(iconLeft.toInt(), iconTop.toInt(), (iconLeft + size).toInt(), (iconTop + size).toInt())
                drawable.draw(canvas)
            }
            return
        }
        val searchTop = top + scaled(5f)
        box.set(contentLeft, searchTop, contentRight, searchTop + scaled(13f))
        paint.color = raisedSurface
        canvas.drawRoundRect(box, scaled(6.5f), scaled(6.5f), paint)
        paint.color = onSurfaceVariant
        paint.alpha = 105
        val searchCenterY = searchTop + scaled(6.5f)
        val searchIconX = if (isRtl) contentRight - scaled(9f) else contentLeft + scaled(9f)
        canvas.drawCircle(searchIconX, searchCenterY, scaled(2.2f), paint)
        val searchTextLeft = if (isRtl) contentLeft + scaled(20f) else contentLeft + scaled(14f)
        val searchTextRight = if (isRtl) contentRight - scaled(14f) else contentRight - scaled(20f)
        box.set(
            searchTextLeft, searchCenterY - scaled(1.2f),
            searchTextRight, searchCenterY + scaled(1.2f)
        )
        canvas.drawRoundRect(box, scaled(1.2f), scaled(1.2f), paint)
        paint.alpha = 255

        val tileTop = searchTop + scaled(20f)
        val gap = scaled(7f)
        val tileWidth = (contentRight - contentLeft - gap) / 2f
        val accentTileLeft = if (isRtl) contentRight - tileWidth else contentLeft
        box.set(accentTileLeft, tileTop, accentTileLeft + tileWidth, tileTop + scaled(26f))
        val tileRadius = if (newDesign) tileRadius(box.height()) else scaled(9f)
        if (newDesign) {
            fun drawTile(tile: KindTileDrawable?, alpha: Int) {
                tile?.setBounds(box.left.toInt(), box.top.toInt(), box.right.toInt(), box.bottom.toInt())
                tile?.alpha = alpha
                tile?.draw(canvas)
            }
            if (accentMix < 1f) drawTile(oldAccentTile, (255 * (1f - accentMix)).toInt())
            drawTile(accentTile, (255 * accentMix).toInt())
        } else {
            drawAccentRoundRect(canvas, box, tileRadius)
        }
        box.offset(if (isRtl) -(tileWidth + gap) else tileWidth + gap, 0f)
        paint.color = raisedSurface
        canvas.drawRoundRect(box, tileRadius, tileRadius, paint)
        paint.color = outline
        paint.alpha = 150
        canvas.drawCircle(box.centerX(), box.centerY(), scaled(4f), paint)
        paint.alpha = 255

        val barTop = tileTop + scaled(36f)
        val fabRadius = scaled(8f)
        // The new design's main buttons are pills; the classic miniature keeps its round FAB.
        val buttonHalfWidth = if (newDesign) scaled(17f) else fabRadius
        val fabCenterX = if (isRtl) contentLeft + buttonHalfWidth else contentRight - buttonHalfWidth
        val barLeft = if (isRtl) fabCenterX + buttonHalfWidth + scaled(7f) else contentLeft
        val barRight = if (isRtl) contentRight else fabCenterX - buttonHalfWidth - scaled(7f)
        box.set(barLeft, barTop, barRight, barTop + scaled(5f))
        paint.color = outline
        canvas.drawRoundRect(box, scaled(2.5f), scaled(2.5f), paint)
        if (isRtl) {
            box.left = box.right - box.width() * storageFill
        } else {
            box.right = box.left + box.width() * storageFill
        }
        drawAccentRoundRect(canvas, box, scaled(2.5f))
        val barCenterY = barTop + scaled(2.5f)
        if (newDesign) {
            box.set(fabCenterX - buttonHalfWidth, barCenterY - fabRadius, fabCenterX + buttonHalfWidth, barCenterY + fabRadius)
            drawAccentRoundRect(canvas, box, fabRadius)
        } else {
            drawAccentCircle(canvas, fabCenterX, barCenterY, fabRadius)
        }

        paint.strokeWidth = scaled(1.8f)
        paint.strokeCap = Paint.Cap.ROUND
        drawAccentContrastCrossFade {
            canvas.drawLine(
                fabCenterX - scaled(3f), barCenterY,
                fabCenterX + scaled(3f), barCenterY, paint
            )
            canvas.drawLine(
                fabCenterX, barCenterY - scaled(3f),
                fabCenterX, barCenterY + scaled(3f), paint
            )
        }
    }

    private fun drawAccentRoundRect(canvas: Canvas, rect: RectF, radius: Float) {
        drawCrossFade { canvas.drawRoundRect(rect, radius, radius, paint) }
    }

    private fun drawAccentCircle(canvas: Canvas, cx: Float, cy: Float, radius: Float) {
        drawCrossFade { canvas.drawCircle(cx, cy, radius, paint) }
    }

    private inline fun drawCrossFade(draw: () -> Unit) {
        if (accentMix < 1f) {
            paint.color = oldAccent
            paint.alpha = (255 * (1f - accentMix)).toInt()
            draw()
        }
        paint.color = accent
        paint.alpha = (255 * accentMix).toInt()
        draw()
        paint.alpha = 255
    }

    private inline fun drawAccentContrastCrossFade(draw: () -> Unit) {
        if (accentMix < 1f) {
            paint.color = contrastColor(oldAccent)
            paint.alpha = (255 * (1f - accentMix)).toInt()
            draw()
        }
        paint.color = contrastColor(accent)
        paint.alpha = (255 * accentMix).toInt()
        draw()
        paint.alpha = 255
    }

    @ColorInt
    private fun contrastColor(@ColorInt background: Int): Int =
        if (ColorUtils.calculateContrast(Color.WHITE, background) >= 3.0) Color.WHITE else Color.BLACK

    @ColorInt
    private fun displayedAccent(): Int = android.animation.ArgbEvaluator().evaluate(
        accentMix, oldAccent, accent
    ) as Int

    companion object {
        private const val PREVIEW_WIDTH_DP = 132f
        private const val PREVIEW_HEIGHT_DP = 84f
        private const val STORAGE_FILL = 0.72f
        private val EMPHASIZED = PathInterpolator(0.2f, 0f, 0f, 1f)
    }
}

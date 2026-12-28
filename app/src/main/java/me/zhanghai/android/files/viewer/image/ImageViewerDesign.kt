/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.app.ActivityOptionsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import coil.load
import com.google.android.material.button.MaterialButton
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.shape.ShapeAppearanceModel
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.coil.RecipeThumbnailRequestTag
import me.zhanghai.android.files.databinding.ImageViewerFragmentBinding
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.design.asHeadline
import me.zhanghai.android.files.design.drawToTheEdge
import me.zhanghai.android.files.design.signColor
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.fileproperties.image.readImageInfo
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.common.getLastModifiedTime
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.ui.IconLabelButton
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.activity
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize

/**
 * The picture viewer in the new design, on image_viewer_fragment_design.xml: the bare picture on black, plain line
 * icons for its actions, a film strip of its neighbours, and the day it was taken as its title. What the actions do stays with
 * [ImageViewerFragment].
 */
internal class ImageViewerDesign(
    private val binding: ImageViewerFragmentBinding, private val owner: LifecycleOwner, onPick: (Int) -> Unit
) {
    private val context = binding.root.context
    private val shade = binding.root.findViewById<View>(R.id.bottomShade)
    private val strip = binding.root.findViewById<RecyclerView>(R.id.filmStrip)
    private val stripAdapter = FilmStripAdapter(owner, onPick)
    private val stripStep = context.dpToDimensionPixelSize(FILM_WIDTH_DP + FILM_GAP_DP)
    private val dateFormatter = context.resources.configuration.locales[0].let { locale ->
        val time = if (DateFormat.is24HourFormat(context)) "HHmm" else "hmma"
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMMyyyy$time"), locale)
    }
    private var titleJob: Job? = null
    private var shownDay: String? = null

    /** On a phone on its side the picture needs the height: no film strip, and the words beside their icons. */
    private val isLow = context.resources.configuration.screenHeightDp < 480

    val infoButton: MaterialButton = binding.root.findViewById(R.id.infoButton)

    /** When the words do not fit beside each other, all give way to their icons. */
    val iconOnlySteps: List<List<IconLabelButton>>

    init {
        context.activity!!.drawToTheEdge()
        strip.layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
        strip.itemAnimator = null
        strip.adapter = stripAdapter
        // Room at both ends, so that the first and the last picture reach the middle too.
        strip.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left == oldRight - oldLeft) return@addOnLayoutChangeListener
            val side = (right - left - stripStep) / 2
            strip.post {
                strip.updatePadding(left = side, right = side)
                centre(animate = false)
            }
        }
        binding.bottomBar.addOnLayoutChangeListener { bar, _, _, _, _, _, _, _, _ ->
            val margin = binding.root.height - bar.top + context.dpToDimensionPixelSize(13)
            val params = strip.layoutParams as FrameLayout.LayoutParams
            if (bar.top > 0 && params.bottomMargin != margin) {
                strip.post { strip.updateLayoutParams<FrameLayout.LayoutParams> { bottomMargin = margin } }
            }
            val shadeHeight = binding.root.height - barsTop + context.dpToDimensionPixelSize(if (isLow) 21 else 55)
            if (bar.top > 0 && shade.layoutParams.height != shadeHeight) {
                shade.post { shade.updateLayoutParams { height = shadeHeight } }
            }
        }

        // Side by side, on a wide screen not further apart than on a phone. Edit, the most wanted one, comes first.
        binding.bottomBar.updateLayoutParams<FrameLayout.LayoutParams> {
            width = if (isLow) {
                FrameLayout.LayoutParams.WRAP_CONTENT
            } else {
                context.dpToDimensionPixelSize(minOf(context.resources.configuration.screenWidthDp - 26, 440))
            }
        }
        // On its side the words lie on the middle of the picture: a bar of their own keeps them readable on fur and snow.
        if (isLow) binding.bottomBar.background = GradientDrawable().apply {
            cornerRadius = context.dpToDimension(28)
            setColor(0xFF1A1B1E.toInt())
        }
        // The only colour: what deletes, at the end of the row.
        val red = ColorStateList.valueOf(StudioTone.RED.signColor(night = true))
        binding.deleteButton.iconTint = red
        binding.deleteButton.setTextColor(red)
        val buttons = listOf(binding.editButton, binding.shareButton, infoButton, binding.deleteButton)
        for (button in buttons) {
            button.springOnTouch()
            // Four words share the width of a phone: they grow with the system's text only as far as they fit.
            button.setTextSize(TypedValue.COMPLEX_UNIT_PX, minOf(if (isLow) context.dpToDimension(14) else button.textSize, context.dpToDimension(14)))
            if (isLow) {
                button.iconGravity = MaterialButton.ICON_GRAVITY_START
                button.iconPadding = context.dpToDimensionPixelSize(8)
                button.minHeight = context.dpToDimensionPixelSize(48)
                // As wide as its word: equal shares would tear icon and word apart.
                context.dpToDimensionPixelSize(16).let { button.updatePadding(left = it, right = it, bottom = 0) }
                button.updateLayoutParams<LinearLayout.LayoutParams> {
                    width = LinearLayout.LayoutParams.WRAP_CONTENT
                    weight = 0f
                }
                continue
            }
            // An icon that lost its word stands in the middle, not above an empty line.
            button.doAfterTextChanged {
                val hasWord = !it.isNullOrEmpty()
                button.iconGravity = if (hasWord) MaterialButton.ICON_GRAVITY_TOP else MaterialButton.ICON_GRAVITY_TEXT_START
                button.minHeight = context.dpToDimensionPixelSize(if (hasWord) 55 else 48)
                button.updatePadding(bottom = if (hasWord) context.dpToDimensionPixelSize(5) else 0)
            }
        }
        // Only now: it remembers how a button looks with its word.
        iconOnlySteps = listOf(buttons.map { IconLabelButton(it) })
    }

    /** The top of all that floats at the bottom: the "Edited" chip stands on it. */
    val barsTop: Int
        get() = if (strip.isVisible && strip.top > 0) strip.top else binding.bottomBar.top

    fun show(paths: List<Path>) {
        // Thumbnails of files on the phone cost little; over a network each would be a download, and an archive, the Tresor or
        // another app's picture would be read as a whole.
        strip.isVisible = !isLow && paths.size > 1 && paths.all { it.isOnPhone }
        stripAdapter.paths = if (strip.isVisible) paths else emptyList()
        // The bar on its own ground needs no shade behind it.
        shade.isVisible = !isLow && paths.isNotEmpty()
    }

    fun select(position: Int, path: Path) {
        if (strip.isVisible) {
            val distance = abs(position - stripAdapter.selected)
            stripAdapter.selected = position
            centre(animate = distance <= 4)
        }
        titleJob?.cancel()
        // Its name says more than the day of a download: a file from elsewhere keeps it as the title.
        if (!path.isOnPhone) return
        // Until the new day is read the old one stays, instead of a name that flashes up.
        showTitle()
        titleJob = owner.lifecycleScope.launch { showDay(path) }
    }

    /** The name went to the details; TalkBack and whoever looks for the file still find it on the picture. */
    private suspend fun showDay(path: Path) {
        val taken = withContext(Dispatchers.IO) {
            runCatching { path.readImageInfo(MimeType.guessFromPath(path.fileName.toString())).exifInfo?.dateTimeOriginal }.getOrNull()
                ?: runCatching { path.getLastModifiedTime().toInstant() }.getOrNull()
        }
        if (taken == null) {
            // Do not keep the previous picture's day when this one has none.
            shownDay = null
            binding.toolbar.title = path.fileName.toString()
            binding.toolbar.asHeadline(16f, 22f, buttonsDp = 124)
            return
        }
        shownDay = taken.atZone(ZoneId.systemDefault()).format(dateFormatter)
        showTitle()
    }

    /** The activity puts the file's name there whenever it sets its title. */
    fun showTitle() {
        binding.toolbar.title = shownDay ?: return
        binding.toolbar.asHeadline(16f, 22f, buttonsDp = 124)
    }

    /** A tap leaves the picture alone. */
    fun onBarsVisible(visible: Boolean, duration: Long) {
        val alpha = if (visible) 1f else 0f
        for (view in listOf(shade, strip)) view.animate().alpha(alpha).setDuration(if (Motion.any) duration else 0).start()
        strip.animate().translationY(if (visible) 0f else (binding.root.height - strip.top).toFloat())
    }

    private fun centre(animate: Boolean) {
        val layout = strip.layoutManager as LinearLayoutManager
        val first = layout.findFirstVisibleItemPosition()
        val view = layout.findViewByPosition(first)
        val isLeftToRight = strip.layoutDirection == View.LAYOUT_DIRECTION_LTR
        if (animate && Motion.any && isLeftToRight && view != null) {
            strip.smoothScrollBy((stripAdapter.selected - first) * stripStep + view.left - strip.paddingLeft, 0)
        } else {
            layout.scrollToPositionWithOffset(stripAdapter.selected, 0)
        }
    }

    /** The editor opens out of its button. */
    fun editorOptions(): ActivityOptionsCompat? {
        val orb = binding.editButton
        if (!Motion.any || !orb.isLaidOut) return null
        return ActivityOptionsCompat.makeClipRevealAnimation(orb, 0, 0, orb.width, orb.height)
    }
}

private const val FILM_WIDTH_DP = 42
private const val FILM_GAP_DP = 2

/** Whether this is a file Ordo can read without a network, another app or a decryption. */
private val Path.isOnPhone: Boolean
    get() = !isArchivePath && runCatching { toFile() }.isSuccess

private suspend fun Path.attributesOrNull(): BasicFileAttributes? = withContext(Dispatchers.IO) {
    runCatching { readAttributes(BasicFileAttributes::class.java) }.getOrNull()
}

/** The neighbours of the picture on screen as small tiles; a tap goes there. */
private class FilmStripAdapter(private val owner: LifecycleOwner, private val onPick: (Int) -> Unit) :
    RecyclerView.Adapter<FilmStripAdapter.Holder>() {
    var paths: List<Path> = emptyList()
        set(value) {
            if (field == value) return
            field = value.toList()
            notifyDataSetChanged()
        }

    var selected = 0
        set(value) {
            if (field == value) return
            val before = field
            field = value
            notifyItemChanged(before, SELECTION)
            notifyItemChanged(value, SELECTION)
        }

    override fun getItemCount(): Int = paths.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val context = parent.context
        val gap = context.dpToDimensionPixelSize(FILM_GAP_DP)
        val picture = ShapeableImageView(context).apply {
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            shapeAppearanceModel = ShapeAppearanceModel.builder().setAllCornerSizes(context.dpToDimension(4)).build()
            strokeColor = ColorStateList.valueOf(Color.WHITE)
            // Half of the rim lies outside the shape.
            context.dpToDimensionPixelSize(1).let { setPadding(it, it, it, it) }
            setBackgroundColor(0)
        }
        val tile = FrameLayout(context).apply {
            layoutParams = RecyclerView.LayoutParams(
                context.dpToDimensionPixelSize(FILM_WIDTH_DP) + gap, ViewGroup.LayoutParams.MATCH_PARENT
            )
            setPadding(gap / 2, 0, gap - gap / 2, 0)
            addView(picture, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        return Holder(tile, picture)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(position)

    override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isEmpty()) holder.bind(position) else holder.showSelected(position == selected, animate = true)
    }

    override fun onViewRecycled(holder: Holder) {
        holder.job?.cancel()
        holder.picture.dispose()
        holder.picture.setImageDrawable(null)
    }

    inner class Holder(tile: View, val picture: ShapeableImageView) : RecyclerView.ViewHolder(tile) {
        var job: Job? = null

        init {
            tile.setOnClickListener {
                val position = bindingAdapterPosition
                if (position != RecyclerView.NO_POSITION) onPick(position)
            }
        }

        fun bind(position: Int) {
            val path = paths[position]
            // The place too: the name alone stands in the title of the screen.
            itemView.contentDescription = "${path.fileName}, " +
                itemView.context.getString(R.string.image_viewer_subtitle_format, position + 1, paths.size)
            showSelected(position == selected, animate = false)
            job?.cancel()
            job = owner.lifecycleScope.launch {
                val attributes = path.attributesOrNull() ?: return@launch
                picture.load(path to attributes) {
                    size(THUMBNAIL_PX, THUMBNAIL_PX)
                    crossfade(Motion.any)
                    tag(RecipeThumbnailRequestTag::class.java, RecipeThumbnailRequestTag)
                }
            }
        }

        /** The picture on screen stands out at its full height with a white rim, the others stand back. */
        fun showSelected(isSelected: Boolean, animate: Boolean) {
            itemView.isSelected = isSelected
            picture.strokeWidth = if (isSelected) picture.context.dpToDimension(2) else 0f
            val scale = if (isSelected) 1f else 0.84f
            val alpha = if (isSelected) 1f else 0.55f
            picture.animate().cancel()
            if (animate && Motion.any) {
                picture.animate().scaleX(scale).scaleY(scale).alpha(alpha).setDuration(260).start()
            } else {
                picture.scaleX = scale
                picture.scaleY = scale
                picture.alpha = alpha
            }
        }
    }

    companion object {
        private const val THUMBNAIL_PX = 192
        private val SELECTION = Any()
    }
}

/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.image

import android.content.res.ColorStateList
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.InsetDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import coil.imageLoader
import coil.load
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.google.android.material.button.MaterialButton
import com.google.android.material.imageview.ShapeableImageView
import com.google.android.material.shape.ShapeAppearanceModel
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
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.OrbDrawable
import me.zhanghai.android.files.design.PictureBackdropDrawable
import me.zhanghai.android.files.design.StudioTone
import me.zhanghai.android.files.design.alwaysNight
import me.zhanghai.android.files.design.floatAsGlass
import me.zhanghai.android.files.design.glassButtons
import me.zhanghai.android.files.design.signColor
import me.zhanghai.android.files.design.springOnTouch
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.ui.IconLabelButton
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.activity
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr

/**
 * The picture viewer in the new design, on image_viewer_fragment_design.xml: the picture's own colours behind it, its actions as
 * orbs on glass, and a film strip of its neighbours. What the actions do stays with [ImageViewerFragment].
 */
internal class ImageViewerDesign(
    private val binding: ImageViewerFragmentBinding, private val owner: LifecycleOwner, onPick: (Int) -> Unit
) {
    private val context = binding.root.context
    private val backdrop = binding.root.findViewById<View>(R.id.backdrop)
    private val backdropBefore = binding.root.findViewById<View>(R.id.backdropBefore)
    private val backdropNow = binding.root.findViewById<View>(R.id.backdropNow)
    private val strip = binding.root.findViewById<RecyclerView>(R.id.filmStrip)
    private val stripAdapter = FilmStripAdapter(owner, onPick)
    private val stripStep = context.dpToDimensionPixelSize(FILM_WIDTH_DP + FILM_GAP_DP)
    private var backdropPath: Path? = null
    private var backdropJob: Job? = null

    val infoButton: MaterialButton = binding.root.findViewById(R.id.infoButton)

    /** The buttons that lose their word when the row gets too narrow, step by step; Edit keeps its word longest. */
    val iconOnlySteps: List<List<IconLabelButton>>

    init {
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
        }

        // The viewer is dark in the light mode too.
        val night = context.alwaysNight()
        binding.toolbar.glassButtons(night)
        val radius = context.dpToDimension(34)
        binding.bottomBar.floatAsGlass(
            binding.blurTarget, context.activity!!, context.getColorByAttr(com.google.android.material.R.attr.colorSurface), radius,
            GlassDrawable(night, radius)
        )
        val signs = listOf(
            binding.shareButton to StudioTone.CYAN, infoButton to StudioTone.GOLD, binding.deleteButton to StudioTone.RED
        )
        for ((button, tone) in signs) {
            // As much room as the orb beside it, so that all words stand on one line.
            button.icon = InsetDrawable(button.icon, context.dpToDimensionPixelSize(13))
            button.iconTint = ColorStateList.valueOf(tone.signColor(night = true))
        }
        binding.editButton.iconTint = null
        binding.editButton.icon = OrbDrawable(
            context, StudioTone.VIOLET.tone(), ContextCompat.getDrawable(context, R.drawable.edit_icon), glow = true
        )
        val others = signs.map { (button, _) -> IconLabelButton(button) }
        iconOnlySteps = listOf(others, others + IconLabelButton(binding.editButton))
        (others.map { it.button } + binding.editButton).forEach { it.springOnTouch() }
    }

    /** The top of all that floats at the bottom: the "Edited" chip stands on it. */
    val barsTop: Int
        get() = if (strip.isVisible) strip.top else binding.bottomBar.top

    fun show(paths: List<Path>) {
        // Thumbnails of files on the phone cost little; over a network each would be a download, and an archive, the Tresor or
        // another app's picture would be read as a whole.
        val isCheap = paths.size > 1 && paths.all { it.isOnPhone }
        // On a phone on its side the picture needs the height.
        strip.isVisible = isCheap && context.resources.configuration.screenHeightDp >= 480
        stripAdapter.paths = if (strip.isVisible) paths else emptyList()
        if (paths.isEmpty()) showBackdrop(null)
    }

    fun select(position: Int, path: Path) {
        if (strip.isVisible) {
            val distance = abs(position - stripAdapter.selected)
            stripAdapter.selected = position
            centre(animate = distance <= 4)
        }
        if (backdropPath == path) return
        backdropPath = path
        backdropJob?.cancel()
        if (!path.isOnPhone) return showBackdrop(null)
        backdropJob = owner.lifecycleScope.launch {
            val attributes = path.attributesOrNull() ?: return@launch showBackdrop(null)
            val request = ImageRequest.Builder(context).data(path to attributes).size(BACKDROP_PX, BACKDROP_PX).allowHardware(false)
                .tag(RecipeThumbnailRequestTag::class.java, RecipeThumbnailRequestTag).build()
            val bitmap = ((context.imageLoader.execute(request) as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
            showBackdrop(bitmap?.let { PictureBackdropDrawable(it) })
        }
    }

    /** The new picture's colours come up over those of the one before. */
    private fun showBackdrop(drawable: PictureBackdropDrawable?) {
        backdropNow.animate().cancel()
        backdropBefore.background = backdropNow.background
        backdropNow.background = drawable
        if (drawable == null) backdropBefore.background = null
        if (!Motion.any) return
        backdropNow.alpha = 0f
        backdropNow.animate().alpha(1f).setDuration(300).start()
    }

    /** A tap on the picture leaves it alone on black. */
    fun onBarsVisible(visible: Boolean, duration: Long) {
        val alpha = if (visible) 1f else 0f
        for (view in listOf(backdrop, strip)) view.animate().alpha(alpha).setDuration(if (Motion.any) duration else 0).start()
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

    companion object {
        private const val BACKDROP_PX = 96
    }
}

private const val FILM_WIDTH_DP = 42
private const val FILM_GAP_DP = 5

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
            shapeAppearanceModel = ShapeAppearanceModel.builder().setAllCornerSizes(context.dpToDimension(8)).build()
            strokeColor = ColorStateList.valueOf(android.graphics.Color.WHITE)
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
            val alpha = if (isSelected) 1f else 0.7f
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

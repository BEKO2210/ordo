/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.content.Context
import android.graphics.Color
import android.text.TextUtils
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.isInvisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import android.content.res.ColorStateList
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import coil.dispose
import coil.load
import me.zhanghai.android.files.coil.TileSizeResolver
import me.zhanghai.android.files.databinding.HomeGoldenTileBinding
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.KindTileDrawable
import me.zhanghai.android.files.design.PageActivity
import me.zhanghai.android.files.design.SignOnGlassDrawable
import me.zhanghai.android.files.design.TitleCoverDrawable
import me.zhanghai.android.files.design.clipToRoundRect
import me.zhanghai.android.files.design.kind
import me.zhanghai.android.files.design.signGround
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.MimeTypeIcon
import me.zhanghai.android.files.file.asMimeTypeOrNull
import me.zhanghai.android.files.file.icon
import me.zhanghai.android.files.file.iconRes
import me.zhanghai.android.files.file.bindFolderIcon
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.WordLabel
import me.zhanghai.android.files.databinding.HomeCategoryItemBinding
import me.zhanghai.android.files.databinding.HomeCategoryStripItemBinding
import me.zhanghai.android.files.databinding.HomeRecentItemBinding
import me.zhanghai.android.files.databinding.HomeStorageItemBinding
import me.zhanghai.android.files.databinding.HomeQuickAccessItemBinding
import me.zhanghai.android.files.launcher.BuiltInApp
import me.zhanghai.android.files.navigation.homeIcon
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.WordBreaks
import me.zhanghai.android.files.util.activity
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.getDimensionPixelSizeByAttr
import me.zhanghai.android.files.util.getQuantityString
import java.util.Locale
import me.zhanghai.android.files.analysis.StorageInsights

class RecentFileAdapter(
    private val onClick: (RecentFile) -> Unit,
    private val onLongClick: (android.view.View, RecentFile) -> Unit
) :
    RecyclerView.Adapter<RecentFileAdapter.ViewHolder>() {
    var items: List<RecentFile> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    var isRow = false
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    /** What the page keeps free at both sides together, for the width of the row's cards. */
    var sideInsets = 0
        set(value) {
            if (field == value) return
            field = value
            notifyDataSetChanged()
        }

    var columns = COLUMNS
        set(value) {
            if (field == value) return
            field = value
            notifyDataSetChanged()
        }

    var nameLines = 1
        set(value) {
            if (field == value) return
            field = value
            notifyDataSetChanged()
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = ViewHolder(
        HomeRecentItemBinding.inflate(LayoutInflater.from(parent.context), parent, false), parent
    )

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.itemView.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            width = if (isRow) {
                // The list spans the screen; its width may still be 0 on the first layout pass.
                val view = holder.itemView
                val listWidth = if (Settings.isNewDesign) holder.listWidth else view.resources.displayMetrics.widthPixels - sideInsets
                val padding = view.context.getDimensionPixelSizeByAttr(R.attr.ordoCardListGutter)
                homeRecentRowWidth(listWidth - 2 * padding, leftMargin + rightMargin, columns, Settings.isNewDesign)
            } else {
                ViewGroup.LayoutParams.MATCH_PARENT
            }
        }
        holder.bind(items[position])
    }

    override fun onViewRecycled(holder: ViewHolder) {
        if (Settings.isNewDesign) holder.recycle()
    }

    companion object {
        const val COLUMNS = 4
    }

    inner class ViewHolder(private val binding: HomeRecentItemBinding, private val list: ViewGroup) :
        RecyclerView.ViewHolder(binding.root) {
        val listWidth: Int
            get() = list.width.takeIf { it > 0 } ?: itemView.resources.displayMetrics.widthPixels - sideInsets

        fun recycle() {
            binding.thumbnailImage.dispose()
        }

        fun bind(item: RecentFile) {
            val iconRes = (item.mimeType?.asMimeTypeOrNull() ?: MimeType.GENERIC).iconRes
            val isDirectory = iconRes == R.drawable.file_directory_icon
            if (Settings.isNewDesign) {
                val tile = (item.mimeType?.asMimeTypeOrNull() ?: MimeType.GENERIC).icon
                binding.root.setCardBackgroundColor(Color.TRANSPARENT)
                binding.nameText.gravity = Gravity.CENTER_HORIZONTAL
                binding.thumbnailImage.clipToRoundRect(binding.root.context.dpToDimension(13f))
                binding.thumbnailImage.apply {
                    dispose()
                    focusCropEnabled = false
                    imageMatrix = android.graphics.Matrix()
                    scaleType = ImageView.ScaleType.FIT_XY
                    background = GlassDrawable(context, context.dpToDimension(13f))
                    val available = listWidth -
                        2 * context.getDimensionPixelSizeByAttr(R.attr.ordoCardListGutter)
                    val margins = binding.root.layoutParams as ViewGroup.MarginLayoutParams
                    legacyWidth = available / homeRecentColumns(resources.configuration.screenWidthDp) -
                        margins.leftMargin - margins.rightMargin
                    val font = binding.nameText.paint.fontMetricsInt
                    val fontPadding = if (binding.nameText.includeFontPadding) font.bottom - font.descent + font.ascent - font.top else 0
                    captionHeight = binding.nameText.lineHeight * nameLines + binding.nameText.paddingTop +
                        binding.nameText.paddingBottom + fontPadding + margins.topMargin + margins.bottomMargin
                    requestLayout()
                    bindFolderIcon(item.path, isDirectory, tile = tile)
                    if (tile == MimeTypeIcon.AUDIO) {
                        // Songs without a cover are told apart by the one painted from their title.
                        val note = ContextCompat.getDrawable(context, R.drawable.audio_icon_white_24dp)
                        setImageDrawable(TitleCoverDrawable(item.name, note))
                    } else if (!isDirectory) {
                        // The kind's sign on glass, as on the tiles: filled with the kind's colour, a row of
                        // files without pictures read as grey placeholders.
                        val sign = KindTileDrawable(
                            tile.kind.tone(context), AppCompatResources.getDrawable(context, tile.resourceId),
                            context.dpToDimension(34f)
                        )
                        setImageDrawable(
                            SignOnGlassDrawable(
                                GlassDrawable(context, context.dpToDimension(13f)), sign,
                                resources.getDimensionPixelSize(R.dimen.home_golden_sign)
                            )
                        )
                    }
                    val picture = drawable
                    item.attributes?.let { attributes ->
                        load(item.path to attributes) {
                            placeholder(picture)
                            error(picture)
                            size(TileSizeResolver(this@apply))
                            crossfade(false)
                            scale(coil.size.Scale.FILL)
                            listener(onSuccess = { _, _ -> focusCropEnabled = true })
                        }
                    }
                }
            } else {
            binding.thumbnailImage.bindFolderIcon(item.path, isDirectory)
            binding.thumbnailImage.apply {
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                val attributes = item.attributes
                if (attributes == null) {
                    dispose()
                    setImageResource(iconRes)
                    return@apply
                }
                load(item.path to attributes) {
                    placeholder(iconRes)
                    error(iconRes)
                    listener(onSuccess = { _, _ -> scaleType = ImageView.ScaleType.CENTER_CROP })
                }
            }
            }
            binding.nameText.isSingleLine = nameLines == 1
            binding.nameText.maxLines = nameLines
            // Two lines wrap after a dot, dash or underscore, never inside a word ("…_092.hp|rof"); a recycled view
            // may still carry the middle ellipsis keepWordsWhole gave an earlier name.
            binding.nameText.ellipsize = TextUtils.TruncateAt.END
            binding.nameText.text = WordBreaks.breakableName(item.name)
            WordBreaks.keepWordsWhole(binding.nameText)
            binding.root.setOnClickListener { onClick(item) }
            binding.root.setOnLongClickListener {
                onLongClick(it, item)
                true
            }
            ViewCompat.replaceAccessibilityAction(
                binding.root,
                AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
                binding.root.context.getString(R.string.home_recent_file_actions, item.name),
                null
            )
        }
    }
}

class TileAdapter : RecyclerView.Adapter<TileAdapter.ViewHolder>() {
    var items: List<HomeTile> = emptyList()
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    // Columns of the grid the tiles lie in; decides which tiles of an incomplete last row become strips.
    var columns = 0
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    /** The grid for [columns]: full rows one column per tile, an incomplete last row across the whole width. */
    fun createLayoutManager(context: Context) = GridLayoutManager(context, homeTileSpanCount(columns)).apply {
        spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int = homeTileSpanSize(position, itemCount, columns)
        }
    }

    override fun getItemViewType(position: Int): Int =
        if (columns > 0 && homeTileIsStrip(position, items.size, columns)) VIEW_TYPE_STRIP else VIEW_TYPE_TILE

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (Settings.isNewDesign) {
            // An incomplete last row shares the width equally; its tiles look like the others.
            val binding = HomeGoldenTileBinding.inflate(inflater, parent, false)
            binding.root.clipToRoundRect(parent.context.dpToDimension(21f))
            ViewHolder(binding.root, binding.iconImage, binding.nameText, binding.descriptionText)
        } else if (viewType == VIEW_TYPE_STRIP) {
            val binding = HomeCategoryStripItemBinding.inflate(inflater, parent, false)
            ViewHolder(binding.root, binding.iconImage, binding.nameText, binding.descriptionText)
        } else {
            val binding = HomeCategoryItemBinding.inflate(inflater, parent, false)
            ViewHolder(binding.root, binding.iconImage, binding.nameText, binding.descriptionText)
        }
    }

    override fun getItemCount() = items.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val width = columns.coerceAtLeast(1)
        val start = position - position % width
        holder.bind(items[position], items.subList(start, minOf(itemCount, start + width)))
    }

    class ViewHolder(
        root: View,
        private val iconImage: ImageView,
        private val nameText: WordLabel,
        private val descriptionText: WordLabel
    ) : RecyclerView.ViewHolder(root) {
        fun bind(item: HomeTile, row: List<HomeTile> = listOf(item)) {
            nameText.peers = row.map { itemView.context.getText(it.titleRes) }
            descriptionText.peers = row.mapNotNull { it.summary }
            if (Settings.isNewDesign) {
                val context = itemView.context
                val tone = kindOf(item.colorRes).tone(context)
                // The kind's colour as a round sign (its radius is more than half, so it is a circle) on glass that
                // lets this colour shine through behind it: the owner's choice (23.12.2026) over plain glass.
                iconImage.setImageDrawable(
                    KindTileDrawable(tone, AppCompatResources.getDrawable(context, item.iconRes), context.dpToDimension(34f))
                )
                itemView.background = GlassDrawable(context, glow = tone.at(0.5f))
            } else {
                iconImage.setTintedCircleIcon(item.iconRes, item.colorRes)
            }
            nameText.setText(item.titleRes)
            descriptionText.text = item.summary
            descriptionText.isInvisible = item.summary == null
            itemView.contentDescription = item.description
            itemView.setOnClickListener { item.onClick() }
        }
    }

    private companion object {
        const val VIEW_TYPE_TILE = 0
        const val VIEW_TYPE_STRIP = 1
    }
}

/**
 * The storage card's percentage, worded exactly as the analysis shows it ([StorageInsights.share]); [shown] is the
 * share of [used] drawn so far while the bar grows or moves, so the label never jumps to another wording on the way.
 */
internal fun storagePercentLabel(used: Long, total: Long, shown: Float = 1f, locale: Locale = Locale.getDefault()): String =
    StorageInsights.share(if (shown >= 1f) used else Math.round(used * shown.toDouble()), total, locale)

class StorageAdapter(
    private val onAnalyze: (StorageSummary) -> Unit,
    private val onClick: (StorageSummary) -> Unit
) :
    RecyclerView.Adapter<StorageAdapter.ViewHolder>() {
    var items: List<StorageSummary> = emptyList()
        set(value) { field = value; notifyDataSetChanged() }
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = ViewHolder(
        HomeStorageItemBinding.inflate(LayoutInflater.from(parent.context), parent, false)
    )
    override fun getItemCount() = items.size
    override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.bind(items[position])
    inner class ViewHolder(private val binding: HomeStorageItemBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: StorageSummary) {
            val context = binding.root.context
            // Storage belongs to no file type, so it wears the chosen accent like its bar.
            binding.iconImage.setTintedCircleIconColor(
                item.iconRes,
                context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
            )
            binding.nameText.text = item.name
            binding.descriptionText.text = context.getString(
                R.string.home_storage_summary,
                item.used.asFileSize().formatHumanReadable(context),
                item.total.asFileSize().formatHumanReadable(context)
            )
            val progress = if (item.total > 0) {
                (item.used.toDouble() / item.total * 1000).toInt().coerceIn(0, 1000)
            } else {
                0
            }
            // The number counts up with the bar, which waits until it is scrolled into view.
            // Only a changed number is set: each setText on the wrap_content label lays out the whole home screen.
            binding.usageBar.onProgress = {
                val text = storagePercentLabel(item.used, item.total, it)
                if (binding.percentText.text.toString() != text) binding.percentText.text = text
            }
            // TalkBack reads the real value even before the bar has counted up.
            binding.percentText.contentDescription = storagePercentLabel(item.used, item.total)
            // The chosen accent, a lighter tone flowing into the full one; amber to red once the storage is nearly full.
            val accent = context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
            binding.usageBar.gradient = if (progress >= 900) {
                intArrayOf(ContextCompat.getColor(context, R.color.chart_audio), ContextCompat.getColor(context, R.color.chart_video))
            } else {
                intArrayOf(ColorUtils.blendARGB(accent, Color.WHITE, 0.35f), accent)
            }
            // Keyed by the volume: a recycled card that showed another volume grows in instead of moving from its number.
            binding.usageBar.setParts(listOf(accent to item.used), item.total, item.path)
            binding.analyzeButton.setOnClickListener { onAnalyze(item) }
            binding.root.setOnClickListener { onClick(item) }
            binding.openButton.setOnClickListener { onClick(item) }
        }
    }
}

internal fun ImageView.setAppIcon(app: BuiltInApp) {
    background = null
    imageTintList = null
    setPadding(0, 0, 0, 0)
    setImageDrawable(app.homeIcon(context))
}

class QuickAccessAdapter(
    private val onClick: (QuickAccessItem) -> Unit,
    private val onLongClick: (View, QuickAccessItem) -> Unit
) :
    RecyclerView.Adapter<QuickAccessAdapter.ViewHolder>() {
    var items: List<QuickAccessItem> = emptyList()
        set(value) { field = value; notifyDataSetChanged() }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        if (!Settings.isNewDesign) {
            val binding = HomeQuickAccessItemBinding.inflate(inflater, parent, false)
            return ViewHolder(binding.root, binding.iconImage, binding.nameText)
        }
        // The form of the category tiles in a quiet colour.
        val binding = HomeGoldenTileBinding.inflate(inflater, parent, false)
        binding.root.background = GlassDrawable(parent.context)
        binding.root.clipToRoundRect(parent.context.dpToDimension(21f))
        binding.root.minimumHeight = parent.context.dpToDimensionPixelSize(76)
        binding.nameText.setTextColor(
            parent.context.getColorByAttr(com.google.android.material.R.attr.colorOnSurface)
        )
        binding.descriptionText.isVisible = false
        return ViewHolder(binding.root, binding.iconImage, binding.nameText)
    }

    override fun getItemCount() = items.size
    /** Allow a wrap between words. The longest localised word decides how many columns fit. */
    fun columns(list: RecyclerView, maximum: Int, widthDp: Int): Int {
        if (items.none { it.kind is QuickAccessKind.App }) return maximum
        val context = list.context
        val paint = android.text.TextPaint().apply {
            textSize = android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_SP, 15f, context.resources.displayMetrics
            )
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        }
        val longest = items.filter { it.kind is QuickAccessKind.App }
            .flatMap { it.name.split(' ') }.maxOf { paint.measureText(it) }
        val space = context.dpToDimensionPixelSize(widthDp) - list.paddingLeft - list.paddingRight
        val margin = context.dpToDimensionPixelSize(if (Settings.isNewDesign) 18 else 32)
        return (space / (longest + margin + 2)).toInt().coerceIn(1, maximum)
    }

    // Folder colour observers and app icons never share a holder.
    override fun getItemViewType(position: Int) = if (items[position].kind is QuickAccessKind.App) 1 else 0
    override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.bind(items[position])

    inner class ViewHolder(root: View, private val iconImage: ImageView, private val nameText: TextView) :
        RecyclerView.ViewHolder(root) {
        fun bind(item: QuickAccessItem) {
            if (item.kind is QuickAccessKind.App) {
                iconImage.setAppIcon(item.kind.app)
                (iconImage.layoutParams as android.widget.LinearLayout.LayoutParams).gravity = android.view.Gravity.CENTER_HORIZONTAL
                nameText.gravity = android.view.Gravity.CENTER
                nameText.maxLines = 2
                nameText.ellipsize = null
            } else {
                iconImage.setTintedCircleIcon(item.iconRes, quickAccessColor(item.iconRes))
                iconImage.bindFolderIcon(
                    item.path, Settings.isNewDesign || item.iconRes == R.drawable.directory_icon_white_24dp, iconImage.imageTintList
                )
            }
            nameText.text = item.name
            itemView.setOnClickListener { onClick(item) }
            itemView.setOnLongClickListener {
                onLongClick(it, item)
                true
            }
            ViewCompat.replaceAccessibilityAction(
                itemView,
                AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_LONG_CLICK,
                itemView.context.getString(R.string.home_quick_access_actions, item.name),
                null
            )
        }
    }
}

// Same colors as the matching categories; a folder without its own pictogram gets the neutral blue.
@ColorRes
internal fun quickAccessColor(@DrawableRes iconRes: Int): Int = when (iconRes) {
    R.drawable.camera_icon_white_24dp, R.drawable.image_icon_white_24dp -> R.color.home_images
    R.drawable.video_icon_white_24dp -> R.color.home_videos
    R.drawable.audio_icon_white_24dp, R.drawable.podcast_icon_white_24dp -> R.color.home_audio
    R.drawable.document_icon_white_24dp -> R.color.home_documents
    R.drawable.download_icon_white_24dp -> R.color.home_downloads
    else -> R.color.home_backup
}

/** A tile's round sign as the home screen draws it in the design in use; the view comes laid out for the classic one. */
fun ImageView.setTileSign(@DrawableRes iconRes: Int, @ColorRes colorRes: Int) {
    if (!Settings.isNewDesign) return setTintedCircleIcon(iconRes, colorRes)
    background = null
    setPadding(0, 0, 0, 0)
    imageTintList = null
    setImageDrawable(
        KindTileDrawable(
            kindOf(colorRes).tone(context), AppCompatResources.getDrawable(context, iconRes),
            context.dpToDimension(34f)
        )
    )
}

// Icon in its category color on a 15 % tinted circle, the tonal look of Material 3.
fun ImageView.setTintedCircleIcon(@DrawableRes iconRes: Int, @ColorRes colorRes: Int) {
    if (Settings.isNewDesign && context.activity is PageActivity) return setOrbSign(iconRes, colorRes)
    setTintedCircleIconColor(iconRes, ContextCompat.getColor(context, colorRes))
}

/** On the pages and sheets of the new design the same white sign on its tone as on the home screen. */
fun ImageView.setOrbSign(@DrawableRes iconRes: Int, @ColorRes colorRes: Int) {
    background = signGround(kindOf(colorRes).tone(context))
    backgroundTintList = null
    setImageResource(iconRes)
    imageTintList = ColorStateList.valueOf(Color.WHITE)
}

fun ImageView.setTintedCircleIconColor(@DrawableRes iconRes: Int, @ColorInt color: Int) {
    setImageResource(iconRes)
    imageTintList = ColorStateList.valueOf(color)
    backgroundTintList = ColorStateList.valueOf(ColorUtils.setAlphaComponent(color, 0x26))
}

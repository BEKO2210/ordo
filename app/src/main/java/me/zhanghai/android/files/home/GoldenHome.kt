/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.TextViewCompat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.analysis.StackedBarView
import me.zhanghai.android.files.databinding.HomeFragmentBinding
import me.zhanghai.android.files.design.GlassDrawable
import me.zhanghai.android.files.design.Kind
import me.zhanghai.android.files.design.KindTileDrawable
import me.zhanghai.android.files.design.clipToRoundRect
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.util.getColorByAttr

/** What the home screen shows differently in the new design: tiles in full colour first, then what is free. */
class GoldenHome(
    private val binding: HomeFragmentBinding,
    private val onStorage: (StorageSummary) -> Unit,
    private val onAnalyze: (StorageSummary) -> Unit
) {
    private val storages = binding.goldenStorages

    /** The bars of the storages, for the home screen to hold and replay. */
    val bars: List<StackedBarView>
        get() = storages.children.map { it.findViewById<StackedBarView>(R.id.usageBar) }.toList()

    init {
        val resources = binding.root.resources
        val padding = resources.getDimensionPixelSize(R.dimen.home_golden_list_padding)
        val margin = resources.getDimensionPixelSize(R.dimen.home_golden_tile_margin)
        binding.categoryList.updatePadding(left = padding, top = margin, right = padding)
        binding.quickAccessList.updatePadding(left = padding, right = padding)
        // Vault and cloud: two equal halves in the tiles' measure.
        binding.toolCards.updatePadding(left = padding, right = padding)
        for (card in listOf(binding.vaultCard, binding.cloudCard)) {
            card.updateLayoutParams<ViewGroup.MarginLayoutParams> { setMargins(margin, margin, margin, margin) }
            card.radius = resources.getDimension(R.dimen.phi_radius_l)
        }
        val accent = binding.root.context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
        for (card in listOf(binding.vaultCard, binding.cloudCard)) {
            card.setCardBackgroundColor(Color.TRANSPARENT)
            card.cardElevation = 0f
            (card.getChildAt(0) ?: card).background = GlassDrawable(card.context)
        }
        // The same round signs as the tiles beside them.
        for ((icon, res) in listOf(
            binding.vaultIcon to R.drawable.lock_icon_white_24dp, binding.cloudIcon to R.drawable.cloud_icon_white_24dp
        )) {
            val context = icon.context
            icon.background = null
            icon.setPadding(0, 0, 0, 0)
            icon.imageTintList = null
            icon.setImageDrawable(
                KindTileDrawable(
                    Kind.SAFE.tone(context), AppCompatResources.getDrawable(context, res), context.dpToDimension(34f)
                )
            )
        }
        binding.assistantButton.imageTintList = ColorStateList.valueOf(accent)
        binding.storageList.isVisible = false
        storages.isVisible = true
        for (title in listOf(binding.recentTitle, binding.categoryTitle, binding.storageTitle, binding.quickAccessTitle)) {
            TextViewCompat.setTextAppearance(title, R.style.TextAppearance_Ordo_Display_Section)
        }
    }

    /**
     * [tiles] with [tools] (vault and cloud, unless hidden) among them where that fills the rows of three, else
     * beside them as cards of their own.
     */
    fun arrange(tiles: List<HomeTile>, tools: List<HomeTile>): List<HomeTile> {
        val together = tools.isNotEmpty() && tiles.size % 3 != 0 && (tiles.size + tools.size) % 3 == 0
        binding.toolCards.isVisible = tools.isNotEmpty() && !together
        return if (together) tiles + tools else tiles
    }

    fun bindStorages(state: HomeState) {
        // Keeps the views that are there, so that an update neither flickers nor restarts the bars.
        while (storages.childCount > state.storages.size) storages.removeViewAt(storages.childCount - 1)
        while (storages.childCount < state.storages.size) {
            LayoutInflater.from(storages.context).inflate(R.layout.home_golden_storage, storages)
            storages.getChildAt(storages.childCount - 1).apply {
                background = GlassDrawable(context)
                clipToRoundRect(context.dpToDimension(21f))
            }
        }
        // Two or three storages stand side by side where the screen is wide: stacked, each was a wide, empty card.
        val count = state.storages.size
        val beside = count in 2..3 && storages.resources.configuration.screenWidthDp >= 600
        storages.orientation = if (beside) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        val side = storages.resources.getDimensionPixelSize(R.dimen.phi_21)
        val between = storages.resources.getDimensionPixelSize(R.dimen.home_golden_tile_margin)
        storages.children.forEachIndexed { index, view ->
            view.updateLayoutParams<LinearLayout.LayoutParams> {
                width = if (beside) 0 else ViewGroup.LayoutParams.MATCH_PARENT
                weight = if (beside) 1f else 0f
                marginStart = if (beside && index > 0) between else side
                marginEnd = if (beside && index < count - 1) between else side
            }
        }
        state.storages.forEachIndexed { index, storage -> bindStorage(storages.getChildAt(index), storage, state) }
    }

    private fun bindStorage(view: View, storage: StorageSummary, state: HomeState) {
        val context = view.context
        val free = (storage.total - storage.used).coerceAtLeast(0).asFileSize().formatHumanReadable(context)
        val total = storage.total.asFileSize().formatHumanReadable(context)
        view.findViewById<TextView>(R.id.storageFree).text = context.getString(R.string.home_storage_free, free)
        view.findViewById<TextView>(R.id.storageOf).text =
            context.getString(R.string.home_storage_of, total, storage.name)
        val bar = view.findViewById<StackedBarView>(R.id.usageBar)
        val accent = context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
        bar.setParts(listOf(accent to storage.used), storage.total, storage.path)
        // The kinds are counted over all storages, so only a single one can be divided by them.
        val parts = if (state.storages.size == 1) {
            legendParts(storageParts(storage.used, state.categories).filter { it.first != null })
        } else {
            emptyList()
        }
        val mine = parts.sumOf { it.second }
        view.findViewById<TextView>(R.id.kindTitle).apply {
            isVisible = mine > 0
            text = context.getString(
                R.string.home_storage_mine, context.getString(R.string.analysis_kind_mine),
                mine.asFileSize().formatHumanReadable(context)
            )
        }
        view.findViewById<StackedBarView>(R.id.kindBar).apply {
            isVisible = mine > 0
            setParts(
                parts.map { (category, size) ->
                    val color = if (category != null) {
                        kindOf(category.colorRes).tone(context).at(0.35f)
                    } else {
                        context.getColorByAttr(com.google.android.material.R.attr.colorOutline)
                    }
                    color to size
                },
                maxOf(mine, 1), storage.path
            )
        }
        view.findViewById<TextView>(R.id.storageLegend).text = parts.takeIf { mine > 0 }?.let { storageLegend(context, it) }
            // Says at least what the filled part of the bar is.
            ?: SpannableStringBuilder().apply {
                append("●", ForegroundColorSpan(accent), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                append("\u00a0" + context.getString(R.string.home_storage_used, storage.used.asFileSize().formatHumanReadable(context)))
            }
        view.findViewById<View>(R.id.analyzeButton).setOnClickListener { onAnalyze(storage) }
        view.setOnClickListener { onStorage(storage) }
    }
}

/** What the colours of the bar stand for: the three largest kinds by name, everything else as one. */
private fun storageLegend(context: Context, parts: List<Pair<HomeCategory?, Long>>): CharSequence {
    val entries = parts.map { (category, size) ->
        if (category != null) {
            Triple(kindOf(category.colorRes).tone(context).at(0.35f), context.getString(category.titleRes), size)
        } else {
            Triple(
                context.getColorByAttr(com.google.android.material.R.attr.colorOutline),
                context.getString(R.string.home_storage_other), size
            )
        }
    }
    return SpannableStringBuilder().apply {
        for ((color, name, size) in entries.filter { it.third > 0 }) {
            if (isNotEmpty()) append("     ")
            append("●", ForegroundColorSpan(color), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            // Stays with its dot when the line breaks.
            append("\u00a0$name\u00a0${size.asFileSize().formatHumanReadable(context)}".replace(' ', '\u00a0'))
        }
    }
}

/** What the bar and its legend both show of [parts]: the three largest kinds, everything else as one (null). */
internal fun legendParts(parts: List<Pair<HomeCategory?, Long>>): List<Pair<HomeCategory?, Long>> {
    val kinds = parts.filter { it.first != null }.take(3)
    val rest = parts.sumOf { it.second } - kinds.sumOf { it.second }
    return if (rest > 0) kinds + (null to rest) else kinds
}

/**
 * What fills [used] bytes: each kind of file, largest first, and the rest (apps, system) as null. Downloads are left
 * out, their files are counted with their kind already.
 */
internal fun storageParts(used: Long, categories: List<CategorySummary>): List<Pair<HomeCategory?, Long>> {
    val kinds = categories.filter { it.category != HomeCategory.DOWNLOADS && it.size > 0 }.sortedByDescending { it.size }
    val rest = used - kinds.sumOf { it.size }
    if (rest < 0) return listOf(null to used)
    return kinds.map { it.category to it.size } + (null to rest)
}

/** The kind behind the pale tint the classic tile uses. */
internal fun kindOf(@ColorRes classic: Int): Kind = when (classic) {
    R.color.home_images -> Kind.IMAGE
    R.color.home_screenshots -> Kind.SCREENSHOT
    R.color.home_videos -> Kind.VIDEO
    R.color.home_audio -> Kind.AUDIO
    R.color.home_documents -> Kind.DOCUMENT
    R.color.home_downloads -> Kind.DOWNLOAD
    R.color.home_apks -> Kind.APP
    R.color.home_archives -> Kind.ARCHIVE
    R.color.home_apps, R.color.home_analysis -> Kind.TOOLS
    R.color.home_vault, R.color.home_backup -> Kind.SAFE
    else -> Kind.OTHER
}

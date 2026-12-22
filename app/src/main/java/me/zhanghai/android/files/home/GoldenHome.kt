/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.annotation.ColorRes
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.TextViewCompat
import me.zhanghai.android.files.R
import me.zhanghai.android.files.analysis.StackedBarView
import me.zhanghai.android.files.databinding.HomeFragmentBinding
import me.zhanghai.android.files.design.Kind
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
        binding.categoryTitle.isVisible = false
        binding.categoryList.updatePadding(left = padding, top = margin, right = padding)
        binding.quickAccessList.updatePadding(left = padding, right = padding)
        // Vault and cloud: two equal halves in the tiles' measure.
        binding.toolCards.updatePadding(left = padding, right = padding)
        for (card in listOf(binding.vaultCard, binding.cloudCard)) {
            card.updateLayoutParams<ViewGroup.MarginLayoutParams> { setMargins(margin, margin, margin, margin) }
            card.radius = resources.getDimension(R.dimen.phi_radius_l)
        }
        val accent = binding.root.context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary)
        binding.vaultIcon.setTintedCircleIconColor(R.drawable.lock_icon_white_24dp, accent)
        binding.cloudIcon.setTintedCircleIconColor(R.drawable.cloud_icon_white_24dp, accent)
        binding.assistantButton.imageTintList = ColorStateList.valueOf(accent)
        binding.storageTitle.isVisible = false
        binding.storageList.isVisible = false
        storages.isVisible = true
        for (title in listOf(binding.recentTitle, binding.quickAccessTitle)) {
            TextViewCompat.setTextAppearance(title, R.style.TextAppearance_Ordo_Display_Section)
        }
        // The files used last come after the overview.
        val sections = storages.parent as ViewGroup
        for (view in listOf(binding.recentTitle, binding.recentEmpty, binding.recentList)) {
            sections.removeView(view)
            sections.addView(view, sections.indexOfChild(binding.quickAccessTitle))
        }
    }

    /** [tiles] with vault and cloud among them where that fills the rows of three, else beside them as two halves. */
    fun arrange(tiles: List<HomeTile>, vault: HomeTile, cloud: HomeTile): List<HomeTile> {
        val together = tiles.size % 3 != 0 && (tiles.size + 2) % 3 == 0
        binding.toolCards.isVisible = !together
        return if (together) tiles + vault + cloud else tiles
    }

    fun bindStorages(state: HomeState) {
        // Keeps the views that are there, so that an update neither flickers nor restarts the bars.
        while (storages.childCount > state.storages.size) storages.removeViewAt(storages.childCount - 1)
        while (storages.childCount < state.storages.size) {
            LayoutInflater.from(storages.context).inflate(R.layout.home_golden_storage, storages)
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
        // The kinds are counted over all storages, so only a single one can be divided by them.
        val parts = if (state.storages.size == 1) storageParts(storage.used, state.categories) else null
        bar.setParts(
            parts?.map { (category, size) ->
                val color = if (category != null) {
                    kindOf(category.colorRes).tone(context).at(0.35f)
                } else {
                    context.getColorByAttr(com.google.android.material.R.attr.colorOutline)
                }
                color to size
            } ?: listOf(context.getColorByAttr(androidx.appcompat.R.attr.colorPrimary) to storage.used),
            storage.total, storage.path
        )
        view.findViewById<View>(R.id.analyzeButton).setOnClickListener { onAnalyze(storage) }
        view.setOnClickListener { onStorage(storage) }
    }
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
    R.color.home_apps -> Kind.TOOLS
    R.color.home_vault, R.color.home_backup -> Kind.SAFE
    else -> Kind.OTHER
}

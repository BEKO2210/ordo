/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import android.content.Context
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
import me.zhanghai.android.files.design.KindTone
import me.zhanghai.android.files.design.tone
import me.zhanghai.android.files.file.MimeTypeIcon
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
        // Vault and cloud: two equal halves in the tiles' measure.
        binding.toolCards.updatePadding(left = padding, right = padding)
        for (card in listOf(binding.vaultCard, binding.cloudCard)) {
            card.updateLayoutParams<ViewGroup.MarginLayoutParams> { setMargins(margin, margin, margin, margin) }
            card.radius = resources.getDimension(R.dimen.phi_radius_l)
        }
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
                    tileTone(context, category.colorRes).at(0.35f)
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

/** The tones white text is readable on, for the pale tint the classic tile uses. */
internal fun tileTone(context: Context, @ColorRes classic: Int): KindTone = when (classic) {
    R.color.home_images -> MimeTypeIcon.IMAGE.tone(context)
    R.color.home_videos -> MimeTypeIcon.VIDEO.tone(context)
    R.color.home_audio -> MimeTypeIcon.AUDIO.tone(context)
    R.color.home_documents -> MimeTypeIcon.DOCUMENT.tone(context)
    R.color.home_downloads -> KindTone.of(context, R.color.tile_download_light, R.color.tile_download)
    R.color.home_apks -> MimeTypeIcon.APK.tone(context)
    R.color.home_archives -> MimeTypeIcon.ARCHIVE.tone(context)
    R.color.home_apps -> KindTone.of(context, R.color.tile_tools_light, R.color.tile_tools)
    else -> MimeTypeIcon.GENERIC.tone(context)
}

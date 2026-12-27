/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.legal

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.ArrayRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.updatePadding
import androidx.core.widget.TextViewCompat
import androidx.fragment.app.Fragment
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.LegalFragmentBinding
import me.zhanghai.android.files.databinding.LegalItemBinding
import me.zhanghai.android.files.design.dressForm
import me.zhanghai.android.files.design.dressPage
import me.zhanghai.android.files.design.dressTexts
import me.zhanghai.android.files.design.keepWordsWhole
import me.zhanghai.android.files.design.pageMargin
import me.zhanghai.android.files.settings.Settings

/** The legal notice and the privacy policy, readable without a network connection. */
class LegalFragment : Fragment() {
    private lateinit var binding: LegalFragmentBinding

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View =
        LegalFragmentBinding.inflate(inflater, container, false)
            .also { binding = it }
            .root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val activity = requireActivity() as AppCompatActivity
        activity.setSupportActionBar(binding.toolbar)
        activity.supportActionBar!!.setDisplayHomeAsUpEnabled(true)
        activity.dressPage(binding.toolbar)
        addSections(binding.imprintLayout, R.array.legal_imprint_titles, R.array.legal_imprint_texts)
        addSections(binding.privacyLayout, R.array.legal_privacy_titles, R.array.legal_privacy_texts)
        if (Settings.isNewDesign) {
            (binding.scrollView.getChildAt(0) as ViewGroup).dressForm()
            for (layout in listOf(binding.imprintLayout, binding.privacyLayout)) {
                layout.updatePadding(left = pageMargin(activity), right = pageMargin(activity))
            }
        }
    }

    private fun addSections(layout: ViewGroup, @ArrayRes titlesRes: Int, @ArrayRes textsRes: Int) {
        val titles = resources.getStringArray(titlesRes)
        val texts = resources.getStringArray(textsRes)
        check(titles.size == texts.size)
        for ((title, text) in titles.zip(texts)) {
            val itemBinding = LegalItemBinding.inflate(layoutInflater, layout, true)
            itemBinding.titleText.text = title
            itemBinding.bodyText.text = text
            if (Settings.isNewDesign) {
                itemBinding.root.dressTexts()
                itemBinding.bodyText.keepWordsWhole()
                TextViewCompat.setTextAppearance(
                    itemBinding.titleText, com.google.android.material.R.style.TextAppearance_Material3_TitleMedium
                )
            }
        }
    }
}

/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.about

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.core.widget.TextViewCompat
import androidx.fragment.app.Fragment
import com.google.android.material.card.MaterialCardView
import me.zhanghai.android.files.R
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.databinding.AboutFragmentBinding
import me.zhanghai.android.files.design.dressPage
import me.zhanghai.android.files.design.dressTexts
import me.zhanghai.android.files.design.pageColumns
import me.zhanghai.android.files.design.pageMargin
import me.zhanghai.android.files.legal.LegalActivity
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.ui.LicensesDialogFragment
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.createViewIntent
import me.zhanghai.android.files.util.dpToDimension
import me.zhanghai.android.files.util.dpToDimensionPixelSize
import me.zhanghai.android.files.util.getColorByAttr
import me.zhanghai.android.files.util.startActivitySafe

class AboutFragment : Fragment() {
    private lateinit var binding: AboutFragmentBinding

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View =
        AboutFragmentBinding.inflate(inflater, container, false)
            .also { binding = it }
            .root

    override fun onActivityCreated(savedInstanceState: Bundle?) {
        super.onActivityCreated(savedInstanceState)

        val activity = requireActivity() as AppCompatActivity
        activity.setSupportActionBar(binding.toolbar)
        activity.supportActionBar!!.setDisplayHomeAsUpEnabled(true)
        activity.dressPage(binding.toolbar)
        if (Settings.isNewDesign) dressCard()
        // Not a string resource: Google Play translates every generated one and froze an old version in seven languages.
        binding.versionText.text = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
        binding.byDeveloperText.text = getString(R.string.about_by_developer, getString(R.string.about_developer_name))
        binding.developerLayout.setOnClickListener { startActivitySafe(DEVELOPER_URI.createViewIntent()) }
        binding.gitHubLayout.setOnClickListener { startActivitySafe(GITHUB_URI.createViewIntent()) }
        binding.licensesLayout.setOnClickListener { LicensesDialogFragment.show(this) }
        binding.privacyPolicyLayout.isVisible = true
        binding.privacyPolicyLayout.setOnClickListener {
            startActivitySafe(LegalActivity::class.createIntent())
        }
    }

    companion object {
        private val GITHUB_URI = Uri.parse("https://github.com/BEKO2210/ordo")
        private val DEVELOPER_URI = Uri.parse("https://github.com/BEKO2210")
    }

    private fun dressCard() {
        val list = binding.scrollView.getChildAt(0) as ViewGroup
        val margin = pageMargin(list.context)
        list.setPadding(margin, list.context.dpToDimensionPixelSize(13), margin, margin)
        val card = list.getChildAt(0) as MaterialCardView
        card.strokeWidth = 0
        card.radius = list.context.dpToDimension(21)
        card.setCardBackgroundColor(list.context.getColorByAttr(R.attr.ordoCardColor))
        card.dressTexts()
        val rows = card.getChildAt(0) as ViewGroup
        for (row in rows.children) {
            row.minimumHeight = list.context.dpToDimensionPixelSize(55)
            row.updateLayoutParams { height = ViewGroup.LayoutParams.WRAP_CONTENT }
        }
        // The app itself has more room around it than what can be tapped.
        rows.getChildAt(0).updatePadding(top = list.context.dpToDimensionPixelSize(13), bottom = list.context.dpToDimensionPixelSize(13))
        rows.setPadding(0, 0, 0, 0)
        if (pageColumns(list.context) > 1) list.updateLayoutParams { width = list.context.dpToDimensionPixelSize(610) }
        TextViewCompat.setTextAppearance(binding.nameText, R.style.TextAppearance_Ordo_Display)
    }
}

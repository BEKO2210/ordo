/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.crash

import android.app.Dialog
import android.content.DialogInterface
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.CrashReportDialogBinding
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.show
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.util.withChooser

/** Asks once whether to email the report; the text can be read first. Nothing is sent without a tap on Send. */
class CrashReportDialogFragment : AppCompatDialogFragment() {
    private val args by args<Args>()

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val context = requireContext()
        val binding = CrashReportDialogBinding.inflate(layoutInflater)
        binding.reportText.text = args.report
        binding.showReportButton.setOnClickListener {
            binding.reportScroll.isVisible = true
            it.isVisible = false
        }
        return MaterialAlertDialogBuilder(context, theme)
            .setTitle(R.string.crash_report_title)
            .setMessage(R.string.crash_report_message)
            .setView(binding.root)
            .setPositiveButton(R.string.crash_report_send) { _, _ ->
                if (Settings.OFFER_CRASH_REPORTS.value != true) return@setPositiveButton
                val intent = Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_EMAIL, arrayOf(CrashReports.EMAIL))
                    .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.crash_report_subject))
                    .putExtra(Intent.EXTRA_TEXT, args.report)
                context.startActivitySafe(intent.withChooser(getString(R.string.crash_report_send)))
                CrashReports.markHandled(context.applicationContext)
            }
            .setNegativeButton(R.string.crash_report_not_now) { _, _ ->
                CrashReports.markHandled(context.applicationContext)
            }
            .setNeutralButton(R.string.crash_report_never) { _, _ ->
                Settings.OFFER_CRASH_REPORTS.putValue(false)
                CrashReports.markHandled(context.applicationContext)
            }
            .create()
    }

    // Back or a tap outside counts as "Not now": the question does not come back for this report.
    override fun onCancel(dialog: DialogInterface) {
        super.onCancel(dialog)
        CrashReports.markHandled(requireContext().applicationContext)
    }

    companion object {
        fun show(report: String, fragment: Fragment) {
            CrashReportDialogFragment().putArgs(Args(report)).show(fragment)
        }
    }

    @Parcelize
    class Args(val report: String) : ParcelableArgs
}

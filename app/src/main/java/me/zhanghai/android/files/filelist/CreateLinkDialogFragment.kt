/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.app.Dialog
import android.os.Bundle
import androidx.annotation.StringRes
import androidx.fragment.app.Fragment
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.ParcelableParceler
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.show

class CreateLinkDialogFragment : FileNameDialogFragment() {
    private val args by args<Args>()

    override val listener: Listener
        get() = super.listener as Listener

    @StringRes
    override val titleRes: Int = R.string.file_create_link_title

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog =
        super.onCreateDialog(savedInstanceState).also {
            if (savedInstanceState == null) {
                // Not initialName: OK on an unchanged initial name only closes the dialog.
                binding.nameEdit.setText(args.name)
                binding.nameEdit.setSelection(0, args.name.length - OrdoLink.EXTENSION.length)
            }
        }

    // Without its ending the file would not be a link.
    override val name: String
        get() = super.name.let { if (it.isEmpty() || it.endsWith(OrdoLink.EXTENSION, true)) it else it + OrdoLink.EXTENSION }

    override fun onOk(name: String) {
        listener.createLink(args.folder.resolve(name), args.target)
    }

    companion object {
        fun show(folder: Path, target: Path, name: String, fragment: Fragment) {
            CreateLinkDialogFragment().putArgs(Args(folder, target, name)).show(fragment)
        }
    }

    @Parcelize
    class Args(
        val folder: @WriteWith<ParcelableParceler> Path,
        val target: @WriteWith<ParcelableParceler> Path,
        val name: String
    ) : ParcelableArgs

    interface Listener : FileNameDialogFragment.Listener {
        fun createLink(link: Path, target: Path)
    }
}

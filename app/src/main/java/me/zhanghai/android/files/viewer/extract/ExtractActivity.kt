/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.extract

import android.content.ContentResolver
import android.content.Intent
import android.os.Bundle
import android.os.Environment
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.file.asMimeTypeOrNull
import me.zhanghai.android.files.file.isSupportedArchive
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.provider.archive.createArchiveRootPath
import me.zhanghai.android.files.util.saveAsPath
import me.zhanghai.android.files.util.showToast

/**
 * "Extract" in the chooser when another app opens an archive: asks for the folder, then runs the normal extract job
 * (the same one as "Extract" in the file list, which skips entries that would leave the folder).
 */
class ExtractActivity : AppActivity() {
    private val openDirectoryLauncher =
        registerForActivityResult(FileListActivity.OpenDirectoryContract(), ::onOpenDirectoryResult)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // After a rotation the picker is still open and its result comes back through the launcher.
        if (savedInstanceState != null) {
            return
        }
        if (!isReadableArchive()) {
            showToast(R.string.extract_open_with_error)
            finish()
            return
        }
        openDirectoryLauncher.launch(
            Paths.get(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).path
            )
        )
    }

    private fun isReadableArchive(): Boolean {
        val intent = intent
        if (intent.type?.asMimeTypeOrNull()?.isSupportedArchive != true) {
            return false
        }
        val uri = intent.data ?: return false
        if (intent.saveAsPath == null) {
            return false
        }
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
            return true
        }
        return try {
            contentResolver.openInputStream(uri)?.use { true } ?: false
        } catch (e: Exception) {
            false
        }
    }

    private fun onOpenDirectoryResult(result: Path?) {
        val archive = intent.saveAsPath
        if (result != null && archive != null) {
            FileJobService.copy(listOf(archive.createArchiveRootPath()), result, this)
            startActivity(
                FileListActivity.createViewIntent(result).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        finish()
    }
}

/*
 * Copyright (c) 2024 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.viewer.saveas

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import androidx.lifecycle.lifecycleScope
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.appPrivateUriRejected
import me.zhanghai.android.files.file.asMimeTypeOrNull
import me.zhanghai.android.files.file.isAppPrivatePath
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.util.getParcelableExtraSafe
import me.zhanghai.android.files.util.saveAsPath
import me.zhanghai.android.files.util.showToast

class SaveAsActivity : AppActivity() {
    private val createFileLauncher =
        registerForActivityResult(FileListActivity.CreateFileContract(), ::onCreateFileResult)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val intent = intent
        val mimeType = intent.type?.asMimeTypeOrNull() ?: MimeType.ANY
        val path = intent.saveAsPath
        if (path == null) {
            showToast(R.string.save_as_error)
            finish()
            return
        }
        // This activity is only ever started by other apps, so its source is never trusted as Ordo's own.
        val uris = listOfNotNull(
            intent.dataString, intent.getParcelableExtraSafe<Uri>(Intent.EXTRA_STREAM)?.toString()
        )
        lifecycleScope.launch {
            val rejected = withContext(Dispatchers.IO) {
                runCatching { uris.any { appPrivateUriRejected(it) } || isAppPrivatePath(path) }.getOrDefault(true)
            }
            if (rejected) {
                showToast(R.string.save_as_error)
                finish()
                return@launch
            }
            val title = path.fileName.toString()
            val initialPath =
                Paths.get(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).path
                )
            createFileLauncher.launch(Triple(mimeType, title, initialPath))
        }
    }

    private fun onCreateFileResult(result: Path?) {
        if (result == null) {
            finish()
            return
        }
        FileJobService.save(intent.saveAsPath!!, result, this)
        finish()
    }
}

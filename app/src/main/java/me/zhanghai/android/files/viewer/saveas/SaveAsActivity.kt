/*
 * Copyright (c) 2024 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.viewer.saveas

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import androidx.activity.viewModels
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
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
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.util.ParcelableParceler
import me.zhanghai.android.files.util.ParcelableState
import me.zhanghai.android.files.util.getStateOrNull
import me.zhanghai.android.files.util.putState
import me.zhanghai.android.files.util.getParcelableExtraSafe
import me.zhanghai.android.files.util.saveAsPath
import me.zhanghai.android.files.util.showToast

class SaveAsActivity : AppActivity() {
    private val viewModel by viewModels<SaveAsViewModel>()

    private val createFileLauncher =
        registerForActivityResult(FileListActivity.CreateFileContract(), ::onCreateFileResult)

    private var isPickerOpen = false

    /** Where the user wants it, until it is handed to the job. */
    private var target: Path? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val state = savedInstanceState?.getStateOrNull<State>()
        val restoredTarget = state?.target
        target = restoredTarget
        if (restoredTarget != null) {
            save(restoredTarget)
            return
        }
        // The picker's result reaches the recreated activity (rotation); a second picker must not open.
        if (state?.isPickerOpen == true) {
            viewModel.markPickerLaunched()
            isPickerOpen = true
            return
        }
        if (viewModel.pickerLaunched) {
            isPickerOpen = true
            return
        }
        viewModel.phase.observe(this, ::onPhase)
        viewModel.start(applicationContext, intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putState(State(isPickerOpen, target))
    }

    private fun onPhase(phase: SaveAsViewModel.Phase) {
        when (phase) {
            is SaveAsViewModel.Phase.Pick -> if (!viewModel.pickerLaunched) {
                viewModel.markPickerLaunched()
                isPickerOpen = true
                createFileLauncher.launch(Triple(phase.mimeType, phase.title, phase.initialPath))
            }
            SaveAsViewModel.Phase.Failed -> if (!isFinishing) {
                showToast(R.string.save_as_error)
                finish()
            }
        }
    }

    private fun onCreateFileResult(result: Path?) {
        if (result == null) {
            isPickerOpen = false
            finish()
            return
        }
        isPickerOpen = false
        target = result
        save(result)
    }

    private fun save(target: Path) {
        // The picker was open for as long as the user took: look at the source again right before the copy.
        lifecycleScope.launch {
            val source = intent.saveAsSourcePath()
            if (source == null || applicationContext.saveAsSourceRejected(intent, source)) {
                showToast(R.string.save_as_error)
            } else {
                FileJobService.save(source, target, this@SaveAsActivity)
            }
            finish()
        }
    }

    @Parcelize
    private class State(
        val isPickerOpen: Boolean,
        val target: @WriteWith<ParcelableParceler> Path?
    ) : ParcelableState
}

internal class SaveAsViewModel : ViewModel() {
    sealed class Phase {
        data class Pick(val mimeType: MimeType, val title: String, val initialPath: Path) : Phase()

        object Failed : Phase()
    }

    private val _phase = MutableLiveData<Phase>()
    val phase: LiveData<Phase> = _phase

    private var started = false

    var pickerLaunched = false
        private set

    fun markPickerLaunched() {
        pickerLaunched = true
    }

    fun start(context: Context, intent: Intent) {
        if (started) return
        started = true
        val app = context.applicationContext
        viewModelScope.launch {
            val path = intent.saveAsSourcePath()
            _phase.value = if (path == null || app.saveAsSourceRejected(intent, path)) {
                Phase.Failed
            } else {
                val initialPath = Paths.get(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).path
                )
                Phase.Pick(
                    intent.type?.asMimeTypeOrNull() ?: MimeType.ANY,
                    path.fileName.toString(),
                    initialPath
                )
            }
        }
    }
}

// Always a content: path here, which asks the other app for the file name: never on the main thread.
private suspend fun Intent.saveAsSourcePath(): Path? = withContext(Dispatchers.IO) { saveAsPath }

// This activity is only ever started by other apps, so its source is never trusted as Ordo's own.
private suspend fun Context.saveAsSourceRejected(intent: Intent, path: Path): Boolean {
    val uris = listOfNotNull(
        intent.dataString, intent.getParcelableExtraSafe<Uri>(Intent.EXTRA_STREAM)?.toString()
    )
    // The system checks the grant for the data URI and the ClipData items only; a stream extra outside them was
    // never checked, so every source must be one of those.
    val clip = intent.clipData
    val checked = listOfNotNull(intent.dataString) +
        (0 until (clip?.itemCount ?: 0)).mapNotNull { clip!!.getItemAt(it).uri?.toString() }
    if (!saveAsSourceAccepted(uris, intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0, checked)) {
        return true
    }
    return withContext(Dispatchers.IO) {
        runCatching {
            uris.any { appPrivateUriRejected(it, allowOwnShare = true) } || isAppPrivatePath(path)
        }.getOrDefault(true)
    }
}

/**
 * Ordo copies the source with its own access, so another app gets to name only a content URI it granted the read of
 * (file:// from other apps has been forbidden since Android 7).
 */
internal fun saveAsSourceAccepted(
    uris: List<String>,
    readGranted: Boolean,
    grantChecked: List<String> = uris
): Boolean =
    readGranted && uris.isNotEmpty() &&
        uris.all { it.startsWith("content://", ignoreCase = true) && it in grantChecked }

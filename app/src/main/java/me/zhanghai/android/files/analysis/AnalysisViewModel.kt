/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.analysis

import android.content.Context
import android.os.Environment
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import me.zhanghai.android.files.filejob.DuplicateFileJob
import me.zhanghai.android.files.filejob.FileJobService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AnalysisResult(
    val root: String,
    val large: List<ScannedFile>,
    val duplicates: List<DuplicateGroup>,
    val old: List<ScannedFile>,
    val apks: List<ScannedFile>,
    val folders: List<FolderSize>,
    val files: List<ScannedFile> = emptyList(),
    val insights: StorageInsights? = null,
    /** Empty folders worth a look, with size 0 (see [StorageAnalysis.isJunkFolder]). */
    val emptyFolders: List<ScannedFile> = emptyList()
)

/** A page opened on top of the overview. Back goes down one page, so the user lands where they were. */
sealed class AnalysisPage {
    /** A list from the cleanup card ([StorageInsights.CLEANUP], except "trash"), or "folders" for all top folders. */
    data class Cleanup(val type: String) : AnalysisPage()

    /** The user's files of one kind (see [StorageInsights.KINDS]), largest first. */
    data class Kind(val kind: String) : AnalysisPage()

    /** A folder's subfolders and files, largest first. */
    data class Folder(val path: String) : AnalysisPage()
}

/** What is picked in the overview's charts: a file type, the opened-up small types, a tile of the folder map. */
class ChartState(var kind: String? = null, var drilled: Boolean = false, var tile: String? = null) {
    val isSet: Boolean get() = kind != null || drilled || tile != null

    fun clear() {
        kind = null
        drilled = false
        tile = null
    }
}

sealed class AnalysisState {
    class Scanning(val progress: ScanProgress) : AnalysisState()
    class Done(val result: AnalysisResult) : AnalysisState()
    /** The storage went away or could not be read during the scan; partial results would pass as complete. */
    object Failed : AnalysisState()
}

/** Tells which scan is the newest, so progress or results of a cancelled scan can be dropped. */
class ScanGuard {
    @Volatile
    private var current = 0

    fun next(): Int = ++current

    fun isCurrent(id: Int): Boolean = id == current
}

// The root comes from the intent: internal storage by default, or an SD card / USB drive.
class AnalysisViewModel(private val handle: SavedStateHandle) : ViewModel() {
    private val _state = MutableLiveData<AnalysisState>()
    val state: LiveData<AnalysisState> = _state

    val selectedPaths = mutableSetOf<String>()

    /** Pages on top of the overview, and the scroll position of each page below the top one. Both survive rotation. */
    val pages = mutableListOf<AnalysisPage>()
    val scrollStates = mutableListOf<android.os.Parcelable?>()

    /** Survives rotation like the pages, so a lifted slice is still lifted afterwards. */
    val chart = ChartState()

    @Suppress("DEPRECATION")
    var root: File = handle.get<String>(AnalysisActivity.EXTRA_ROOT)?.let(::File)
        ?: Environment.getExternalStorageDirectory()
        private set

    private var job: Job? = null
    private val guard = ScanGuard()

    init {
        scan(root)
    }

    fun scan(root: File) {
        this.root = root
        // The chosen storage must outlive process death, not only the intent's first one.
        handle[AnalysisActivity.EXTRA_ROOT] = root.path
        job?.cancel()
        val id = guard.next()
        // Runs on the main thread in posting order. A scan that ends before withContext(IO) suspends sets Done or
        // Failed inline, ahead of its queued progress, so a late progress only ever replaces Scanning.
        fun post(state: AnalysisState) {
            viewModelScope.launch {
                if (guard.isCurrent(id) && _state.value is AnalysisState.Scanning) _state.value = state
            }
        }
        selectedPaths.clear()
        pages.clear()
        scrollStates.clear()
        chart.clear()
        _state.value = AnalysisState.Scanning(ScanProgress(0, 0, LongArray(StorageInsights.KINDS.size), ""))
        job = viewModelScope.launch {
            val (result, readable) = withContext(Dispatchers.IO) {
                var last: ScanProgress? = null
                val emptyFolders = mutableListOf<ScannedFile>()
                val files = StorageAnalysis.scan(root, { !isActive }, emptyFolders) {
                    last = it
                    post(AnalysisState.Scanning(it))
                }
                // Cancelled before the first file ends as a cancellation; an empty storage has no last progress.
                ensureActive()
                val walked = last ?: ScanProgress(0, 0, LongArray(StorageInsights.KINDS.size), "")
                withInsights(AnalysisResult(
                    root.path, StorageAnalysis.largeFiles(files),
                    StorageAnalysis.duplicates(files, isCancelled = { !isActive }) {
                        post(AnalysisState.Scanning(
                            ScanProgress(
                                walked.files, walked.bytes, walked.kinds, "", it,
                                AnalysisProgress.comparing(it)
                            )))
                    },
                    StorageAnalysis.oldFiles(files, System.currentTimeMillis()),
                    StorageAnalysis.apkFiles(files), StorageAnalysis.folderSizes(root.path, files), files,
                    emptyFolders = emptyFolders
                )) to StorageAnalysis.isReadable(root) // lists the root: SD card or USB, never on the main thread
            }
            if (guard.isCurrent(id)) {
                _state.value = if (readable) AnalysisState.Done(result) else AnalysisState.Failed
            }
        }
    }

    private fun withInsights(result: AnalysisResult): AnalysisResult {
        val stat = try {
            android.os.StatFs(result.root)
        } catch (e: IllegalArgumentException) {
            null
        }
        val trashBytes = me.zhanghai.android.files.trash.Trash.entries()
            .filter { it.root == result.root }.sumOf { it.size }
        val insights = StorageInsights.compute(
            result.root, result.files, result, stat?.totalBytes ?: 0L, stat?.availableBytes ?: 0L, trashBytes,
            System.currentTimeMillis()
        )
        return AnalysisResult(result.root, result.large, result.duplicates, result.old, result.apks, result.folders,
            result.files, insights, result.emptyFolders)
    }

    /** The folder of the file or folder last opened from a page; deletes made there come back as missing files. */
    var openedFolder: String? = null

    // Back from the viewer or the file list: files deleted there leave every list, like a delete made here.
    fun dropMissingInOpened() {
        val folder = openedFolder ?: return
        openedFolder = null
        val done = _state.value as? AnalysisState.Done ?: return
        viewModelScope.launch {
            val missing = withContext(Dispatchers.IO) {
                done.result.files.filter { it.path.startsWith("$folder/") && !File(it.path).exists() }
                    .mapTo(HashSet()) { it.path }
            }
            if (missing.isNotEmpty() && _state.value === done) removeDeleted(missing)
        }
    }

    private var removeJob: Job? = null
    internal val duplicateResult = MutableLiveData<DuplicateFileJob?>()
    internal val duplicateBusy = MutableLiveData(false)
    internal val undoFailed = MutableLiveData(false)

    internal fun deleteCopies(job: DuplicateFileJob, context: Context) {
        if (duplicateBusy.value == true) return
        val volume = root
        selectedPaths.clear()
        duplicateBusy.value = true
        FileJobService.deleteDuplicates(job, context.applicationContext) {
            if (volume == root && job.removed.isNotEmpty()) removeDeleted(job.removed)
            duplicateBusy.value = false
            duplicateResult.value = job
        }
    }

    internal fun undoCopies(job: DuplicateFileJob, context: Context) {
        if (duplicateResult.value !== job) return
        duplicateResult.value = null
        duplicateBusy.value = true
        fun finish(restored: Int) {
            viewModelScope.launch {
                val recreated = withContext(Dispatchers.IO) { job.recreateCopies() }
                duplicateBusy.value = false
                undoFailed.value = restored + recreated != job.removed.size
                if (restored + recreated > 0 && root.path == job.selection.root) {
                    val stay = pages.lastOrNull() == AnalysisPage.Cleanup("duplicates")
                    scan(root)
                    if (stay) pages += AnalysisPage.Cleanup("duplicates")
                }
            }
        }
        if (job.entries.isEmpty()) finish(0)
        else FileJobService.restoreFromTrash(job.entries, context.applicationContext) { finish(it.size) }
    }

    fun pruneSelectionTo(visiblePaths: Set<String>) {
        selectedPaths.retainAll(visiblePaths)
    }

    fun replaceSelection(paths: Collection<String>) {
        selectedPaths.clear()
        selectedPaths.addAll(paths)
    }

    // Deleted files leave every list at once, so sizes and duplicate groups stay correct.
    // The work reads the trash and StatFs, so it runs off the main thread; removals run one after another.
    fun removeDeleted(paths: Set<String>) {
        selectedPaths.removeAll(paths)
        val previous = removeJob
        removeJob = viewModelScope.launch {
            previous?.join()
            val done = _state.value as? AnalysisState.Done ?: return@launch
            val updated = withContext(Dispatchers.IO) { removeFrom(done.result, paths) }
            // A new scan started meanwhile: its result already lacks the deleted files.
            if (_state.value === done) _state.value = AnalysisState.Done(updated)
        }
    }

    private fun removeFrom(result: AnalysisResult, paths: Set<String>): AnalysisResult {
        fun List<ScannedFile>.keep() = filter { it.path !in paths }
        val deletedFiles = result.files.filter { it.path in paths }
        return withInsights(AnalysisResult(
            result.root, result.large.keep(),
            result.duplicates.mapNotNull { it.without(paths) },
            result.old.keep(), result.apks.keep(),
            result.folders.map { folder ->
                FolderSize(
                    folder.path,
                    folder.size - deletedFiles.filter { it.path.startsWith(folder.path + "/") }
                        .sumOf { it.size }
                )
            }.sortedByDescending { it.size },
            result.files.keep(), emptyFolders = result.emptyFolders.keep()
        ))
    }
}

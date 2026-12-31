/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.text.home

import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.filelist.FileSortOptions

class TextHomeViewModel : ViewModel() {
    /** Null until the index has been read once. */
    class Library(val texts: List<TextFile>?, val edited: List<TextFile>, val drafts: List<TextFile>, val pins: Set<String> = emptySet())

    class Results(val texts: List<TextFile>, val isDone: Boolean)

    val library = MutableLiveData<Library?>()

    /** Of the search for [query]; null while there is none. */
    val results = MutableLiveData<Results?>()

    /** What the row of kinds stands on: null for all, a [TextKind], or [FOLDERS]. */
    var filter: Any? = null
    var folder: String? = null
    var sort = FileSortOptions(FileSortOptions.By.LAST_MODIFIED, FileSortOptions.Order.DESCENDING, false)
    var expanded = emptySet<Int>()

    var selecting = false
    val selected = linkedSetOf<String>()

    var query = ""
        set(value) {
            if (field == value) return
            field = value
            search(wait = true)
        }

    init {
        viewModelScope.launch {
            // Its name is not shown for a moment longer.
            gone.drop(1).collect {
                invalidateLibrary()
            }
        }
    }

    fun invalidateLibrary() {
        selected.clear()
        selecting = false
        searchJob?.cancel()
        library.value = null
        results.value = null
        load()
    }

    private var loadJob: Job? = null
    private var searchJob: Job? = null

    /** Behind what is shown: what the editor remembers is there at once, the index of a full phone takes longer. */
    fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val before = library.value?.texts
            val (edited, drafts) = withContext(Dispatchers.IO) { TextLibrary.edited() to TextLibrary.drafts() }
            val pins = withContext(Dispatchers.IO) {
                TextPins().readAll().mapNotNullTo(hashSetOf()) { entry ->
                    runCatching { java.io.File(java.net.URI(entry.pathUri)).path }.getOrNull()
                }
            }
            library.value = Library(before, edited, drafts, pins)
            val texts = runInterruptible(Dispatchers.IO) { TextLibrary.texts(application) }
            library.value = Library(texts, edited, drafts, pins)
            search(wait = false)
        }
    }

    private fun search(wait: Boolean) {
        searchJob?.cancel()
        val query = query.trim()
        val texts = library.value?.texts
        if (query.isEmpty() || texts == null) {
            results.value = null
            return
        }
        val version = gone.value
        searchJob = viewModelScope.launch {
            // Not for each letter of a word that is still being typed.
            if (wait) delay(200)
            val search = this
            runInterruptible(Dispatchers.IO) {
                TextLibrary.search(texts, query) { found, isDone ->
                    search.launch(Dispatchers.Main) {
                        if (version == gone.value) results.value = Results(found, isDone)
                    }
                }
            }
        }
    }

    companion object {
        const val FOLDERS = "folders"

        /** Counts the files that went into the vault. */
        internal val gone = MutableStateFlow(0)
    }
}

/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.vault

import android.net.Uri
import android.os.Environment
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.util.showToast

class VaultViewModel : ViewModel() {
    private val _isUnlocked = MutableLiveData(false)
    val isUnlocked: LiveData<Boolean> = _isUnlocked

    private val _items = MutableLiveData<List<VaultEntry>>(emptyList())
    val items: LiveData<List<VaultEntry>> = _items

    private val _isLoading = MutableLiveData(false)
    val isLoading: LiveData<Boolean> = _isLoading

    // Whether the vault itself could not be read, as opposed to being empty.
    private val _hasError = MutableLiveData(false)
    val hasError: LiveData<Boolean> = _hasError
    private val _isKeyLost = MutableLiveData(false)
    val isKeyLost: LiveData<Boolean> = _isKeyLost

    // One-shot result of open(); the fragment calls consumeOpenedFile().
    private val _openedFile = MutableLiveData<Pair<Uri, VaultEntry>?>()
    val openedFile: LiveData<Pair<Uri, VaultEntry>?> = _openedFile

    val selectedIds = mutableSetOf<String>()

    /** "Select" was tapped: the boxes are there before anything is ticked (new design). */
    var isSelecting = false

    var hasPrompted = false

    private var viewerStarted = false

    private var reloadJob: Job? = null

    fun unlock() {
        VaultSession.unlock(::lock)
        viewerStarted = false
        _isUnlocked.value = true
        reload()
    }

    fun lock() {
        if (_isUnlocked.value != true) {
            return
        }
        _isUnlocked.value = false
        viewerStarted = false
        _openedFile.value = null
        _items.value = emptyList()
        selectedIds.clear()
        isSelecting = false
        // A viewer or player still open loses its file too.
        VaultSession.lock()
    }

    // A viewer on top of the vault must not lock it right away, or the file it shows would be
    // deleted under it. Coming back later than the timeout locks instead.
    fun onStop() {
        if (!viewerStarted) {
            lock()
        }
    }

    fun onStart() {
        if (!VaultSession.isValid()) lock()
        VaultSession.returnedToVault()
        viewerStarted = false
    }

    fun reload() {
        if (_isUnlocked.value != true) {
            return
        }
        _isLoading.value = true
        // A slower earlier load must not put back entries that were restored or deleted since.
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch {
            var keyLost = false
            val items = withContext(Dispatchers.IO) {
                try {
                    val damagedIds = mutableListOf<String>()
                    val whole = Vault.store.entries(damagedIds)
                    // First, so they are seen: a file that lost its name belongs nowhere until it is restored.
                    damagedIds.sorted().map { Vault.store.recover(it, recoveredFolder, recoveredName) } + whole
                } catch (e: IOException) {
                    e.printStackTrace()
                    keyLost = e is VaultKeyLostException
                    null
                }
            }
            _isLoading.value = false
            // Locked while loading.
            if (_isUnlocked.value != true) {
                return@launch
            }
            selectedIds.retainAll(items.orEmpty().map { it.id }.toSet())
            _hasError.value = items == null
            _isKeyLost.value = keyLost
            _items.value = items.orEmpty()
        }
    }

    /** Hands [entry] to a viewer: it decrypts while reading, nothing is written out. */
    fun open(entry: VaultEntry) {
        if (_isUnlocked.value == true && VaultSession.isValid()) {
            _openedFile.value = VaultProvider.grant(entry) to entry
        }
    }

    /** Clears the one-shot open; the fragment calls [onViewerStarted] only after the viewer actually started. */
    fun consumeOpenedFile(): Pair<Uri, VaultEntry>? {
        val opened = _openedFile.value
        _openedFile.value = null
        return opened
    }

    /** A viewer is on top: stopping now must not lock the vault under it. */
    fun onViewerStarted() {
        viewerStarted = VaultSession.isValid()
        VaultSession.viewerStarted()
    }

    fun delete(entries: List<VaultEntry>) {
        viewModelScope.launch {
            val isDeleted = withContext(Dispatchers.IO) {
                try {
                    // Every one is tried, also after one that stays.
                    entries.map { Vault.store.delete(it) }.all { it }
                } catch (e: IOException) {
                    e.printStackTrace()
                    false
                }
            }
            if (!isDeleted) {
                application.showToast(R.string.file_job_delete_error_title)
            }
            reload()
        }
    }

    override fun onCleared() {
        VaultSession.lock()
    }

    private val recoveredFolder: String
        get() = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).path

    private val recoveredName: String
        get() = application.getString(R.string.vault_recovered_file_name)

}

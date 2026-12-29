/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.vault

import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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

    private var viewerStartedAt = 0L
    private var isViewerForeign = false
    private var expiryJob: Job? = null

    private var reloadJob: Job? = null

    private var session: Long? = null
    internal val activeSession: Long?
        get() = session?.takeIf { it == VaultSession.current() }

    fun unlock() {
        var opened: Long? = null
        opened = VaultSession.unlock {
            if (session == opened) lock()
        }
        session = opened
        viewerStartedAt = 0L
        _isUnlocked.value = true
        reload()
    }

    fun lock() {
        expiryJob?.cancel()
        expiryJob = null
        viewerStartedAt = 0L
        isViewerForeign = false
        _openedFile.value = null
        if (_isUnlocked.value != true) {
            return
        }
        _isUnlocked.value = false
        _items.value = emptyList()
        selectedIds.clear()
        isSelecting = false
        VaultSession.lockIfCurrent(session)
        session = null
    }

    // A viewer on top of the vault must not lock it right away, or the file it shows would be
    // deleted under it. Coming back later than the timeout locks instead.
    fun onStop() {
        if (viewerStartedAt == 0L) {
            lock()
        }
    }

    /** The other app loses its file: when the user is back, and before anything else is opened (split screen). */
    fun endForeignView() {
        if (isViewerForeign && activeSession != null) {
            expiryJob?.cancel()
            expiryJob = null
            isViewerForeign = false
            VaultProvider.revokeAll(deferClose = true)
        }
    }

    fun onStart() {
        if (activeSession == null) lock()
        expiryJob?.cancel()
        endForeignView()
        if (viewerStartedAt != 0L) {
            if (SystemClock.elapsedRealtime() - viewerStartedAt >= VIEWER_TIMEOUT_MILLIS) {
                lock()
            }
            viewerStartedAt = 0
        }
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
        if (activeSession != null) {
            endForeignView()
            // Counts again once the next viewer has really started; until then leaving locks.
            viewerStartedAt = 0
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
    fun onViewerStarted(isForeign: Boolean = false) {
        expiryJob?.cancel()
        isViewerForeign = isForeign
        viewerStartedAt = SystemClock.elapsedRealtime()
        if (isForeign) {
            VaultProvider.limitForeignView()
            expiryJob = viewModelScope.launch {
                delay(VIEWER_TIMEOUT_MILLIS)
                lock()
            }
        }
    }

    fun delete(entries: List<VaultEntry>) {
        val authorized = activeSession ?: return
        // At once: "Restore" must not be offered for a file that is on its way out.
        val ids = entries.map { it.id }.toSet()
        selectedIds.removeAll(ids)
        _items.value = _items.value.orEmpty().filterNot { it.id in ids }
        viewModelScope.launch {
            val isDeleted = withContext(Dispatchers.IO) {
                try {
                    // Every one is tried, also after one that stays.
                    entries.map {
                        authorized == VaultSession.current() && Vault.store.delete(it)
                    }.all { it }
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
        expiryJob?.cancel()
        VaultSession.lockIfCurrent(session)
    }

    private val recoveredFolder: String
        get() = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).path

    private val recoveredName: String
        get() = application.getString(R.string.vault_recovered_file_name)

}

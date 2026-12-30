/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.storage

import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import me.zhanghai.android.files.provider.ftp.client.Client as FtpClient
import me.zhanghai.android.files.provider.sftp.client.Client as SftpClient
import me.zhanghai.android.files.provider.smb.client.Client as SmbClient
import me.zhanghai.android.files.provider.webdav.client.Client as WebDavClient
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.util.removeFirst

object Storages {
    fun addOrReplace(storage: Storage) {
        var old: Storage? = null
        val storages = Settings.STORAGES.loaded().toMutableList().apply {
            val index = indexOfFirst { it.id == storage.id }
            if (index != -1) {
                old = this[index]
                this[index] = storage
            } else {
                this += storage
            }
        }
        Settings.STORAGES.putValue(storages)
        if (old != null && closesCachedConnection(old, storage)) disconnectLater(old)
    }

    fun replace(storage: Storage) {
        val storages = Settings.STORAGES.loaded().toMutableList()
        val index = storages.indexOfFirst { it.id == storage.id }
        // Removed meanwhile (an edit screen opened twice): nothing to replace.
        if (index == -1) return
        val old = storages[index]
        storages[index] = storage
        Settings.STORAGES.putValue(storages)
        if (closesCachedConnection(old, storage)) disconnectLater(old)
    }

    fun move(fromPosition: Int, toPosition: Int) {
        val bookmarkDirectories = Settings.STORAGES.loaded().toMutableList()
            .apply { add(toPosition, removeAt(fromPosition)) }
        Settings.STORAGES.putValue(bookmarkDirectories)
    }

    fun remove(storage: Storage) {
        val bookmarkDirectories = Settings.STORAGES.loaded().toMutableList()
            .apply { removeFirst { it.id == storage.id } }
        Settings.STORAGES.putValue(bookmarkDirectories)
        disconnectLater(storage)
    }

    /** Puts a removed storage back where it was. */
    fun restore(storage: Storage, index: Int) {
        val storages = Settings.STORAGES.loaded().toMutableList()
        if (storages.any { it.id == storage.id }) return
        storages.add(index.coerceIn(0, storages.size), storage)
        Settings.STORAGES.putValue(storages)
    }

    // Callers are on the main thread, and closing a connection talks to the server.
    @OptIn(DelicateCoroutinesApi::class)
    private fun disconnectLater(storage: Storage) {
        GlobalScope.launch(Dispatchers.IO) { disconnect(storage) }
    }

    /**
     * Closes cached connections to a network server, so that edited or removed credentials stop
     * working (they are cached per server, not per storage).
     */
    fun disconnect(storage: Storage) {
        when (storage) {
            is FtpServer -> FtpClient.disconnect(storage.authority)
            is SftpServer -> SftpClient.disconnect(storage.authority)
            is SmbServer -> SmbClient.disconnect(storage.authority)
            is WebDavServer -> WebDavClient.disconnect(storage.authority)
            else -> {}
        }
    }

    /**
     * Cached network sessions are keyed by authority and password; a display-name-only edit must not drop them.
     */
    internal fun closesCachedConnection(old: Storage, new: Storage): Boolean {
        if (old::class != new::class) return true
        return when (old) {
            is FtpServer -> {
                val updated = new as FtpServer
                old.authority != updated.authority || old.password != updated.password
            }
            is SftpServer -> {
                val updated = new as SftpServer
                old.authority != updated.authority || old.authentication != updated.authentication
            }
            is SmbServer -> {
                val updated = new as SmbServer
                old.authority != updated.authority || old.password != updated.password
            }
            is WebDavServer -> {
                val updated = new as WebDavServer
                old.authority != updated.authority || old.authentication != updated.authentication
            }
            else -> false
        }
    }
}

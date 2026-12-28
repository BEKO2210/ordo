/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.storage

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Environment
import androidx.annotation.DrawableRes
import java.util.concurrent.ConcurrentHashMap
import java8.nio.file.Path
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.compat.getDescriptionCompat
import me.zhanghai.android.files.compat.getIconRes
import me.zhanghai.android.files.compat.isPrimaryCompat
import me.zhanghai.android.files.compat.pathCompat
import me.zhanghai.android.files.file.DocumentTreeUri
import me.zhanghai.android.files.file.displayName
import me.zhanghai.android.files.file.storageVolume
import me.zhanghai.android.files.provider.document.createDocumentTreeRootPath
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.supportsExternalStorageManager
import kotlin.random.Random

@Parcelize
data class DocumentTree(
    override val id: Long,
    override val customName: String?,
    val uri: DocumentTreeUri
) : Storage() {
    constructor(
        id: Long?,
        customName: String?,
        uri: DocumentTreeUri
    ) : this(id ?: Random.nextLong(), customName, uri)

    override val iconRes: Int
        @DrawableRes
        // Error: Call requires API level 24 (current min is 21):
        // android.os.storage.StorageVolume#equals [NewApi]
        @SuppressLint("NewApi")
        get() =
            // We are using MANAGE_EXTERNAL_STORAGE to access all storage volumes when supported.
            uri.storageVolume?.takeIf { !Environment::class.supportsExternalStorageManager() && !it.isPrimaryCompat }
                ?.getIconRes(application) ?: super.iconRes

    // The breadcrumb, the navigation drawer and the storage list ask for this on the main thread at every bind; the
    // name comes from another app's DocumentsProvider (IPC, possibly a cold process or the network), so once per tree.
    // shortcut: a tree's folder renamed in the other app keeps its old name until Ordo restarts; drop the entry on a
    // rename once providers notify us.
    override fun getDefaultName(context: Context): String =
        uri.storageVolume?.getDescriptionCompat(context)
            // Only a name the provider gave is kept; a failed query is tried again at the next bind.
            ?: cachedDisplayName()
            ?: uri.value.lastPathSegment ?: uri.value.toString()

    private fun cachedDisplayName(): String? {
        if (displayNames.containsKey(uri)) return displayNames[uri]
        val name = uri.displayName
        displayNames[uri] = name
        return name
    }

    override val description: String
        get() = uri.value.toString()

    override val path: Path
        get() = uri.value.createDocumentTreeRootPath()

    override val linuxPath: String?
        get() = uri.storageVolume?.pathCompat

    override fun createEditIntent(): Intent =
        EditDocumentTreeDialogActivity::class.createIntent()
            .putArgs(EditDocumentTreeDialogFragment.Args(this))

    companion object {
        private val displayNames = ConcurrentHashMap<DocumentTreeUri, String?>()
    }
}

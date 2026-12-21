/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.compat

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.os.Build
import android.os.Environment
import android.os.storage.StorageVolume
import androidx.annotation.DrawableRes
import android.provider.DocumentsContract
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.lazyReflectedMethod
import java.io.File

// Work around @SuppressLint not applicable to top level property with delegate.
@SuppressLint("NewApi")
private val storageVolumeClass = StorageVolume::class.java

private val getPathMethod by lazyReflectedMethod(storageVolumeClass, "getPath")

val StorageVolume.pathCompat: String
    get() = getPathMethod.invoke(this) as String

private val getPathFileMethod by lazyReflectedMethod(storageVolumeClass, "getPathFile")

val StorageVolume.pathFileCompat: File
    get() = File(pathCompat)

val StorageVolume.directoryCompat: File?
    get() =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            directory
        } else {
            when (stateCompat) {
                Environment.MEDIA_MOUNTED, Environment.MEDIA_MOUNTED_READ_ONLY -> pathFileCompat
                else -> null
            }
        }

@SuppressLint("NewApi")
// Ordo: the system calls the primary volume "Internal shared storage"; users know it as internal storage.
fun StorageVolume.getDescriptionCompat(context: Context): String =
    if (isPrimaryCompat && !isRemovableCompat) {
        context.getString(R.string.home_storage_internal)
    } else {
        // The system names removable volumes in the device language; Ordo's own string follows the app language.
        when (getRemovableKind(context)) {
            RemovableKind.USB -> context.getString(R.string.storage_volume_usb)
            RemovableKind.SD -> context.getString(R.string.storage_volume_sd)
            null -> getDescription(context)
        }
    }

enum class RemovableKind { USB, SD }

@DrawableRes
fun StorageVolume.getIconRes(context: Context): Int =
    when {
        getRemovableKind(context) == RemovableKind.USB -> R.drawable.usb_icon_white_24dp
        isRemovableCompat -> R.drawable.sd_card_icon_white_24dp
        else -> R.drawable.device_icon_white_24dp
    }

/** What kind of removable volume this is, or null when it is not removable or Android's name for it is unknown. */
fun StorageVolume.getRemovableKind(context: Context): RemovableKind? =
    if (isRemovableCompat) {
        removableKindOf(getDescription(context), systemStorageLabels(USB_LABELS), systemStorageLabels(SD_LABELS))
    } else {
        null
    }

// The public API has no USB/SD flag (DiskInfo is hidden), but the description is built from these framework strings
// in the device language, so matching them is exact; looking up resources by name is no hidden API call.
private val USB_LABELS = listOf("storage_usb_drive", "storage_usb_drive_label", "storage_usb")
private val SD_LABELS = listOf("storage_sd_card", "storage_sd_card_label")

@SuppressLint("DiscouragedApi")
private fun systemStorageLabels(names: List<String>): List<String> {
    val resources = Resources.getSystem()
    return names.mapNotNull { name ->
        resources.getIdentifier(name, "string", "android").takeIf { it != 0 }?.let { resources.getString(it) }
    }
}

private val labelPlaceholder = Regex("%(1\\$)?s")
private val sdWord = Regex("\\bSD\\b", RegexOption.IGNORE_CASE)

internal fun removableKindOf(description: String, usbLabels: List<String>, sdLabels: List<String>): RemovableKind? {
    // A label like "%s USB drive" carries the maker's name in place of the placeholder.
    fun List<String>.matches() = any { label ->
        Regex(label.split(labelPlaceholder).joinToString(".+") { Regex.escape(it) }).matches(description)
    }
    return when {
        usbLabels.matches() -> RemovableKind.USB
        sdLabels.matches() -> RemovableKind.SD
        // Vendors may word it their own way; the brand words stay Latin in most languages.
        description.contains("USB", ignoreCase = true) -> RemovableKind.USB
        sdWord.containsMatchIn(description) -> RemovableKind.SD
        else -> null
    }
}

val StorageVolume.isPrimaryCompat: Boolean
    @SuppressLint("NewApi")
    get() = isPrimary

val StorageVolume.isRemovableCompat: Boolean
    @SuppressLint("NewApi")
    get() = isRemovable

val StorageVolume.isEmulatedCompat: Boolean
    @SuppressLint("NewApi")
    get() = isEmulated

val StorageVolume.uuidCompat: String?
    @SuppressLint("NewApi")
    get() = uuid

val StorageVolume.stateCompat: String
    @SuppressLint("NewApi")
    get() = state

fun StorageVolume.createOpenDocumentTreeIntentCompat(): Intent =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        createOpenDocumentTreeIntent()
    } else {
        Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            val rootId = if (isEmulatedCompat) {
                DocumentsContractCompat.EXTERNAL_STORAGE_PRIMARY_EMULATED_ROOT_ID
            } else {
                uuidCompat
            }
            val rootUri = DocumentsContract.buildRootUri(
                DocumentsContractCompat.EXTERNAL_STORAGE_PROVIDER_AUTHORITY, rootId
            )
            putExtra(DocumentsContractCompat.EXTRA_INITIAL_URI, rootUri)
            putExtra(DocumentsContractCompat.EXTRA_SHOW_ADVANCED, true)
        }
    }

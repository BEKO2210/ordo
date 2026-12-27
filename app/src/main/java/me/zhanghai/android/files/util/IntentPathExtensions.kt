/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.util

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import java8.nio.file.Path
import java8.nio.file.Paths
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.compat.DocumentsContractCompat
import me.zhanghai.android.files.storage.createOrLog
import java.io.Serializable
import java.net.URI

private const val EXTRA_PATH_URI = "${BuildConfig.APPLICATION_ID}.extra.PATH_URI"

var Intent.extraPath: Path?
    get() {
        // One that leads nowhere is not made up for by a field of lower rank: a caller that checked this one would then
        // open something else.
        val extraPathUri = getStringExtra(EXTRA_PATH_URI)
        extraPathUri?.let { return URI::class.createOrLog(it)?.toPathOrLog() }
        data?.toPathOrNull()?.let { return it }
        val extraInitialUri = getParcelableExtraSafe<Uri>(DocumentsContractCompat.EXTRA_INITIAL_URI)
        extraInitialUri?.toPathOrNull()?.let { return it }
        val extraAbsolutePath = getStringExtra("org.openintents.extra.ABSOLUTE_PATH")
            ?.takeIfNotEmpty()
        extraAbsolutePath?.let { absolutePath -> pathOrLog { Paths.get(absolutePath) }?.let { return it } }
        return null
    }
    set(value) {
        // We cannot put Path into intent here, otherwise we will crash other apps unmarshalling it.
        // We cannot put URI into intent here either, because ShortcutInfo uses PersistableBundle
        // which doesn't support Serializable.
        putExtra(EXTRA_PATH_URI, value?.toUri()?.toString())
    }

/** The URI [extraPath] was set with, without building the path; null for an intent that only has other fields. */
val Intent.extraPathUri: String?
    get() = getStringExtra(EXTRA_PATH_URI)

/**
 * Every URI [extraPathList] and [extraPath] are built from, as strings and without building the paths: a content: path
 * asks its app's provider for the file name, on the main thread when an activity starts.
 */
val Intent.extraPathUriStrings: List<String>
    get() {
        val extraPathUris = (getSerializableExtra(EXTRA_PATH_URI_LIST) as? List<*>).orEmpty().map { it.toString() }
        return extraPathUris + listOfNotNull(
            getStringExtra(EXTRA_PATH_URI), dataString,
            getParcelableExtraSafe<Uri>(DocumentsContractCompat.EXTRA_INITIAL_URI)?.toString()
        )
    }

val Intent.saveAsPath: Path?
    get() {
        val uri =
            when (action) {
                Intent.ACTION_VIEW -> data
                Intent.ACTION_SEND -> getParcelableExtraSafe(Intent.EXTRA_STREAM) as? Uri
                else -> null
            }
        return uri?.toPathOrNull()
    }

// The activities that read these are open to other apps: a URI no file system knows must not end Ordo.
private inline fun pathOrLog(path: () -> Path): Path? =
    try {
        path()
    } catch (e: RuntimeException) {
        e.printStackTrace()
        null
    }

private fun URI.toPathOrLog(): Path? = pathOrLog { Paths.get(this) }

private fun Uri.toPathOrNull(): Path? =
    when (scheme) {
        ContentResolver.SCHEME_FILE, null -> path?.takeIfNotEmpty()?.let { pathOrLog { Paths.get(it) } }
        ContentResolver.SCHEME_CONTENT -> {
            val uri = URI::class.createOrLog(toString())
                // Some people use Uri.parse() without encoding their path. Let's try saving
                // them by calling the other URI constructor that encodes everything.
                ?: URI::class.createOrLog(scheme, userInfo, host, port, path, query, fragment)
            uri?.toPathOrLog()
        }
        else -> null
    }

private const val EXTRA_PATH_URI_LIST = "${BuildConfig.APPLICATION_ID}.extra.PATH_URI_LIST"

var Intent.extraPathList: List<Path>
    get() {
        val extraPathUris = (getSerializableExtra(EXTRA_PATH_URI_LIST) as? List<*>)?.takeIf { it.isNotEmpty() }
        // Another app may have put anything into the list.
        extraPathUris?.let { return it.mapNotNull { uri -> (uri as? URI)?.toPathOrLog() } }
        return listOfNotNull(extraPath)
    }
    set(value) {
        // We cannot put Path into intent here, otherwise we will crash other apps unmarshalling it.
        val pathUris = value.map { it.toUri() }
        putExtra(EXTRA_PATH_URI_LIST, pathUris as Serializable)
    }

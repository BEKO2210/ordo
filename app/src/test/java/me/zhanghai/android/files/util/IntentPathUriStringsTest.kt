/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.util

import me.zhanghai.android.files.testing.draws
import me.zhanghai.android.files.testing.mutate
import me.zhanghai.android.files.compat.DocumentsContractCompat
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.testing.useRobolectricApplication
import me.zhanghai.android.files.viewer.image.shouldSecureViewer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.net.URI

/**
 * The image and PDF viewers decide on FLAG_SECURE in onCreate (and the PDF viewer on the vault timeout in onStart and
 * onStop) from the launch URIs. Another app's content: URI must not be queried for that on the main thread.
 */
@RunWith(RobolectricTestRunner::class)
class IntentPathUriStringsTest {

    @Test(timeout = 9000)
    fun wrongParcelableNeverBecomesAUri() {
        val sample = "file:///a".toByteArray()
        draws(12605, checkMemory = true, edges = listOf(sample), generate = { mutate(sample) }) { input ->
            val wrong = Intent(input.decodeToString())
            val intent = Intent(Intent.ACTION_SEND)
                .putExtra(DocumentsContractCompat.EXTRA_INITIAL_URI, wrong)
                .putExtra(Intent.EXTRA_STREAM, wrong)
                .putExtra("${BuildConfig.APPLICATION_ID}.extra.PATH_URI_LIST", arrayListOf(1, input))
            assertEquals(null, intent.extraPath)
            assertTrue(intent.extraPathList.isEmpty())
            assertEquals(null, intent.saveAsPath)
            assertEquals(null, intent.getParcelableExtraSafe<Uri>(Intent.EXTRA_STREAM))
            assertTrue(intent.extraPathUriStrings.none { it == wrong.toString() })
            val uri = Uri.parse("file:///a")
            intent.putExtra(DocumentsContractCompat.EXTRA_INITIAL_URI, uri)
            assertEquals("/a", intent.extraPath.toString())
        }
    }

    @Before
    fun setUp() {
        useRobolectricApplication()
        Robolectric.setupContentProvider(UnaskedProvider::class.java, AUTHORITY)
    }

    /** Any app can start the file list with these: they must lead nowhere, not end Ordo and its running jobs. */
    @Test
    fun aBrokenPathFromAnotherAppIsIgnored() {
        val key = "${BuildConfig.APPLICATION_ID}.extra.PATH_URI"
        for (uri in listOf("http://x", "file:", "sftp:", "archive:x", "relative", "::")) {
            assertEquals(uri, null, Intent().putExtra(key, uri).extraPath)
            assertEquals(uri, emptyList<Any>(), Intent().putExtra(key, uri).extraPathList)
            val withOther = Intent().putExtra(key, uri).putExtra("org.openintents.extra.ABSOLUTE_PATH", "/secret")
            assertEquals(uri, null, withOther.extraPath)
        }
        assertEquals(emptyList<Any>(), Intent().putExtra("${key}_LIST", arrayListOf("text", 1)).extraPathList)
        assertEquals("/a", Intent().putExtra(key, "file:///a").extraPath.toString())
    }

    @Test
    fun launchUrisAreReadWithoutAskingTheirProvider() {
        val packageName = RuntimeEnvironment.getApplication().packageName
        val vault = "content://$packageName.vault/item/1"
        val foreign = "content://$AUTHORITY/a.pdf"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(foreign))
            .putExtra("${BuildConfig.APPLICATION_ID}.extra.PATH_URI_LIST", arrayListOf(URI(vault)))

        assertEquals(listOf(vault, foreign), intent.extraPathUriStrings)
        assertTrue(shouldSecureViewer(false, intent.extraPathUriStrings, packageName))
        val foreignOnly = Intent(Intent.ACTION_VIEW, Uri.parse(foreign)).extraPathUriStrings
        assertFalse(shouldSecureViewer(false, foreignOnly, packageName))
    }

    class UnaskedProvider : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor = throw AssertionError("The provider was asked for $uri on the main thread")

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
            0
    }

    companion object {
        private const val AUTHORITY = "slow.provider"
    }
}

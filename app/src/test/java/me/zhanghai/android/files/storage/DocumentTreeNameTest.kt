/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.storage

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.DocumentsContract
import me.zhanghai.android.files.file.asDocumentTreeUri
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/**
 * A folder tree from another app's DocumentsProvider is named on the main thread at every bind (breadcrumb,
 * navigation drawer): its provider is asked once, not at every bind.
 */
@RunWith(RobolectricTestRunner::class)
class DocumentTreeNameTest {
    @Before
    fun setUp() {
        useRobolectricApplication()
        NamingProvider.queries = 0
        NamingProvider.name = "Fotos"
    }

    @Test
    fun theProviderIsAskedOnceForATreesName() {
        val tree = tree("named.documents")
        repeat(3) { assertEquals("Fotos", tree.getName(RuntimeEnvironment.getApplication())) }
        assertEquals(1, NamingProvider.queries)
    }

    @Test
    fun aTreeWithoutANameIsAskedAgainLater() {
        NamingProvider.name = null
        val tree = tree("unnamed.documents")
        assertEquals("root", tree.getName(RuntimeEnvironment.getApplication()))
        NamingProvider.name = "Fotos"
        assertEquals("Fotos", tree.getName(RuntimeEnvironment.getApplication()))
        assertEquals(2, NamingProvider.queries)
    }

    private fun tree(authority: String): DocumentTree {
        Robolectric.setupContentProvider(NamingProvider::class.java, authority)
        return DocumentTree(1L, null, DocumentsContract.buildTreeDocumentUri(authority, "root").asDocumentTreeUri())
    }

    class NamingProvider : ContentProvider() {
        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?
        ): Cursor {
            ++queries
            return MatrixCursor(arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME)).apply {
                name?.let { addRow(arrayOf(it)) }
            }
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
            0

        companion object {
            var queries = 0
            var name: String? = null
        }
    }
}

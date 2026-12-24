/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.ai

import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.asFileSize
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
class CommandPreviewFilesAdapterTest {
    @Before
    fun setUp() {
        useRobolectricApplication()
    }

    @Test
    fun thousandsOfFilesAreBoundLazilyAndRecycledWithSnapshotSizes() {
        var reads = 0
        val files = object : AbstractList<File>() {
            override val size = 10_000
            override fun get(index: Int): File {
                ++reads
                return object : File("/storage/folder$index/same name.pdf") {
                    override fun length(): Long = error("Rows must not read the file size from disk")
                }
            }
        }
        val seen = mapOf(
            "/storage/folder0/same name.pdf" to CommandFiles.Seen(0L, 1L, null),
            "/storage/folder9999/same name.pdf" to CommandFiles.Seen(6_000_000_000L, 2L, null)
        )
        val adapter = CommandPreviewFilesAdapter(files, seen)
        assertEquals(10_000, adapter.count)
        assertEquals(0, reads)
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_MaterialFiles)
        val parent = ListView(context)
        val row = adapter.getView(9999, null, parent)
        assertEquals(1, reads)
        assertEquals("same name.pdf", row.findViewById<TextView>(R.id.nameText).text.toString())
        assertEquals("/storage/folder9999", row.findViewById<TextView>(R.id.folderText).text.toString())
        assertEquals(6_000_000_000L.asFileSize().formatHumanReadable(context).toString(),
            row.findViewById<TextView>(R.id.sizeText).text.toString())

        assertSame(row, adapter.getView(0, row, parent))
        assertEquals(2, reads)
        assertEquals("/storage/folder0", row.findViewById<TextView>(R.id.folderText).text.toString())
        assertEquals(0L.asFileSize().formatHumanReadable(context).toString(),
            row.findViewById<TextView>(R.id.sizeText).text.toString())
    }

    @Test
    fun rowsAreReadOnly() {
        val adapter = CommandPreviewFilesAdapter(listOf(File("/storage/a.pdf")), emptyMap())
        assertFalse(adapter.areAllItemsEnabled())
        assertFalse(adapter.isEnabled(0))
    }
}

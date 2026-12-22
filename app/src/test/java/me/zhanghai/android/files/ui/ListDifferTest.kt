/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui

import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListUpdateCallback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ListDifferTest {
    private data class Row(val id: Int, val label: String)

    private class RecordingUpdates : ListUpdateCallback {
        val events = mutableListOf<String>()

        override fun onInserted(position: Int, count: Int) {
            events += "ins:$position:$count"
        }

        override fun onRemoved(position: Int, count: Int) {
            events += "rem:$position:$count"
        }

        override fun onMoved(fromPosition: Int, toPosition: Int) {
            events += "mov:$fromPosition:$toPosition"
        }

        override fun onChanged(position: Int, count: Int, payload: Any?) {
            events += "chg:$position:$count:$payload"
        }
    }

    private val rowCallback = object : DiffUtil.ItemCallback<Row>() {
        override fun areItemsTheSame(oldItem: Row, newItem: Row): Boolean = oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: Row, newItem: Row): Boolean = oldItem == newItem

        override fun getChangePayload(oldItem: Row, newItem: Row): Any = "label"
    }

    private val stringCallback = object : DiffUtil.ItemCallback<String>() {
        override fun areItemsTheSame(oldItem: String, newItem: String): Boolean = oldItem == newItem

        override fun areContentsTheSame(oldItem: String, newItem: String): Boolean = oldItem == newItem
    }

    @Suppress("UNCHECKED_CAST")
    private fun nullableStringDiffer(updates: RecordingUpdates): ListDiffer<String?> =
        ListDiffer(updates, stringCallback as DiffUtil.ItemCallback<String?>)

    @Test
    fun emptyToEmptyAndSameReferenceDoNotNotify() {
        val updates = RecordingUpdates()
        val differ = ListDiffer(updates, stringCallback)

        differ.list = emptyList()
        assertTrue(updates.events.isEmpty())

        val list = listOf("a", "b")
        differ.list = list
        updates.events.clear()
        differ.list = list
        assertTrue(updates.events.isEmpty())
        assertSame(list, differ.list)

        differ.list = emptyList()
        updates.events.clear()
        differ.list = emptyList()
        assertTrue(updates.events.isEmpty())
    }

    @Test
    fun insertAllFromEmptyAndRemoveAllToEmpty() {
        val updates = RecordingUpdates()
        val differ = ListDiffer(updates, stringCallback)

        differ.list = listOf("a", "b", "c")
        assertEquals(listOf("ins:0:3"), updates.events)
        assertEquals(listOf("a", "b", "c"), differ.list)

        updates.events.clear()
        differ.list = emptyList()
        assertEquals(listOf("rem:0:3"), updates.events)
        assertTrue(differ.list.isEmpty())
    }

    @Test
    fun insertRemoveMoveAndContentChange() {
        val updates = RecordingUpdates()
        val differ = ListDiffer(updates, rowCallback)

        differ.list = listOf(Row(1, "a"), Row(2, "b"), Row(3, "c"))
        updates.events.clear()

        differ.list = listOf(Row(1, "a"), Row(3, "c"), Row(2, "b"), Row(4, "d"))
        assertTrue(updates.events.any { it.startsWith("mov:") })
        assertTrue(updates.events.any { it.startsWith("ins:") })
        assertEquals(listOf(Row(1, "a"), Row(3, "c"), Row(2, "b"), Row(4, "d")), differ.list)

        updates.events.clear()
        differ.list = listOf(Row(1, "a"), Row(3, "c"), Row(4, "d"))
        assertTrue(updates.events.any { it.startsWith("rem:") })
        assertEquals(3, differ.list.size)

        updates.events.clear()
        differ.list = listOf(Row(1, "A"), Row(3, "c"), Row(4, "d"))
        assertEquals(listOf("chg:0:1:label"), updates.events)
        assertEquals("A", differ.list[0].label)
    }

    @Test
    fun nullItemsAreDiffedAsIdenticalWhenBothNull() {
        val updates = RecordingUpdates()
        val differ = nullableStringDiffer(updates)

        differ.list = listOf(null, "x", null)
        updates.events.clear()
        differ.list = listOf(null, "x", null)
        assertTrue(updates.events.isEmpty())

        differ.list = listOf(null, "y", null)
        assertTrue(updates.events.any { it.startsWith("rem:") || it.startsWith("ins:") || it.startsWith("chg:") })
        assertEquals(listOf(null, "y", null), differ.list)
    }

    /** Applies the updates to a copy of the old list, as a RecyclerView does with its rows. */
    private class Replay(val rows: MutableList<Row?>) : ListUpdateCallback {
        var updates = 0
        override fun onInserted(position: Int, count: Int) {
            ++updates
            rows.addAll(position, List(count) { null })
        }
        override fun onRemoved(position: Int, count: Int) {
            ++updates
            rows.subList(position, position + count).clear()
        }
        override fun onMoved(fromPosition: Int, toPosition: Int) = rows.add(toPosition, rows.removeAt(fromPosition))
        override fun onChanged(position: Int, count: Int, payload: Any?) {
            ++updates
            for (index in position until position + count) rows[index] = null
        }
    }

    // Rows left alone must be the right ones; new and changed ones are bound again.
    private fun assertUpdates(oldList: List<Row>, newList: List<Row>) {
        val replay = Replay(oldList.toMutableList())
        val differ = ListDiffer(replay, rowCallback)
        differ.list = oldList
        replay.rows.apply { clear(); addAll(oldList) }
        differ.list = newList
        assertEquals(newList.size, replay.rows.size)
        replay.rows.forEachIndexed { index, row -> if (row != null) assertEquals(newList[index], row) }
        assertTrue(replay.rows.count { it != null } > 0)
    }

    @Test
    fun largeListsAreUpdatedInOneWalk() {
        val all = (0 until 3_000).map { Row(it, "row $it") }
        val some = all.filter { it.id % 3 != 0 && it.id !in 100..400 }
        assertUpdates(all, some)
        assertUpdates(some, all)
        assertUpdates(all, some.map { if (it.id % 7 == 0) it.copy(label = "changed") else it })
        assertUpdates(some.map { if (it.id % 7 == 0) it.copy(label = "changed") else it }, all)
        // Something came while something went: the general way.
        assertUpdates(all, listOf(Row(-1, "new")) + some)
    }

    /** Half of 20,000 files deleted, every second one: seconds on the main thread before. */
    @Test(timeout = 5_000)
    fun deletingThousandsOfScatteredFilesIsFast() {
        val all = (0 until 20_000).map { Row(it, "row $it") }
        var compared = 0
        val counting = ListDiffer(object : ListUpdateCallback {
            override fun onInserted(position: Int, count: Int) = Unit
            override fun onRemoved(position: Int, count: Int) = Unit
            override fun onMoved(fromPosition: Int, toPosition: Int) = Unit
            override fun onChanged(position: Int, count: Int, payload: Any?) = Unit
        }, object : DiffUtil.ItemCallback<Row>() {
            override fun areItemsTheSame(oldItem: Row, newItem: Row): Boolean = (oldItem.id == newItem.id).also { ++compared }
            override fun areContentsTheSame(oldItem: Row, newItem: Row): Boolean = oldItem == newItem
        })
        counting.list = all
        counting.list = all.filter { it.id % 2 == 0 }
        assertTrue("$compared comparisons", compared <= 20_000)
    }
}

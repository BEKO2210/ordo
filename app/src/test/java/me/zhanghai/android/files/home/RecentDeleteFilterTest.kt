/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.home

import java8.nio.file.Paths
import me.zhanghai.android.files.player.installTestFileSystem
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentDeleteFilterTest {
    init {
        installTestFileSystem()
    }

    private fun path(name: String) = Paths.get("/storage/emulated/0/$name")

    private val a = path("a.txt")
    private val b = path("b.txt")
    private val c = path("c.txt")
    private val filter = RecentDeleteFilter<java8.nio.file.Path> { it }

    @Test
    fun confirmedDeleteLeavesAtOnceAndStaysGoneUntilTheNextRead() {
        assertEquals(listOf(a, b), filter.onLoaded(listOf(a, b), emptySet()))
        assertEquals(listOf(b), filter.onPending(setOf(a)))
        // The job ending must not put the card back: the list on disk has not been read yet.
        assertEquals(listOf(b), filter.onFinished(emptySet()))
        assertEquals(listOf(b), filter.onLoaded(listOf(b), emptySet()))
    }

    @Test
    fun failedOrCancelledDeleteComesBackOnTheNextRead() {
        filter.onLoaded(listOf(a, b), emptySet())
        filter.onPending(setOf(a))
        filter.onFinished(emptySet())
        assertEquals(listOf(a, b), filter.onLoaded(listOf(a, b), emptySet()))
    }

    @Test
    fun restoreAfterTrashShowsTheFileAgain() {
        filter.onLoaded(listOf(a, b), emptySet())
        filter.onPending(setOf(a))
        filter.onFinished(emptySet())
        assertEquals(listOf(b), filter.onLoaded(listOf(b), emptySet()))
        assertEquals(listOf(a, b), filter.onLoaded(listOf(a, b), emptySet()))
    }

    @Test
    fun aReloadWhileTheJobRunsKeepsTheFileHidden() {
        filter.onLoaded(listOf(a, b, c), emptySet())
        filter.onPending(setOf(a))
        assertEquals(listOf(b, c), filter.onLoaded(listOf(a, b, c), setOf(a)))
    }

    @Test
    fun aPathStaysOutWhileAnotherJobStillHoldsIt() {
        filter.onLoaded(listOf(a, b, c), emptySet())
        filter.onPending(setOf(a, b))
        assertEquals(listOf(c), filter.onFinished(setOf(b)))
        assertEquals(listOf(a, c), filter.onLoaded(listOf(a, b, c), setOf(b)))
    }
}

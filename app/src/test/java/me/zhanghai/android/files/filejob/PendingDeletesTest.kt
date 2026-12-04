/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import java8.nio.file.Path
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Proxy

class PendingDeletesTest {
    private val events = mutableListOf<Boolean>()
    private val listener = PendingDeletes.Listener { finished -> events += finished }

    // Paths only need identity here.
    private fun path(name: String): Path = Proxy.newProxyInstance(
        Path::class.java.classLoader, arrayOf(Path::class.java)
    ) { proxy, method, args ->
        when (method.name) {
            "hashCode" -> name.hashCode()
            "equals" -> proxy === args[0]
            "toString" -> name
            else -> throw UnsupportedOperationException(method.name)
        }
    } as Path

    private val a = path("a")
    private val b = path("b")

    @Before
    fun setUp() {
        PendingDeletes.postToMain = { it.run() }
        PendingDeletes.addListener(listener)
    }

    @After
    fun tearDown() {
        PendingDeletes.removeListener(listener)
    }

    @Test
    fun `files are pending from start to finish of their job`() {
        val job = Any()
        PendingDeletes.start(job, listOf(a, b))
        assertEquals(setOf(a, b), PendingDeletes.paths)
        PendingDeletes.finish(job)
        assertEquals(emptySet<Path>(), PendingDeletes.paths)
        assertEquals(listOf(false, true), events)
    }

    @Test
    fun `a list loses exactly the pending files`() {
        val job = Any()
        PendingDeletes.start(job, listOf(a))
        assertEquals(listOf(b), listOf(a, b).withoutPendingDeletes { it })
        PendingDeletes.finish(job)
        assertEquals(listOf(a, b), listOf(a, b).withoutPendingDeletes { it })
    }

    @Test
    fun `a file stays pending while another job still holds it`() {
        val first = Any()
        val second = Any()
        PendingDeletes.start(first, listOf(a))
        PendingDeletes.start(second, listOf(a, b))
        PendingDeletes.finish(first)
        assertEquals(setOf(a, b), PendingDeletes.paths)
        PendingDeletes.finish(second)
        assertEquals(emptySet<Path>(), PendingDeletes.paths)
    }

    @Test
    fun `finishing twice or without a start reports nothing`() {
        val job = Any()
        PendingDeletes.finish(job)
        PendingDeletes.start(job, listOf(a))
        PendingDeletes.finish(job)
        PendingDeletes.finish(job)
        assertEquals(listOf(false, true), events)
    }

    @Test
    fun `a job that was not a delete still reports that it finished`() {
        val finished = mutableListOf<String>()
        val finishListener = PendingDeletes.FinishListener { finished += "any" }
        val deleteListener = PendingDeletes.Listener { done -> finished += "delete:$done" }
        PendingDeletes.addFinishListener(finishListener)
        PendingDeletes.addListener(deleteListener)
        try {
            val restore = Any()
            PendingDeletes.finish(restore)
            assertEquals(listOf("any"), finished)
            val delete = Any()
            PendingDeletes.start(delete, listOf(a))
            finished.clear()
            PendingDeletes.finish(delete)
            assertEquals(listOf("delete:true", "any"), finished)
        } finally {
            PendingDeletes.removeFinishListener(finishListener)
            PendingDeletes.removeListener(deleteListener)
        }
    }
}

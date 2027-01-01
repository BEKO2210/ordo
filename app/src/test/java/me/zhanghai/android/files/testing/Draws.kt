/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.testing

import com.sun.management.ThreadMXBean
import java.lang.management.ManagementFactory
import kotlin.random.Random

/** Each check must rebuild its state. Keep deleting chunks down to individual bytes at the same failure site. */
internal fun draws(
    seed: Int,
    count: Int = 2048,
    edges: List<ByteArray> = emptyList(),
    checkMemory: Boolean = false,
    generate: Random.() -> ByteArray,
    check: (ByteArray) -> Unit
) {
    val random = Random(seed)
    // JVM thread allocations are an upper bound on the new live heap of a synchronous parser.
    val meter = if (checkMemory) ManagementFactory.getThreadMXBean() as? ThreadMXBean else null
    fun run(input: ByteArray) {
        if (meter == null || !meter.isThreadAllocatedMemoryEnabled) return check(input)
        val thread = Thread.currentThread().id
        val before = meter.getThreadAllocatedBytes(thread)
        check(input)
        val allocated = meter.getThreadAllocatedBytes(thread) - before
        kotlin.check(allocated <= 64L * 1024 * 1024) { "Allocated $allocated bytes" }
    }
    repeat(count + edges.size) { index ->
        var input = edges.getOrNull(index) ?: random.generate()
        try {
            run(input)
        } catch (failure: Throwable) {
            if (failure is VirtualMachineError && failure !is StackOverflowError) throw failure
            // Not the input's fault if it passes now: a time limit that struck. Every smaller input would be tried in vain.
            if (runCatching { run(input) }.isSuccess) {
                throw AssertionError("seed=$seed draw=$index failed once and passed when repeated", failure)
            }
            fun Throwable.site() = stackTrace.firstOrNull { it.className.startsWith("me.zhanghai.") }
            var chunk = Integer.highestOneBit(input.size)
            while (chunk > 0) {
                var start = 0
                while (start + chunk <= input.size) {
                    val smaller = input.copyOfRange(0, start) + input.copyOfRange(start + chunk, input.size)
                    try {
                        run(smaller)
                    } catch (other: Throwable) {
                        if (other is VirtualMachineError && other !is StackOverflowError) throw other
                        if (other.javaClass == failure.javaClass && other.site() == failure.site()) {
                            input = smaller
                            start = 0
                            continue
                        }
                    }
                    start += chunk
                }
                chunk /= 2
            }
            val hex = input.joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
            throw AssertionError("seed=$seed draw=$index minimized hex=[$hex] text=[${input.decodeToString()}]", failure)
        }
    }
}

internal fun Random.mutate(sample: ByteArray): ByteArray {
    val start = nextInt(sample.size)
    val end = nextInt(start + 1, sample.size + 1)
    val before = sample.copyOfRange(0, start)
    val after = sample.copyOfRange(end, sample.size)
    return when (nextInt(4)) {
        0 -> sample.copyOf().apply { this[start] = (this[start].toInt() xor (1 shl nextInt(8))).toByte() }
        1 -> before + after
        2 -> before + sample.copyOfRange(start, end) + sample.copyOfRange(start, sample.size)
        else -> before + nextBytes(nextInt(1, 17)) + sample.copyOfRange(start, sample.size)
    }
}

internal fun Random.legalName(): String {
    val part = if (nextBoolean()) String(Character.toChars(nextInt(0x10000, 0x110000))) else
        listOf("é", "e\u0301", "😀", "שלום", "a", "A", "界", "-x", ".x").random(this)
    val ending = listOf(".", " ", ".jpg", "", ".tar.gz").random(this)
    val room = 255 - ending.length
    val max = room / part.toByteArray().size
    return if (nextBoolean()) part.repeat(nextInt(1, max + 1)) + ending
    else part.repeat(max) + "x".repeat(room % part.toByteArray().size) + ending
}

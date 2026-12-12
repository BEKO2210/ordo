/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image

import java.io.ByteArrayInputStream
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LutStoreTest {
    @Test
    fun builtInLooksAreByteDeterministic() {
        assertEquals(6, BuiltInLookGenerator.keys.size)
        BuiltInLookGenerator.keys.forEach { key ->
            assertArrayEquals(BuiltInLookGenerator.generate(key), BuiltInLookGenerator.generate(key))
            assertEquals(17, CubeLutParser.parse(BuiltInLookGenerator.generate(key)).size)
        }
    }

    @Test
    fun importUsesContentHashAndCanResolveStoredLut() {
        val directory = Files.createTempDirectory("ordo-lut-test").toFile()
        try {
            val bytes = BuiltInLookGenerator.generate("warm")
            val store = LutStore(directory)
            val first = store.import(ByteArrayInputStream(bytes))
            val second = store.import(ByteArrayInputStream(bytes))
            assertEquals(first, second)
            assertTrue(Regex("[0-9a-f]{64}").matches(first))
            assertTrue(directory.resolve("$first.cube").isFile)
            assertEquals(17, store.resolve(first)?.size)
        } finally {
            directory.deleteRecursively()
        }
    }
}

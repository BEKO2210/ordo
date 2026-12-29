/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import java.io.IOException
import me.zhanghai.android.files.testing.draws
import me.zhanghai.android.files.testing.mutate
import org.jaudiotagger.audio.exceptions.CannotReadException
import org.jaudiotagger.audio.exceptions.InvalidAudioFrameException
import org.jaudiotagger.audio.exceptions.ReadOnlyFileException
import org.jaudiotagger.tag.TagException
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TagInputLawTest {
    @get:Rule val folder = TemporaryFolder()

    @Test(timeout = 9000) fun id3() = damage("mp3", 12613)
    @Test(timeout = 9000) fun vorbis() = damage("flac", 12614)
    @Test(timeout = 9000) fun mp4() = damage("m4a", 12615)

    @Test
    fun tinyFileCannotRequestAHugeMetadataBuffer() {
        for (box in listOf("ftyp", "moov")) {
            val file = folder.newFile("$box.m4a")
            java.io.RandomAccessFile(file, "rw").use {
                if (box == "moov") {
                    it.writeInt(16)
                    it.writeBytes("ftypM4A ")
                    it.writeInt(0)
                }
                it.writeInt(0x04000008)
                it.writeBytes(box)
                it.setLength(101)
            }
            org.junit.Assert.assertThrows(IOException::class.java) { SongTagIo.read(file) }
        }
    }

    private fun damage(extension: String, seed: Int) {
        val sample = javaClass.getResourceAsStream("/tags/song.$extension")!!.use { it.readBytes() }
        val file = folder.newFile("song.$extension")
        file.writeBytes(sample)
        SongTagIo.read(file)
        draws(seed, checkMemory = true, generate = { mutate(sample) }) { input ->
            file.writeBytes(input)
            try {
                SongTagIo.read(file)
            } catch (e: Exception) {
                // The editor reports a failed read. A programming error or VM error must still fail the test.
                if (e !is CannotReadException && e !is InvalidAudioFrameException && e !is IOException &&
                    e !is ReadOnlyFileException && e !is TagException) throw e
            }
            check(file.readBytes().contentEquals(input))
        }
    }
}

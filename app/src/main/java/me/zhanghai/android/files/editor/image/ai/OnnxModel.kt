/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.editor.image.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.Closeable
import java.io.File
import java.nio.FloatBuffer

/**
 * One ONNX file loaded into ONNX Runtime; close it as soon as the step is done.
 *
 * With [xnnpack] (small convolution models) every tensor lives in XNNPACK's arena, which ONNX Runtime creates once per
 * process and never frees (XnnpackExecutionProvider::CreatePreferredAllocators): without a shrink after each run, the
 * largest model so far would stay in memory for good (BiRefNet left 4.6 GB on the Tab S9 Ultra). Without it, the CPU
 * allocator runs without an arena, so the run gives its tensors back and closing gives back the rest.
 */
class OnnxModel(file: File, private val xnnpack: Boolean = true) : Closeable {
    private val environment = OrtEnvironment.getEnvironment()
    private val session: OrtSession = OrtSession.SessionOptions().use { options ->
        if (xnnpack) {
            options.addXnnpack(mapOf("intra_op_num_threads" to THREADS.toString()))
        } else {
            // The arena would grow in powers of two and keep its peak until the session closes.
            options.setCPUArenaAllocator(false)
            options.setMemoryPatternOptimization(false)
        }
        options.setIntraOpNumThreads(THREADS)
        // Spinning threads would keep the cores busy between the tiles of an upscale.
        options.addConfigEntry("session.intra_op.allow_spinning", "0")
        environment.createSession(file.path, options)
    }

    /** Float inputs by name with their shapes; returns every float output by name. */
    fun run(inputs: Map<String, Pair<FloatArray, LongArray>>): Map<String, FloatArray> {
        val tensors = inputs.mapValues { (_, value) ->
            OnnxTensor.createTensor(environment, FloatBuffer.wrap(value.first), value.second)
        }
        try {
            OrtSession.RunOptions().use { runOptions ->
                // Frees the parts of XNNPACK's arena this run no longer uses (all but the weights of open sessions).
                if (xnnpack) runOptions.addRunConfigEntry("memory.enable_memory_arena_shrinkage", "cpu:0")
                session.run(tensors, runOptions).use { result ->
                    return result.associate { (name, value) ->
                        val buffer = (value as OnnxTensor).floatBuffer
                        name to FloatArray(buffer.remaining()).also { buffer.get(it) }
                    }
                }
            }
        } finally {
            tensors.values.forEach { it.close() }
        }
    }

    override fun close() = session.close()

    companion object {
        // The big cores of current phones; more threads only wait on memory (to be measured on the A15 and the Tab).
        private val THREADS = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)

        /** The runtime ships for 64-bit devices only; elsewhere loading it fails and the picture AI stays off. */
        val isSupported: Boolean by lazy {
            try {
                OrtEnvironment.getEnvironment()
                true
            } catch (e: UnsatisfiedLinkError) {
                false
            } catch (e: Exception) {
                false
            }
        }
    }
}

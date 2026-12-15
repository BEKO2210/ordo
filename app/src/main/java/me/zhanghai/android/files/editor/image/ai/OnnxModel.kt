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

/** One ONNX file loaded into ONNX Runtime (CPU with XNNPACK); close it as soon as the step is done. */
class OnnxModel(file: File) : Closeable {
    private val environment = OrtEnvironment.getEnvironment()
    private val session: OrtSession = OrtSession.SessionOptions().use { options ->
        val threads = THREADS.toString()
        options.addXnnpack(mapOf("intra_op_num_threads" to threads))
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
            session.run(tensors).use { result ->
                return result.associate { (name, value) ->
                    val buffer = (value as OnnxTensor).floatBuffer
                    name to FloatArray(buffer.remaining()).also { buffer.get(it) }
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

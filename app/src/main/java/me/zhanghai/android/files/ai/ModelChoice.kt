/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ai

/**
 * Which on-device model a device gets. People only see "ready" or "not enough", never a model name.
 * The limits and the switch for the smaller tier are in [CommandModel]; a device below them gets no AI instead of an
 * unmeasured one (docs/KI-BEFEHLE.md).
 */
enum class ModelChoice {
    QWEN_4B,
    QWEN_2B,
    TOO_WEAK;

    companion object {
        /**
         * [ramBytes] is ActivityManager.MemoryInfo.totalMem; [is64Bit] means the native library runs on this CPU
         * (shipped for arm64-v8a and x86_64 only); [dotProd] means an Arm CPU with dot-product instructions, the
         * only kind the models were measured on (KleidiAI's Q4_0 kernels need them).
         */
        fun pick(ramBytes: Long, is64Bit: Boolean, dotProd: Boolean, small: Boolean = CommandModel.SMALL_RELEASED): ModelChoice =
            when {
                !is64Bit || !dotProd -> TOO_WEAK
                ramBytes >= CommandModel.MIN_RAM -> QWEN_4B
                small && ramBytes >= CommandModel.MIN_RAM_SMALL -> QWEN_2B
                else -> TOO_WEAK
            }

        /** True when the Features line of /proc/cpuinfo lists `asimddp` (Armv8.2 dot product). */
        fun hasDotProd(cpuinfo: String): Boolean =
            Regex("""^Features\s*:.*\basimddp\b""", RegexOption.MULTILINE).containsMatchIn(cpuinfo)
    }
}

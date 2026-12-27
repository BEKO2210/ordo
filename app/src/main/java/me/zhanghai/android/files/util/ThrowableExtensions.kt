/*
 * Copyright (c) 2022 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.util

inline fun <reified T : Throwable> Throwable.findCauseByClass(): T? {
    var current: Throwable? = this
    do {
        if (current is T) {
            return current
        }
        current = current!!.cause
    } while (current != null)
    return null
}

/** The stack trace without the exceptions' own texts, which name files: for logcat around the vault. */
fun Throwable.stackTraceWithoutMessages(): String =
    generateSequence(this) { it.cause }.take(10).joinToString("\nCaused by: ") { throwable ->
        throwable.javaClass.name + throwable.stackTrace.joinToString("") { "\n\tat $it" }
    }

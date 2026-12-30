/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.util

import java.text.Normalizer

@JvmInline
value class PathName(val value: String) {
    val fileName: String?
        get() = value.substringAfterLast(SEPARATOR).takeIfNotEmpty()

    val directoryName: String?
        get() = value.substringBeforeLastOrNull(SEPARATOR)?.dropLastWhile { it == SEPARATOR }

    private fun String.substringBeforeLastOrNull(delimiter: Char): String? {
        val index = lastIndexOf(delimiter)
        return if (index != -1) substring(0, index) else null
    }

    companion object {
        // Not using File.separatorChar so that behavior is consistent and always ready for URIs.
        // Anyway we are on Android. If one day we were moved to Windows, fail-fast is also good.
        const val SEPARATOR = '/'
    }
}

fun String.asPathName(): PathName {
    require(isValidPathName)
    return PathName(this)
}

fun String.asPathNameOrNull(): PathName? = if (isValidPathName) PathName(this) else null

private val String.isValidPathName: Boolean
    get() = isNotEmpty() && !contains('\u0000')

@JvmInline
value class FileName(val value: String) {
    val singleExtension: String
        get() = value.substringAfterLast(EXTENSION_SEPARATOR, "")

    val extensions: String
        get() {
            val lastExtension = singleExtension
            if (DOUBLE_EXTENSIONS.any { lastExtension.equals(it, true) }) {
                val secondLastExtension = value.dropLast(lastExtension.length + 1)
                    .substringAfterLast(EXTENSION_SEPARATOR, "")
                if (secondLastExtension.isNotEmpty()) {
                    return "$secondLastExtension$EXTENSION_SEPARATOR$lastExtension"
                }
            }
            return lastExtension
        }

    val baseName: String
        get() {
            val extensions = extensions
            return if (extensions.isNotEmpty()) value.dropLast(extensions.length + 1) else value
        }

    companion object {
        const val EXTENSION_SEPARATOR = '.'

        // https://github.com/GNOME/nautilus/blob/c73ad94a72f8e9a989b01858018de74182d17f0e/eel/eel-vfs-extensions.c#L124
        private val DOUBLE_EXTENSIONS = listOf("bz", "bz2", "gz", "sit", "xz", "Z")
    }
}

fun String.asFileName(): FileName {
    require(isValidFileName)
    return FileName(this)
}

fun String.asFileNameOrNull(): FileName? = if (isValidFileName) FileName(this) else null

private val String.isValidFileName: Boolean
    get() = isNotEmpty() && this != "." && this != ".." && !contains('\u0000') &&
        !contains(PathName.SEPARATOR)

/** For names the user types for a new file: common file systems cap a name at 255 bytes. */
val String.isValidNewFileName: Boolean
    get() = isValidFileName && toByteArray(Charsets.UTF_8).size <= 255

/**
 * A name or place from a stranger for a question that depends on it. Signs that turn the direction, break the line or
 * cannot be seen become a visible one, what stands around it cannot reorder it, and a long one is cut in the middle:
 * its ending always shows.
 */
fun String.undisguised(maxLength: Int = 100): String {
    val signs = codePoints().toArray().map {
        when (Character.getType(it).toByte()) {
            Character.CONTROL, Character.FORMAT, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR ->
                // Joiners only shape letters and emoji.
                if (it == 0x200C || it == 0x200D) it else 0xFFFD
            else -> it
        }
    }
    val shown = if (signs.size <= maxLength) signs
        else signs.take(maxLength / 2) + '…'.code + signs.takeLast(maxLength / 2)
    return "\u2066" + shown.joinToString("") { String(Character.toChars(it)) } + "\u2069"
}

/** As much of the start as fits into [limit] bytes of UTF-8, never half a character. */
fun String.utf8Prefix(limit: Int): String {
    var end = 0
    var bytes = 0
    while (end < length) {
        val next = end + Character.charCount(Character.codePointAt(this, end))
        bytes += substring(end, next).toByteArray(Charsets.UTF_8).size
        if (bytes > limit) break
        end = next
    }
    return substring(0, end)
}

/** Insert a conflict suffix into a leaf. If even the extension won't fit, shorten the whole leaf. */
internal fun String.withNameSuffix(suffix: String, cut: Int = lastIndexOf('.').takeIf { it > 0 } ?: length): String {
    val room = 255 - suffix.toByteArray().size
    val extension = substring(cut)
    val left = room - extension.toByteArray().size
    return if (left <= 0) utf8Prefix(room) + suffix else substring(0, cut).utf8Prefix(left) + suffix + extension
}

/** With "ü" as one character, as keyboards type it: names from a Mac have a "u" and a combining mark instead. */
fun String.composed(): String = Normalizer.normalize(this, Normalizer.Form.NFC)

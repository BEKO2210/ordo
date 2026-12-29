/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.viewer.text

import android.content.Context
import android.os.ParcelFileDescriptor
import android.os.Parcelable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java8.nio.file.Path
import java8.nio.file.attribute.FileTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filejob.writeStamp
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.provider.common.size
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.util.ActionState
import me.zhanghai.android.files.util.DataState
import me.zhanghai.android.files.util.isFinished
import me.zhanghai.android.files.util.isReady
import me.zhanghai.android.files.util.toError
import me.zhanghai.android.files.util.toLoading
import java.io.IOException
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CoderMalfunctionError
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

class TextEditorViewModel(
    file: Path,
    private var externalFileStorageRoots: List<String>?
) : ViewModel() {
    private val _file = MutableStateFlow(file)
    val file = _file.asStateFlow()
    private var skipLoadFile: Path? = null

    /** What was left unsaved in this file, to be shown instead of it; and the line to begin at. */
    internal var keptDraft: TextDraft? = null
    private var place: Int? = null

    fun takePlace(): Int? = place.also { place = null }
    private var isMemoryRead = false

    /** Whether a draft of this file is kept (TextDrafts) that this editor stands for. */
    var hasKeptDraft = false

    /** The text was thrown away: leaving the screen does not keep it. */
    var isDiscarded = false

    private class TextSource(
        val bytes: ByteArray, val savedText: String? = null, val charset: Charset? = null,
        val decodedLossy: Boolean = false
    )

    private val _bytesState = MutableStateFlow<DataState<TextSource>>(DataState.Loading())

    private var loadJob: Job? = null
    private var reloadJob: Job? = null

    init {
        viewModelScope.launch {
            _file.collectLatest {
                loadJob?.cancel()?.also { loadJob = null }
                reloadJob?.cancel()?.also { reloadJob = null }
                if (skipLoadFile == it) {
                    skipLoadFile = null
                    return@collectLatest
                }
                loadJob = launch {
                    mapFileToBytesState(it)
                    if (isActive) {
                        loadJob = null
                    }
                }
            }
        }
    }

    fun reload() {
        viewModelScope.launch {
            loadJob?.cancel()?.also { loadJob = null }
            reloadJob?.cancel()?.also { reloadJob = null }
            reloadJob = launch {
                mapFileToBytesState(_file.value)
                if (isActive) {
                    reloadJob = null
                }
            }
        }
    }

    private suspend fun readMemory(file: Path) {
        if (isMemoryRead || !mayRemember(file, externalFileStorageRoots)) return
        isMemoryRead = true
        // The saved state of this very editor knows better.
        val isRestored = draftStamp != null || draftDigest != null
        val (draft, line) = runInterruptible(Dispatchers.IO) {
            val draft = if (isRestored) null else TextDrafts.read(file)
            draft to (draft?.line ?: TextPlaceStore(application).read(file.toUri().toString()))
        }
        place = line
        if (draft == null) return
        draftStamp = draft.stampMillis?.let { FileTime.fromMillis(it) to draft.stampSize }
        draftDigest = draft.digest
        if (Charset.isSupported(draft.encoding)) encoding.value = Charset.forName(draft.encoding)
        keptDraft = draft
        hasKeptDraft = true
    }

    private suspend fun mapFileToBytesState(file: Path) {
        _bytesState.value = _bytesState.value.toLoading()
        try {
            readMemory(file)
            var stamp: Pair<FileTime, Long>? = null
            val (bytes, digest) = runInterruptible(Dispatchers.IO) {
                // Before reading: a change during the read then shows as a change, never as none.
                stamp = file.writeStamp()
                val roots = externalFileStorageRoots
                val data = if (roots != null) {
                    readExternalFile(file, roots)
                } else {
                    val size = file.size()
                    if (size > MAX_FILE_SIZE) {
                        throw IOException("File size $size is too large")
                    }
                    file.newInputStream().use { readTextBytes(it) }
                }
                data to sha256(data)
            }
            currentCoroutineContext().ensureActive()
            // A restored draft must keep the stamp it was typed against, not the file's new stamp.
            loadedStamp = draftStamp ?: stamp
            draftStamp = null
            loadedContentDigest = draftDigest ?: digest
            draftDigest = null
            _bytesState.value = DataState.Success(TextSource(bytes))
        } catch (e: CancellationException) {
            e.printStackTrace()
        } catch (e: Exception) {
            _bytesState.value = _bytesState.value.toError(e)
        }
    }

    private var loadedStamp: Pair<FileTime, Long>? = null
    private var loadedContentDigest: ByteArray? = null
    /** Stamp the unsaved draft was based on; restored after process death so Save still detects a conflict. */
    private var draftStamp: Pair<FileTime, Long>? = null

    /** Stamp to keep with an unsaved draft across process death. */
    fun stampForDraft(): Pair<FileTime, Long>? = loadedStamp ?: draftStamp

    private var draftDigest: ByteArray? = null

    fun digestForDraft(): ByteArray? = loadedContentDigest ?: draftDigest

    fun restoreDraftStamp(millis: Long?, size: Long, digest: ByteArray?) {
        if (loadedContentDigest != null) return // Rotation keeps the live editor and its original stamp.
        draftStamp = millis?.let { FileTime.fromMillis(it) to size }
        draftDigest = digest
    }

    val encoding = MutableStateFlow(StandardCharsets.UTF_8)

    private val _textState = MutableStateFlow<DataState<String>>(DataState.Loading())
    val textState = _textState.asStateFlow()

    init {
        viewModelScope.launch {
            _bytesState.combine(encoding) { bytesState, encoding -> bytesState to encoding }
                .collectLatest { (bytesState, encoding) ->
                    when (bytesState) {
                        is DataState.Loading -> _textState.value = _textState.value.toLoading()
                        is DataState.Success -> {
                            val source = bytesState.data
                            if (source.savedText != null && source.charset == encoding) {
                                // The save already computed what these bytes represent.
                                isDecodedLossy = source.decodedLossy
                                _textState.value = DataState.Success(source.savedText)
                                return@collectLatest
                            }
                            _textState.value = _textState.value.toLoading()
                            try {
                                val (text, lossy, form) = withContext(Dispatchers.Default) {
                                    val (text, lossy) = decodeText(source.bytes, encoding)
                                    Triple(text, lossy, if (lossy) null else ByteForm.of(source.bytes, text, encoding))
                                }
                                currentCoroutineContext().ensureActive()
                                isDecodedLossy = lossy || form == null
                                byteForm = form
                                _textState.value = DataState.Success(text)
                            } catch (e: CancellationException) {
                                e.printStackTrace()
                            } catch (e: Exception) {
                                _textState.value = _textState.value.toError(e)
                            }
                        }
                        is DataState.Error ->
                            _textState.value = _textState.value.toError(bytesState.throwable)
                    }
                }
        }
    }

    private var isDecodedLossy = false

    /** How the file's bytes were made of its text. */
    private var byteForm: ByteForm? = null

    /** True when saving [text] would not write back what was read or typed (see [decodeText]). */
    fun savingLosesText(text: String): Boolean =
        isDecodedLossy || !encodes(encoding.value, text)

    val isTextChanged = MutableStateFlow(false)

    private val _writeFileState =
        MutableStateFlow<ActionState<Pair<Path, String>, String>>(ActionState.Ready())
    val writeFileState = _writeFileState.asStateFlow()

    fun writeFile(path: Path, text: String, context: Context) {
        writeFile(path, text, context, saveAs = false)
    }

    /** [chosenStamp] is what stood under this name when it was chosen; anything else there since is not replaced. */
    fun writeFileAs(path: Path, text: String, context: Context, chosenStamp: Pair<FileTime, Long>?) {
        writeFile(path, text, context, saveAs = true, chosenStamp)
    }

    private fun writeFile(
        path: Path, text: String, context: Context, saveAs: Boolean, chosenStamp: Pair<FileTime, Long>? = null
    ) {
        viewModelScope.launch {
            check(_writeFileState.value.isReady)
            val argument = path to text
            _writeFileState.value = ActionState.Running(argument)
            val charset = encoding.value
            val form = byteForm?.takeIf { it.chosen == charset } ?: ByteForm(charset)
            val (source, digest) = try {
                withContext(Dispatchers.Default) {
                    val data = form.encode(text)
                    // Finish any necessary decoding while the field is still live.
                    val (saved, lossy) = if (encodes(charset, text)) text to false else decodeText(data, charset)
                    TextSource(data, saved, charset, lossy) to sha256(data)
                }
            } catch (e: CoderMalfunctionError) {
                _writeFileState.value = ActionState.Error(argument, e)
                return@launch
            } catch (e: CharacterCodingException) {
                _writeFileState.value = ActionState.Error(argument, e)
                return@launch
            }
            if (saveAs && withContext(Dispatchers.IO) { path.writeStamp() } != chosenStamp) {
                _writeFileState.value = ActionState.Error(argument, TargetChangedException())
                return@launch
            }
            val bytes = source.bytes
            val listener: (Boolean) -> Unit = { successful ->
                viewModelScope.launch {
                    if (successful) {
                        loadedStamp = withContext(Dispatchers.IO) { path.writeStamp() }
                        loadedContentDigest = digest
                        loadJob?.cancel()?.also { loadJob = null }
                        reloadJob?.cancel()?.also { reloadJob = null }
                        // Only the field knows whether the user kept typing after this snapshot.
                        _bytesState.value = DataState.Success(source)
                        if (saveAs) {
                            draftStamp = null
                            draftDigest = null
                            externalFileStorageRoots = null
                            if (_file.value != path) {
                                skipLoadFile = path
                                _file.value = path
                            }
                        }
                    }
                    _writeFileState.value = if (successful) {
                        ActionState.Success(argument, checkNotNull(source.savedText))
                    } else {
                        // The error will be toasted by service so we should never show it in UI, but we
                        // need a non-null value here.
                        ActionState.Error(argument, Throwable())
                    }
                }
            }
            val roots = externalFileStorageRoots
            if (!saveAs && roots != null) {
                FileJobService.writeExternalText(
                    path, bytes, roots, context, loadedStamp, loadedContentDigest, listener
                )
            } else {
                FileJobService.write(
                    path, bytes, context, if (saveAs) null else loadedStamp,
                    if (saveAs) null else loadedContentDigest, listener
                )
            }
        }
    }

    fun finishWritingFile() {
        viewModelScope.launch {
            check(_writeFileState.value.isFinished)
            _writeFileState.value = ActionState.Ready()
        }
    }

    private fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    /** True while the page of the screen before this one, turned away, still tells its last letters; then they are in [lateText]. */
    val isPageLeaving = MutableStateFlow(false)
    var lateText: String? = null

    /** The question about unsaved text came up on the way to Ordo's home screen. */
    var isGoingHome = false

    /** Whether the bar for finding is open; it stays so when the phone is turned. */
    var isFinding = false

    /** Of a Markdown file: "write", "read" (its preview) or "both". */
    var view = "write"

    private var editTextSavedState: Parcelable? = null

    fun setEditTextSavedState(editTextSavedState: Parcelable?) {
        this.editTextSavedState = editTextSavedState
    }

    fun removeEditTextSavedState(): Parcelable? {
        val savedState = editTextSavedState
        editTextSavedState = null
        return savedState
    }

    companion object {
        private const val MAX_FILE_SIZE = 1024 * 1024.toLong()
    }

    private fun readExternalFile(file: Path, storageRoots: List<String>): ByteArray {
        val descriptor = ParcelFileDescriptor.open(
            File(file.toString()), ParcelFileDescriptor.MODE_READ_ONLY
        )
        descriptor.use {
            val target = try {
                File("/proc/self/fd/${descriptor.fd}").canonicalPath
            } catch (e: IOException) {
                throw IOException("Cannot resolve opened text file", e)
            }
            if (allowExternalTextEditorTarget(
                    fileUri(target), storageRoots, emptySet(), isTrash = { Trash.rootOf(it) == null }
                ) { it } == null) {
                throw SecurityException("Opened text file left shared storage")
            }
            val size = descriptor.statSize
            if (size < 0 || size > MAX_FILE_SIZE) {
                throw IOException("File size $size is too large")
            }
            return ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { readTextBytes(it) }
        }
    }

    private fun readTextBytes(input: java.io.InputStream): ByteArray {
        val buffer = ByteArray(8192)
        val output = java.io.ByteArrayOutputStream()
        while (true) {
            val count = input.read(buffer, 0, minOf(buffer.size, MAX_FILE_SIZE.toInt() + 1 - output.size()))
            if (count < 0) return output.toByteArray()
            if (output.size() + count > MAX_FILE_SIZE) {
                throw IOException("File grew beyond $MAX_FILE_SIZE bytes while reading")
            }
            output.write(buffer, 0, count)
        }
    }
}

/**
 * The text and whether it is lossy: bytes that are not valid in [charset] (a binary file, another
 * encoding) become U+FFFD, so saving would write something else than the file held.
 */
internal fun decodeText(bytes: ByteArray, charset: Charset): Pair<String, Boolean> =
    try {
        try {
            charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString() to false
        } catch (e: CharacterCodingException) {
            String(bytes, charset) to true
        }
    } catch (e: CoderMalfunctionError) {
        // A broken platform decoder is an Error and would end the app; it is just an unreadable encoding.
        throw CharacterCodingException().apply { initCause(e) }
    }

/** Another file has taken the name chosen in "Save as". */
internal class TargetChangedException : IOException()

/** The bytes of a text in the encoding [chosen]: with the byte order, and the mark for it, that the file had. */
internal class ByteForm(
    val chosen: Charset, private val charset: Charset = chosen, private val mark: ByteArray = byteArrayOf()
) {
    fun encode(text: String): ByteArray = mark + text.toByteArray(charset)

    companion object {
        /** The form that makes exactly [bytes] of [text], the text read from them; null when there is none, and a save would change more. */
        fun of(bytes: ByteArray, text: String, chosen: Charset): ByteForm? =
            candidates(chosen).firstOrNull {
                try {
                    it.encode(text).contentEquals(bytes)
                } catch (e: CoderMalfunctionError) {
                    false
                } catch (e: UnsupportedOperationException) {
                    // Can only be read.
                    false
                }
            }

        private fun candidates(chosen: Charset) = sequence {
            yield(ByteForm(chosen))
            for (family in listOf("UTF-16", "UTF-32")) if (chosen.name().contains(family)) for (order in listOf("BE", "LE")) {
                val charset = Charset.forName(family + order)
                yield(ByteForm(chosen, charset, "\uFEFF".toByteArray(charset)))
                yield(ByteForm(chosen, charset))
            }
        }
    }
}

/** False when [charset] cannot store every character of [text]; saving would write "?" instead. */
internal fun encodes(charset: Charset, text: String): Boolean =
    try {
        charset.canEncode() && charset.newEncoder().canEncode(text)
    } catch (e: CoderMalfunctionError) {
        false
    }

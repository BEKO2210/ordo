/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.viewer.text

import android.content.Context
import android.os.ParcelFileDescriptor
import android.os.Parcelable
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java8.nio.file.Path
import java8.nio.file.Paths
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.filejob.WriteVersion
import me.zhanghai.android.files.filejob.writeStamp
import me.zhanghai.android.files.provider.common.newInputStream
import me.zhanghai.android.files.provider.common.size
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.util.ActionState
import me.zhanghai.android.files.util.DataState
import me.zhanghai.android.files.util.isFinished
import me.zhanghai.android.files.util.isReady
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.toError
import me.zhanghai.android.files.util.toLoading
import me.zhanghai.android.files.viewer.Renamed
import java.io.IOException
import java.io.File
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CoderMalfunctionError
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import okio.ByteString
import okio.ByteString.Companion.toByteString

/** [findDraft] tells the name of the draft that this window shall go on with, if any. It may look at the disk. */
class TextEditorViewModel(
    file: Path, internal var externalFileStorageRoots: List<String>?, private val keepsDrafts: Boolean, private var findDraft: (() -> String?)?
) : ViewModel() {
    private val _file = MutableStateFlow(file)
    val file = _file.asStateFlow()

    /** What this window calls its draft. No other one ever does: whoever takes over a draft gives it a name of its own. */
    internal val ownDraft = UUID.randomUUID().toString()

    /** The draft to come back to after the process has ended; null for none. Before [hasLooked] that is not known. */
    var draftId: String? = null
        private set
    var hasLooked = false
        private set

    // What is on the disk of this text, and how often that was changed.
    private var keptText: String? = null
    private var rounds = 0

    /** The text could not be kept: it is nowhere but in this window. */
    var isDraftFailed = false
        private set

    /** Text that was left unsaved before, to be shown instead of the file. */
    internal val takenDraft = MutableStateFlow<TextDraft?>(null)

    /** Text that was left unsaved but belongs to another version of the file: which one is wanted? */
    internal val offeredDrafts = MutableStateFlow<List<TextDrafts.Entry>>(emptyList())

    /** What else there is to say about drafts, once. */
    internal val draftNotice = MutableStateFlow<Int?>(null)

    /** The line to begin at. */
    private var place: Int? = null

    fun takePlace(): Int? = place.also { place = null }

    /** The text was thrown away: leaving the screen does not keep it. */
    var isDiscarded = false

    private class TextSource(
        val bytes: ByteArray, val savedText: String? = null, val charset: Charset? = null,
        val decodedLossy: Boolean = false
    )

    private val _bytesState = MutableStateFlow<DataState<TextSource>>(DataState.Loading())

    private var loadJob: Job? = null

    fun reload() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch { load() }
    }

    /** What the file was when the text on the screen was read, or the draft's: saving asks if it is another one by now. */
    private var origin: TextOrigin? = null

    /** Whether this window shows [place], under whatever name. Not on the main thread. */
    internal fun isOf(place: TextPlace): Boolean {
        val name = nameOf(file.value)
        return origin?.named(name)?.isOf(place) ?: (name == place.name)
    }

    /** The file went from [source] to [target], or a folder it is in. In the trash it would have no name to show. */
    internal fun follow(source: String, target: String) {
        val to = Renamed.of(nameOf(_file.value), source, target)
        if (to is Renamed.To && "/${Trash.DIRECTORY_NAME}/" !in to.name) _file.value = Paths.get(URI(to.name))
    }

    private suspend fun load() {
        _bytesState.value = _bytesState.value.toLoading()
        val drafts = if (keepsDrafts && !hasLooked) runInterruptible(Dispatchers.IO) { lookForDrafts() } else emptyList()
        hasLooked = true
        findDraft = null
        val file = _file.value
        val result = try {
            runInterruptible(Dispatchers.IO) {
                // Before reading: a change during the read then shows as a change, never as none.
                val stamp = file.writeStamp()
                val node = TextPlace(file).node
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
                Result.success(data to TextOrigin(nameOf(file), node, stamp, data.size.toLong(), sha256(data)))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
        currentCoroutineContext().ensureActive()
        origin = result.getOrNull()?.second
        offer(drafts, result.getOrNull()?.first)
        _bytesState.value = result.fold({ DataState.Success(TextSource(it.first)) }, { _bytesState.value.toError(it) })
    }

    private fun lookForDrafts(): List<TextDrafts.Entry> {
        val wanted = findDraft?.invoke()
        val found = TextDrafts.find(_file.value, wanted)
        val (open, free) = found.partition { isOpen(it.id) }
        val own = free.find { it.id == wanted }
        // It has followed its file, which a window that was not running could not.
        if (own != null) _file.value = own.file
        draftId = own?.id
        val file = _file.value
        if (mayRemember(file, externalFileStorageRoots)) place = TextPlaceStore(application).read(nameOf(file))
        if (wanted != null && found.isEmpty()) draftNotice.value = R.string.text_editor_draft_lost
        else if (open.isNotEmpty()) draftNotice.value = R.string.text_editor_draft_more
        return free
    }

    /** One that was typed into exactly what the file holds now is shown at once, others only when they are asked for: nothing is chosen by itself. */
    private suspend fun offer(drafts: List<TextDrafts.Entry>, bytes: ByteArray?) {
        // Saved, but the window was gone before it heard of it.
        val saved = if (bytes == null) emptySet() else withContext(Dispatchers.IO) {
            drafts.filter { it.origin.digest != origin?.digest && TextDrafts.read(it.id)?.isWhat(bytes) == true }.toSet()
        }
        saved.forEach { TextDrafts.forget(it.id) }
        val left = drafts - saved
        val draft = left.find { it.id == draftId } ?: left.singleOrNull()
        if (draft != null && !draft.isDoubtful && (bytes == null || draft.origin.digest == origin?.digest)) {
            take(draft)
            if (left.size > 1) draftNotice.value = R.string.text_editor_draft_more
        } else if (left.isEmpty()) {
            if (draftId != ownDraft) draftId = null
        } else offeredDrafts.value = left
    }

    private fun TextDraft.isWhat(bytes: ByteArray): Boolean = text == String(bytes, charsetOf(this))

    private fun charsetOf(draft: TextDraft) = if (Charset.isSupported(draft.encoding)) Charset.forName(draft.encoding) else StandardCharsets.UTF_8

    private suspend fun take(entry: TextDrafts.Entry) {
        val draft = withContext(Dispatchers.IO) { TextDrafts.claim(entry.id, ownDraft) }
        if (draft == null) {
            draftId = null
            draftNotice.value = R.string.text_editor_draft_lost
            return
        }
        draftId = ownDraft
        // Else it is written again before long, with the name the file has now.
        keptText = draft.text.takeIf { draft.origin.name == nameOf(_file.value) }
        if (origin?.digest == null || draft.origin.digest != origin?.digest) origin = draft.origin
        encoding.value = charsetOf(draft)
        place = draft.line
        takenDraft.value = draft
    }

    /** The answer to [offeredDrafts]: this one, or for null the file as it is. The others stay. */
    internal fun choose(entry: TextDrafts.Entry?) {
        offeredDrafts.value = emptyList()
        draftId = null
        if (entry != null && !isTextChanged.value) viewModelScope.launch { take(entry) }
    }

    /** Unsaved text outlives its window, whichever way that ends, until it is saved or thrown away. [cursor]: where one is in the [text]. */
    fun keep(text: String, cursor: Int) {
        val origin = origin
        if (!keepsDrafts || !isTextChanged.value || isDiscarded || text == keptText || origin == null) return
        draftId = ownDraft
        val round = ++rounds
        val (name, encoding) = nameOf(file.value) to encoding.value.name()
        TextDrafts.keep(ownDraft, { isKept ->
            if (round == rounds) {
                if (isKept) keptText = text
                isDraftFailed = !isKept
                if (!isKept) application.showToast(R.string.text_editor_draft_failed, Toast.LENGTH_LONG)
            }
        }) { TextDraft(origin.named(name), encoding, lineOf(text, cursor), text) }
    }

    /** The text is saved or thrown away. Only this window's: another one's is not its business. */
    fun forget() {
        rounds++
        keptText = null
        isDraftFailed = false
        if (draftId == ownDraft) {
            TextDrafts.forget(ownDraft)
            draftId = null
        }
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

    fun writeFile(text: String, context: Context) = writeFile(file.value, text, context, saveAs = false)

    /** [seen] is what stood under this name when it was chosen, null for nothing: anything else there by now is asked about. */
    fun writeFileAs(path: Path, text: String, context: Context, seen: Pair<FileTime, Long>?) {
        writeFile(path, text, context, saveAs = true, seen)
    }

    private fun writeFile(path: Path, text: String, context: Context, saveAs: Boolean, seen: Pair<FileTime, Long>? = null) {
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
            val chosen = try {
                if (saveAs) withContext(Dispatchers.IO) { WriteVersion.chosen(path, seen) } else null
            } catch (e: IOException) {
                // It cannot be read: whether it is what was agreed to is asked by the job.
                WriteVersion(seen, null)
            }
            val bytes = source.bytes
            val listener: (Boolean) -> Unit = { successful ->
                viewModelScope.launch {
                    if (successful) {
                        loadJob?.cancel()
                        if (saveAs) {
                            externalFileStorageRoots = null
                            _file.value = path
                        }
                        // It may have been moved since.
                        val file = _file.value
                        origin = withContext(Dispatchers.IO) {
                            TextOrigin(nameOf(file), TextPlace(file).node, file.writeStamp(), bytes.size.toLong(), digest)
                        }
                        // Only the field knows whether the user kept typing after this snapshot.
                        _bytesState.value = DataState.Success(source)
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
            // Of a draft that does not say what its file was: no file is that one, so it is asked.
            val expectedDigest = (origin?.digest ?: ByteString.EMPTY).toByteArray()
            if (!saveAs && roots != null) {
                FileJobService.writeExternalText(
                    path, bytes, roots, context, origin?.stamp, expectedDigest, listener
                )
            } else {
                FileJobService.write(
                    path, bytes, context, origin?.stamp, expectedDigest, chosen, listener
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

    private fun sha256(bytes: ByteArray): ByteString = bytes.toByteString().sha256()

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

    // At the end: others look at a window from their own threads.
    init {
        windows += this
        reload()
    }

    override fun onCleared() {
        windows -= this
    }

    companion object {
        internal const val MAX_FILE_SIZE = 1024 * 1024.toLong()

        /** Every window there is, also one that is turned or in the background. */
        internal val windows: MutableSet<TextEditorViewModel> = ConcurrentHashMap.newKeySet()

        /** Whether the draft [id] belongs to a window that is there. */
        internal fun isOpen(id: String) = windows.any { it.ownDraft == id }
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

/** Counted from 0. */
internal fun lineOf(text: String, cursor: Int): Int = lineCount(text.substring(0, cursor.coerceIn(0, text.length))) - 1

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

/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.viewer.text

import android.content.Context
import android.os.ParcelFileDescriptor
import android.os.Parcelable
import android.os.SystemClock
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
import kotlinx.coroutines.suspendCancellableCoroutine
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
import me.zhanghai.android.files.viewer.PathChanges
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
import kotlin.coroutines.resume
import okio.ByteString
import okio.ByteString.Companion.toByteString

/** The draft a window had when its state was saved, and when it was last to be kept. */
class WantedDraft(val id: String, val askedAtMs: Long)

/** [findDraft] tells which draft this window shall go on with, if any. It may look at the disk. */
class TextEditorViewModel(
    file: Path, internal var externalFileStorageRoots: List<String>?, private val keepsDrafts: Boolean, private var findDraft: (() -> WantedDraft?)?
) : ViewModel() {
    private val _file = MutableStateFlow(file)
    val file = _file.asStateFlow()

    /** The name of the draft that only this window writes and deletes. A draft that is taken over keeps its name. */
    @Volatile
    internal var ownDraft = UUID.randomUUID().toString()
        private set

    /** The draft to come back to after the process has ended; null for none. Before [hasLooked] that is not known. */
    var draftId: String? = null
        private set
    var hasLooked = false
        private set
    // The one it was to come back to is gone: another one is not taken for it.
    private var hasLostDraft = false

    /** What Ordo 1.4.0 left in the saved state is not on the disk yet: the state stays its only place. */
    val needsOldState: Boolean
        get() = oldDraft != null
    private var oldDraft: String? = null

    // What was last asked to be kept, unless that failed.
    private var askedText: String? = null
    // What was just saved, until the window has heard of it: that is in the file.
    private var savedText: String? = null
    var askedAtMs = 0L
        private set
    private var rounds = 0
    private var hasWarnedOfSize = false

    /** The text could not be kept: it is nowhere but in this window. */
    var isDraftFailed = false
        private set

    /** A draft is on its way into the window: until it is there nothing can be typed, and nothing is kept under its name. */
    internal val isTaking = MutableStateFlow(false)

    /** Text that was left unsaved before, to be shown instead of the file. */
    internal val takenDraft = MutableStateFlow<TextDraft?>(null)

    /** A draft to choose from, with the line it was left at. */
    internal class Offer(val entry: TextDrafts.Entry, val preview: String)

    /** Text that was left unsaved but may belong to another file or version: which one is wanted? */
    internal val offeredDrafts = MutableStateFlow<List<Offer>>(emptyList())

    /** What else there is to say about drafts, once. */
    internal val draftNotice = MutableStateFlow<Int?>(null)

    /** The line to begin at. */
    private var place: Int? = null

    fun takePlace(): Int? = place.also { place = null }

    /** The text was thrown away: leaving the screen does not keep it. */
    var isDiscarded = false

    private class TextSource(
        val bytes: ByteArray, val savedText: String? = null, val charset: Charset? = null,
        val decodedLossy: Boolean = false, val large: LargeText? = null
    )

    private val _bytesState = MutableStateFlow<DataState<TextSource>>(DataState.Loading())

    internal val largeText get() = _bytesState.value.data?.large
    internal var readingOffset = 0

    private var loadJob: Job? = null
    private var stopped = false
    private var readAgain = false

    /** A task in Recents can live for hours. Keep its offset, not a document per stopped task. */
    internal fun readerStopped(value: Boolean) {
        stopped = value
        if (stopped && largeText != null && !isTaking.value) {
            readAgain = true
            _textState.value = DataState.Loading()
            _bytesState.value = DataState.Loading()
        } else if (!stopped && readAgain) {
            readAgain = false
            reload()
        }
    }

    fun reload() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch { load() }
    }

    /** What the file was when the text on the screen was read, or the draft's: saving asks if it is another one by now. */
    private var origin: TextOrigin? = null

    /** The file as this window knows it. Look at it on another thread. */
    internal val known: TextOrigin
        get() = nameOf(file.value).let { name -> origin?.named(name) ?: TextOrigin(name, null, null, 0, null) }

    // Where the file lies in the trash. The window keeps the name it had: that one says nothing.
    private var trashedAs: String? = null

    /** The file or one of its parent folders moved. */
    internal fun follow(changes: PathChanges) {
        val to = (changes(trashedAs ?: nameOf(_file.value)) as? Renamed.To)?.name ?: return
        trashedAs = to.takeIf { "/${Trash.DIRECTORY_NAME}/" in it }
        if (trashedAs == null) _file.value = Paths.get(URI(to))
    }

    private suspend fun load() {
        _bytesState.value = DataState.Loading()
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
                    if (size > MAX_READ_BYTES) throw ReadLimitExceeded()
                    file.newInputStream().use { readTextBytes(it) }
                }
                val origin = if (data.large == null) {
                    TextOrigin(nameOf(file), node, stamp, data.bytes.size.toLong(), sha256(data.bytes))
                } else null
                Result.success(data to origin)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
        currentCoroutineContext().ensureActive()
        origin = result.getOrNull()?.second
        val source = result.getOrNull()?.first
        offer(drafts, source?.bytes)
        _bytesState.value = when {
            source == null -> DataState.Error(null, result.exceptionOrNull()!!)
            source.large != null && takenDraft.value != null -> DataState.Error(null, TextTooLargeException())
            else -> DataState.Success(source)
        }
        if (stopped) readerStopped(true)
    }

    private fun lookForDrafts(): List<TextDrafts.Entry> {
        val wanted = findDraft?.invoke()
        val found = TextDrafts.find(_file.value, wanted?.id)
        val (open, free) = found.partition { isOpen(it.id) }
        val own = free.find { it.id == wanted?.id }
        // It has followed its file, which a window that was not running could not.
        if (own != null) _file.value = own.file
        draftId = own?.id
        oldDraft = own?.id?.takeIf { !TextDrafts.isWritten(it) }
        val file = _file.value
        if (mayRemember(file, externalFileStorageRoots)) {
            place = TextPlaceStore(application).read(nameOf(file))
            lastView = TextViewStore.viewOf(nameOf(file))
            readingOffset = TextViewStore.readingOffset(nameOf(file))
        }
        if (own != null && own.savedAtMs < wanted!!.askedAtMs) draftNotice.value = R.string.text_editor_draft_older
        else if (wanted != null && found.none { it.id == wanted.id }) {
            hasLostDraft = true
            draftNotice.value = R.string.text_editor_draft_lost
        } else if (open.isNotEmpty()) draftNotice.value = R.string.text_editor_draft_more
        return free
    }

    /**
     * By itself only this window's own draft is shown, or the only one of a file of exactly this name, and only if it was typed into exactly what the file
     * holds now. Anything else is asked about: a copy, a file that was replaced or renamed looks the same as the right one.
     */
    private suspend fun offer(drafts: List<TextDrafts.Entry>, bytes: ByteArray?) {
        val own = drafts.find { it.id == draftId }
        val draft = own ?: drafts.singleOrNull()?.takeIf { !hasLostDraft && it.origin.name == nameOf(_file.value) }
        // Without the file there is nothing that its own draft would hide.
        if (draft != null && (if (bytes == null || origin == null) draft === own else draft.origin.digest == origin?.digest)) {
            take(draft)
            if (drafts.size > 1) draftNotice.value = R.string.text_editor_draft_more
        } else offeredDrafts.value = withContext(Dispatchers.IO) {
            drafts.map { Offer(it, TextDrafts.read(it.id)?.run { lineAt(text, line) }.orEmpty()) }
        }
    }

    private suspend fun take(entry: TextDrafts.Entry) {
        isTaking.value = true
        val before = ownDraft
        var isWritten = false
        // From here on no other window can have it.
        val draft = if (isOpen(entry.id)) null else {
            ownDraft = entry.id
            withContext(Dispatchers.IO) {
                isWritten = TextDrafts.isWritten(entry.id)
                TextDrafts.read(entry.id)
            }
        }
        if (draft == null) {
            ownDraft = before
            draftId = null
            draftNotice.value = R.string.text_editor_draft_lost
            isTaking.value = false
            return
        }
        // An older draft can still be rescued via Save as. It must never replace a file now opened for reading only.
        if (largeText != null) _bytesState.value = DataState.Error(null, TextTooLargeException())
        draftId = ownDraft
        // Else it is written again before long, with the name the file has now.
        askedText = draft.text.takeIf { draft.origin.name == nameOf(_file.value) && isWritten }
        askedAtMs = entry.savedAtMs
        if (origin?.digest == null || draft.origin.digest != origin?.digest) origin = draft.origin
        encoding.value = if (Charset.isSupported(draft.encoding)) Charset.forName(draft.encoding) else StandardCharsets.UTF_8
        place = draft.line
        takenDraft.value = draft
    }

    /** The draft is in the window. */
    internal fun onDraftTaken() {
        takenDraft.value = null
        isTextChanged.value = true
        isTaking.value = false
    }

    /** The answer to [offeredDrafts]: this one, or for null the file as it is. The others stay, and so does what was typed meanwhile. */
    internal fun choose(entry: TextDrafts.Entry?, text: String, cursor: Int) {
        offeredDrafts.value = emptyList()
        draftId = null
        if (entry == null) return
        isTaking.value = true
        viewModelScope.launch {
            if (isTextChanged.value && !suspendCancellableCoroutine { done -> write(text, cursor) { done.resume(it) } }) isTaking.value = false
            else take(entry)
        }
    }

    /** Unsaved text outlives its window, whichever way that ends, until it is saved or thrown away. [cursor]: where one is in the [text]. */
    fun keep(text: String, cursor: Int) {
        if (keepsDrafts && !isTaking.value && isTextChanged.value && !isDiscarded && text != askedText && text != savedText) write(text, cursor)
    }

    private fun write(text: String, cursor: Int, done: (Boolean) -> Unit = {}) {
        val (known, charset) = known to encoding.value
        draftId = ownDraft
        askedText = text
        askedAtMs = System.currentTimeMillis()
        val round = ++rounds
        val start = SystemClock.elapsedRealtime()
        val id = ownDraft
        TextDrafts.keep(id, { isKept ->
            if (isKept && id == oldDraft) oldDraft = null
            if (round == rounds) {
                keptInMs = SystemClock.elapsedRealtime() - start
                isDraftFailed = !isKept
                if (!isKept) {
                    askedText = null
                    application.showToast(R.string.text_editor_draft_failed, Toast.LENGTH_LONG)
                }
            }
            done(isKept)
        }, askedAtMs) {
            // No character needs more than four bytes.
            if (!hasWarnedOfSize && text.length > MAX_FILE_SIZE / 5 && text.toByteArray(charset).size > MAX_FILE_SIZE * 9 / 10) {
                hasWarnedOfSize = true
                draftNotice.value = R.string.text_editor_size_limit
            }
            TextDraft(known, charset.name(), lineOf(text, cursor), text)
        }
    }

    /** How long it took to keep the text the last time. */
    var keptInMs = 0L
        private set

    /** The text is saved or thrown away. Only this window's: another one's is not its business. */
    fun forget() {
        rounds++
        askedText = null
        isDraftFailed = false
        if (draftId == ownDraft) {
            if (oldDraft == ownDraft) oldDraft = null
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
                            if (source.large != null) {
                                if (source.charset != encoding) reload()
                                else _textState.value = DataState.Success("")
                                return@collectLatest
                            }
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

    /** [replaced] is what the user agreed to replace, null for nothing: anything else there by now is asked about. */
    fun writeFileAs(path: Path, text: String, context: Context, replaced: WriteVersion?) {
        writeFile(path, text, context, saveAs = true, replaced ?: WriteVersion(null, null, missing = true))
    }

    private fun writeFile(path: Path, text: String, context: Context, saveAs: Boolean, chosen: WriteVersion? = null) {
        viewModelScope.launch {
            if (largeText != null || _bytesState.value is DataState.Loading) return@launch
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
            // Else the text could not be opened again.
            if (source.bytes.size > MAX_FILE_SIZE) {
                _writeFileState.value = ActionState.Error(argument, TextTooLargeException())
                return@launch
            }
            val bytes = source.bytes
            val listener: (Boolean) -> Unit = { successful ->
                val isThere = this@TextEditorViewModel in windows
                if (successful) {
                    // At once: what follows never happens in a window that is left meanwhile, and waits in one that is in the background.
                    if (askedText == text) if (isThere) forget() else if (!isOpen(ownDraft)) TextDrafts.forget(ownDraft, askedAtMs)
                    savedText = text
                }
                if (isThere) viewModelScope.launch {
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
                        // What was kept meanwhile was kept for what the file was before.
                        askedText = null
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
            savedText = null
            _writeFileState.value = ActionState.Ready()
        }
    }

    private fun sha256(bytes: ByteArray): ByteString = bytes.toByteString().sha256()

    /** True while the page of the screen before this one, turned away, still tells its last letters; then they are in [lateText]. */
    val isPageLeaving = MutableStateFlow(false)
    var lateText: String? = null

    /** Which page to open after the question about unsaved text, also after rotation. */
    enum class Home { TEXT, ORDO }
    var homeTarget: Home? = null

    /** Whether the bar for finding is open; it stays so when the phone is turned. */
    var isFinding = false

    /** "write", "read" (formatted) or "both"; null until the text is there. */
    var view: String? = null

    /** What this file was last seen in. */
    @Volatile
    var lastView: String? = null
        private set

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

    private fun readExternalFile(file: Path, storageRoots: List<String>): TextSource {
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
            if (size < 0) throw IOException("Unknown file size")
            if (size > MAX_READ_BYTES) throw ReadLimitExceeded()
            return ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { readTextBytes(it) }
        }
    }

    private fun readTextBytes(input: java.io.InputStream): TextSource {
        val charset = encoding.value
        val (bytes, large) = readTextInput(input, charset)
        return TextSource(bytes, charset = charset, large = large)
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

/** Such a text could be saved, but not opened again. */
internal class TextTooLargeException : IOException()

internal fun lineAt(text: String, line: Int): String =
    text.substring(lineStart(text, line)).trimStart().lineSequence().first().ifEmpty { text.trim().lineSequence().first() }
        .let { if (it.length > 60) it.take(59) + "…" else it }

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

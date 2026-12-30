/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import java8.nio.file.Paths
import me.zhanghai.android.files.filejob.toUserMessage
import me.zhanghai.android.files.storage.VolumeAccess
import me.zhanghai.android.files.storage.VolumeAccessRequiredException
import me.zhanghai.android.files.provider.linux.media.MediaScanner
import me.zhanghai.android.files.theme.custom.AppAccentActivity
import me.zhanghai.android.files.settings.SettingLiveData
import me.zhanghai.android.files.settings.Settings
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.StrictMode
import android.os.Environment
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import androidx.activity.viewModels
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.databinding.MusicTagEditorActivityBinding
import me.zhanghai.android.files.ui.Motion
import me.zhanghai.android.files.util.ProcessMemory
import me.zhanghai.android.files.util.withDiskAccessAllowed
import me.zhanghai.android.files.util.LargeDrafts
import org.json.JSONObject

private sealed interface SavedCover {
    data object Keep : SavedCover
    data object Remove : SavedCover
    class Set(val file: File, val mimeType: String) : SavedCover
}

internal sealed interface TagEditorWriteState {
    data object Idle : TagEditorWriteState
    data object Saving : TagEditorWriteState
    data object Changed : TagEditorWriteState
    data object RestoreFailed : TagEditorWriteState
    class Failed(val message: String) : TagEditorWriteState
    class Success(val done: List<SongEdit>) : TagEditorWriteState
}

internal val TagEditorDrafts = LargeDrafts("music-tag-drafts")

internal class TagEditorWriteViewModel(application: Application) : AndroidViewModel(application) {
    private val mutableState = MutableLiveData<TagEditorWriteState>(TagEditorWriteState.Idle)
    val state: LiveData<TagEditorWriteState> = mutableState

    var draftName: String? = null
        private set
    var draftInputs: Map<TagField, String>? = null
        private set
    private var draftClosed = false
    private val mutableDraftFailure = MutableLiveData<Exception?>()
    val draftFailure: LiveData<Exception?> = mutableDraftFailure

    fun restoreDraftName(name: String?) {
        if (draftName == null) draftName = name
    }

    fun keepDraft(inputs: Map<TagField, String>) {
        draftInputs = inputs
    }

    /** The process may die as soon as onSaveInstanceState returns; publish only a completed draft name. */
    fun saveDraft(inputs: Map<TagField, String>) {
        keepDraft(inputs)
        if (draftClosed || (draftName == null && inputs.values.sumOf { it.length.toLong() } <= 50_000)) return
        val name = draftName ?: TagEditorDrafts.newName()
        try {
            StrictMode::class.withDiskAccessAllowed {
                val json = JSONObject().apply { inputs.forEach { (field, value) -> put(field.name, value) } }
                TagEditorDrafts.replace(name, json.toString())
            }
            draftName = name
            mutableDraftFailure.value = null
        } catch (e: Exception) {
            mutableDraftFailure.value = e
        }
    }

    fun closeDraft() {
        draftClosed = true
        viewModelScope.launch(Dispatchers.IO + NonCancellable) { TagEditorDrafts.delete(draftName) }
    }

    fun deleteCover(file: File?) {
        if (file != null) viewModelScope.launch(Dispatchers.IO + NonCancellable) { file.delete() }
    }

    private val mutableCoverBusy = MutableLiveData(false)
    val coverBusy: LiveData<Boolean> = mutableCoverBusy
    private val mutableCoverResult = MutableLiveData<Result<Pair<Cover, File>>?>()
    val coverResult: LiveData<Result<Pair<Cover, File>>?> = mutableCoverResult

    var pendingCoverUri: Uri? = null
        private set
    var pickingCover = false
        private set

    fun beginCoverPick() { pickingCover = true; mutableCoverBusy.value = true }

    fun restoreCoverWork(uri: Uri?, picking: Boolean) {
        if (mutableCoverBusy.value == true || mutableCoverResult.value != null) return
        if (uri != null) loadCover(uri) else if (picking) beginCoverPick()
    }

    fun clearCoverResult() { mutableCoverResult.value = null }

    fun loadCover(uri: Uri?) {
        pickingCover = false
        pendingCoverUri = uri
        if (uri == null) { mutableCoverBusy.value = false; return }
        mutableCoverBusy.value = true
        viewModelScope.launch(NonCancellable) {
            val result = withContext(Dispatchers.IO) {
                val app = getApplication<Application>()
                val resolver = app.contentResolver
                var stateFile: File? = null
                runCatching {
                    val size = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                    if (size > MusicTagEditorActivity.MAX_COVER_BYTES) {
                        throw java.io.IOException(app.getString(R.string.music_tag_cover_too_large))
                    }
                    val data = resolver.openInputStream(uri)!!.use { input ->
                        with(me.zhanghai.android.files.viewer.audio.lyrics.LyricsRepository) {
                            input.readAtMost(MusicTagEditorActivity.MAX_COVER_BYTES)
                        }
                    } ?: throw java.io.IOException(app.getString(R.string.music_tag_cover_too_large))
                    val cover = Cover(data, resolver.getType(uri)?.takeIf { it.startsWith("image/") } ?: "image/jpeg")
                    val file = File(app.cacheDir, "tag-cover-state-${UUID.randomUUID()}")
                    stateFile = file
                    file.outputStream().use { output -> output.write(data); output.fd.sync() }
                    cover to file
                }.onFailure { stateFile?.delete() }
            }
            if (draftClosed) result.getOrNull()?.second?.let(::deleteCover)
            else mutableCoverResult.value = result
            pendingCoverUri = null
            mutableCoverBusy.value = false
        }
    }

    // A recreated activity must keep the original preview and revision with the draft.
    class Opened(tags: List<SongTags>, val stamps: Deferred<MutableMap<File, SongFileStamp>>) {
        val fields = SongTagIo.merge(tags)
        val cover = tags.map { it.cover }.distinctBy { it?.data?.contentHashCode() }.singleOrNull()
    }

    var opened: Opened? = null
    @Volatile
    var revision: ByteArray? = null
        private set

    fun read(files: List<File>): Opened {
        val tags = files.map {
            if (Thread.currentThread().isInterrupted) throw java.io.InterruptedIOException()
            SongTagIo.read(it)
        }
        // Start after the fields are shown. Rotation keeps this work, closing the editor cancels it.
        return Opened(tags, viewModelScope.async(Dispatchers.IO, start = CoroutineStart.LAZY) {
            runInterruptible {
                val stamps = linkedMapOf<File, SongFileStamp>()
                for ((index, file) in files.withIndex()) {
                    val stamp = try {
                        SongFileStamp.capture(file)
                    } catch (e: java.io.FileNotFoundException) {
                        throw SongChangedException(file, e)
                    }
                    // The user may already be typing. Do not adopt tags changed since the preview.
                    val before = tags[index]
                    val after = SongTagIo.read(file)
                    if (before.fields != after.fields || before.cover?.mimeType != after.cover?.mimeType ||
                        !before.cover?.data.contentEquals(after.cover?.data)) throw SongChangedException(file)
                    stamps[file] = stamp
                }
                revision = java.security.MessageDigest.getInstance("SHA-256").apply {
                    stamps.values.forEach { update(it.digest) }
                }.digest()
                stamps
            }
        })
    }

    fun write(
        files: List<File>, changes: TagChanges, stamps: Deferred<MutableMap<File, SongFileStamp>>,
        draftRevision: ByteArray? = null
    ) {
        if (mutableState.value == TagEditorWriteState.Saving) return
        mutableState.value = TagEditorWriteState.Saving
        // Leaving the screen neither undoes nor cuts what the user has confirmed.
        viewModelScope.launch(Dispatchers.IO + NonCancellable) {
            val done = mutableListOf<SongEdit>()
            val openStamps = try {
                stamps.await()
            } catch (e: Exception) {
                e.printStackTrace()
                val failure = if (e is SongChangedException) TagEditorWriteState.Changed else {
                    TagEditorWriteState.Failed(getApplication<Application>().getString(R.string.music_tag_read_failed))
                }
                mutableState.postValue(failure)
                return@launch
            }
            val result = runCatching {
                if (draftRevision != null && !draftRevision.contentEquals(revision)) {
                    throw SongChangedException(files.first())
                }
                val backupDir = TagEditUndo.backupDir(getApplication())
                // Asked before the first song changes, once for a card.
                for (file in files) VolumeAccess.awaitWritablePath(Paths.get(file.path))
                for (file in files) {
                    // Fingerprint our finished copy before publishing it. A later edit must never become the undo baseline.
                    lateinit var saved: SongFileStamp
                    val backup = SongTagIo.write(file, changes, backupDir, openStamps.getValue(file)) {
                        saved = SongFileStamp.capture(it)
                    }
                    done += SongEdit(file, backup, saved)
                }
                MusicTagEditorActivity.scan(getApplication(), files)
                done.toList()
            }
            if (result.isFailure) {
                result.exceptionOrNull()?.printStackTrace()
                // Keep a backup when restoring it failed: deleting it would make recovery impossible.
                val failed = done.count { edit ->
                    runCatching {
                        SongTagIo.restore(edit)
                        // Verify the restored bytes before using them as the baseline for a retry.
                        openStamps[edit.file] = openStamps.getValue(edit.file).requireCurrent(edit.file)
                    }.onSuccess { edit.backup.delete() }
                        .onFailure { it.printStackTrace() }
                        .isFailure
                }
                if (failed > 0) {
                    mutableState.postValue(TagEditorWriteState.RestoreFailed)
                    return@launch
                }
            }
            mutableState.postValue(result.fold(
                onSuccess = { TagEditorWriteState.Success(it) },
                onFailure = {
                    if (it is SongChangedException) TagEditorWriteState.Changed
                    else TagEditorWriteState.Failed(
                        if (it is VolumeAccessRequiredException) it.toUserMessage(getApplication<Application>())
                        else it.message ?: it.javaClass.simpleName
                    )
                }
            ))
        }
    }
}

/**
 * Ordo Music's tag editor for one song or all songs of a page. Only the fields the user changed are written, a
 * preview names them before anything is saved, and the files are replaced only after the new tags read back right
 * ([SongTagIo]). The caller offers undo through [TagEditUndo].
 */
class MusicTagEditorActivity : AppActivity(), AppAccentActivity {
    override val appAccent: SettingLiveData<String>
        get() = Settings.MUSIC_ACCENT

    private lateinit var binding: MusicTagEditorActivityBinding
    private val files by lazy {
        @Suppress("UNCHECKED_CAST")
        val paths = intent.getStringExtra(EXTRA_PATHS_TOKEN)?.let { ProcessMemory.get(it) as List<String>? }
            ?: intent.getStringArrayListExtra(EXTRA_PATHS)
        paths.orEmpty().map(::File)
    }
    private val inputs = linkedMapOf<TagField, TextInputLayout>()
    private var original: Map<TagField, String?> = emptyMap()
    private var originalCover: Cover? = null
    private var coverChange: CoverChange = CoverChange.Keep
    private var writable = false
    private val writeModel by viewModels<TagEditorWriteViewModel>()
    private var saving: Snackbar? = null
    private var restoredInputs: Map<TagField, String>? = null
    private var restoredCover: SavedCover? = null
    private var coverStateFile: File? = null
    private var fieldsLoaded = false
    private var draftRevision: ByteArray? = null
    private val editingAllowed get() = writable && fieldsLoaded && writeModel.coverBusy.value != true &&
        writeModel.state.value != TagEditorWriteState.Saving

    private val pickCover = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        writeModel.loadCover(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = MusicTagEditorActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)
        if (files.isEmpty()) {
            finish()
            return
        }
        binding.toolbar.setNavigationOnClickListener { tryClose() }
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = tryClose()
        })
        binding.toolbar.setOnMenuItemClickListener {
            if (it.itemId == R.id.actionSave) save()
            true
        }
        if (files.size > 1) binding.toolbar.title = getString(R.string.music_edit_tags_all)
        binding.fileInfo.text = if (files.size == 1) {
            files.single().path.removePrefix(storageRoot() + "/")
        } else {
            resources.getQuantityString(R.plurals.music_song_count, files.size, files.size)
        }
        // The page's content at most 610 dp wide and centred on tablets.
        binding.scrollView.addOnLayoutChangeListener { view, left, _, right, _, _, _, _, _ ->
            val max = resources.getDimensionPixelSize(R.dimen.phi_content_max)
            val width = minOf(right - left, max)
            if (binding.content.layoutParams.width != width) {
                view.post { binding.content.layoutParams = binding.content.layoutParams.apply { this.width = width } }
            }
        }
        // On a phone the cover stays at 144 dp so the fields start on the first screen; tablets show it at 233 dp.
        val coverSize = resources.getDimensionPixelSize(
            if (resources.configuration.screenWidthDp >= 600) R.dimen.phi_233 else R.dimen.phi_144
        )
        binding.art.root.layoutParams = (binding.art.root.layoutParams as LinearLayout.LayoutParams).apply {
            width = coverSize
            height = coverSize
            gravity = android.view.Gravity.CENTER_HORIZONTAL
        }
        binding.art.root.radius = resources.getDimension(R.dimen.phi_21)
        createFields()
        setEditable(false)
        draftRevision = savedInstanceState?.getByteArray(STATE_REVISION)
        // After process death an unfinished read cannot certify the restored draft.
        if (savedInstanceState?.getBoolean(STATE_REVISION_PENDING) == true && writeModel.opened == null) {
            draftRevision = byteArrayOf()
        }
        writeModel.restoreDraftName(savedInstanceState?.getString(STATE_DRAFT))
        restoredInputs = savedInstanceState?.getBundle(STATE_INPUTS)?.let { state ->
            TagField.entries.associateWith { state.getString(it.name).orEmpty() }
        }
        restoredCover = savedInstanceState?.let { state ->
            when (state.getInt(STATE_COVER_KIND, COVER_KEEP)) {
                COVER_REMOVE -> SavedCover.Remove
                COVER_SET -> state.getString(STATE_COVER_FILE)?.let {
                    SavedCover.Set(File(it), state.getString(STATE_COVER_TYPE).orEmpty())
                }
                else -> SavedCover.Keep
            }
        }.also { if (it is SavedCover.Set) coverStateFile = it.file }
        binding.changeCover.setOnClickListener {
            writeModel.beginCoverPick()
            pickCover.launch("image/*")
        }
        binding.removeCover.setOnClickListener {
            writeModel.clearCoverResult()
            writeModel.deleteCover(coverStateFile)
            coverStateFile = null
            coverChange = CoverChange.Remove
            showCover()
        }
        binding.editCopy.setOnClickListener { editCopy() }
        writeModel.coverBusy.observe(this) { updateEditing() }
        writeModel.coverResult.observe(this) { result ->
            result?.fold(onSuccess = { (cover, file) ->
                if (coverStateFile != file) writeModel.deleteCover(coverStateFile)
                coverStateFile = file
                coverChange = CoverChange.Set(cover)
                if (!fieldsLoaded) restoredCover = SavedCover.Set(file, cover.mimeType)
                showCover()
            }, onFailure = { error ->
                Snackbar.make(binding.root, getString(R.string.music_tag_failed,
                    error.message ?: error.javaClass.simpleName), Snackbar.LENGTH_LONG).show()
            })
        }
        writeModel.draftFailure.observe(this) { error ->
            if (error != null) Snackbar.make(binding.root, getString(R.string.music_tag_failed,
                error.message ?: error.javaClass.simpleName), Snackbar.LENGTH_LONG).show()
        }
        writeModel.state.observe(this, ::showWriteState)
        writeModel.restoreCoverWork(savedInstanceState?.getParcelable(STATE_COVER_URI),
            savedInstanceState?.getBoolean(STATE_COVER_PICKING) == true)
        load()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val savedInputs = if (fieldsLoaded) edited() else restoredInputs ?: writeModel.draftInputs
        if (savedInputs != null) writeModel.saveDraft(savedInputs)
        val revision = draftRevision ?: writeModel.revision
        outState.putByteArray(STATE_REVISION, revision)
        outState.putBoolean(STATE_REVISION_PENDING, revision == null && writeModel.opened != null)
        outState.putString(STATE_DRAFT, writeModel.draftName)
        outState.putParcelable(STATE_COVER_URI, writeModel.pendingCoverUri)
        outState.putBoolean(STATE_COVER_PICKING, writeModel.pickingCover)
        savedInputs?.takeIf { it.values.sumOf { value -> value.length.toLong() } <= 50_000 }?.let { values ->
            outState.putBundle(STATE_INPUTS, Bundle().apply {
                values.forEach { (field, value) -> putString(field.name, value) }
            })
        }
        val savedCover = if (!fieldsLoaded) restoredCover else when (val change = coverChange) {
            CoverChange.Keep -> SavedCover.Keep
            CoverChange.Remove -> SavedCover.Remove
            is CoverChange.Set -> coverStateFile?.let { SavedCover.Set(it, change.cover.mimeType) }
        }
        when (savedCover) {
            SavedCover.Keep, null -> outState.putInt(STATE_COVER_KIND, COVER_KEEP)
            SavedCover.Remove -> outState.putInt(STATE_COVER_KIND, COVER_REMOVE)
            is SavedCover.Set -> {
                outState.putInt(STATE_COVER_KIND, COVER_SET)
                outState.putString(STATE_COVER_FILE, savedCover.file.path)
                outState.putString(STATE_COVER_TYPE, savedCover.mimeType)
            }
        }
    }

    private fun createFields() {
        addField(binding.groupSong, TagField.TITLE, R.string.music_tag_title, R.drawable.audio_icon_white_24dp)
        addField(binding.groupSong, TagField.ARTIST, R.string.music_tag_artist, R.drawable.person_icon_white_24dp)
        addField(binding.groupSong, TagField.ALBUM, R.string.music_tag_album, R.drawable.album_icon_white_24dp)
        addField(
            binding.groupSong, TagField.ALBUM_ARTIST, R.string.music_tag_album_artist, R.drawable.person_icon_white_24dp
        )
        val trackRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        binding.groupNumbers.addView(trackRow)
        addField(trackRow, TagField.TRACK, R.string.music_tag_track, R.drawable.tag_numbers_icon_white_24dp, 1f)
        addField(trackRow, TagField.TRACK_TOTAL, R.string.music_tag_track_total, R.drawable.tag_numbers_icon_white_24dp, 0.618f)
        val discRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        binding.groupNumbers.addView(discRow)
        addField(discRow, TagField.DISC, R.string.music_tag_disc, R.drawable.album_icon_white_24dp, 1f)
        addField(discRow, TagField.YEAR, R.string.music_tag_year, R.drawable.tag_year_icon_white_24dp, 1f)
        addField(binding.groupNumbers, TagField.GENRE, R.string.music_tag_genre, R.drawable.tag_genre_icon_white_24dp)
        addField(binding.groupLyrics, TagField.LYRICS, R.string.music_tag_lyrics, R.drawable.tag_lyrics_icon_white_24dp)
    }

    private fun addField(
        parent: ViewGroup,
        field: TagField,
        @StringRes label: Int,
        @DrawableRes icon: Int?,
        weight: Float = 0f
    ) {
        val layout = TextInputLayout(this).apply {
            hint = getString(label)
            if (icon != null) setStartIconDrawable(icon)
            setStartIconContentDescription(label)
            // An empty field shows its name in the readable secondary colour, clearly not a value.
            defaultHintTextColor = android.content.res.ColorStateList.valueOf(
                com.google.android.material.color.MaterialColors.getColor(
                    binding.root, com.google.android.material.R.attr.colorOnSurfaceVariant,
                    com.google.android.material.color.MaterialColors.getColor(binding.root, android.R.attr.textColorSecondary)
                )
            )
            id = View.generateViewId()
            tag = field.name
        }
        val edit = TextInputEditText(layout.context).apply {
            // A stable resource-free id for device tests: the field's name.
            contentDescription = getString(label)
            inputType = when {
                field.numeric || field == TagField.YEAR -> InputType.TYPE_CLASS_NUMBER
                field == TagField.LYRICS -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                    InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            }
            if (field == TagField.LYRICS) {
                minLines = 3
            }
            isSaveEnabled = false
            doAfterTextChanged {
                layout.error = null
                if (fieldsLoaded) writeModel.keepDraft(edited())
            }
        }
        layout.addView(edit)
        val params = if (weight > 0f) {
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight)
        } else {
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        params.topMargin = resources.getDimensionPixelSize(R.dimen.phi_5)
        if (weight > 0f && parent.childCount > 0) params.marginStart = resources.getDimensionPixelSize(R.dimen.phi_8)
        parent.addView(layout, params)
        inputs[field] = layout
    }

    private fun load() {
        lifecycleScope.launch {
            val block = withContext(Dispatchers.IO) {
                TagEditRules.editBlock(
                    Build.VERSION.SDK_INT, files.map { it.extension },
                    files.all {
                        it.canWrite() && it.parentFile?.canWrite() == true ||
                            // An SD card before Android 11: saving asks for the permission.
                            VolumeAccess.volumeOf(Paths.get(it.path)) != null
                    }
                )
            }
            // Android 7 never touches jaudiotagger (it needs java.nio.file): the note, nothing else.
            if (block == EditBlock.ANDROID) {
                showBlock(block)
                showCover()
                return@launch
            }
            val result = runInterruptible(Dispatchers.IO) {
                TagEditUndo.cleanUp(this@MusicTagEditorActivity)
                runCatching { writeModel.opened ?: writeModel.read(files) }
            }
            val opened = result.getOrNull()
            if (opened == null) {
                // An Opus file can't even be read by jaudiotagger: the format note says why.
                if (block == EditBlock.FORMAT) showBlock(block)
                else showNotice(getString(R.string.music_tag_read_failed), copy = false)
                setEditable(false)
                showCover()
                return@launch
            }
            original = opened.fields
            originalCover = opened.cover
            val savedInputs = restoredInputs ?: writeModel.draftInputs ?: writeModel.draftName?.let { name ->
                val draft = withContext(Dispatchers.IO) {
                    runCatching {
                        val json = JSONObject(TagEditorDrafts.readRequired(name))
                        TagField.entries.associateWith { json.getString(it.name) }
                    }
                }
                if (draft.isFailure) {
                    showNotice(getString(R.string.music_tag_read_failed), copy = false)
                }
                draft.getOrNull()
            }
            for ((field, layout) in inputs) {
                val value = original[field]
                layout.editText!!.setText(savedInputs?.get(field) ?: value.orEmpty())
                if (value == null) layout.placeholderText = getString(R.string.music_tag_several)
                if (value == null) layout.helperText = getString(R.string.music_tag_several)
            }
            coverChange = when (val saved = restoredCover) {
                SavedCover.Remove -> CoverChange.Remove
                is SavedCover.Set -> {
                    val restored = withContext(Dispatchers.IO) {
                        runCatching {
                            saved.file.inputStream().use { input ->
                                with(me.zhanghai.android.files.viewer.audio.lyrics.LyricsRepository) {
                                    input.readAtMost(MAX_COVER_BYTES)
                                }
                            } ?: throw java.io.IOException("Cover draft is too large")
                        }
                    }
                    val latest = writeModel.coverResult.value?.getOrNull()
                    if (latest != null) CoverChange.Set(latest.first) else {
                        if (restored.isFailure) {
                            showNotice(getString(R.string.music_tag_read_failed), copy = false)
                            coverStateFile = null
                            CoverChange.Keep
                        } else {
                            coverStateFile = saved.file
                            CoverChange.Set(Cover(restored.getOrThrow(), saved.mimeType))
                        }
                    }
                }
                else -> CoverChange.Keep
            }
            restoredInputs = null
            restoredCover = null
            fieldsLoaded = true
            writeModel.keepDraft(edited())
            showCover()
            showBlock(block)
            if (block == EditBlock.NONE) {
                writeModel.opened = opened
                opened.stamps.start()
            } else if (writeModel.opened == null) opened.stamps.cancel()
        }
    }

    private fun tryClose() {
        if (writeModel.state.value == TagEditorWriteState.Saving) return
        val dirty = if (fieldsLoaded) {
            !SongTagIo.changes(original, edited(), coverChange).isEmpty
        } else {
            restoredInputs != null || writeModel.draftInputs != null || writeModel.draftName != null ||
                restoredCover is SavedCover.Set || restoredCover is SavedCover.Remove
        }
        if (!dirty && writeModel.coverBusy.value != true) {
            finish()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setMessage(R.string.music_tag_discard)
            .setPositiveButton(R.string.discard) { _, _ -> finish() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showBlock(block: EditBlock) {
        when (block) {
            EditBlock.NONE -> {
                setEditable(true)
                return
            }
            EditBlock.ANDROID -> showNotice(getString(R.string.music_tag_readonly_android), copy = false)
            EditBlock.FORMAT -> showNotice(
                getString(
                    R.string.music_tag_readonly_format,
                    files.first { !TagEditRules.isEditableFormat(it.extension) }.extension.uppercase()
                ),
                // A copy would be the same format: no "Edit a copy" here.
                copy = false
            )
            EditBlock.STORAGE -> showNotice(getString(R.string.music_tag_readonly_storage), copy = files.size == 1)
        }
        setEditable(false)
    }

    private fun showNotice(text: String, copy: Boolean) {
        binding.notice.isVisible = true
        binding.noticeText.text = text
        binding.editCopy.isVisible = copy
    }

    private fun setEditable(editable: Boolean) {
        writable = editable
        updateEditing()
    }

    private fun updateEditing() {
        val editable = editingAllowed
        inputs.values.forEach { it.isEnabled = editable }
        binding.changeCover.isEnabled = editable
        binding.removeCover.isEnabled = editable && currentCover() != null
        binding.editCopy.isEnabled = writeModel.coverBusy.value != true && writeModel.state.value != TagEditorWriteState.Saving
        binding.toolbar.menu.findItem(R.id.actionSave).apply {
            isVisible = writable
            isEnabled = editable
        }
    }

    private fun currentCover(): Cover? = when (val change = coverChange) {
        CoverChange.Keep -> originalCover
        CoverChange.Remove -> null
        is CoverChange.Set -> change.cover
    }

    private fun showCover() {
        val cover = currentCover()
        val name = original[TagField.ALBUM]
        binding.art.collage.isVisible = false
        val placeholder = MusicPlaceholderDrawable(this, name, R.drawable.album_icon_white_24dp)
        if (cover == null) {
            binding.art.cover.setImageDrawable(placeholder)
        } else {
            binding.art.cover.setImageDrawable(placeholder)
            coil.Coil.imageLoader(this).enqueue(
                coil.request.ImageRequest.Builder(this).data(cover.data).target(binding.art.cover)
                    .placeholder(placeholder).error(placeholder).crossfade(Motion.any).build()
            )
        }
        binding.removeCover.isEnabled = editingAllowed && cover != null
    }

    private fun edited(): Map<TagField, String> = inputs.mapValues { it.value.editText!!.text.toString() }

    private fun save() {
        if (!editingAllowed) return
        val edited = edited()
        val changes = SongTagIo.changes(original, edited, coverChange)
        // What the file came with stays as it is, a year such as "2024-05-01" too.
        val problems = SongTagIo.validate(edited).filterKeys {
            it in changes.fields || it == TagField.TRACK && TagField.TRACK_TOTAL in changes.fields
        }
        for ((field, problem) in problems) {
            inputs[field]!!.error = getString(
                when (problem) {
                    TagProblem.YEAR -> R.string.music_tag_error_year
                    TagProblem.NUMBER -> R.string.music_tag_error_number
                    TagProblem.TRACK_ABOVE_TOTAL -> R.string.music_tag_error_track
                }
            )
        }
        if (problems.isNotEmpty()) {
            inputs[problems.keys.first()]!!.requestFocus()
            return
        }
        if (changes.isEmpty) {
            Snackbar.make(binding.root, R.string.music_tag_nothing_changed, Snackbar.LENGTH_SHORT).show()
            return
        }
        // Preview: every changed field with its old and new value, then save.
        val lines = changes.fields.map { (field, value) ->
            getString(
                R.string.music_tag_preview_change, inputs[field]!!.hint,
                original[field]?.ifEmpty { null } ?: if (original[field] == null) getString(R.string.music_tag_several)
                else getString(R.string.music_tag_preview_empty),
                value.ifEmpty { getString(R.string.music_tag_preview_empty) }
            )
        }.toMutableList()
        when (coverChange) {
            is CoverChange.Set -> lines += getString(R.string.music_tag_preview_cover_new)
            CoverChange.Remove -> lines += getString(R.string.music_tag_preview_cover_removed)
            CoverChange.Keep -> {}
        }
        if (files.size > 1) lines.add(0, getString(R.string.music_tag_preview_files, files.size))
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.music_tag_preview_title)
            .setMessage(lines.joinToString("\n"))
            .setPositiveButton(R.string.music_tag_save) { _, _ -> write(changes) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun write(changes: TagChanges) {
        if (!editingAllowed) return
        val opened = checkNotNull(writeModel.opened)
        writeModel.write(files, changes, opened.stamps, draftRevision)
        updateEditing()
    }

    private fun showChangedNotice() {
        showNotice(getString(R.string.music_tag_changed), copy = false)
        binding.scrollView.scrollTo(0, 0)
    }

    private fun showWriteState(state: TagEditorWriteState) {
        updateEditing()
        saving?.dismiss()
        saving = null
        when (state) {
            TagEditorWriteState.Idle -> Unit
            TagEditorWriteState.Saving -> saving = Snackbar.make(
                binding.root, R.string.music_tag_saving, Snackbar.LENGTH_INDEFINITE
            ).also { it.show() }
            TagEditorWriteState.Changed -> showChangedNotice()
            TagEditorWriteState.RestoreFailed -> {
                showNotice(getString(R.string.music_tag_restore_error), copy = false)
                binding.scrollView.scrollTo(0, 0)
            }
            is TagEditorWriteState.Failed -> {
                Snackbar.make(binding.root, getString(R.string.music_tag_failed, state.message), Snackbar.LENGTH_LONG).show()
            }
            is TagEditorWriteState.Success -> {
                writeModel.deleteCover(coverStateFile)
                setResult(Activity.RESULT_OK, TagEditUndo.resultIntent(state.done))
                finish()
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing) {
            writeModel.deleteCover(coverStateFile)
            writeModel.closeDraft()
        }
        super.onDestroy()
    }

    /** A read-only file: a copy in the Music folder, then the editor on that copy. */
    private fun editCopy() {
        val source = files.single()
        lifecycleScope.launch {
            val copy = withContext(Dispatchers.IO) {
                runCatching {
                    @Suppress("DEPRECATION")
                    val music = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
                    music.mkdirs()
                    var target = File(music, source.name)
                    var index = 2
                    while (target.exists()) target = File(music, "${source.nameWithoutExtension} ($index).${source.extension}").also { index++ }
                    try {
                        source.copyTo(target)
                        target
                    } catch (e: FileAlreadyExistsException) {
                        // Somebody else's, made since the look above.
                        throw e
                    } catch (e: java.io.IOException) {
                        target.delete()
                        throw e
                    }
                }.getOrNull()
            }
            if (copy == null) {
                Toast.makeText(this@MusicTagEditorActivity, R.string.music_tag_read_failed, Toast.LENGTH_LONG).show()
                return@launch
            }
            scan(this@MusicTagEditorActivity, listOf(copy))
            startActivity(createIntent(this@MusicTagEditorActivity, listOf(copy.path)))
            finish()
        }
    }

    @Suppress("DEPRECATION")
    private fun storageRoot(): String = Environment.getExternalStorageDirectory().path

    companion object {
        private const val EXTRA_PATHS = "me.zhanghai.android.files.viewer.audio.extra.TAG_PATHS"
        private const val EXTRA_PATHS_TOKEN = "me.zhanghai.android.files.viewer.audio.extra.TAG_PATHS_TOKEN"
        private const val MAX_INTENT_CHARS = 100_000
        internal const val MAX_COVER_BYTES = 10L * 1024 * 1024
        private const val STATE_INPUTS = "inputs"
        private const val STATE_REVISION = "revision"
        private const val STATE_REVISION_PENDING = "revisionPending"
        private const val STATE_DRAFT = "draft"
        private const val STATE_COVER_URI = "coverUri"
        private const val STATE_COVER_PICKING = "coverPicking"
        private const val STATE_COVER_KIND = "coverKind"
        private const val STATE_COVER_FILE = "coverFile"
        private const val STATE_COVER_TYPE = "coverType"
        private const val COVER_KEEP = 0
        private const val COVER_REMOVE = 1
        private const val COVER_SET = 2

        /** Ordo's own local files only; the activity is not exported. */
        fun createIntent(context: Context, paths: List<String>): Intent =
            Intent(context, MusicTagEditorActivity::class.java).apply {
                // In the intent the paths outlive the process, which the token does not; an intent holds about 1 MB.
                if (paths.sumOf { it.length } <= MAX_INTENT_CHARS) {
                    putStringArrayListExtra(EXTRA_PATHS, ArrayList(paths))
                } else {
                    putExtra(EXTRA_PATHS_TOKEN, ProcessMemory.put(paths))
                }
            }

        /** Asks MediaStore to read the files again and waits (at most 5 s), so the library shows the new info. */
        suspend fun scan(context: Context, files: List<File>) {
            withTimeoutOrNull(5_000L) {
                suspendCancellableCoroutine { continuation ->
                    var left = files.size
                    MediaScanner.scanPaths(files.map { it.path }) { _, _ ->
                        synchronized(continuation) {
                            left--
                            if (left == 0 && continuation.isActive) continuation.resume(Unit)
                        }
                    }
                }
            }
        }
    }
}

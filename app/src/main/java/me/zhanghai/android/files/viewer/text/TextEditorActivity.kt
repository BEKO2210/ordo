/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.viewer.text

import android.app.ActivityManager
import android.app.Dialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import me.zhanghai.android.files.vault.closeOnVaultLock
import android.os.Environment
import android.os.SystemClock
import android.os.storage.StorageManager
import android.view.View
import android.view.WindowManager
import androidx.core.graphics.drawable.toBitmap
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.commit
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java8.nio.file.Path
import java8.nio.file.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.design.PageActivity
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.theme.custom.AppAccentActivity
import me.zhanghai.android.files.filelist.OpenWith
import me.zhanghai.android.files.filelist.OwnWindow
import me.zhanghai.android.files.launcher.BuiltInApp
import me.zhanghai.android.files.launcher.LauncherIcons
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.app.mainExecutor
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.UnsavedTextException
import me.zhanghai.android.files.compat.DocumentsContractCompat
import me.zhanghai.android.files.compat.directoryCompat
import me.zhanghai.android.files.compat.storageVolumesCompat
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.externalTextTypes
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.file.isImage
import me.zhanghai.android.files.file.prefersExternalViewer
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.util.createOpenIntent
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.extraPathUriStrings
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.vault.VaultProvider
import me.zhanghai.android.files.viewer.PathChanges
import me.zhanghai.android.files.viewer.image.shouldSecureViewer
import me.zhanghai.android.files.viewer.image.isVaultContentUri
import me.zhanghai.android.files.viewer.image.vaultLeaveOnStop
import me.zhanghai.android.files.viewer.image.vaultViewerTimedOut
import me.zhanghai.android.files.viewer.image.vaultViewerTimeoutMillis
import me.zhanghai.android.files.viewer.image.debugVaultTimeoutOverride
import me.zhanghai.android.files.viewer.image.STATE_VAULT_STOPPED_AT
import me.zhanghai.android.files.viewer.Renamed
import me.zhanghai.android.files.viewer.pdf.PdfViewerActivity
import me.zhanghai.android.files.viewer.text.home.TextHomeViewModel
import me.zhanghai.android.files.viewer.text.home.TextKind
import me.zhanghai.android.files.viewer.text.home.TextLauncherActivity
import me.zhanghai.android.files.viewer.text.home.TextPins

class TextEditorActivity : AppActivity(), PageActivity, AppAccentActivity {
    override val appAccent get() = Settings.TEXT_ACCENT

    private lateinit var fragment: TextEditorFragment
    private var internalLaunch = false
    private var validationAccepted = false
    private var validatedArgs: TextEditorFragment.Args? = null
    private var refusedDialog: Dialog? = null
    private val isVaultText get() = intent.extraPathUriStrings.any { isVaultContentUri(it, packageName) }
    private var vaultStoppedAt = 0L
    private var coveredFor: URI? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Until there is a file to name.
        setTitle(R.string.ordo_text_title)
        // Picked in Android's list for a file Ordo handed over itself: it opens the trusted way instead (#497).
        if (savedInstanceState == null && OpenWith.takeBack(this)) return

        intent.extraPath?.let(::describeCard)
        // Same as VaultActivity: screenshots and the recent-apps preview stay empty outside debug builds.
        if (shouldSecureViewer(BuildConfig.DEBUG, intent.extraPathUriStrings, packageName)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        if (isVaultText) {
            vaultStoppedAt = savedInstanceState?.getLong(STATE_VAULT_STOPPED_AT) ?: 0L
            closeOnVaultLock()
        }
        // Track the actual document, including Save As and a fragment restored after rotation.
        supportFragmentManager.registerFragmentLifecycleCallbacks(object : FragmentManager.FragmentLifecycleCallbacks() {
            override fun onFragmentViewCreated(fm: FragmentManager, f: Fragment, v: View, savedInstanceState: Bundle?) {
                if (f !is TextEditorFragment) return
                val model = ViewModelProvider(f)[TextEditorViewModel::class.java]
                editors[this@TextEditorActivity] = model
                val uri = model.file.value.toUri()
                if (moving.contains(uri)) cover(uri)
            }
        }, false)
        // Calls ensureSubDecor().
        findViewById<View>(android.R.id.content)
        if (savedInstanceState == null) {
            internalLaunch = TextEditorLaunches.accepts(intent)
            validateLaunch()
        } else {
            internalLaunch = savedInstanceState.getBoolean(STATE_INTERNAL_LAUNCH)
            val restored = supportFragmentManager.findFragmentById(android.R.id.content)
                as? TextEditorFragment
            if (restored != null) {
                fragment = restored
            } else {
                validateLaunch()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (isVaultText && vaultViewerTimedOut(
                vaultStoppedAt, SystemClock.elapsedRealtime(),
                vaultViewerTimeoutMillis(BuildConfig.DEBUG, debugVaultTimeoutOverride())
            )) {
            window.decorView.visibility = View.INVISIBLE
            finish()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) vaultStoppedAt = 0L
    }

    override fun onStop() {
        vaultStoppedAt = vaultLeaveOnStop(
            isVaultText, isFinishing, isChangingConfigurations, false, vaultStoppedAt, SystemClock.elapsedRealtime()
        )
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putLong(STATE_VAULT_STOPPED_AT, vaultStoppedAt)
        outState.putBoolean(STATE_INTERNAL_LAUNCH, internalLaunch)
        super.onSaveInstanceState(outState)
    }

    override fun onPostResume() {
        super.onPostResume()
        if (validationAccepted) addEditorFragment()
    }

    /** A document has its own card, whether it came from Ordo Text or from the file list. */
    val isDocument: Boolean
        get() = internalLaunch && (intent.getBooleanExtra(EXTRA_DOCUMENT, false) || OwnWindow.isDocument(intent))

    /** The card of a document carries the name of its [file]; without one only that of Ordo Text. */
    @Suppress("DEPRECATION")
    fun describeCard(file: Path?) {
        if (!intent.getBooleanExtra(EXTRA_DOCUMENT, false) && !OwnWindow.isDocument(intent)) return
        if (isVaultText) return
        val prefix = BuiltInApp.TEXT.aliasPrefix!!
        val icon = LauncherIcons.iconRes(prefix, LauncherIcons.chosenColor(this, prefix), LauncherIcons.chosenStyle(this))!!
        setTaskDescription(ActivityManager.TaskDescription(
            file?.fileName?.toString() ?: getString(R.string.ordo_text_title),
            getDrawable(icon)!!.toBitmap(96, 96)
        ))
    }

    fun leave() {
        if (isDocument) {
            if (intent.getBooleanExtra(EXTRA_DOCUMENT, false)) {
                startActivitySafe(Intent(this, TextLauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            finishAndRemoveTask()
        } else {
            finish()
        }
    }

    private fun cover(uri: URI) {
        coveredFor = uri
        fragment.view?.visibility = View.INVISIBLE
        findViewById<View>(R.id.textEdit)?.isEnabled = false
    }

    override fun onDestroy() {
        editors.remove(this)
        refusedDialog?.dismiss()
        refusedDialog = null
        super.onDestroy()
    }

    override fun onSupportNavigateUp(): Boolean {
        if (this::fragment.isInitialized && fragment.onSupportNavigateUp()) {
            return true
        }
        return super.onSupportNavigateUp()
    }

    private fun validateLaunch() {
        if (internalLaunch) {
            val path = intent.extraPath
            if (path == null) {
                showRefusedDialog()
            } else {
                // The vault takes no changes, so nothing is typed that could not be saved.
                validatedArgs = TextEditorFragment.Args(path, null, VaultProvider.isVault(path))
                validationAccepted = true
                addEditorFragment()
            }
            return
        }
        intent.removeExtra(EXTRA_PATH_URI)
        intent.removeExtra(DocumentsContractCompat.EXTRA_INITIAL_URI)
        intent.removeExtra(EXTRA_ABSOLUTE_PATH)
        intent.removeExtra(EXTRA_DRAFT)
        val uri = intent.data?.let(::normalizedUri)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                val roots = try {
                    storageRoots()
                } catch (_: Exception) {
                    emptyList()
                }
                val ownAuthorities = ownProviderAuthorities() ?: return@withContext null
                val target = uri?.let {
                    allowExternalTextEditorTarget(
                        it, roots, ownAuthorities,
                        setOf(packageName, BuildConfig.APPLICATION_ID),
                        intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0,
                        intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0,
                        { Trash.rootOf(it) == null }, ::canonicalPath
                    )
                }
                // Built here: a content: path asks the other app for the file name.
                val path = try {
                    target?.let { Paths.get(URI(it.uri)) }
                } catch (_: Exception) {
                    null
                }
                if (target == null || path == null) null else Triple(target, roots, path)
            }
            if (result == null) {
                showRefusedDialog()
                return@launch
            }
            val (target, roots, path) = result
            validatedArgs = TextEditorFragment.Args(
                path, if (target.canonicalPath != null) roots else null, !target.writable
            )
            validationAccepted = true
            addEditorFragment()
        }
    }

    private fun showRefusedDialog() {
        if (isFinishing || isDestroyed) return
        refusedDialog = MaterialAlertDialogBuilder(this)
            .setMessage(R.string.text_editor_external_refused)
            .setPositiveButton(android.R.string.ok) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun storageRoots(): List<String> {
        val storageManager = getSystemService(Context.STORAGE_SERVICE) as StorageManager
        return storageManager.storageVolumesCompat.mapNotNull { volume ->
            if (volume.state != Environment.MEDIA_MOUNTED &&
                volume.state != Environment.MEDIA_MOUNTED_READ_ONLY) return@mapNotNull null
            val directory = volume.directoryCompat ?: return@mapNotNull null
            canonicalPath(directory.path)?.takeIf(String::isNotEmpty)
        }.distinct()
    }

    @Suppress("DEPRECATION")
    private fun ownProviderAuthorities(): Set<String>? =
        try {
            packageManager.getPackageInfo(packageName, PackageManager.GET_PROVIDERS).providers
                .orEmpty().flatMap { it.authority.orEmpty().split(';') }.filter(String::isNotEmpty)
                .toSet()
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }

    // A well-formed URI is passed on untouched, so encoded document IDs keep their form. Only
    // unencoded spaces or brackets are quoted, and never in the authority.
    private fun normalizedUri(uri: Uri): String? {
        val value = uri.toString()
        try {
            URI(value)
            return value
        } catch (_: Exception) {
        }
        val authority = uri.encodedAuthority
        return try {
            when (uri.scheme) {
                "content" -> {
                    if (authority.isNullOrEmpty() || '%' in authority || ':' in authority ||
                        authority.any(Char::isWhitespace)) return null
                    val query = uri.encodedQuery?.let { "?" + encodeIllegalUriCharacters(it) }.orEmpty()
                    val fragment = uri.encodedFragment?.let { "#" + encodeIllegalUriCharacters(it) }.orEmpty()
                    URI(
                        "content://$authority" + encodeIllegalUriCharacters(uri.encodedPath.orEmpty()) + query +
                            fragment
                    ).toASCIIString()
                }
                "file" -> {
                    if (!authority.isNullOrEmpty() || uri.query != null ||
                        uri.fragment != null) return null
                    fileUri(uri.path ?: return null)
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun canonicalPath(path: String): String? =
        try {
            File(path).canonicalPath
        } catch (_: IOException) {
            null
        }

    private fun addEditorFragment() {
        if (!validationAccepted || isFinishing || isDestroyed ||
            supportFragmentManager.isStateSaved || supportFragmentManager.fragments.isNotEmpty()) {
            return
        }
        fragment = TextEditorFragment().putArgs(validatedArgs ?: return)
        // Taken out of the intents of others (validateLaunch).
        fragment.requireArguments().putString(ARG_DRAFT, intent.getStringExtra(EXTRA_DRAFT))
        supportFragmentManager.commit { add(android.R.id.content, fragment) }
        validationAccepted = false
    }

    companion object {
        private const val STATE_INTERNAL_LAUNCH = "internalLaunch"

        private val editors = ConcurrentHashMap<TextEditorActivity, TextEditorViewModel>()
        private val pdfs = ConcurrentHashMap.newKeySet<PdfViewerActivity>()
        private val moving = ConcurrentHashMap.newKeySet<URI>()

        internal fun registerPdf(viewer: PdfViewerActivity) {
            pdfs.add(viewer)
            if (viewer.documentUri?.let(moving::contains) == true) viewer.coverForVault()
        }

        internal fun followPdfs(changes: PathChanges) {
            for (viewer in pdfs) viewer.follow(changes)
        }

        private fun hasPdf(uri: URI) = pdfs.any { it.documentUri == uri }

        internal fun unregisterPdf(viewer: PdfViewerActivity) {
            pdfs.remove(viewer)
        }

        /** Refuses if a window or a draft holds unsaved text that is, or may be, of [path], but for those said to be not its. Not on the main thread. */
        internal fun requireNoDraft(path: Path, notIts: Set<String>) {
            val place = TextPlace(path)
            val typed = TextEditorViewModel.windows.filter { it.isTextChanged.value && it.known.mayBe(place) }.map { it.ownDraft }
            val drafts = TextDrafts.holds(path, notIts) + (typed - notIts)
            if (drafts.isNotEmpty()) throw UnsavedTextException(path.toString(), drafts)
        }

        // Called after encryption, before taking the name lock. Stop typing between the last
        // draft check and unlink. A failed unlink must leave the editor usable.
        internal fun prepareVaultMove(path: Path, notIts: Set<String> = emptySet()) {
            val uri = path.toUri()
            if (!moving.add(uri)) throw FileInUseException(path.toString())
            var isPrepared = false
            try {
                TextDrafts.stopKeeping(path, notIts)
                val place = TextPlace(path)
                val open = editors.filterValues { it.ownDraft !in notIts && it.known.couldBe(place) }
                if (hasPdf(uri) || open.isNotEmpty()) {
                    runBlocking(Dispatchers.Main.immediate) {
                        fun checkText() {
                            val typed = open.values.filter { it.isTextChanged.value }.map { it.ownDraft }
                            if (typed.isNotEmpty()) throw UnsavedTextException(path.toString(), typed.toSet())
                        }
                        checkText()
                        for (editor in open.keys) editor.cover(uri)
                        for (viewer in pdfs) if (viewer.documentUri == uri) viewer.coverForVault()
                        // A letter typed right before may still be on its way from the page.
                        for (editor in open.keys) if (!editor.fragment.settle()) throw FileInUseException(path.toString())
                        checkText()
                    }
                }
                // Also of an editor that was left since the move began.
                requireNoDraft(path, notIts)
                isPrepared = true
            } finally {
                if (!isPrepared) finishVaultMove(path, false)
            }
        }

        internal fun finishVaultMove(path: Path, moved: Boolean) {
            val uri = path.toUri()
            moving.remove(uri)
            TextDrafts.resumeKeeping(path, moved)
            if (moved) forgetInWindows(path)
            if (editors.isEmpty() && !hasPdf(uri)) return
            mainExecutor.execute {
                for (viewer in pdfs) if (viewer.documentUri == uri) viewer.finishVaultMove(moved)
                for (editor in editors.keys) {
                    if (editor.coveredFor != uri) continue
                    editor.coveredFor = null
                    if (moved) {
                        editor.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        editor.window.decorView.visibility = View.INVISIBLE
                        editor.describeCard(null)
                        if (editor.isDocument) editor.finishAndRemoveTask() else editor.finish()
                    } else {
                        editor.fragment.view?.visibility = View.VISIBLE
                        editor.findViewById<View>(R.id.textEdit)?.isEnabled = true
                    }
                }
            }
        }

        /** What still shows or names a file that is in the vault now: lists, previews, and the cards of windows whose process has ended. */
        private fun forgetInWindows(path: Path) {
            val name = nameOf(path)
            // Queued: the job may have been cancelled right after the file was moved.
            for (store in listOf(TextPlaceStore(application), TextViewStore(application), TextPins())) {
                store.scheduleRename { Renamed.of(it, name, null) }
            }
            TextHomeViewModel.gone.update { it + 1 }
            val type = MimeType.guessFromPath(path.toString())
            if (type.isImage) mainExecutor.execute { for (editor in editors.keys) editor.fragment.forgetPictures() }
            if (type.canOpenAsText(path.fileName?.toString())) removeOldCards(path)
        }

        /** The cards of [file] whose windows ended with their process. What was typed there is a draft, so nothing is lost with them. */
        private fun removeOldCards(file: Path) {
            for (task in application.getSystemService(ActivityManager::class.java).appTasks) try {
                val info = task.taskInfo ?: continue
                val intent = info.baseIntent
                if (editors.keys.none { it.taskId == info.id } && intent.component?.className == TextEditorActivity::class.java.name &&
                    intent.extraPath?.let(::nameOf) == nameOf(file)) task.finishAndRemoveTask()
            } catch (e: IllegalArgumentException) {
                // Gone meanwhile.
            }
        }

        private fun fileOf(draft: String, near: Path): Path? = TextEditorViewModel.windows.find { it.ownDraft == draft }?.file?.value
            ?: TextDrafts.find(near, draft).find { it.id == draft }?.file

        /** What tells the [draft] that keeps [file] out of the vault from others: how it reads, its name and its place. */
        internal fun describe(draft: String, file: Path): String {
            val text = TextDrafts.read(draft)?.run { lineAt(text, line) }.orEmpty()
            return listOfNotNull(text.takeIf { it.isNotEmpty() }?.let { "„$it“" }, fileOf(draft, file)?.let(::readable)).joinToString("\n")
        }

        /** Shows the [draft] that keeps [file] out of the vault: there it can be saved or thrown away. */
        internal fun showUnsaved(context: Context, file: Path, draft: String) {
            val its = fileOf(draft, file)
            if (its != null) openDocument(context, its, draft)
            else context.startActivitySafe(Intent(context, TextLauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

        private const val EXTRA_DOCUMENT = "me.zhanghai.android.files.viewer.text.extra.DOCUMENT"

        private const val EXTRA_DRAFT = "me.zhanghai.android.files.viewer.text.extra.DRAFT"

        /**
         * Opens [file] beside whatever else is open. If it is open like this already, its card comes to the front as it is. With a [draft] it is
         * the window of that one which comes, wherever it is, or a new one that takes it over.
         */
        internal fun openDocument(context: Context, file: Path, draft: String? = null) {
            val window = draft?.let { editors.entries.find { (_, model) -> model.ownDraft == draft } }?.key
            if (window != null) {
                context.getSystemService(ActivityManager::class.java).appTasks.find { it.taskInfo?.id == window.taskId }?.let {
                    it.moveToFront()
                    return
                }
            }
            val intent = file.createOpenIntent(MimeType.guessFromPath(file.toString()))
                .setClass(context, TextEditorActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT).putExtra(EXTRA_DOCUMENT, true)
            if (draft != null) {
                removeOldCards(file)
                // A window of the same file that is there stands for another draft.
                intent.putExtra(EXTRA_DRAFT, draft).addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            }
            intent.extraPath = file
            markInternal(intent)
            context.startActivitySafe(intent)
        }

        internal fun markInternal(intent: Intent) {
            if (intent.component?.className == TextEditorActivity::class.java.name) {
                TextEditorLaunches.register(intent)
            }
        }
    }
}

/** Non-exported origin boundary, including delayed PendingIntents restored after process death. */
class TextEditorInternalActivity : AppActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val editorIntent = Intent(intent).setClass(this, TextEditorActivity::class.java)
        TextEditorActivity.markInternal(editorIntent)
        startActivitySafe(editorIntent)
        finish()
    }
}

private const val EXTRA_PATH_URI = "${BuildConfig.APPLICATION_ID}.extra.PATH_URI"
private const val EXTRA_ABSOLUTE_PATH = "org.openintents.extra.ABSOLUTE_PATH"

/** Ordo's own choosers offer [TextEditorInternalActivity]; the exported editor would refuse their intent. */
internal fun Intent.withoutExportedTextEditor(context: Context): Intent =
    putExtra(
        Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, TextEditorActivity::class.java))
    )

/** The text preference covers only files that open in Ordo Text by default. */
internal fun MimeType.isTextEditorType(name: String?): Boolean =
    name.orEmpty().substringAfterLast('.', "").lowercase() !in externalTextTypes &&
        !prefersExternalViewer && canOpenAsText(name)

/** “Open with” also offers the editor for those files. A conflicting binary type (e.g. a sniffed .ts film) wins. */
internal fun MimeType.canOpenAsText(name: String?): Boolean =
    isTextEditorType() || prefersExternalViewer ||
        name != null && TextKind.of(name, value) != null &&
        (this == MimeType.GENERIC || type == "text" || this == MimeType.guessFromPath(name))

internal fun MimeType.isTextEditorType(): Boolean =
    value == "text/plain" || value == "text/xml" || value == "text/javascript" ||
        value == "text/markdown" || value == "text/css" || value.startsWith("text/x-") ||
        value in setOf(
        "application/ecmascript", "application/javascript", "application/json",
        "application/typescript", "application/x-sh", "application/x-shellscript",
        "application/xml", "application/yaml"
    )

private object TextEditorLaunches {
    private const val EXTRA_INTERNAL_TOKEN =
        "me.zhanghai.android.files.viewer.text.extra.INTERNAL_TOKEN"
    private const val TOKEN_TTL_MILLIS = 30_000L
    private val tokens = ConcurrentHashMap<String, Long>()

    fun register(intent: Intent, nowMillis: Long = SystemClock.elapsedRealtime()) {
        tokens.filterValues { it < nowMillis }.keys.forEach(tokens::remove)
        val token = UUID.randomUUID().toString()
        tokens[token] = nowMillis + TOKEN_TTL_MILLIS
        intent.putExtra(EXTRA_INTERNAL_TOKEN, token)
    }

    fun accepts(intent: Intent, nowMillis: Long = SystemClock.elapsedRealtime()): Boolean {
        val token = intent.getStringExtra(EXTRA_INTERNAL_TOKEN) ?: return false
        intent.removeExtra(EXTRA_INTERNAL_TOKEN)
        val expiresAt = tokens.remove(token) ?: return false
        return nowMillis <= expiresAt
    }
}

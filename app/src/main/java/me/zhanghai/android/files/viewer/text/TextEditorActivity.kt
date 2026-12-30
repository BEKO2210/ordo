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
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.design.PageActivity
import me.zhanghai.android.files.filelist.OpenWith
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.app.mainExecutor
import me.zhanghai.android.files.provider.common.FileInUseException
import me.zhanghai.android.files.provider.common.UnsavedTextException
import me.zhanghai.android.files.compat.DocumentsContractCompat
import me.zhanghai.android.files.compat.directoryCompat
import me.zhanghai.android.files.compat.storageVolumesCompat
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.guessFromPath
import me.zhanghai.android.files.trash.Trash
import me.zhanghai.android.files.util.createOpenIntent
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.extraPathUriStrings
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.vault.VaultProvider
import me.zhanghai.android.files.viewer.image.shouldSecureViewer
import me.zhanghai.android.files.viewer.image.isVaultContentUri
import me.zhanghai.android.files.viewer.image.vaultLeaveOnStop
import me.zhanghai.android.files.viewer.image.vaultViewerTimedOut
import me.zhanghai.android.files.viewer.image.vaultViewerTimeoutMillis
import me.zhanghai.android.files.viewer.image.debugVaultTimeoutOverride
import me.zhanghai.android.files.viewer.image.STATE_VAULT_STOPPED_AT
import me.zhanghai.android.files.viewer.pdf.PdfViewerActivity
import me.zhanghai.android.files.viewer.text.home.TextLauncherActivity

class TextEditorActivity : AppActivity(), PageActivity {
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

        if (intent.getBooleanExtra(EXTRA_DOCUMENT, false)) {
            @Suppress("DEPRECATION")
            setTaskDescription(ActivityManager.TaskDescription(
                intent.extraPath?.fileName?.toString(), getDrawable(R.mipmap.ic_launcher_text)!!.toBitmap(96, 96)
            ))
        }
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

    /** This text was opened as a document from Ordo Text: it has a card of its own, and back leads there. */
    val isDocument: Boolean
        get() = internalLaunch && intent.getBooleanExtra(EXTRA_DOCUMENT, false)

    fun leave() {
        if (isDocument) {
            startActivitySafe(Intent(this, TextLauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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
        supportFragmentManager.commit { add(android.R.id.content, fragment) }
        validationAccepted = false
    }

    companion object {
        private const val STATE_INTERNAL_LAUNCH = "internalLaunch"

        private val editors = ConcurrentHashMap<TextEditorActivity, TextEditorViewModel>()
        private val pdfs = ConcurrentHashMap<PdfViewerActivity, URI>()
        private val moving = ConcurrentHashMap.newKeySet<URI>()

        internal fun registerPdf(viewer: PdfViewerActivity, uri: URI) {
            pdfs[viewer] = uri
            if (uri in moving) viewer.coverForVault()
        }

        internal fun unregisterPdf(viewer: PdfViewerActivity) {
            pdfs.remove(viewer)
        }

        internal fun checkDraft(path: Path) {
            if (editors.values.any { it.isTextChanged.value && it.file.value.toUri() == path.toUri() }) {
                throw UnsavedTextException(path.toString())
            }
        }

        internal fun isMovingIntoVault(path: Path): Boolean = path.toUri() in moving

        // Called after encryption, before taking the name lock. Stop typing between the last
        // draft check and unlink. A failed unlink must leave the editor usable.
        internal fun prepareVaultMove(path: Path) {
            val uri = path.toUri()
            if (!moving.add(uri)) throw FileInUseException(path.toString())
            try {
                if (pdfs.containsValue(uri) || editors.values.any { it.file.value.toUri() == uri }) {
                    runBlocking(Dispatchers.Main.immediate) {
                        checkDraft(path)
                        for ((editor, model) in editors) if (model.file.value.toUri() == uri) editor.cover(uri)
                        for ((viewer, document) in pdfs) if (document == uri) viewer.coverForVault()
                        // A letter typed right before may still be on its way from the page.
                        for ((editor, model) in editors) if (model.file.value.toUri() == uri && !editor.fragment.settle()) {
                            throw FileInUseException(path.toString())
                        }
                        checkDraft(path)
                    }
                }
                // From here on none is kept any more (TextDrafts.keep), and one that was asked for before is there by now.
                if (TextDrafts.holds(path)) throw UnsavedTextException(path.toString())
            } catch (e: Exception) {
                finishVaultMove(path, false)
                throw e
            }
        }

        internal fun finishVaultMove(path: Path, moved: Boolean) {
            val uri = path.toUri()
            moving.remove(uri)
            if (editors.isEmpty() && !pdfs.containsValue(uri)) return
            mainExecutor.execute {
                for ((viewer, document) in pdfs) if (document == uri) viewer.finishVaultMove(moved)
                for ((editor, model) in editors) {
                    if (editor.coveredFor != uri) continue
                    editor.coveredFor = null
                    if (moved && model.file.value.toUri() == uri) {
                        editor.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        editor.window.decorView.visibility = View.INVISIBLE
                        editor.finish()
                    } else {
                        editor.fragment.view?.visibility = View.VISIBLE
                        editor.findViewById<View>(R.id.textEdit)?.isEnabled = true
                        // What was not kept during the move.
                        editor.fragment.keepDraft()
                    }
                }
            }
        }

        private const val EXTRA_DOCUMENT = "me.zhanghai.android.files.viewer.text.extra.DOCUMENT"

        /** Opens [file] beside whatever else is open. If it is open like this already, its card comes to the front as it is. */
        internal fun openDocument(context: Context, file: Path) {
            val intent = file.createOpenIntent(MimeType.guessFromPath(file.toString()))
                .setClass(context, TextEditorActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT).putExtra(EXTRA_DOCUMENT, true)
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

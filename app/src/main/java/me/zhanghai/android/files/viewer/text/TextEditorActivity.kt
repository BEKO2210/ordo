/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.viewer.text

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.View
import androidx.fragment.app.commit
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.intentType
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.viewer.image.contentUriHost
import me.zhanghai.android.files.viewer.image.fileProviderEmbeddedUri
import me.zhanghai.android.files.viewer.image.fileUriPath

class TextEditorActivity : AppActivity() {
    private lateinit var fragment: TextEditorFragment
    private var internalLaunch = false
    private var validationAccepted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Calls ensureSubDecor().
        findViewById<View>(android.R.id.content)
        if (savedInstanceState == null) {
            internalLaunch = TextEditorLaunches.accepts(intent)
            validateLaunch()
        } else {
            val restored = supportFragmentManager.findFragmentById(android.R.id.content)
                as? TextEditorFragment
            if (restored != null) {
                fragment = restored
            } else {
                internalLaunch = savedInstanceState.getBoolean(STATE_INTERNAL_LAUNCH)
                validateLaunch()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(STATE_INTERNAL_LAUNCH, internalLaunch)
        super.onSaveInstanceState(outState)
    }

    override fun onPostResume() {
        super.onPostResume()
        if (validationAccepted) addEditorFragment()
    }

    override fun onSupportNavigateUp(): Boolean {
        if (this::fragment.isInitialized && fragment.onSupportNavigateUp()) {
            return true
        }
        return super.onSupportNavigateUp()
    }

    private fun validateLaunch() {
        val origin = if (internalLaunch) {
            TextEditorOrigin.INTERNAL
        } else {
            intent.removeExtra(EXTRA_PATH_URI)
            intent.removeExtra(DocumentsContract.EXTRA_INITIAL_URI)
            intent.removeExtra(EXTRA_ABSOLUTE_PATH)
            TextEditorOrigin.EXTERNAL
        }
        val path = intent.extraPath
        lifecycleScope.launch {
            val allowed = path != null && withContext(Dispatchers.IO) {
                isTextEditorPathAllowed(
                    path.toString(), origin, privateRoots(), ownFileProviderAuthorities(),
                    ownVaultAuthorities()
                )
            }
            if (!allowed) {
                MaterialAlertDialogBuilder(this@TextEditorActivity)
                    .setMessage(R.string.text_editor_external_refused)
                    .setPositiveButton(android.R.string.ok) { _, _ -> finish() }
                    .setOnCancelListener { finish() }
                    .show()
                return@launch
            }
            validationAccepted = true
            addEditorFragment()
        }
    }

    private fun addEditorFragment() {
        if (!validationAccepted || isFinishing || isDestroyed ||
            supportFragmentManager.isStateSaved || supportFragmentManager.fragments.isNotEmpty()) {
            return
        }
        fragment = TextEditorFragment().putArgs(TextEditorFragment.Args(intent))
        supportFragmentManager.commit { add(android.R.id.content, fragment) }
        validationAccepted = false
    }

    private fun privateRoots(): List<File> = buildList {
        add(File(applicationInfo.dataDir))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            applicationInfo.deviceProtectedDataDir?.let { add(File(it)) }
        }
        add(File("/data/data/$packageName"))
        add(File("/data/user/0/$packageName"))
        getExternalFilesDirs(null).mapNotNullTo(this) { it?.parentFile }
        externalCacheDirs.mapNotNullTo(this) { it?.parentFile }
        obbDirs.mapNotNullTo(this) { it }
        externalMediaDirs.mapNotNullTo(this) { it }
    }

    private fun ownFileProviderAuthorities(): Set<String> =
        setOf("$packageName.file_provider", "${BuildConfig.APPLICATION_ID}.file_provider")

    private fun ownVaultAuthorities(): Set<String> =
        setOf("$packageName.vault", "${BuildConfig.APPLICATION_ID}.vault")

    companion object {
        private const val STATE_INTERNAL_LAUNCH = "internalLaunch"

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

internal enum class TextEditorOrigin { INTERNAL, EXTERNAL }

/** External content stays URI-backed; external filesystem paths may not enter Ordo's own storage. */
internal fun isTextEditorPathAllowed(
    path: String,
    origin: TextEditorOrigin,
    privateRoots: List<File>,
    ownFileProviderAuthorities: Set<String>,
    ownVaultAuthorities: Set<String>
): Boolean {
    if (origin == TextEditorOrigin.INTERNAL) return true
    val value = path
    if (value.startsWith("content:", ignoreCase = true)) {
        val authority = contentUriHost(value) ?: return false
        if (ownVaultAuthorities.any { authority.equals(it, ignoreCase = true) }) return false
        if (ownFileProviderAuthorities.none { authority.equals(it, ignoreCase = true) }) return true
        val embedded = fileProviderEmbeddedUri(value) ?: return false
        val embeddedPath = fileUriPath(embedded)
            ?: embedded.takeIf { it.startsWith('/') && !it.contains(':') }
            ?: return true
        return !pathIsInsideRoots(embeddedPath, privateRoots)
    }
    val filePath = fileUriPath(value) ?: value.takeIf { it.startsWith('/') } ?: return false
    return !pathIsInsideRoots(filePath, privateRoots)
}

private fun pathIsInsideRoots(path: String, roots: List<File>): Boolean {
    val canonical = canonicalPath(File(path)) ?: return true
    return roots.any {
        val root = canonicalPath(it) ?: return@any true
        canonical == root || canonical.startsWith("$root/")
    }
}

private fun canonicalPath(file: File): String? =
    try {
        file.canonicalPath
    } catch (_: Exception) {
        null
    }

internal fun MimeType.isTextEditorType(): Boolean =
    intentType.startsWith("text/") || value == "application/xml"

private object TextEditorLaunches {
    private const val EXTRA_INTERNAL_TOKEN =
        "me.zhanghai.android.files.viewer.text.extra.INTERNAL_TOKEN"
    private const val TOKEN_TTL_MILLIS = 30_000L
    private val tokens = ConcurrentHashMap<String, Long>()

    fun register(intent: Intent, nowMillis: Long = System.currentTimeMillis()) {
        tokens.filterValues { it < nowMillis }.keys.forEach(tokens::remove)
        val token = UUID.randomUUID().toString()
        tokens[token] = nowMillis + TOKEN_TTL_MILLIS
        intent.putExtra(EXTRA_INTERNAL_TOKEN, token)
    }

    fun accepts(intent: Intent, nowMillis: Long = System.currentTimeMillis()): Boolean {
        val token = intent.getStringExtra(EXTRA_INTERNAL_TOKEN) ?: return false
        val expiresAt = tokens.remove(token) ?: return false
        return nowMillis <= expiresAt
    }
}

/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 */

package me.zhanghai.android.files.viewer.text

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.os.storage.StorageManager
import android.view.View
import androidx.fragment.app.commit
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java8.nio.file.Paths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.compat.DocumentsContractCompat
import me.zhanghai.android.files.compat.directoryCompat
import me.zhanghai.android.files.compat.storageVolumesCompat
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.startActivitySafe

class TextEditorActivity : AppActivity() {
    private lateinit var fragment: TextEditorFragment
    private var internalLaunch = false
    private var validationAccepted = false
    private var validatedArgs: TextEditorFragment.Args? = null
    private var refusedDialog: Dialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(STATE_INTERNAL_LAUNCH, internalLaunch)
        super.onSaveInstanceState(outState)
    }

    override fun onPostResume() {
        super.onPostResume()
        if (validationAccepted) addEditorFragment()
    }

    override fun onDestroy() {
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
                validatedArgs = TextEditorFragment.Args(path, null)
                validationAccepted = true
                addEditorFragment()
            }
            return
        }
        intent.removeExtra(EXTRA_PATH_URI)
        intent.removeExtra(DocumentsContractCompat.EXTRA_INITIAL_URI)
        intent.removeExtra(EXTRA_ABSOLUTE_PATH)
        val uri = intent.dataString
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                val roots = try {
                    storageRoots()
                } catch (_: Exception) {
                    emptyList()
                }
                val target = uri?.let {
                    allowExternalTextEditorTarget(
                        it, roots, ownProviderAuthorities(), ::canonicalPath
                    )
                }
                target?.let { it to roots }
            }
            if (result == null) {
                showRefusedDialog()
                return@launch
            }
            val (target, roots) = result
            val path = try {
                Paths.get(URI(target.uri))
            } catch (_: Exception) {
                showRefusedDialog()
                return@launch
            }
            validatedArgs = TextEditorFragment.Args(
                path, if (target.canonicalPath != null) roots else null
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
            val directory = volume.directoryCompat ?: return@mapNotNull null
            canonicalPath(directory.path)
        }.distinct()
    }

    private fun ownProviderAuthorities(): Set<String> =
        listOf(packageName, BuildConfig.APPLICATION_ID).flatMap { name ->
            listOf(
                "$name.app_provider", "$name.documents", "$name.file_provider", "$name.vault",
                "$name.firebaseinitprovider", "$name.shizuku", "$name.midword_watch",
                "$name.strictmode"
            )
        }.toSet()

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

internal fun MimeType.isTextEditorType(): Boolean =
    value == "text/plain" || value in setOf(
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

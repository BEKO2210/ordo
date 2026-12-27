/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.viewer.audio

import android.content.Context
import android.content.Intent
import android.view.View
import androidx.lifecycle.LifecycleCoroutineScope
import com.google.android.material.snackbar.BaseTransientBottomBar
import com.google.android.material.snackbar.Snackbar
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.ProcessMemory

/**
 * Undo after the tag editor: the screen that opened it shows "Info saved · Undo" for 10 s. Undo puts each original
 * back from its backup; otherwise the backups are deleted when the bar goes away (and any left over after a day).
 */
object TagEditUndo {
    private const val EXTRA_EDITS = "me.zhanghai.android.files.viewer.audio.extra.TAG_EDITS"
    private const val UNDO_MS = 10_000
    private const val STALE_MS = 24L * 60 * 60 * 1000

    fun backupDir(context: Context): File = File(context.cacheDir, "tag-backups")

    /** Only a token: the files and backups of thousands of songs are more than an intent holds. */
    fun resultIntent(done: List<Pair<File, File>>): Intent = Intent().putExtra(EXTRA_EDITS, ProcessMemory.put(done))

    /** Each edited file with its backup; null without a result, or when the process ended in between. */
    @Suppress("UNCHECKED_CAST")
    fun edits(result: Intent?): List<Pair<File, File>>? =
        result?.getStringExtra(EXTRA_EDITS)?.let { ProcessMemory.get(it) as List<Pair<File, File>>? }

    fun cleanUp(context: Context) {
        val now = System.currentTimeMillis()
        backupDir(context).listFiles()?.filter { now - it.lastModified() > STALE_MS }?.forEach { it.delete() }
    }

    /** Shows the bar for a result of [MusicTagEditorActivity]; [onChanged] runs after the save and after an undo. */
    fun offer(
        context: Context,
        anchor: View,
        scope: LifecycleCoroutineScope,
        data: Intent?,
        onChanged: () -> Unit
    ) {
        val edits = edits(data) ?: return
        onChanged()
        var undone = false
        Snackbar.make(anchor, R.string.music_tag_saved, UNDO_MS)
            .setAction(R.string.music_tag_undo) {
                undone = true
                scope.launch {
                    val failed = withContext(Dispatchers.IO) {
                        edits.count { (file, backup) ->
                            runCatching { SongTagIo.restore(file, backup) }
                                .onSuccess { backup.delete() }
                                .onFailure { it.printStackTrace() }
                                .isFailure
                        }
                    }
                    // Also after a failure: the other songs have their old info back.
                    MusicTagEditorActivity.scan(context, edits.map { it.first })
                    if (failed > 0) {
                        Snackbar.make(
                            anchor, context.getString(
                                R.string.music_tag_failed, context.getString(R.string.music_tag_restore_error)
                            ), Snackbar.LENGTH_LONG
                        ).show()
                    } else {
                        Snackbar.make(anchor, R.string.music_tag_undone, Snackbar.LENGTH_SHORT).show()
                    }
                    onChanged()
                }
            }
            .addCallback(object : BaseTransientBottomBar.BaseCallback<Snackbar>() {
                override fun onDismissed(transientBottomBar: Snackbar, event: Int) {
                    if (!undone) edits.forEach { it.second.delete() }
                }
            })
            .show()
    }
}

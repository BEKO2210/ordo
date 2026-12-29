/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filejob

import android.app.Activity
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.os.Looper
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.io.IOException
import java.net.URI
import java.time.Duration
import java8.nio.file.Paths
import java8.nio.file.spi.FileSystemProvider
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.BackgroundActivityStarter
import me.zhanghai.android.files.provider.content.ContentFileSystemProvider
import me.zhanghai.android.files.testing.idleMainUntil
import me.zhanghai.android.files.util.getArgs
import me.zhanghai.android.files.vault.Vault
import me.zhanghai.android.files.vault.VaultProvider
import me.zhanghai.android.files.vault.VaultSession
import me.zhanghai.android.files.vault.clearVault
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

/**
 * A job on the service's worker asks its question through a notification while the app is in the background; the
 * dialog opened from it answers, and the waiting job goes on with that answer.
 */
class BackgroundPromptTest : FileJobTestBase() {
    private val context: Context
        get() = RuntimeEnvironment.getApplication()

    private val notificationManager: NotificationManager
        get() = context.getSystemService(NotificationManager::class.java)

    private fun question(activity: Class<out Activity>): Pair<Notification, Intent> {
        var found: Pair<Notification, Intent>? = null
        idleMainUntil {
            found = shadowOf(notificationManager).allNotifications.firstNotNullOfOrNull { notification ->
                notification.contentIntent?.let { shadowOf(it).savedIntent }
                    ?.takeIf { it.component?.className == activity.name }
                    ?.let { notification to it }
            }
            found != null
        }
        return found!!
    }

    /** Presses [button] and returns what the dialog said. */
    private fun <T : Activity> answer(activity: Class<T>, button: Int): String {
        val (_, intent) = question(activity)
        // As a tap on it does, so the next question is not mistaken for this one.
        notificationManager.cancelAll()
        Robolectric.buildActivity(activity, intent).setup()
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        val message = dialog.findViewById<TextView>(android.R.id.message)?.text.toString()
        dialog.getButton(button).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        return message
    }

    private fun awaitIdle() = idleMainUntil { FileJobService.runningJobCount == 0 }

    @Test
    fun conflictAnsweredFromTheNotificationReplacesTheTarget() {
        val source = file("src/a.txt", "new")
        val target = dir("target")
        file("a.txt", "old", target)

        FileJobService.copy(listOf(source.path()), target.path(), context)
        val (notification, _) = question(FileJobConflictDialogActivity::class.java)
        assertEquals(
            string(R.string.file_job_replace_title_format, "a.txt"),
            notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString()
        )
        answer(FileJobConflictDialogActivity::class.java, DialogInterface.BUTTON_POSITIVE)
        awaitIdle()

        assertEquals(mapOf("a.txt" to "new"), tree(target))
    }

    @Test
    fun errorAnsweredFromTheNotificationSkipsTheFile() {
        val locked = file("src/a.txt").apply {
            setReadable(false)
            assumeLocked(canRead())
        }
        val present = file("src/here.txt", "here")
        val target = dir("target")

        FileJobService.copy(listOf(locked.path(), present.path()), target.path(), context)
        // Skip is the negative button.
        answer(FileJobErrorDialogActivity::class.java, DialogInterface.BUTTON_NEGATIVE)
        awaitIdle()

        assertEquals(mapOf("here.txt" to "here"), tree(target))
    }

    /** The question waits on the lock screen: it says what went wrong, and only the dialog names the file. */
    @Test
    fun aVaultErrorNamesTheFileInTheDialogButNotInTheNotification() {
        clearVault()
        val locked = file("src/secret.txt").apply {
            setReadable(false)
            assumeLocked(canRead())
        }
        // An error Ordo has no words for: its own text, which the dialog shows, names the file.
        val odd = file("src/secret-odd.txt")
        fs.beforeRead = { if (it.toString() == odd.path) throw IOException("Odd error with $it") }

        FileJobService.moveToVault(listOf(locked.path(), odd.path()), context)
        for (name in listOf("secret.txt", "secret-odd.txt")) {
            val (notification, intent) = question(FileJobErrorDialogActivity::class.java)
            assertTrue(intent.extras!!.getArgs<FileJobErrorDialogFragment.Args>().namesVaultFiles)
            val texts = notification.texts()
            assertTrue("$texts", string(R.string.file_job_vault_error_title) in texts)
            assertEquals(emptyList<String>(), texts.filter { "secret" in it })
            // Skip is the negative button.
            val message = answer(FileJobErrorDialogActivity::class.java, DialogInterface.BUTTON_NEGATIVE)
            assertTrue(message, "“$name”" in message)
        }
        awaitIdle()
    }

    /** The text editor opens a text of the vault with "Save", which the read-only vault then refuses. */
    @Test
    fun aRefusedSaveIntoTheVaultNamesTheFileOnlyInASecureDialog() {
        clearVault()
        runCatching { FileSystemProvider.installProvider(ContentFileSystemProvider) }
        val entry = Vault.store.add("/storage/emulated/0/secret.txt", "old".byteInputStream())
        // The editor receives its grant from an unlocked vault, before attempting the refused save.
        VaultSession.unlock {}
        try {
            val file = Paths.get(URI(VaultProvider.grant(entry).toString()))
            assertEquals("secret.txt", file.fileName.toString())

            FileJobService.write(file, "new".toByteArray(), context, null, null)
            val (notification, intent) = question(FileJobErrorDialogActivity::class.java)

            assertTrue(string(R.string.file_job_write_error_title) in notification.texts())
            assertEquals(emptyList<String>(), notification.texts().filter { "secret" in it })
            assertTrue(intent.extras!!.getArgs<FileJobErrorDialogFragment.Args>().namesVaultFiles)
            val message = answer(FileJobErrorDialogActivity::class.java, DialogInterface.BUTTON_NEGATIVE)
            assertTrue(message, "“secret.txt”" in message)
            awaitIdle()
            assertEquals("old", Vault.store.open(entry).use { it.readBytes().decodeToString() })
            clearVault()
        } finally {
            VaultSession.lock()
        }
    }

    /** Android takes the dialog down for its memory, then Ordo is opened from the launcher: the job must not wait forever. */
    @Test
    fun aQuestionThatAndroidTookDownIsAskedAgain() {
        BackgroundActivityStarter.initialize(RuntimeEnvironment.getApplication())
        val locked = file("src/a.txt")
        fs.beforeRead = { if (it == locked.path()) throw java8.nio.file.AccessDeniedException(it.toString()) }
        val target = dir("target")
        FileJobService.copy(listOf(locked.path()), target.path(), context)
        val (_, intent) = question(FileJobErrorDialogActivity::class.java)
        notificationManager.cancelAll()
        Robolectric.buildActivity(FileJobErrorDialogActivity::class.java, intent).setup().pause().stop().destroy()
        assertEquals(1, FileJobService.runningJobCount)

        mockkObject(BackgroundActivityStarter)
        every { BackgroundActivityStarter.isInForeground } returns true
        val home = Robolectric.buildActivity(Activity::class.java).setup()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        fun nextQuestion() = generateSequence { shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity }
            .single { it.component?.className == FileJobErrorDialogActivity::class.java.name }
        val dropped = nextQuestion() // No Activity created, hence no destruction callback either.
        home.pause().resume()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        val again = nextQuestion()
        val key = "me.zhanghai.android.files.extra.QUESTION_ID"
        assertEquals(intent.getIntExtra(key, 0), dropped.getIntExtra(key, -1))
        assertEquals(intent.getIntExtra(key, 0), again.getIntExtra(key, -1))
        Robolectric.buildActivity(FileJobErrorDialogActivity::class.java, again).setup()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertEquals(null, shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity)
        shadowOf(Looper.getMainLooper()).idle()
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        awaitIdle()

        // Answered: nothing is asked again.
        home.pause().resume()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertEquals(null, shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity)
        home.pause().stop().destroy()
        unmockkObject(BackgroundActivityStarter)
    }

    /** Opening a file, sharing or installing is no question: started once, never kept to be started again. */
    @Test
    fun onlyQuestionsOfOrdoAreKeptToBeAskedAgain() {
        val foreign = Intent(Intent.ACTION_VIEW).setClassName("com.example.viewer", "com.example.viewer.Main")
        val plain = Intent(context, FileJobErrorDialogActivity::class.java)
        val question = Intent(context, FileJobErrorDialogActivity::class.java)

        BackgroundActivityStarter.startActivity(foreign, "t", null, context, isQuestion = true)
        BackgroundActivityStarter.startActivity(plain, "t", null, context)
        BackgroundActivityStarter.startActivity(question, "t", null, context, isQuestion = true)

        val key = "me.zhanghai.android.files.extra.QUESTION_ID"
        assertEquals(false, foreign.hasExtra(key))
        assertEquals(false, plain.hasExtra(key))
        assertEquals(true, question.hasExtra(key))
        BackgroundActivityStarter.cancel(question)
    }
}

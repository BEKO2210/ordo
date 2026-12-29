/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import android.text.InputType
import android.content.ClipDescription
import me.zhanghai.android.files.app.clipboardManager
import me.zhanghai.android.files.app.defaultSharedPreferences
import me.zhanghai.android.files.util.copySensitiveText
import org.robolectric.shadows.ShadowToast
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import me.zhanghai.android.files.R
import me.zhanghai.android.files.testing.useRobolectricApplication
import org.junit.After
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "en")
class PasswordPreferenceTest {
    private var controller: ActivityController<PreferenceScreenHostActivity>? = null

    private val activity: PreferenceScreenHostActivity
        get() = controller!!.get()

    @After
    fun tearDown() {
        controller?.pause()?.stop()?.destroy()
    }

    private fun launch(): PasswordPreference {
        controller?.pause()?.stop()?.destroy()
        useRobolectricApplication()
        Settings.FTP_SERVER_PASSWORD.putValue("")
        Settings.FTP_SERVER_PASSWORD.awaitStored()
        controller = launchPreferenceScreen(R.xml.ftp_server)
        return hostOf(controller!!).findPreference(PASSWORD_KEY)!!
    }

    private fun assertEncrypted(password: String) {
        Settings.FTP_SERVER_PASSWORD.awaitStored()
        assertNull(defaultSharedPreferences.getString(PASSWORD_KEY, null))
        assertNull(activity.defaultPrefs().getString(PASSWORD_KEY, null))
        val reloaded = FtpPasswordSetting(defaultSharedPreferences)
        assertEquals(password, reloaded.getOrCreate { error("must not replace password") })
    }

    @Test
    fun credentialWindowsAndTheirDialogsAreSecure() {
        launch()
        activity.protectCredentials()
        val preference = hostOf(controller!!).findPreference<PasswordPreference>(PASSWORD_KEY)!!
        val dialog = clickForDialog(preference)
        val flag = android.view.WindowManager.LayoutParams.FLAG_SECURE
        assertTrue(activity.window.attributes.flags and flag != 0)
        assertTrue(dialog.window!!.attributes.flags and flag != 0)
    }

    @Test
    fun migrationPreservesAnExistingPasswordEvenWhenTheKeyIsTemporarilyUnavailable() {
        useRobolectricApplication()
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("old_ftp", 0)
        prefs.edit().putString(PASSWORD_KEY, "päss🔐").commit()
        val migrated = FtpPasswordSetting(prefs)
        assertEquals("päss🔐", migrated.getOrCreate { error("unexpected generation") })
        assertFalse(prefs.contains(PASSWORD_KEY))
        val keys = me.zhanghai.android.files.testing.FakeAndroidKeyStore.keys
        val key = keys.remove("ordo_ftp_password")!!
        val count = ShadowToast.shownToastCount()
        val sameProcess = FtpPasswordSetting(prefs)
        try {
            sameProcess.awaitStored()
            idleMain()
            assertEquals(count, ShadowToast.shownToastCount())
            assertNull(sameProcess.getOrCreate { error("unreadable is not empty") })
        } finally {
            keys["ordo_ftp_password"] = key
        }
        assertEquals("päss🔐", sameProcess.getOrCreate { error("unexpected generation") })
        idleMain()
        assertEquals("päss🔐", sameProcess.value)
        assertEquals("päss🔐", FtpPasswordSetting(prefs).getOrCreate { error("unexpected generation") })
    }

    @Test
    fun returningToFtpRetriesReadingThePasswordWithoutStartingTheServer() {
        useRobolectricApplication()
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("ftp_reopen", 0)
        FtpPasswordSetting(prefs).apply { putValue("recover-me"); awaitStored() }
        val keys = me.zhanghai.android.files.testing.FakeAndroidKeyStore.keys
        val old = keys.remove("ordo_ftp_password")!!
        val setting = FtpPasswordSetting(prefs)
        try {
            setting.awaitStored()
            idleMain()
            assertEquals("", setting.value)
        } finally {
            keys["ordo_ftp_password"] = old
        }
        val observer = androidx.lifecycle.Observer<String> { }
        setting.observeForever(observer)
        try {
            setting.awaitStored()
            idleMain()
            assertEquals("recover-me", setting.value)
        } finally {
            setting.removeObserver(observer)
        }
    }

    @Test
    fun onlyAnExplicitNewPasswordReplacesABrokenFtpKey() {
        useRobolectricApplication()
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("ftp_broken", 0)
        prefs.edit().putString(PASSWORD_KEY, "existing").commit()
        val keys = me.zhanghai.android.files.testing.FakeAndroidKeyStore.keys
        val bad = javax.crypto.spec.SecretKeySpec(ByteArray(7), "AES")
        keys["ordo_ftp_password"] = bad
        val count = ShadowToast.shownToastCount()
        val setting = FtpPasswordSetting(prefs)
        setting.awaitStored()
        idleMain()
        assertEquals(count, ShadowToast.shownToastCount())
        assertEquals("existing", prefs.getString(PASSWORD_KEY, null))
        assertSame(bad, keys["ordo_ftp_password"])
        setting.putValue("new-password")
        setting.awaitStored()
        assertFalse(prefs.contains(PASSWORD_KEY))
        assertTrue(prefs.contains("${PASSWORD_KEY}_encrypted"))
        assertEquals("new-password", FtpPasswordSetting(prefs).getOrCreate { error("lost password") })
    }

    @Test
    fun passwordCopyMarksTheClipboardAndNeverEchoesIt() {
        launch()
        clipboardManager.copySensitiveText("secret", activity)
        val clip = clipboardManager.primaryClip!!
        assertEquals("secret", clip.getItemAt(0).text)
        assertTrue(clip.description.extras!!.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
        assertFalse(ShadowToast.getTextOfLatestToast().toString().contains("secret"))
    }

    @Test
    fun summaryIsMaskedWhileThePasswordIsStored() {
        val preference = launch()
        assertSame(PasswordPreference.SimpleSummaryProvider, preference.summaryProvider)
        assertEquals(notSet(), preference.summary.toString())

        preference.setText("secret")
        idleMain()
        assertEquals(bullets("secret"), preference.summary.toString())
        assertEquals("secret", preference.text)
        assertEncrypted("secret")
    }

    @Test
    fun emptyNullLongAndUnicodePasswords() {
        val preference = launch()
        preference.setText("secret")
        preference.setText("")
        assertEquals(notSet(), preference.summary.toString())
        preference.setText(null)
        assertEquals(notSet(), preference.summary.toString())
        assertEquals("", preference.text.orEmpty())

        val longPassword = "p".repeat(300)
        preference.setText(longPassword)
        assertEquals(bullets(longPassword), preference.summary.toString())
        assertEncrypted(longPassword)

        val unicode = "pässwörd🔐"
        preference.setText(unicode)
        idleMain()
        assertEquals(bullets(unicode), preference.summary.toString())
        assertEquals(unicode, preference.text)
        assertEncrypted(unicode)
    }

    @Test
    fun dialogShowsThePasswordWhileTheSummaryStaysMasked() {
        val preference = launch()
        preference.setText("secret")
        idleMain()
        val dialog = clickForDialog(preference)
        val edit = dialog.findViewById<EditText>(android.R.id.edit)!!

        assertEquals("secret", edit.text.toString())
        assertEquals(
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            edit.inputType and InputType.TYPE_MASK_VARIATION
        )
        assertEquals(bullets("secret"), preference.summary.toString())

        edit.setText("next-secret")
        dialog.clickButton(AlertDialog.BUTTON_NEGATIVE)
        assertEquals("secret", preference.text)

        val confirmed = clickForDialog(preference)
        confirmed.editText().setText("")
        confirmed.clickButton(AlertDialog.BUTTON_POSITIVE)
        assertEquals(notSet(), preference.summary.toString())
    }

    @Test
    fun aPasswordShorterThanEightCharactersIsRefusedInline() {
        val preference = launch()
        preference.setText("secret12")
        idleMain()
        val dialog = clickForDialog(preference)
        val edit = dialog.editText()
        val ok = dialog.getButton(AlertDialog.BUTTON_POSITIVE)!!

        edit.setText("short")
        idleMain()
        assertEquals(activity.getString(R.string.backup_password_short_error), edit.error?.toString())
        assertFalse(ok.isEnabled)
        // Even a forced OK keeps the old password.
        assertFalse(preference.callChangeListener("short"))
        assertEquals("secret12", preference.text)

        edit.setText("long-enough")
        idleMain()
        assertNull(edit.error)
        assertTrue(ok.isEnabled)
        dialog.clickButton(AlertDialog.BUTTON_POSITIVE)
        assertEquals("long-enough", preference.text)
        // Empty still means "make one when the server starts".
        assertTrue(PasswordPreference.isAcceptable(""))
        assertFalse(PasswordPreference.isAcceptable("🔐🔐🔐🔐"))
    }

    @Test
    fun providerMasksTextEvenWhenThePreferenceWasNotInflated() {
        launch()
        val preference = PasswordPreference(activity)
        preference.key = "password_direct"
        hostOf(controller!!).preferenceScreen.addPreference(preference)
        assertNull(preference.summaryProvider)

        preference.setText("secret")
        assertEquals(
            bullets("secret"),
            PasswordPreference.SimpleSummaryProvider.provideSummary(preference).toString()
        )
        preference.setText("")
        assertEquals(
            notSet(),
            PasswordPreference.SimpleSummaryProvider.provideSummary(preference).toString()
        )
    }

    @Test
    fun rotationAndProcessDeathKeepThePasswordMasked() {
        val preference = launch()
        preference.setText("secret")
        idleMain()

        controller!!.rotate()
        val rotated = hostOf(controller!!).findPreference<PasswordPreference>(PASSWORD_KEY)!!
        assertEquals("secret", rotated.text)
        assertEquals(bullets("secret"), rotated.summary.toString())

        controller = relaunchFromSavedState(controller!!)
        val restored = hostOf(controller!!).findPreference<PasswordPreference>(PASSWORD_KEY)!!
        assertEquals("secret", restored.text)
        assertEncrypted("secret")
    }

    @Test
    fun allConstructorsLeaveTheProviderUnsetUntilXmlAsksForIt() {
        launch()
        listOf(
            PasswordPreference(activity),
            PasswordPreference(activity, null),
            PasswordPreference(activity, null, 0),
            PasswordPreference(activity, null, 0, 0)
        ).forEach { preference ->
            assertNull(preference.summaryProvider)
        }
    }

    private fun notSet(): String = activity.getString(androidx.preference.R.string.not_set)

    private fun bullets(text: String): String = "\u2022".repeat(text.length)

    companion object {
        private const val PASSWORD_KEY = "key_ftp_server_password"
    }
}

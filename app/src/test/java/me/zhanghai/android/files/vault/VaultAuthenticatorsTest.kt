/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package me.zhanghai.android.files.vault

import android.os.Build
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
class VaultAuthenticatorsTest {
    @Test
    fun strongBiometricsOrTheScreenLockWhereverTheLibraryAllowsIt() {
        val real = Build.VERSION.SDK_INT
        try {
            for (sdk in 24..36) {
                ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", sdk)
                // androidx.biometric throws on a combination this API level does not support.
                BiometricPrompt.PromptInfo.Builder().setTitle("t")
                    .setAllowedAuthenticators(vaultAuthenticators(sdk)).build()
                if (sdk != 28 && sdk != 29) {
                    assertEquals("API $sdk", BIOMETRIC_STRONG or DEVICE_CREDENTIAL, vaultAuthenticators(sdk))
                }
            }
        } finally {
            ReflectionHelpers.setStaticField(Build.VERSION::class.java, "SDK_INT", real)
        }
    }
}

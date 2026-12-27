/*
 * Copyright (c) 2026 Ordo contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.testing

import io.mockk.every
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import me.zhanghai.android.files.provider.common.partFileJournal
import me.zhanghai.android.files.provider.common.replaceJournal
import org.junit.rules.ExternalResource

/** The journals live in app storage, which a test without Ordo's application does not have. */
class NoJournal : ExternalResource() {
    override fun before() {
        mockkStatic(FILE)
        every { partFileJournal } returns null
        every { replaceJournal } returns null
    }

    override fun after() = unmockkStatic(FILE)

    private companion object {
        const val FILE = "me.zhanghai.android.files.provider.common.PartFileJournalKt"
    }
}

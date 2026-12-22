package me.zhanghai.android.files.ai

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class CommandNetTimeTest {
    private fun from(text: String, today: LocalDate) =
        CommandNet.parseTime(CommandNet.Work(text), today, today.atTime(12, 0)).first

    @Test
    fun lastMonthsKeepTheDayAtTheEndOfAMonth() {
        assertEquals("2026-10-30", from("dateien der letzten 2 monate", LocalDate.of(2026, 12, 30)).take(10))
        assertEquals("2026-10-31", from("files from the last 2 months", LocalDate.of(2026, 12, 31)).take(10))
    }

    @Test
    fun lastMonthsClampToAShorterMonth() {
        assertEquals("2026-02-28", from("files from the last 3 months", LocalDate.of(2026, 5, 31)).take(10))
    }
}

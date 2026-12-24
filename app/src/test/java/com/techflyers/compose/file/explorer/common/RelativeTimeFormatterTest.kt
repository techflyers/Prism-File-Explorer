package com.techflyers.compose.file.explorer.common

import org.junit.Assert.assertEquals
import org.junit.Test

class RelativeTimeFormatterTest {

    private val now = 1_700_000_000_000L

    @Test
    fun formatsRecentMinutesHoursDaysWeeksMonthsYears() {
        assertEquals("", formatRelativeTime(0L, now))
        assertEquals("Just now", formatRelativeTime(now - 10_000L, now))
        assertEquals("1 min ago", formatRelativeTime(now - 60_000L, now))
        assertEquals("5 mins ago", formatRelativeTime(now - 5 * 60_000L, now))
        assertEquals("1 hr ago", formatRelativeTime(now - 3_600_000L, now))
        assertEquals("5 hrs ago", formatRelativeTime(now - 5 * 3_600_000L, now))
        assertEquals("1 day ago", formatRelativeTime(now - 86_400_000L, now))
        assertEquals("2 days ago", formatRelativeTime(now - 2 * 86_400_000L, now))
        assertEquals("1 wk ago", formatRelativeTime(now - 7 * 86_400_000L, now))
        assertEquals("3 wks ago", formatRelativeTime(now - 21 * 86_400_000L, now))
        assertEquals("1 mo ago", formatRelativeTime(now - 30 * 86_400_000L, now))
        assertEquals("4 mos ago", formatRelativeTime(now - 120 * 86_400_000L, now))
        assertEquals("1 yr ago", formatRelativeTime(now - 365 * 86_400_000L, now))
        assertEquals("2 yrs ago", formatRelativeTime(now - 730 * 86_400_000L, now))
    }

    @Test
    fun fallsBackForFutureTimestamps() {
        assertEquals("FALLBACK", formatRelativeTime(now + 120_000L, now) { "FALLBACK" })
    }
}

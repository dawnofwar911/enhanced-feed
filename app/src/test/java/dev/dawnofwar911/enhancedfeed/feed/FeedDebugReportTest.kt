package dev.dawnofwar911.enhancedfeed.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedDebugReportTest {
    @Test
    fun shortHeaderIsSentWhole() {
        assertEquals("diagnostics\n", FeedDebugReport.summary("diagnostics\n"))
    }

    @Test
    fun longHeaderIsCappedForTheIntent() {
        val s = FeedDebugReport.summary("x".repeat(50_000), maxChars = 1_000)
        assertTrue(s.length < 1_100)
        assertTrue(s.endsWith("(full report in the attached file)\n"))
    }
}

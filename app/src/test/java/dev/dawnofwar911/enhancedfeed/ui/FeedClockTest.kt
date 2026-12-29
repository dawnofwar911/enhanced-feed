package dev.dawnofwar911.enhancedfeed.ui

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedClockTest {
    @Test
    fun ticksJustAfterMidnight() {
        val now = LocalDateTime.of(2026, 12, 31, 23, 59, 30)
        val ms = FeedClock.millisUntilNextHour(now)
        assertEquals(31_000L, ms)
        assertEquals(1, now.plusNanos(ms * 1_000_000).toLocalDate().dayOfMonth)
    }

    @Test
    fun onTheHourWaitsAWholeHour() {
        assertEquals(3_601_000L, FeedClock.millisUntilNextHour(LocalDateTime.of(2026, 6, 1, 11, 0, 0)))
    }

    @Test
    fun alwaysPositiveAndAtMostAnHour() {
        var t = LocalDateTime.of(2026, 3, 29, 0, 0)
        repeat(500) {
            val ms = FeedClock.millisUntilNextHour(t)
            assertTrue(ms in 1_000L..3_601_000L)
            t = t.plusSeconds(173)
        }
    }
}

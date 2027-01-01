/*
 * Copyright (C) 2027 dawnofwar911
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.dawnofwar911.enhancedfeed.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class PictureHealthTest {

    @Test
    fun backoffDoublesUpToItsCapAndASuccessClearsIt() {
        val b = PictureHealth.Backoff(baseMs = 1_000L, maxMs = 5_000L)
        assertTrue(b.due("a", 0L))
        assertEquals(1_000L, b.fail("a", 0L))
        assertFalse(b.due("a", 999L))
        assertTrue(b.due("a", 1_000L))
        assertEquals(2_000L, b.fail("a", 1_000L))
        assertFalse(b.due("a", 2_999L))
        assertEquals(3_000L, b.retryAt("a", 2_000L))
        assertEquals(4_000L, b.fail("a", 3_000L))
        // Never longer than the cap, and never final.
        assertEquals(5_000L, b.fail("a", 7_000L))
        assertEquals(5_000L, b.fail("a", 12_000L))
        assertTrue(b.due("a", 17_000L))
        b.clear("a")
        assertTrue(b.due("a", 17_001L))
        assertEquals(1_000L, b.fail("a", 20_000L))
    }

    @Test
    fun backoffSurvivesARestart() {
        val b = PictureHealth.Backoff(1_000L, 10_000L)
        b.fail("a", 0L)
        b.fail("a", 1_000L)
        val restored = PictureHealth.Backoff(1_000L, 10_000L).apply { fromJson(b.toJson()) }
        assertFalse(restored.due("a", 2_500L))
        assertTrue(restored.due("a", 3_000L))
    }

    @Test
    fun statsKeepCountsForTheSameBuildOnly() {
        val s = PictureHealth.Stats(since = 100L, build = 7)
        s.googleOk(200L)
        s.googleFailed(300L, "IOException: no signature on the article page")
        s.skipped(PictureHealth.Skip.PAUSED)
        s.skipped(PictureHealth.Skip.PAUSED)
        s.pageFound()
        s.feedRefused(400L, 429)
        val same = PictureHealth.Stats().apply { fromJson(s.toJson(), currentBuild = 7) }
        assertEquals(1, same.googleOk)
        assertEquals(1, same.googleFailed)
        assertEquals(2, same.skipped[PictureHealth.Skip.PAUSED])
        assertEquals(1, same.feedsRefused)
        assertEquals("Google News feed: HTTP 429", same.lastError)
        val other = PictureHealth.Stats().apply { fromJson(s.toJson(), currentBuild = 8) }
        assertEquals(0, other.googleOk)
        val junk = PictureHealth.Stats().apply { fromJson("not json", currentBuild = 7) }
        assertEquals(0, junk.googleOk)
    }

    @Test
    fun linesAlwaysSaySomethingEvenWhenEveryLookupWasSkipped() {
        val s = PictureHealth.Stats(since = 0L, build = 1)
        s.skipped(PictureHealth.Skip.PAUSED)
        s.skipped(PictureHealth.Skip.BACKOFF)
        val lines = PictureHealth.lines(
            s,
            PictureHealth.Coverage(cards = 10, withPicture = 2, noPicture = 8, google = 7),
            PictureHealth.Lane(pausedUntil = Long.MAX_VALUE, perHour = 30, queuedForLater = 4),
            now = 0L,
        )
        assertEquals(6, lines.size)
        assertTrue(lines.all { it.startsWith("pictures") })
        assertTrue(lines[0].contains("10 cards, 2 with a picture, 8 without"))
        assertTrue(lines[1].contains("skipped: Google refusing (paused) 1, earlier failure, waiting to retry 1"))
        assertTrue(lines[2].contains("paused until"))
        assertTrue(lines[3].startsWith("pictures queued for later: 4 stories"))
        assertTrue(lines.last().endsWith("none"))
    }

    @Test
    fun reasonsKeepOnlyTheHostOfAUrl() {
        val r = PictureHealth.reason(IOException("failed https://www.example.com/news/some-story?q=secret"))
        assertEquals("IOException: failed www.example.com", r)
    }
}

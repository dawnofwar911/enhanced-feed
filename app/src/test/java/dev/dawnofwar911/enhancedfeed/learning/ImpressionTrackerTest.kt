/*
 * Copyright (C) 2026 dawnofwar911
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
package dev.dawnofwar911.enhancedfeed.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ImpressionTrackerTest {

    @Test fun seenForASecondThenScrolledPastCounts() {
        val t = ImpressionTracker()
        assertTrue(t.update(setOf("a", "b"), 0).isEmpty())
        // b flicks past in 400 ms: not seen; a stays 1.5 s
        assertTrue(t.update(setOf("a"), 400).isEmpty())
        assertEquals(listOf("a"), t.update(setOf("c"), 1_500))
        // Each story once per session
        t.update(setOf("a", "c"), 2_000)
        assertTrue(t.update(emptySet(), 4_000).let { it == listOf("c") })
    }

    @Test fun openedStoriesAreNeverSkips() {
        val t = ImpressionTracker()
        t.update(setOf("a"), 0)
        t.opened("a")
        assertTrue(t.update(emptySet(), 5_000).isEmpty())
        // Opening a story closes the feed; coming back and scrolling past it is still no skip
        t.endSession()
        t.update(setOf("a"), 6_000)
        assertTrue(t.update(emptySet(), 9_000).isEmpty())
    }

    @Test fun penaltyNeedsRepeatsAndIsCappedPerSession() {
        val t = ImpressionTracker(repeatsNeeded = 2, penaltiesPerSession = 3)
        assertTrue(t.penalise(1, listOf("t:a")).isEmpty())
        assertEquals(setOf("t:a", "e:x"), t.penalise(2, listOf("t:a", "e:x")))
        // A key is nudged once per session
        assertEquals(setOf("e:y"), t.penalise(2, listOf("t:a", "e:y")))
        assertTrue(t.penalise(3, listOf("t:a")).isEmpty())
        assertEquals(setOf("t:b"), t.penalise(5, listOf("t:b")))
        // Budget of 3 spent: a fast scroll past everything punishes no more
        assertEquals(0, t.penaltiesLeft)
        assertTrue(t.penalise(9, listOf("t:c")).isEmpty())
        t.endSession()
        assertEquals(setOf("t:c"), t.penalise(9, listOf("t:c")))
    }

    @Test fun fastScrollThroughTheFeedCountsNothing() {
        val t = ImpressionTracker()
        var now = 0L
        val passed = ArrayList<String>()
        for (i in 0 until 50) {
            passed += t.update(setOf("s$i", "s${i + 1}"), now)
            now += 300
        }
        passed += t.update(emptySet(), now)
        assertTrue(passed.isEmpty())
    }

    @Test fun closingTheFeedIsNotScrollingPast() {
        val t = ImpressionTracker()
        t.update(setOf("a"), 0)
        t.endSession()
        assertTrue(t.update(emptySet(), 10_000).isEmpty())
    }

    @Test
    fun aCardOnScreenForASecondCountsOncePerView() {
        val t = ImpressionTracker()
        t.update(setOf("a", "b"), 0L)
        assertTrue(t.takeShown(500L).isEmpty())
        // Sitting still: nothing scrolled, but a and b have been on screen for a second.
        assertEquals(setOf("a", "b"), t.takeShown(1_100L).toSet())
        assertTrue(t.takeShown(5_000L).isEmpty())
        // c flashed past (under a second): not seen. d stayed a second, then scrolled off.
        t.update(setOf("c", "d"), 6_000L)
        t.update(setOf("d"), 6_300L)
        t.update(emptySet(), 7_200L)
        assertEquals(listOf("d"), t.takeShown(7_200L))
        // A refresh is a new view: a counts again once on screen for a second.
        t.newView()
        t.update(setOf("a"), 8_000L)
        assertEquals(listOf("a"), t.takeShown(9_000L))
    }

    @Test
    fun anOpenedStoryIsNotCountedAsShownAgain() {
        val t = ImpressionTracker()
        t.opened("a")
        t.update(setOf("a"), 0L)
        assertTrue(t.takeShown(2_000L).isEmpty())
    }
}

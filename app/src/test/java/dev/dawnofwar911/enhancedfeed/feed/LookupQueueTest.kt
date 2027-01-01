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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LookupQueueTest {

    @Test
    fun onScreenCardsGoFirstThenTheNextOnesDown() {
        val q = LookupQueue(maxPending = 10)
        q.viewport(firstVisible = 4, lastVisible = 6)
        q.add("far", 12)
        q.add("next", 7)
        q.add("visible", 5)
        assertEquals("visible", q.next().key)
        assertEquals("next", q.next().key)
        assertEquals("far", q.next().key)
        assertNull(q.next().key)
    }

    @Test
    fun aCardOnScreenBeatsTheLookAhead() {
        val q = LookupQueue(maxPending = 10)
        q.viewport(0, 2)
        q.add("ahead", 3)
        q.add("card", LookupQueue.ON_SCREEN)
        assertEquals("card", q.next().key)
    }

    @Test
    fun scrolledPastStoriesAreDroppedNotLookedUp() {
        val q = LookupQueue(maxPending = 10)
        q.viewport(0, 2)
        q.add("old", 1)
        q.add("new", 9)
        q.viewport(8, 10)
        val n = q.next()
        assertEquals("new", n.key)
        assertEquals(listOf("old"), n.dropped)
        assertEquals(0, q.size)
    }

    @Test
    fun whenFullANearerStoryPushesOutTheFarthestAndAFartherOneIsTurnedAway() {
        val q = LookupQueue(maxPending = 2)
        q.viewport(0, 1)
        assertNotNull(q.add("a", 3))
        assertNotNull(q.add("b", 8))
        val added = q.add("c", 0)
        assertNotNull(added)
        assertEquals(listOf("b"), added!!.evicted)
        assertNull(q.add("d", 20))
        assertTrue("a" in q && "c" in q)
        assertFalse("b" in q)
    }

    @Test
    fun aStoryWaitsUntilItsLastHolderLetsGo() {
        val q = LookupQueue(maxPending = 5)
        val first = q.add("s", 3)!!
        val second = q.add("s", LookupQueue.ON_SCREEN)!!
        assertEquals(1, q.size)
        assertFalse(q.release("s", second.token))
        assertTrue("s" in q)
        assertTrue(q.release("s", first.token))
        assertFalse("s" in q)
    }

    @Test
    fun aSecondHolderMovesTheStoryUpTheQueue() {
        val q = LookupQueue(maxPending = 5)
        q.viewport(0, 1)
        q.add("x", 5)
        q.add("y", 9)
        q.add("y", LookupQueue.ON_SCREEN)
        assertEquals("y", q.next().key)
    }

    @Test
    fun clearSaysWhoWasWaiting() {
        val q = LookupQueue(maxPending = 5)
        q.add("a", 1)
        q.add("b", 2)
        assertEquals(setOf("a", "b"), q.clear().toSet())
        assertEquals(0, q.size)
    }
}

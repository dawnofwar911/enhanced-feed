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

/** Once the feed is on screen its cards never change under you ([FeedViewLock]). */
class FeedViewLockTest {
    private val keep = 10 * 60_000L

    private fun item(id: String) = FeedItem(
        id = id, sourceId = "src", topic = "News", title = "Headline $id about something", link = "https://example.com/$id",
        publisher = "Outlet", publisherSite = null, publishedAt = 1_800_000_000_000L, imageUrl = null, fromGoogleNews = false,
    )

    private fun cards(vararg ids: String) = ids.map { FeedCluster(item(it)) }

    @Test fun aRepeatedOpenChangesNothing() {
        val lock = FeedViewLock(keep)
        assertTrue(lock.shown(1_000))
        // The launcher reported "opened" twice (05:53:14.752 and 05:53:15.902).
        assertFalse(lock.shown(2_150))
        assertEquals(1, lock.openCallsCoalesced)
        assertTrue(lock.locked)
    }

    @Test fun oneBackgroundRefreshPerViewAndOverlappingTriggersMerge() {
        val lock = FeedViewLock(keep)
        lock.shown(0)
        assertEquals(FeedViewLock.Refresh.START, lock.refresh(user = false, inFlight = false, stale = true))
        // The open, the timer and a pull while it runs: merged into it; the pull shows its result.
        assertEquals(FeedViewLock.Refresh.COALESCE, lock.refresh(user = false, inFlight = true, stale = true))
        assertEquals(FeedViewLock.Refresh.COALESCE, lock.refresh(user = true, inFlight = true, stale = false))
        assertTrue(lock.userWaiting)
        // Done, but still stale (say it failed): no second background refresh in this view.
        assertEquals(FeedViewLock.Refresh.SKIP, lock.refresh(user = false, inFlight = false, stale = true))
        assertEquals(3, lock.refreshesCoalesced)
        // A pull is always yours.
        assertEquals(FeedViewLock.Refresh.START, lock.refresh(user = true, inFlight = false, stale = false))
    }

    @Test fun aRefreshDuringTheViewKeepsTheVisibleCardsAndTheirOrder() {
        val lock = FeedViewLock(keep)
        lock.shown(0)
        val onScreen = cards("a", "b", "c", "d", "e")
        // The refresh brought 352 new stories and re-ranked everything (seen cards went down).
        val ranked = cards("n1", "n2", "d", "c", "n3", "a", "e", "b")
        val held = lock.hold(onScreen, ranked, setOf("n1", "n2", "n3")) { true }
        assertEquals(listOf("a", "b", "c", "d", "e"), held.items.map { it.id })
        assertTrue(held.newStories)
        assertEquals(1, lock.rebuildsDeferred)
        // A re-rank of the same stories (the learning, what you've seen) moves nothing and offers nothing.
        val same = lock.hold(onScreen, cards("e", "d", "c", "b", "a"), emptySet()) { true }
        assertEquals(listOf("a", "b", "c", "d", "e"), same.items.map { it.id })
        assertFalse(same.newStories)
        // Only a card you hid goes; the others keep their places.
        val hidden = lock.hold(onScreen, ranked, emptySet()) { it.id != "c" }
        assertEquals(listOf("a", "b", "d", "e"), hidden.items.map { it.id })
    }

    @Test fun theNextViewIsBuiltOutOfSightAfterALongTimeAway() {
        val lock = FeedViewLock(keep)
        lock.shown(0)
        lock.hidden(1_000)
        // Back within the keep time (a story tab): the same view.
        assertFalse(lock.newViewDue(1_000 + keep - 1))
        assertTrue(lock.shown(5_000))
        lock.hidden(6_000)
        assertTrue(lock.newViewDue(6_000 + keep))
        lock.startNewView()
        assertFalse(lock.locked)
        assertFalse(lock.refreshedThisView)
        // The next open locks it again, with a refresh allowed.
        assertTrue(lock.shown(6_000 + keep + 10))
        assertTrue(lock.locked)
        assertEquals(FeedViewLock.Refresh.START, lock.refresh(user = false, inFlight = false, stale = true))
        // Never rebuilt while it shows.
        lock.startNewView()
        assertTrue(lock.locked)
    }
}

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

import dev.dawnofwar911.enhancedfeed.feed.FeedPrefetch.Conditions
import dev.dawnofwar911.enhancedfeed.feed.FeedPrefetch.Decision
import dev.dawnofwar911.enhancedfeed.feed.FeedPrefetch.Trigger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The background refresh's rules and its stored view ([FeedPrefetch]). */
class FeedPrefetchTest {
    private val now = 1_800_000_000_000L
    private val min = 60_000L

    private fun item(id: String) = FeedItem(
        id = id, sourceId = "src", topic = "News", title = "Headline $id about something", link = "https://example.com/$id",
        publisher = "Outlet", publisherSite = null, publishedAt = now, imageUrl = null, fromGoogleNews = false,
    )

    @Test fun decidesWhenABackgroundRefreshRuns() {
        val idle = Conditions(now = now, lastFetchAt = now - 3 * 60 * min)
        val rows = listOf(
            Triple(Trigger.PERIODIC, idle, Decision.RUN),
            Triple(Trigger.PERIODIC, idle.copy(lastFetchAt = 0L), Decision.RUN),
            // A pull 10 minutes ago: this turn is skipped.
            Triple(Trigger.PERIODIC, idle.copy(lastFetchAt = now - 10 * min), Decision.FRESH),
            // Never while the feed shows, whatever the trigger.
            Triple(Trigger.PERIODIC, idle.copy(visible = true), Decision.VISIBLE),
            Triple(Trigger.SOURCES, idle.copy(visible = true), Decision.VISIBLE),
            Triple(Trigger.UNLOCK, idle.copy(visible = true), Decision.VISIBLE),
            Triple(Trigger.PERIODIC, idle.copy(batteryLow = true), Decision.BATTERY),
            Triple(Trigger.PERIODIC, idle.copy(powerSave = true), Decision.BATTERY),
            Triple(Trigger.PERIODIC, idle.copy(dataSaver = true), Decision.DATA_SAVER),
            Triple(Trigger.PERIODIC, idle.copy(hasSources = false), Decision.NO_SOURCES),
            // Sources changed: fetched even right after another fetch.
            Triple(Trigger.SOURCES, idle.copy(lastFetchAt = now - min), Decision.RUN),
            Triple(Trigger.UNLOCK, idle, Decision.RUN),
            Triple(Trigger.UNLOCK, idle.copy(lastFetchAt = now - 20 * min), Decision.FRESH),
        )
        for ((trigger, c, expected) in rows) assertEquals("$trigger $c", expected, FeedPrefetch.decide(trigger, c))
        // Only a change of sources made while the feed showed asks again later.
        assertTrue(FeedPrefetch.retryLater(Trigger.SOURCES, Decision.VISIBLE))
        assertFalse(FeedPrefetch.retryLater(Trigger.PERIODIC, Decision.VISIBLE))
        assertFalse(FeedPrefetch.retryLater(Trigger.SOURCES, Decision.BATTERY))
    }

    @Test fun anUnlockFetchesOnlyWhenTheLastFetchIsOlderThanHalfAnHourAndAtMostEveryHalfHour() {
        // (last fetch, last unlock that asked) -> due
        val rows = listOf(
            Triple(0L, 0L, true),
            Triple(now - 31 * min, 0L, true),
            Triple(now - 29 * min, 0L, false),
            Triple(now - 2 * 60 * min, now - 5 * min, false),
            Triple(now - 2 * 60 * min, now - 31 * min, true),
            // A clock set back (times in the future) doesn't block it for good.
            Triple(now + 60 * min, 0L, true),
        )
        for ((fetch, unlock, due) in rows) assertEquals("$fetch $unlock", due, FeedPrefetch.unlockDue(now, fetch, unlock))
    }

    @Test fun theStoredViewComesBackAsItWasRankedFromTheCachedStories() {
        val byId = listOf("a", "a2", "b", "c", "t1", "t2", "sp").associateWith { item(it) }
        val view = listOf(
            FeedCluster(byId.getValue("t1"), others = listOf(byId.getValue("t2")), topStories = true, spares = listOf(byId.getValue("sp"))),
            FeedCluster(byId.getValue("a"), others = listOf(byId.getValue("a2")), exploring = "Because you read", related = "Formula 1"),
            FeedCluster(byId.getValue("b")),
            FeedCluster(byId.getValue("c")),
        )
        val json = FeedPrefetch.encodeView(view, setOf("c"), now)
        val back = FeedPrefetch.decodeView(json, byId)!!
        assertEquals(view, back.items)
        assertEquals(setOf("c"), back.seenIds)
        assertEquals(now, back.storedAt)
        // Stories gone from the cache: their cards (or their place in a card) go, the rest keeps its order.
        val partial = FeedPrefetch.decodeView(json, byId - "b" - "a2" - "c")!!
        assertEquals(listOf("t1", "a"), partial.items.map { it.id })
        assertEquals(listOf("a"), partial.items[1].items.map { it.id })
        assertTrue(partial.seenIds.isEmpty())
        // Nothing usable: the feed ranks the cache instead.
        assertNull(FeedPrefetch.decodeView(json, emptyMap()))
        assertNull(FeedPrefetch.decodeView("not json", byId))
        assertNull(FeedPrefetch.decodeView(null, byId))
    }
}

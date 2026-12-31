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


package dev.dawnofwar911.enhancedfeed.feed

import dev.dawnofwar911.enhancedfeed.learning.ImpressionTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedFreshnessTest {
    private val hour = 60 * 60_000L
    private val now = 1_800_000_000_000L

    private fun item(id: String, hoursAgo: Double = 1.0) = FeedItem(
        id = id,
        sourceId = "src",
        topic = "News",
        title = "Headline $id",
        link = "https://example.com/$id",
        publisher = "Outlet $id",
        publisherSite = null,
        publishedAt = now - (hoursAgo * hour).toLong(),
        imageUrl = "https://example.com/$id.jpg",
        fromGoogleNews = false,
    )

    private fun card(vararg items: FeedItem) = FeedCluster(items.first(), items.drop(1))
    private fun cards(vararg ids: String) = ids.map { card(item(it)) }
    private fun ids(list: List<FeedCluster>) = list.map { it.id }
    private fun seen(vararg ids: String, at: Long = now - hour, times: Int = 1) =
        (1..times).fold(SeenStories()) { s, _ -> s.recordImpressions(ids.map { listOf(it) }, at) }

    @Test
    fun withNothingSeenTheRankerOrderStands() {
        val ranked = cards("a", "b", "c")
        val result = FeedFreshness.order(ranked, SeenStories())
        assertEquals(listOf("a", "b", "c"), ids(result.items))
        assertTrue(result.seenIds.isEmpty())
    }

    @Test
    fun neverSeenStoriesComeFirstAndSeenOnesGoBelowTheDivider() {
        // The ranker still puts yesterday's top stories a and b first: a refresh used to show them again.
        val ranked = cards("a", "b", "c", "d")
        val result = FeedFreshness.order(ranked, seen("a", "b"))
        assertEquals(listOf("c", "d", "a", "b"), ids(result.items))
        assertEquals(setOf("a", "b"), result.seenIds)
        assertEquals(2, result.freshCount)
        assertEquals(2, SeenDivider.at(result.items, result.seenIds))
    }

    @Test
    fun seenCardsWithFewerImpressionsComeFirstThenTheRankerOrder() {
        val ranked = cards("a", "b", "c", "n")
        val s = seen("a", times = 2).recordImpressions(listOf(listOf("b"), listOf("c")), now - hour)
        assertEquals(listOf("n", "b", "c", "a"), ids(FeedFreshness.order(ranked, s).items))
    }

    @Test
    fun openedStoriesLeaveTheFeed() {
        val ranked = listOf(card(item("a"), item("a2")), card(item("b")), card(item("c")))
        // Opening the second outlet's story of a card counts for the whole card.
        val s = SeenStories().recordOpened(listOf("a2"), now - hour)
        assertEquals(listOf("b", "c"), ids(FeedFreshness.order(ranked, s).items))
    }

    @Test
    fun aMajorUpdateBringsAnOpenedCardBackAsNew() {
        val s = SeenStories().recordOpened(listOf("a"), now - 3 * hour)
        val one = listOf(card(item("a", 4.0), item("x", 1.0)))
        assertEquals(FeedFreshness.Kind.OPENED, FeedFreshness.classify(one.first(), s))
        val two = card(item("a", 4.0), item("x", 1.0), item("y", 0.5))
        assertEquals(FeedFreshness.Kind.UPDATED, FeedFreshness.classify(two, s))
        assertTrue(FeedFreshness.order(listOf(two), s).seenIds.isEmpty())
    }

    @Test
    fun storiesPublishedBeforeYouSawTheCardAreNotAnUpdate() {
        // b and c were already in the card (lower down) when you saw it.
        val s = seen("a", at = now - hour)
        val c = card(item("a", 5.0), item("b", 3.0), item("c", 2.0))
        assertEquals(FeedFreshness.Kind.SEEN, FeedFreshness.classify(c, s))
    }

    @Test
    fun afterThreeImpressionsACardDropsUnlessTheFeedWouldBeTooShort() {
        val fresh = (1..40).map { "n$it" }
        val ranked = cards("worn") + fresh.map { card(item(it)) }
        val s = seen("worn", times = FeedFreshness.DROP_AFTER)
        assertTrue("worn" !in ids(FeedFreshness.order(ranked, s).items))
        // Nothing new at all: worn cards fill in at the end rather than leaving the feed empty.
        val quiet = FeedFreshness.order(cards("worn", "a"), s.recordImpressions(listOf(listOf("a")), now - hour))
        assertEquals(listOf("a", "worn"), ids(quiet.items))
        assertEquals(0, SeenDivider.at(quiet.items, quiet.seenIds))
    }

    @Test
    fun onlyAFewSeenCardsStayBelowLotsOfNewOnes() {
        val newIds = (1..40).map { "n$it" }
        val seenIds = (1..30).map { "s$it" }
        val ranked = seenIds.map { card(item(it)) } + newIds.map { card(item(it)) }
        val result = FeedFreshness.order(ranked, seen(*seenIds.toTypedArray()))
        assertEquals(40, result.freshCount)
        assertEquals(FeedFreshness.SEEN_TAIL_MIN, result.seenIds.size)
        // Little new: seen cards fill the feed up to MIN_CARDS.
        val few = FeedFreshness.order(seenIds.map { card(item(it)) } + cards("n1", "n2"), seen(*seenIds.toTypedArray()))
        assertEquals(FeedFreshness.MIN_CARDS, few.items.size)
    }

    @Test
    fun noDividerWhenNothingShownWasSeen() {
        assertNull(SeenDivider.at(cards("a", "b"), setOf("z")))
        assertEquals(0, SeenDivider.rowsBefore(cards("a", "b"), setOf("z"), 1))
        assertEquals(1, SeenDivider.rowsBefore(cards("a", "b"), setOf("b"), 1))
        assertEquals(0, SeenDivider.rowsBefore(cards("a", "b"), setOf("b"), 0))
    }

    @Test
    fun seenStateExpiresAfter48HoursAndIsCapped() {
        val s = seen("old", at = now - SeenStories.EXPIRY_MS - 1).recordImpressions(listOf(listOf("new")), now)
        assertEquals(setOf("new"), s.entries.keys)
        val many = SeenStories().recordImpressions((1..SeenStories.MAX_ENTRIES + 50).map { listOf("s$it") }, now)
        assertEquals(SeenStories.MAX_ENTRIES, many.entries.size)
        assertTrue("s${SeenStories.MAX_ENTRIES + 50}" in many.entries)
    }

    @Test
    fun seenStateSurvivesEncodeAndDecode() {
        val s = seen("a", "b", times = 2).recordOpened(listOf("c"), now - hour)
        val back = SeenStories.decode(s.encode(), now)
        assertEquals(s.entries, back.entries)
        assertEquals(SeenStories(), SeenStories.decode("garbage\nx\t1\n", now))
        assertTrue(SeenStories.decode(s.encode(), now + SeenStories.EXPIRY_MS + hour).entries.isEmpty())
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

package dev.dawnofwar911.enhancedfeed.feed

import dev.dawnofwar911.enhancedfeed.learning.ImpressionTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PendingStoriesTest {
    private val hour = 60 * 60_000L
    private val now = 1_800_000_000_000L

    private fun item(id: String, title: String = "Headline $id", hoursAgo: Double = 1.0, publisher: String = "Outlet $id") = FeedItem(
        id = id,
        sourceId = "src",
        topic = "News",
        title = title,
        link = "https://example.com/$id",
        publisher = publisher,
        publisherSite = null,
        publishedAt = now - (hoursAgo * hour).toLong(),
        imageUrl = "https://example.com/$id.jpg",
        fromGoogleNews = false,
    )

    private fun card(vararg items: FeedItem) = FeedCluster(items.first(), items.drop(1))

    private val old = listOf(item("a"), item("b"), item("c"), item("d"))

    @Test
    fun aRefreshOfTheSameStoriesHasNothingNew() {
        assertTrue(PendingStories.newStories(old, old.reversed()).isEmpty())
    }

    @Test
    fun theFirstLoadHasNothingToCompareWith() {
        assertTrue(PendingStories.newStories(emptyList(), old).isEmpty())
    }

    @Test
    fun onlyStoriesTheFeedDidNotHaveAreNew() {
        val fetched = old.drop(1) + item("e") + item("f")
        assertEquals(setOf("e", "f"), PendingStories.newStories(old, fetched))
    }

    @Test
    fun theSameHeadlineFromTheSameOutletUnderAnotherLinkIsNotNew() {
        val again = item("a2", title = "HEADLINE a!", publisher = "outlet A")
        val other = item("a3", title = "Headline a", publisher = "Another outlet")
        assertEquals(setOf("a3"), PendingStories.newStories(old, old + again + other))
    }

    @Test
    fun aReRankOfTheSameStoriesNeverRaisesThePill() {
        // The held list shows a, b; the re-rank brings c and d into view (the ranker's cut moved),
        // but they aren't new to the feed.
        val shown = listOf(card(item("a")), card(item("b")))
        val reRanked = listOf(card(item("c")), card(item("a")), card(item("d")), card(item("b")))
        assertFalse(PendingStories.hasFresh(reRanked, emptySet(), shown))
    }

    @Test
    fun aNewStoryRaisesThePill() {
        val shown = listOf(card(item("a")), card(item("b")))
        val ranked = listOf(card(item("a")), card(item("b")), card(item("e")))
        assertTrue(PendingStories.hasFresh(ranked, setOf("e"), shown))
    }

    @Test
    fun aNewStoryJoiningACardOnScreenDoesNotRaiseThePill() {
        val shown = listOf(card(item("a"), item("b")))
        // e covers the same event and now leads the card, but the card is already on screen.
        val ranked = listOf(card(item("e"), item("a"), item("b")))
        assertFalse(PendingStories.hasFresh(ranked, setOf("e"), shown))
    }

    @Test
    fun aNewStoryThatDidNotMakeTheRankingDoesNotRaiseThePill() {
        // e was fetched but is hidden, muted or too old: the ranking has no card for it.
        val shown = listOf(card(item("a")))
        val ranked = listOf(card(item("a")), card(item("b")))
        assertFalse(PendingStories.hasFresh(ranked, setOf("e"), shown))
    }

    @Test
    fun applyingPutsTheNewCardsAtTheTopInRankOrder() {
        // The ranker puts the new stories low (an old favourite topic outranks them).
        val ranked = listOf("a", "b", "e", "c", "f", "d").map { card(item(it)) }
        val applied = PendingStories.apply(ranked, setOf("f", "e"))
        assertEquals(listOf("e", "f", "a", "b", "c", "d"), applied.items.map { it.id })
        assertEquals(setOf("e", "f"), applied.freshIds)
    }

    @Test
    fun applyingWithNothingNewKeepsTheRanking() {
        val ranked = listOf("a", "b", "c").map { card(item(it)) }
        val applied = PendingStories.apply(ranked, emptySet())
        assertEquals(ranked, applied.items)
        assertTrue(applied.freshIds.isEmpty())
    }

    @Test
    fun applyingKeepsEveryCardOnce() {
        val ranked = listOf("a", "e", "b", "f", "c").map { card(item(it)) }
        val applied = PendingStories.apply(ranked, setOf("e", "f", "zz"))
        assertEquals(ranked.size, applied.items.size)
        assertEquals(ranked.map { it.id }.toSet(), applied.items.map { it.id }.toSet())
    }

    @Test
    fun theJumpToTheTopIsNotScrollingPast() {
        val tracker = ImpressionTracker()
        tracker.update(setOf("c", "d"), 0L)
        // The pill is tapped after the cards were on screen for 5 s: the list is swapped and jumps.
        tracker.forgetVisible()
        assertTrue(tracker.update(setOf("e", "f"), 5_000L).isEmpty())
        // A real scroll past still counts afterwards.
        assertEquals(setOf("e", "f"), tracker.update(setOf("a"), 7_000L).toSet())
    }
}

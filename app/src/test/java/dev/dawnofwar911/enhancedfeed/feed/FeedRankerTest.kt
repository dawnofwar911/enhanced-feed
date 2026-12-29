package dev.dawnofwar911.enhancedfeed.feed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedRankerTest {
    private val hour = 60 * 60_000L
    private val now = 1_800_000_000_000L

    private fun item(
        id: String,
        title: String,
        hoursAgo: Double,
        topic: String = "News",
        source: String = "src",
        publisher: String = "Outlet $id",
        image: Boolean = true,
    ) = FeedItem(
        id = id,
        sourceId = source,
        topic = topic,
        title = title,
        link = "https://example.com/$id",
        publisher = publisher,
        publisherSite = null,
        publishedAt = now - (hoursAgo * hour).toLong(),
        imageUrl = if (image) "https://example.com/$id.jpg" else null,
        fromGoogleNews = false,
    )

    private val unrelated = listOf(
        "Chancellor sets out budget plans for small businesses",
        "Tottenham sign Brazilian winger in record deal",
        "New exoplanet found orbiting nearby red dwarf",
        "Rail strike called off after late pay offer",
        "Museum returns ancient bronzes to Nigeria",
    )

    @Test
    fun emptyAndTooOld() {
        assertTrue(FeedRanker.rank(emptyList(), emptyMap(), emptySet(), now).isEmpty())
        assertTrue(FeedRanker.rank(listOf(item("a", unrelated[0], 24.0 * 5)), emptyMap(), emptySet(), now).isEmpty())
    }

    @Test
    fun newerStoriesRankFirst() {
        val items = unrelated.mapIndexed { i, t -> item("i$i", t, hoursAgo = 1.0 + i * 6) }
        val ranked = FeedRanker.rank(items, emptyMap(), emptySet(), now).map { it.lead.id }
        assertEquals(items.map { it.id }.toSet(), ranked.toSet())
        assertEquals("i0", ranked.first())
    }

    @Test
    fun weightsOutrankRecency() {
        val items = listOf(
            item("new", unrelated[0], 1.0, topic = "Politics"),
            item("old", unrelated[1], 10.0, topic = "Spurs"),
        )
        val boosted = FeedRanker.rank(items, mapOf(FeedStore.topicKey("Spurs") to 4.0), emptySet(), now)
        assertEquals("old", boosted.first().lead.id)
        val plain = FeedRanker.rank(items, emptyMap(), emptySet(), now)
        assertEquals("new", plain.first().lead.id)
    }

    @Test
    fun hiddenStoriesAreLeftOut() {
        val items = unrelated.mapIndexed { i, t -> item("i$i", t, hoursAgo = 1.0 + i) }
        val ranked = FeedRanker.rank(items, emptyMap(), setOf("i0", "i3"), now).map { it.lead.id }
        assertEquals(setOf("i1", "i2", "i4"), ranked.toSet())
    }

    @Test
    fun sameEventIsOneCardLedByTheStoryWithAPicture() {
        val items = listOf(
            item("a", "Storm Darragh brings power cuts to thousands of homes in Wales", 1.0, image = false),
            item("b", "Thousands of homes in Wales without power as Storm Darragh hits", 2.0, image = true),
            item("c", unrelated[1], 1.5),
        )
        val ranked = FeedRanker.rank(items, emptyMap(), emptySet(), now)
        assertEquals(2, ranked.size)
        val storm = ranked.first { c -> c.items.any { it.id == "a" } }
        assertEquals("b", storm.lead.id)
        assertEquals(listOf("a"), storm.others.map { it.id })
    }

    @Test
    fun sameHeadlineFromTheSameOutletCountsOnce() {
        val title = "Storm Darragh brings power cuts to thousands of homes in Wales"
        val items = listOf(
            item("a", title, 1.0, source = "s1", publisher = "BBC"),
            item("b", title, 1.2, source = "s2", publisher = "BBC"),
        )
        val ranked = FeedRanker.rank(items, emptyMap(), emptySet(), now)
        assertEquals(1, ranked.size)
        assertEquals(1, ranked.first().items.size)
    }

    @Test
    fun noMoreThanTwoCardsInARowShareATopic() {
        val items = unrelated.mapIndexed { i, t -> item("s$i", t, hoursAgo = 1.0 + i * 0.1, topic = "Sport") } +
            item("p0", "Parliament debates new housing targets for councils", 3.0, topic = "Politics")
        val topics = FeedRanker.rank(items, emptyMap(), emptySet(), now).map { it.lead.topic }
        assertEquals("Politics", topics[2])
    }
}

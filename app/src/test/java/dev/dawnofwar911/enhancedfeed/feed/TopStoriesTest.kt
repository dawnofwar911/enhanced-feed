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

import dev.dawnofwar911.enhancedfeed.learning.InterestModel
import dev.dawnofwar911.enhancedfeed.learning.Signal
import dev.dawnofwar911.enhancedfeed.learning.StoryKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Top stories pool ([TopStories]) in the ranker, and the cluster lead rules (A2). */
class TopStoriesTest {
    private val now = 1_767_225_600_000L
    private val hour = 3_600_000L

    private fun item(
        id: String,
        title: String,
        hoursAgo: Double,
        topic: String,
        source: String = "src-$topic",
        publisher: String = "Outlet $id",
        image: Boolean = true,
        google: Boolean = false,
    ) = FeedItem(
        id = id, sourceId = source, topic = topic, title = title, link = "https://example.com/$id",
        publisher = publisher, publisherSite = null, publishedAt = now - (hoursAgo * hour).toLong(),
        imageUrl = if (image) "https://example.com/$id.jpg" else null, fromGoogleNews = google,
    )

    /** Headlines that share no words, so nothing clusters. */
    private fun distinct(n: Int) = "Alpha$n bravo$n charlie$n delta$n"

    private fun own(): List<FeedItem> = (0 until 16).map { item("sport$it", distinct(it), 1.0 + it * 0.1, "Sport") }

    private fun top(n: Int, from: Int = 200): List<FeedItem> = (0 until n).map {
        item("top$it", distinct(from + it), 2.0, TopStories.TOPIC, source = TopStories.HEADLINES_ID, image = false, google = true)
    }

    private fun model(): InterestModel {
        var m = InterestModel()
        repeat(3) { m = m.apply(Signal.HEART, StoryKeys("Sport", "src-Sport", "Outlet sport0"), now) }
        return m
    }

    @Test fun sourcesFollowTheEdition() {
        val uk = TopStories.sources(Edition.UK)
        assertEquals(TopStories.HEADLINES_ID, uk.first().id)
        assertEquals("https://news.google.com/rss?hl=en-GB&gl=GB&ceid=GB:en", uk.first().url)
        assertTrue(uk.all { TopStories.isPool(it.id) && it.kind == FeedSource.Kind.GOOGLE_NEWS })
        assertEquals(1 + TopStories.Section.entries.size, uk.size)
        val de = TopStories.sources(Edition.DE).first { it.id == "top:science" }
        assertEquals("https://news.google.com/rss/headlines/section/topic/SCIENCE?hl=de&gl=DE&ceid=DE:de", de.url)
        assertEquals("Science", de.topic)
        assertFalse(TopStories.isPool("gnews:formula 1"))
    }

    @Test fun topStoriesOnlyFillExplorationSlots() {
        val ranked = FeedRanker.rank(own() + top(6), model().scorer(now), emptySet(), now)
        ranked.withIndex().filter { TopStories.isPool(it.value.lead.sourceId) }.forEach { (index, card) ->
            assertNotNull("top story at $index explores", card.exploring)
        }
        // The first exploration slot is taken from the Top stories pool.
        val first = dev.dawnofwar911.enhancedfeed.learning.Exploration.slots(0.0, dev.dawnofwar911.enhancedfeed.learning.Exploration.rotation(now)).first()
        assertTrue(TopStories.isPool(ranked[first].lead.sourceId))
        assertEquals(16 + ranked.count { TopStories.isPool(it.lead.sourceId) }, ranked.size)
    }

    @Test fun aColdStartFeedIsTopStoriesAlone() {
        // A new install follows nothing: with Top stories in the feed, its headlines and sections are the feed.
        val sections = (0 until 6).map { item("sec$it", distinct(300 + it), 1.0 + it * 0.2, "Business", source = "top:business", google = true) }
        val ranked = FeedRanker.rank(top(6) + sections, InterestModel().scorer(now), emptySet(), now, topStoriesInFeed = true)
        assertEquals(12, ranked.size)
        assertTrue(ranked.all { TopStories.isPool(it.lead.sourceId) })
        // Without it, top stories alone never make the feed.
        assertTrue(FeedRanker.rank(top(6) + sections, InterestModel().scorer(now), emptySet(), now).isEmpty())
    }

    @Test fun inTheFeedTheCardKeepsTheBiggestHeadlines() {
        val ranked = FeedRanker.rank(own() + top(8), model().scorer(now, explore = false), emptySet(), now, topStoriesCard = true, topStoriesInFeed = true)
        val card = ranked[TopStories.CARD_POSITION]
        assertTrue(card.topStories)
        assertEquals((0 until TopStories.CARD_MAX).map { "top$it" }, card.items.map { it.id })
        // The rest rank as ordinary cards, not marked as exploring, and nothing shows twice.
        val ordinary = ranked.filter { !it.topStories && TopStories.isPool(it.lead.sourceId) }
        assertEquals(listOf("top5", "top6", "top7"), ordinary.map { it.lead.id }.sorted())
        assertTrue(ordinary.all { it.exploring == null })
        assertEquals(16 + 3 + 1, ranked.size)
    }

    @Test fun explorationComesMoreOftenWhileTheLearningIsNew() {
        val cold = FeedRanker.rank(own() + top(6), model().scorer(now, maturityProgress = 0.0), emptySet(), now).take(16)
        val mature = FeedRanker.rank(own() + top(6), model().scorer(now, maturityProgress = 1.0), emptySet(), now).take(16)
        assertTrue(cold.count { it.exploring != null } >= mature.count { it.exploring != null })
        assertTrue(cold.count { it.exploring != null } >= 2)
    }

    @Test fun withoutExplorationTopStoriesStayOut() {
        // v1 weights don't explore: top stories alone never make a card.
        val ranked = FeedRanker.rank(own() + top(6), emptyMap(), emptySet(), now)
        assertTrue(ranked.none { TopStories.isPool(it.lead.sourceId) })
    }

    @Test fun theTopStoriesCardGroupsHeadlinesNearTheTop() {
        val ranked = FeedRanker.rank(own() + top(8), model().scorer(now, explore = false), emptySet(), now, topStoriesCard = true)
        val card = ranked[TopStories.CARD_POSITION]
        assertTrue(card.topStories)
        assertEquals(TopStories.CARD_MAX, card.items.size)
        // In Google's order.
        assertEquals((0 until TopStories.CARD_MAX).map { "top$it" }, card.items.map { it.id })
        assertEquals(1, ranked.count { it.topStories })
    }

    @Test fun noTopStoriesCardWithTooFewHeadlines() {
        val ranked = FeedRanker.rank(own() + top(TopStories.CARD_MIN - 1), model().scorer(now, explore = false), emptySet(), now, topStoriesCard = true)
        assertTrue(ranked.none { it.topStories })
        assertNull(ranked.firstOrNull { TopStories.isPool(it.lead.sourceId) })
    }

    @Test fun aTopStoryAboutYourStoryJoinsItsCard() {
        val mine = item("mine", "Norris wins Abu Dhabi Grand Prix to clinch world title", 1.0, "Formula 1")
        val theirs = item("theirs", "Norris clinches world title in Abu Dhabi Grand Prix", 1.5, TopStories.TOPIC, source = TopStories.HEADLINES_ID, google = true)
        val ranked = FeedRanker.rank(listOf(mine, theirs), emptyMap(), emptySet(), now)
        assertEquals(1, ranked.size)
        assertEquals(setOf("mine", "theirs"), ranked.first().items.map { it.id }.toSet())
    }

    @Test fun aSpecialistPublicationLeadsItsTopic() {
        // Same picture tier: the Formula 1 publication leads over a general news site and a Google News search.
        val general = item("general", "Norris wins Abu Dhabi Grand Prix to clinch world title", 1.0, "UK news", source = "rss:https://news.example/rss")
        val search = item("search", "Norris clinches world title at Abu Dhabi Grand Prix", 2.0, "Formula 1", source = "gnews:formula 1")
        val specialist = item("specialist", "Abu Dhabi Grand Prix: Norris clinches world title", 0.5, "Formula 1", source = "rss:https://f1.example/rss")
        val ranked = FeedRanker.rank(listOf(general, search, specialist), emptyMap(), emptySet(), now)
        assertEquals(1, ranked.size)
        assertEquals("specialist", ranked.first().lead.id)
    }

    @Test fun otherwiseTheOutletThatPublishedFirstLeads() {
        val late = item("late", "Norris wins Abu Dhabi Grand Prix to clinch world title", 1.0, "Formula 1")
        val first = item("first", "Norris clinches world title at Abu Dhabi Grand Prix", 3.0, "Formula 1")
        val ranked = FeedRanker.rank(listOf(late, first), emptyMap(), emptySet(), now)
        assertEquals("first", ranked.first().lead.id)
    }

    @Test fun theCardKeepsItsPlaceAboveTheSeenLine() {
        val cards = (0 until 6).map { FeedCluster(item("c$it", distinct(300 + it), 1.0, "Sport")) }
        val card = FeedCluster(top(1).first(), top(3).drop(1), topStories = true)
        // Four new cards, then two seen: the card goes in at its position.
        val placed = TopStories.place(FeedFreshness.Result(cards, setOf("c4", "c5")), card)
        assertEquals(TopStories.CARD_POSITION, placed.items.indexOf(card))
        // Only one new card: right after it, still above the line.
        assertEquals(1, TopStories.place(FeedFreshness.Result(cards, setOf("c1", "c2", "c3", "c4", "c5")), card).items.indexOf(card))
        // Nothing new: at the top.
        assertEquals(0, TopStories.place(FeedFreshness.Result(cards, cards.map { it.id }.toSet()), card).items.indexOf(card))
        assertEquals(cards, TopStories.place(FeedFreshness.Result(cards, emptySet()), null).items)
    }
}

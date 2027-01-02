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

import dev.dawnofwar911.enhancedfeed.learning.Exploration
import dev.dawnofwar911.enhancedfeed.learning.InterestModel
import dev.dawnofwar911.enhancedfeed.learning.ReadingDays
import dev.dawnofwar911.enhancedfeed.learning.RelatedGraph
import dev.dawnofwar911.enhancedfeed.learning.RelatedTopics
import dev.dawnofwar911.enhancedfeed.learning.Signal
import dev.dawnofwar911.enhancedfeed.learning.StoryKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Generic news giving way as the feed learns you ([TopStories.cardPlan], [TopStories.genericWeight]),
 * adjacent exploration in the ranker, and the same-day boost from reading something new.
 */
class FeedRankerMaturityTest {
    private val now = 1_767_225_600_000L
    private val hour = 3_600_000L

    private fun item(
        id: String,
        title: String,
        hoursAgo: Double,
        topic: String,
        source: String = "src-$topic",
        google: Boolean = false,
        image: Boolean = true,
        summary: String? = null,
    ) = FeedItem(
        id = id, sourceId = source, topic = topic, title = title, link = "https://example.com/$id",
        publisher = "Outlet $id", publisherSite = null, publishedAt = now - (hoursAgo * hour).toLong(),
        imageUrl = if (image) "https://example.com/$id.jpg" else null, fromGoogleNews = google, summary = summary,
    )

    /** Headlines that share no words, so nothing clusters. */
    private fun distinct(n: Int) = "Alpha$n bravo$n charlie$n delta$n"

    private fun own(n: Int = 16) = (0 until n).map { item("sport$it", distinct(it), 1.0 + it * 0.1, "Sport") }

    /** Your own stories from two topics, so the no-three-in-a-row rule needn't borrow exploring candidates. */
    private fun mixed(n: Int) = (0 until n).map { item("own$it", distinct(it), 1.0 + it * 0.1, if (it % 2 == 0) "Sport" else "Local") }

    private fun top(n: Int, from: Int = 200) = (0 until n).map {
        item("top$it", distinct(from + it), 2.0, TopStories.TOPIC, source = TopStories.HEADLINES_ID, google = true, image = false)
    }

    private fun model(): InterestModel {
        var m = InterestModel()
        repeat(3) { m = m.apply(Signal.HEART, StoryKeys("Sport", "src-Sport", "Outlet sport0"), now) }
        return m
    }

    // ---- The Top stories card ----

    @Test fun theAutomaticCardShrinksMovesDownAndStays() {
        val cold = TopStories.cardPlan(TopStories.CardChoice.AUTO, 0.0)
        assertEquals(TopStories.CardPlan(true, TopStories.CARD_MAX, TopStories.CARD_POSITION), cold)
        val growing = TopStories.cardPlan(TopStories.CardChoice.AUTO, 0.5)
        assertTrue(growing.show && growing.headlines in TopStories.CARD_MIN until TopStories.CARD_MAX && growing.position > TopStories.CARD_POSITION)
        var last = cold
        for (p in 1..9) {
            val plan = TopStories.cardPlan(TopStories.CardChoice.AUTO, p / 10.0)
            assertTrue(plan.headlines <= last.headlines && plan.position >= last.position)
            last = plan
        }
        // Once the feed knows you the card stays, compact and lower; only Off hides it.
        assertEquals(TopStories.CardPlan(true, TopStories.CARD_MIN, TopStories.AUTO_LAST_POSITION), TopStories.cardPlan(TopStories.CardChoice.AUTO, 1.0))
        // A stored "auto" (what installs whose setting is Automatic have) keeps seeing the card.
        assertTrue(TopStories.cardPlan(TopStories.CardChoice.fromKey("auto")!!, 1.0).show)
        // Your own choice wins over the learning.
        assertEquals(TopStories.CardPlan(true, TopStories.CARD_MAX, TopStories.CARD_POSITION), TopStories.cardPlan(TopStories.CardChoice.ON, 1.0))
        assertFalse(TopStories.cardPlan(TopStories.CardChoice.OFF, 0.0).show)
    }

    @Test fun anExistingSwitchBecomesAChoice() {
        assertEquals(TopStories.CardChoice.AUTO, TopStories.CardChoice.migrate(true))
        assertEquals(TopStories.CardChoice.OFF, TopStories.CardChoice.migrate(false))
        assertEquals(TopStories.CardChoice.AUTO, TopStories.CardChoice.migrate(null))
        TopStories.CardChoice.entries.forEach { assertEquals(it, TopStories.CardChoice.fromKey(it.key)) }
    }

    @Test fun theRankerPlacesAShorterCardLower() {
        val plan = TopStories.cardPlan(TopStories.CardChoice.AUTO, 0.6)
        val ranked = FeedRanker.rank(
            own() + top(8), model().scorer(now, explore = false), emptySet(), now,
            topStoriesCard = true, cardHeadlines = plan.headlines, cardPosition = plan.position,
        )
        val card = ranked[plan.position]
        assertTrue(card.topStories)
        assertEquals(plan.headlines, card.items.size)
        // Placed after freshness ordering too.
        val placed = TopStories.place(FeedFreshness.Result(ranked.filterNot { it.topStories }, emptySet()), card, plan.position)
        assertEquals(plan.position, placed.items.indexOf(card))
    }

    // ---- Generic top stories in the feed ----

    @Test fun genericTopStoriesFadeUnlessTheyMatchWhatYouRead() {
        assertEquals(1.0, TopStories.genericWeight(0.0), 1e-9)
        assertEquals(TopStories.GENERIC_FLOOR, TopStories.genericWeight(1.0), 1e-9)
        // A top story matching nothing vs a Sport section story (a topic you read).
        val generic = item("generic", distinct(500), 0.5, "Business", source = "top:business", google = true)
        val sport = item("sportsec", distinct(501), 0.5, "Sport", source = "top:sports", google = true)
        val mine = (0 until 12).map { item("mine$it", distinct(600 + it), 1.5 + it * 0.1, "Local") }
        fun position(weight: Double, id: String) = FeedRanker.rank(
            mine + generic + sport, model().scorer(now, explore = false), emptySet(), now,
            topStoriesInFeed = true, genericWeight = weight,
        ).indexOfFirst { it.lead.id == id }
        assertTrue(position(TopStories.GENERIC_FLOOR, "generic") > position(1.0, "generic"))
        assertEquals(position(1.0, "sportsec"), position(TopStories.GENERIC_FLOOR, "sportsec"))
    }

    // ---- Adjacent exploration ----

    private fun e(label: String) = StoryKeys.Entity(label.lowercase().split(' ').toSet(), label)
    private fun node(label: String) = RelatedGraph.Node(ReadingDays.phrase(label.lowercase().split(' ').toSet()), label)

    @Test fun huntedStoriesOnlyExploreAndSayWhy() {
        var m = model()
        repeat(4) { m = m.apply(Signal.SAVE, StoryKeys("Formula 1", "src", "Outlet", listOf(e("Lando Norris"))), now) }
        val hunted = (0 until 4).map {
            item("rel$it", distinct(700 + it), 1.0, "Oscar Piastri", source = "rel:oscar piastri", google = true, image = false)
        }
        val fresh = listOf("Science", "Arts", "Health").mapIndexed { i, t -> item("x$i", distinct(100 + i), 8.0, t) }
        val ranked = FeedRanker.rank(
            mixed(24) + hunted + fresh,
            m.scorer(now, maturityProgress = 1.0, hunts = mapOf("rel:oscar piastri" to "Lando Norris")),
            emptySet(), now,
        )
        // Every hunted card that shows is an adjacent exploration card, labelled with what it relates to.
        val shown = ranked.filter { RelatedTopics.isRelated(it.lead.sourceId) }
        assertTrue(shown.isNotEmpty())
        shown.forEach {
            assertNotNull(it.exploring)
            assertEquals("Lando Norris", it.related)
        }
        // Exploring cards are never next to each other, and the first one is adjacent (two in three are).
        val explored = ranked.withIndex().filter { it.value.exploring != null }.map { it.index }
        explored.zipWithNext().forEach { (a, b) -> assertTrue(b - a >= Exploration.MIN_GAP) }
        assertNotNull(ranked[explored.first()].related)
        // New for you gets its turn too.
        assertTrue(ranked.any { it.exploring != null && it.related == null })
    }

    @Test fun aboutTwoInThreeExploringCardsAreAdjacent() {
        var m = model()
        repeat(4) { m = m.apply(Signal.SAVE, StoryKeys("Formula 1", "src", "Outlet", listOf(e("Lando Norris"))), now) }
        val hunted = (0 until 12).map {
            item("rel$it", distinct(700 + it), 1.0 + it * 0.05, if (it % 2 == 0) "Oscar Piastri" else "McLaren", source = if (it % 2 == 0) "rel:oscar piastri" else "rel:mclaren", google = true)
        }
        val fresh = (0 until 12).map { item("x$it", distinct(100 + it), 20.0, "Topic$it") }
        val ranked = FeedRanker.rank(
            mixed(60) + hunted + fresh,
            m.scorer(now, maturityProgress = 0.0, hunts = mapOf("rel:oscar piastri" to "Lando Norris", "rel:mclaren" to "Lando Norris")),
            emptySet(), now,
        )
        val explored = ranked.filter { it.exploring != null }
        assertTrue(explored.size >= 9)
        val adjacent = explored.count { it.related != null }
        val ratio = adjacent.toDouble() / explored.size
        assertTrue("ratio $ratio", ratio in 0.55..0.75)
    }

    @Test fun aRelatedNameInYourOwnSourcesIsAdjacent() {
        var m = model()
        val norris = StoryKeys("Formula 1", "src", "Outlet", listOf(e("Lando Norris")))
        repeat(4) { m = m.apply(Signal.SAVE, norris, now) }
        var g = RelatedGraph()
        // The clusterer reads this headline's name as "Piastri".
        repeat(3) { g = g.record(listOf(node("Lando Norris"), node("Piastri")), emptyList(), now) }
        val piastri = item("piastri", "Oscar Piastri signs new deal", 2.0, "Motorsport", summary = "Oscar Piastri has signed a new contract with his team, it was announced on Monday.")
        val ranked = FeedRanker.rank(mixed(20) + piastri, m.scorer(now, graph = g), emptySet(), now)
        val card = ranked.first { it.lead.id == "piastri" }
        assertEquals("Lando Norris", card.related)
    }

    @Test fun anInterestSearchRanksAsTheNameYouFollow() {
        var m = InterestModel()
        val verstappen = StoryKeys("Formula 1", "src", "Outlet", listOf(e("Max Verstappen")))
        repeat(4) { m = m.apply(Signal.SAVE, verstappen, now) }
        val searched = item("v", "Max Verstappen takes pole in Qatar", 3.0, "Max Verstappen", source = "int:max verstappen", google = true)
        // The name stays one of the story's entities, so it scores as the name you read.
        assertTrue(FeedRanker.storyKeys(searched).entities.any { "verstappen" in it.tokens })
        val ranked = FeedRanker.rank(mixed(12) + searched, m.scorer(now, explore = false), emptySet(), now)
        assertEquals("v", ranked.first().lead.id)
    }

    // ---- Same-day adaptation ----

    @Test fun readingSomethingNewTwoOrThreeTimesTodayGrowsItsShareToday() {
        // A feed of 30 stories from ten topics, three about a new subject you've never read.
        val topics = (0 until 10).map { "Topic$it" }
        val items = (0 until 30).map { i ->
            val t = topics[i % 10]
            item("s$i", distinct(i), 0.5 + i * 0.15, t)
        } + (0 until 4).map { item("astro$it", "Astronomy ${distinct(900 + it)}", 3.0 + it * 0.5, "Astronomy") }
        val before = FeedRanker.rank(items, InterestModel().scorer(now, explore = false), emptySet(), now)
        fun astroInTop(list: List<FeedCluster>, n: Int) = list.take(n).count { it.lead.topic == "Astronomy" }
        // Read three Astronomy stories today, properly (a full read each).
        var m = InterestModel()
        val keys = StoryKeys("Astronomy", "src-Astronomy", "Outlet astro0")
        repeat(3) {
            m = m.apply(Signal.OPEN, keys, now - 2 * hour)
            m = m.dwell(keys, 60_000L, null, now - 2 * hour)
        }
        val after = FeedRanker.rank(items, m.scorer(now, explore = false), emptySet(), now)
        assertTrue("before ${astroInTop(before, 10)} after ${astroInTop(after, 10)}", astroInTop(after, 10) >= astroInTop(before, 10) + 2)
    }
}

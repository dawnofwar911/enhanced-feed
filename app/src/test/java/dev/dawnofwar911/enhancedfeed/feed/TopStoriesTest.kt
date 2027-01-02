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
        // v1 weights don't explore: top stories alone never make a card.
        val v1 = FeedRanker.rank(own() + top(6), emptyMap(), emptySet(), now)
        assertTrue(v1.none { TopStories.isPool(it.lead.sourceId) })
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

    @Test fun theCardTakesTheFirstHeadlinesInGooglesOrderNearTheTop() {
        // The card alone: one card, at its position, the first headlines in Google's order.
        val alone = FeedRanker.rank(own() + top(8), model().scorer(now, explore = false), emptySet(), now, topStoriesCard = true)
        val only = alone[TopStories.CARD_POSITION]
        assertTrue(only.topStories)
        assertEquals((0 until TopStories.CARD_MAX).map { "top$it" }, only.items.map { it.id })
        assertEquals(1, alone.count { it.topStories })
        // With top stories in the feed too, the card keeps the biggest headlines.
        val ranked = FeedRanker.rank(own() + top(8), model().scorer(now, explore = false), emptySet(), now, topStoriesCard = true, topStoriesInFeed = true)
        val card = ranked[TopStories.CARD_POSITION]
        assertTrue(card.topStories)
        assertEquals((0 until TopStories.CARD_MAX).map { "top$it" }, card.items.map { it.id })
        // The next headline is the card's spare; the rest rank as ordinary cards, not marked as exploring, and nothing shows twice.
        assertEquals(listOf("top5"), card.spares.map { it.id })
        val ordinary = ranked.filter { !it.topStories && TopStories.isPool(it.lead.sourceId) }
        assertEquals(listOf("top6", "top7"), ordinary.map { it.lead.id }.sorted())
        assertTrue(ordinary.all { it.exploring == null })
        assertEquals(16 + 2 + 1, ranked.size)
    }

    @Test fun explorationComesMoreOftenWhileTheLearningIsNew() {
        val cold = FeedRanker.rank(own() + top(6), model().scorer(now, maturityProgress = 0.0), emptySet(), now).take(16)
        val mature = FeedRanker.rank(own() + top(6), model().scorer(now, maturityProgress = 1.0), emptySet(), now).take(16)
        assertTrue(cold.count { it.exploring != null } >= mature.count { it.exploring != null })
        assertTrue(cold.count { it.exploring != null } >= 2)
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

    // ---- January 2027: the card stays, top stories in the feed too, never a repeat ----

    /** Your own stories from two topics, so the no-three-in-a-row rule needn't borrow a top story. */
    private fun mixed(n: Int) = (0 until n).map { item("own$it", distinct(it), 1.0 + it * 0.1, if (it % 2 == 0) "Sport" else "Local") }

    @Test fun theCardAndTheFeedNeverShareAStoryOrAnEvent() {
        // Each headline also arrives through a section (the same Google News story, another id),
        // and one headline is the same event as one of your own stories.
        val heads = (0 until 7).map {
            item("h$it", distinct(400 + it), 2.0, TopStories.TOPIC, source = TopStories.HEADLINES_ID, image = false, google = true)
                .copy(link = "https://news.google.com/rss/articles/CBMiHeadline000$it")
        }
        val sections = heads.map { it.copy(id = "s" + it.id, sourceId = "top:world", topic = "World news") }
        val mine = item("mine", "Norris wins Abu Dhabi Grand Prix to clinch world title", 1.0, "Formula 1")
        val theirs = item("theirs", "Norris clinches world title in Abu Dhabi Grand Prix", 1.5, TopStories.TOPIC, source = TopStories.HEADLINES_ID, google = true)
        for (inFeed in listOf(true, false)) {
            val plan = TopStories.cardPlan(TopStories.CardChoice.AUTO, 1.0)
            val ranked = FeedRanker.rank(
                mixed(20) + listOf(theirs) + heads + sections + mine, model().scorer(now, maturityProgress = 1.0), emptySet(), now,
                topStoriesCard = plan.show, topStoriesInFeed = inFeed, cardHeadlines = plan.headlines, cardPosition = plan.position,
                genericWeight = TopStories.genericWeight(1.0),
            )
            val out = StoryDedupe.dedupe(ranked, TopStories.CARD_MIN).cards
            val card = out.single { it.topStories }
            // Automatic keeps the card once the feed is mature: compact.
            assertEquals(TopStories.CARD_MIN, card.items.size)
            val feed = out.filter { !it.topStories }
            val feedIds = feed.flatMap { c -> c.items.map { it.id } }.toSet()
            val feedKeys = feed.flatMap { c -> c.items.flatMap { StoryDedupe.keys(it) } }.toSet()
            card.items.forEach { headline ->
                assertFalse("$inFeed: ${headline.id} also a feed story", headline.id in feedIds)
                assertFalse("$inFeed: ${headline.id} same story as a feed card", StoryDedupe.keys(headline).any { it in feedKeys })
                // Nor its section copy (the same event) anywhere in the feed.
                assertFalse("$inFeed: section copy of ${headline.id} in the feed", "s" + headline.id in feedIds)
            }
            // The headline about your own story joins your card, never the Top stories card.
            assertFalse(card.items.any { it.id == "theirs" })
            // No story shows twice anywhere.
            val all = out.flatMap { c -> c.items.map { it.id } }
            assertEquals(all.size, all.toSet().size)
        }
    }

    @Test fun topStoriesKeepASmallSpreadPresenceInAMatureFeed() {
        val tops = top(6)
        val ranked = FeedRanker.rank(
            mixed(30) + tops, model().scorer(now, explore = false, maturityProgress = 1.0), emptySet(), now,
            topStoriesInFeed = true, genericWeight = TopStories.genericWeight(1.0),
        )
        val at = ranked.withIndex().filter { TopStories.isPool(it.value.lead.sourceId) }.map { it.index }
        // At least one in every ten cards, however little they match what you read...
        assertTrue("top stories at $at", at.isNotEmpty() && at.first() < TopStories.FEED_EVERY)
        (listOf(-1) + at).zipWithNext().filter { it.second < 30 }.forEach { (a, b) -> assertTrue("gap $a..$b", b - a <= TopStories.FEED_EVERY) }
        // ...spread, never two in a row while your own stories are left.
        at.zipWithNext().filter { it.second < 30 }.forEach { (a, b) -> assertTrue("adjacent $a, $b", b - a > 1) }
        // Off, they only explore.
        val off = FeedRanker.rank(mixed(30) + tops, model().scorer(now, explore = false, maturityProgress = 1.0), emptySet(), now)
        assertTrue(off.none { TopStories.isPool(it.lead.sourceId) })
    }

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
}

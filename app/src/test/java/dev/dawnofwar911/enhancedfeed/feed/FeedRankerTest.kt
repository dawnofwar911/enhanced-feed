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

import dev.dawnofwar911.enhancedfeed.learning.Exploration
import dev.dawnofwar911.enhancedfeed.learning.InterestKeys
import dev.dawnofwar911.enhancedfeed.learning.InterestModel
import dev.dawnofwar911.enhancedfeed.learning.ReadingDays
import dev.dawnofwar911.enhancedfeed.learning.RelatedGraph
import dev.dawnofwar911.enhancedfeed.learning.RelatedTopics
import dev.dawnofwar911.enhancedfeed.learning.Signal
import dev.dawnofwar911.enhancedfeed.learning.StoryKeys
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * [FeedRanker.rank]: stories in, cards out. Ordering, clustering and topic runs (the regression
 * cases in app/src/test/resources/ranker_regression.json and the hand-written rules), then the
 * learning on top: entity interests, mutes, exploration slots, adjacent exploration and the
 * same-day boost. The Top stories card and pool are in [TopStoriesTest].
 */
class FeedRankerTest {
    private val now = 1_767_225_600_000L
    private val hour = 3_600_000L

    private fun item(
        id: String,
        title: String,
        hoursAgo: Double,
        topic: String = "News",
        source: String = "src-$topic",
        publisher: String = "Outlet $id",
        google: Boolean = false,
        image: Boolean = true,
        summary: String? = null,
    ) = FeedItem(
        id = id, sourceId = source, topic = topic, title = title, link = "https://example.com/$id",
        publisher = publisher, publisherSite = null, publishedAt = now - (hoursAgo * hour).toLong(),
        imageUrl = if (image) "https://example.com/$id.jpg" else null, fromGoogleNews = google, summary = summary,
    )

    private val unrelated = listOf(
        "Chancellor sets out budget plans for small businesses",
        "Tottenham sign Brazilian winger in record deal",
        "New exoplanet found orbiting nearby red dwarf",
        "Rail strike called off after late pay offer",
        "Museum returns ancient bronzes to Nigeria",
    )

    /** Headlines that share no words, so nothing clusters. */
    private fun distinct(n: Int) = "Alpha$n bravo$n charlie$n delta$n"

    /** 16 Sport stories and one each from three other topics, for the exploration slots. */
    private fun feed(): List<FeedItem> =
        (0 until 16).map { item("sport$it", distinct(it), 1.0 + it * 0.1, "Sport") } +
            listOf("Science", "Arts", "Health").mapIndexed { i, t -> item("x$i", distinct(100 + i), 8.0, t) }

    /** Your own stories from two topics, so the no-three-in-a-row rule needn't borrow exploring candidates. */
    private fun mixed(n: Int) = (0 until n).map { item("own$it", distinct(it), 1.0 + it * 0.1, if (it % 2 == 0) "Sport" else "Local") }

    private fun model(): InterestModel {
        var m = InterestModel()
        repeat(3) { m = m.apply(Signal.HEART, StoryKeys("Sport", "src-Sport", "Outlet sport0"), now) }
        return m
    }

    // ---- Ordering and clustering ----

    /**
     * The regression set: each case's "expect" is the cards in order, lead story first, through a v1
     * weights map. It is the table for the empty feed, the age limit (f1-old, 120 h), hidden stories
     * (tech-hidden; "hiding most of a card hides it") and the same headline from one outlet counting
     * once (f1-sky / f1-sky-dup). A failure lists every case that ranked differently; update the
     * fixture only for a deliberate ranker change.
     */
    @Test fun rankerRegressionCases() {
        val fixture = load("ranker_regression.json")
        val cases = fixture["cases"]?.jsonArray ?: error("ranker_regression.json has no \"cases\"")
        val failures = mutableListOf<String>()
        cases.forEachIndexed { i, element ->
            val case = element.jsonObject
            val expected = case["expect"] ?: error("cases[$i] has no \"expect\"")
            val actual = runCatching { rank(case) }.getOrElse { e -> failures += "cases[$i] threw $e"; return@forEachIndexed }
            if (actual != expected) failures += "cases[$i] ${case["name"] ?: "#$i"}: expected $expected, got $actual"
        }
        if (failures.isNotEmpty()) fail("${failures.size} case(s) differ:\n" + failures.joinToString("\n"))
        assertTrue("ranker_regression.json has no cases", cases.isNotEmpty())
    }

    private fun load(name: String): JsonObject {
        val stream = javaClass.classLoader?.getResourceAsStream(name)
            ?: error("$name is not on the test classpath (app/src/test/resources)")
        return Json.parseToJsonElement(stream.bufferedReader(Charsets.UTF_8).use { it.readText() }).jsonObject
    }

    private fun rank(case: JsonObject): JsonElement {
        val items = case["items"]!!.jsonArray.map { e ->
            val o = e.jsonObject
            FeedItem(
                id = o.str("id")!!,
                sourceId = o.str("sourceId")!!,
                topic = o.str("topic").orEmpty(),
                title = o.str("title").orEmpty(),
                link = o.str("link").orEmpty(),
                publisher = o.str("publisher").orEmpty(),
                publisherSite = o.str("publisherSite"),
                publishedAt = o["publishedAt"]!!.jsonPrimitive.longOrNull!!,
                imageUrl = o.str("imageUrl"),
                fromGoogleNews = o.bool("fromGoogleNews"),
                summary = o.str("summary"),
            )
        }
        val weights = case.obj("weights").mapValues { it.value.jsonPrimitive.doubleOrNull!! }
        val hidden = case.strings("hidden").toSet()
        val now = case["now"]!!.jsonPrimitive.longOrNull!!
        val cards = FeedRanker.rank(items, weights, hidden, now)
        return JsonArray(cards.map { c -> JsonArray((listOf(c.lead) + c.others).map { JsonPrimitive(it.id) }) })
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    private fun JsonObject.bool(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false
    private fun JsonObject.obj(key: String): JsonObject = this[key]?.jsonObject ?: JsonObject(emptyMap())
    private fun JsonObject.strings(key: String): List<String> =
        (this[key] as? JsonArray)?.map { it.jsonPrimitive.content } ?: emptyList()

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
            item("new", unrelated[0], 1.0, topic = "Politics", source = "src"),
            item("old", unrelated[1], 10.0, topic = "Spurs", source = "src"),
        )
        val boosted = FeedRanker.rank(items, mapOf(FeedStore.topicKey("Spurs") to 4.0), emptySet(), now)
        assertEquals("old", boosted.first().lead.id)
        val plain = FeedRanker.rank(items, emptyMap(), emptySet(), now)
        assertEquals("new", plain.first().lead.id)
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
    fun noMoreThanTwoCardsInARowShareATopic() {
        val items = unrelated.mapIndexed { i, t -> item("s$i", t, hoursAgo = 1.0 + i * 0.1, topic = "Sport", source = "src") } +
            item("p0", "Parliament debates new housing targets for councils", 3.0, topic = "Politics", source = "src")
        val topics = FeedRanker.rank(items, emptyMap(), emptySet(), now).map { it.lead.topic }
        assertEquals("Politics", topics[2])
    }

    // ---- Learning: entity interests, mutes and exploration slots ----

    @Test fun exploringFillsTheDaysSlotsWithANeutralTopic() {
        val ranked = FeedRanker.rank(feed(), model().scorer(now), emptySet(), now)
        val explored = ranked.withIndex().filter { it.value.exploring != null }
        assertTrue("something explored", explored.isNotEmpty())
        val slots = Exploration.slots(0.0, Exploration.rotation(now))
        explored.forEach { (index, card) ->
            assertTrue("slot $index", index in slots)
            assertEquals(card.lead.topic, card.exploring)
            assertTrue(card.lead.topic != "Sport")
            // Nothing related is known: new for you, not adjacent.
            assertNull(card.related)
        }
        assertNotNull(ranked[slots.first()].exploring)
        // The diversity rule still holds around it
        val topics = ranked.map { it.lead.topic }
        for (i in 2 until topics.size) {
            if (topics[i] == "Sport" && topics[i - 1] == "Sport") assertTrue("three Sport in a row at $i", topics[i - 2] != "Sport" || topics.drop(i).all { it == "Sport" })
        }
    }

    @Test fun noExplorationForV1WeightsOrAShortFeed() {
        val v1 = FeedRanker.rank(feed(), mapOf(InterestKeys.topic("Sport") to 3.0), emptySet(), now)
        assertTrue(v1.all { it.exploring == null })
        val short = FeedRanker.rank(feed().take(Exploration.MIN_CARDS - 4) + feed().takeLast(3), model().scorer(now), emptySet(), now)
        assertTrue(short.all { it.exploring == null })
    }

    @Test fun entityInterestLiftsAStory() {
        val items = listOf(
            item("a", "Lando Norris wins in Abu Dhabi", 6.0, "Formula 1", summary = "The reigning world champion Lando Norris won the race for McLaren in Abu Dhabi on a cold and windy evening."),
            item("b", distinct(1), 1.0, "Formula 1"),
        )
        val plain = FeedRanker.rank(items, InterestModel().scorer(now), emptySet(), now)
        assertEquals("b", plain.first().lead.id)
        val keys = FeedRanker.storyKeys(items[0])
        assertEquals(listOf("Lando Norris", "Abu Dhabi"), keys.entities.map { it.label }.take(2))
        var m = InterestModel()
        repeat(4) { m = m.apply(Signal.HEART, keys, now) }
        val learned = FeedRanker.rank(items, m.scorer(now), emptySet(), now)
        assertEquals("a", learned.first().lead.id)
    }

    @Test fun storyKeysLeaveOutTheTopicsOwnWords() {
        val spurs = item("s", "Tottenham Hotspur sign Brazilian winger Richarlison", 1.0, "Tottenham Hotspur", summary = "The club said Richarlison joins Tottenham Hotspur today.")
        val keys = FeedRanker.storyKeys(spurs, null)
        assertTrue(keys.entities.none { e -> "tottenham" in e.tokens || "hotspur" in e.tokens })
        assertEquals(InterestKeys.topic("Tottenham Hotspur"), keys.topicKey)
    }

    @Test fun mutedEntityHidesItsStories() {
        val items = listOf(
            item("a", "Lando Norris wins in Abu Dhabi", 1.0, "Formula 1", summary = "The reigning world champion Lando Norris won the race for McLaren in Abu Dhabi on a cold and windy evening."),
            item("b", distinct(1), 1.0, "Formula 1"),
        )
        val m = InterestModel().mute(InterestKeys.entity("norris"), true, now)
        val ranked = FeedRanker.rank(items, m.scorer(now), emptySet(), now)
        assertEquals(listOf("b"), ranked.map { it.lead.id })
        assertNull(ranked.first().exploring)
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

    // ---- Regression fixture helpers ----

    private fun load(name: String): JsonObject {
        val stream = javaClass.classLoader?.getResourceAsStream(name)
            ?: error("$name is not on the test classpath (app/src/test/resources)")
        return Json.parseToJsonElement(stream.bufferedReader(Charsets.UTF_8).use { it.readText() }).jsonObject
    }

    private fun rank(case: JsonObject): JsonElement {
        val items = case["items"]!!.jsonArray.map { e ->
            val o = e.jsonObject
            FeedItem(
                id = o.str("id")!!,
                sourceId = o.str("sourceId")!!,
                topic = o.str("topic").orEmpty(),
                title = o.str("title").orEmpty(),
                link = o.str("link").orEmpty(),
                publisher = o.str("publisher").orEmpty(),
                publisherSite = o.str("publisherSite"),
                publishedAt = o["publishedAt"]!!.jsonPrimitive.longOrNull!!,
                imageUrl = o.str("imageUrl"),
                fromGoogleNews = o.bool("fromGoogleNews"),
                summary = o.str("summary"),
            )
        }
        val weights = case.obj("weights").mapValues { it.value.jsonPrimitive.doubleOrNull!! }
        val hidden = case.strings("hidden").toSet()
        val now = case["now"]!!.jsonPrimitive.longOrNull!!
        val cards = FeedRanker.rank(items, weights, hidden, now)
        return JsonArray(cards.map { c -> JsonArray((listOf(c.lead) + c.others).map { JsonPrimitive(it.id) }) })
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    private fun JsonObject.bool(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false
    private fun JsonObject.obj(key: String): JsonObject = this[key]?.jsonObject ?: JsonObject(emptyMap())
    private fun JsonObject.strings(key: String): List<String> =
        (this[key] as? JsonArray)?.map { it.jsonPrimitive.content } ?: emptyList()
}

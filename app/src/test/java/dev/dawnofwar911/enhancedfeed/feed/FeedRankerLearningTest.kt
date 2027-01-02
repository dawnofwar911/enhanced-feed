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
import dev.dawnofwar911.enhancedfeed.learning.Signal
import dev.dawnofwar911.enhancedfeed.learning.StoryKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Feed learning v2 in the ranker: entity interests, mutes and exploration slots. */
class FeedRankerLearningTest {
    private val now = 1_767_225_600_000L
    private val hour = 3_600_000L

    private fun item(id: String, title: String, hoursAgo: Double, topic: String, summary: String? = null) = FeedItem(
        id = id,
        sourceId = "src-$topic",
        topic = topic,
        title = title,
        link = "https://example.com/$id",
        publisher = "Outlet $id",
        publisherSite = null,
        publishedAt = now - (hoursAgo * hour).toLong(),
        imageUrl = "https://example.com/$id.jpg",
        fromGoogleNews = false,
        summary = summary,
    )

    /** Headlines that share no words, so nothing clusters. */
    private fun distinct(n: Int) = "Alpha$n bravo$n charlie$n delta$n"

    private fun feed(): List<FeedItem> =
        (0 until 16).map { item("sport$it", distinct(it), 1.0 + it * 0.1, "Sport") } +
            listOf("Science", "Arts", "Health").mapIndexed { i, t -> item("x$i", distinct(100 + i), 8.0, t) }

    private fun model(): InterestModel {
        var m = InterestModel()
        repeat(3) { m = m.apply(Signal.HEART, StoryKeys("Sport", "src-Sport", "Outlet sport0"), now) }
        return m
    }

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
            item("a", "Lando Norris wins in Abu Dhabi", 6.0, "Formula 1", "The reigning world champion Lando Norris won the race for McLaren in Abu Dhabi on a cold and windy evening."),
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
        val spurs = item("s", "Tottenham Hotspur sign Brazilian winger Richarlison", 1.0, "Tottenham Hotspur", "The club said Richarlison joins Tottenham Hotspur today.")
        val keys = FeedRanker.storyKeys(spurs, null)
        assertTrue(keys.entities.none { e -> "tottenham" in e.tokens || "hotspur" in e.tokens })
        assertEquals(InterestKeys.topic("Tottenham Hotspur"), keys.topicKey)
    }

    @Test fun mutedEntityHidesItsStories() {
        val items = listOf(
            item("a", "Lando Norris wins in Abu Dhabi", 1.0, "Formula 1", "The reigning world champion Lando Norris won the race for McLaren in Abu Dhabi on a cold and windy evening."),
            item("b", distinct(1), 1.0, "Formula 1"),
        )
        val m = InterestModel().mute(InterestKeys.entity("norris"), true, now)
        val ranked = FeedRanker.rank(items, m.scorer(now), emptySet(), now)
        assertEquals(listOf("b"), ranked.map { it.lead.id })
        assertNull(ranked.first().exploring)
    }
}

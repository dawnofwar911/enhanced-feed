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
package dev.dawnofwar911.enhancedfeed.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Related topics: the co-occurrence graph, the hunt's plan and rate limits, and adjacency. */
class RelatedTopicsTest {
    private val now = 1_767_225_600_000L
    private val hour = 3_600_000L

    private fun e(label: String) = StoryKeys.Entity(label.lowercase().split(' ').toSet(), label)
    private fun node(label: String) = RelatedGraph.Node(ReadingDays.phrase(label.lowercase().split(' ').toSet()), label)

    /** You read a lot about Lando Norris. */
    private fun model(): InterestModel {
        var m = InterestModel()
        val norris = StoryKeys("Formula 1", "src", "Outlet", listOf(e("Lando Norris")))
        repeat(4) { m = m.apply(Signal.SAVE, norris, now) }
        return m
    }

    /** Lando Norris keeps appearing next to Oscar Piastri and McLaren, once next to Monaco. */
    private fun graph(): RelatedGraph {
        var g = RelatedGraph()
        repeat(3) { g = g.record(listOf(node("Lando Norris"), node("Oscar Piastri"), node("McLaren")), emptyList(), now) }
        g = g.record(listOf(node("Lando Norris")), listOf(node("Monaco")), now)
        return g
    }

    @Test fun storiesYouEngageWithLinkTheirSubjects() {
        val g = graph()
        val norris = node("Lando Norris").key
        assertEquals(3.0, g.weight(norris, node("Oscar Piastri").key, now), 1e-9)
        assertEquals(RelatedGraph.COVERAGE_WEIGHT, g.weight(norris, node("Monaco").key, now), 1e-9)
        assertEquals(setOf("Oscar Piastri", "McLaren"), g.neighbours(norris, now).take(2).map { g.label(it.first) }.toSet())
        // Links fade: half after 30 days.
        assertEquals(1.5, g.weight(norris, node("Oscar Piastri").key, now + RelatedGraph.HALF_LIFE_MS), 1e-9)
        // Round trip.
        val back = RelatedGraph.decode(g.encode())
        assertEquals(g.size, back.size)
        assertEquals(3.0, back.weight(norris, node("McLaren").key, now), 1e-9)
        // A story's topic is a subject, never "Top stories"; related coverage gives only names.
        val story = StoryKeys("Top stories", "top:headlines", "Outlet", listOf(e("Lando Norris")))
        assertEquals(listOf(node("Lando Norris").key), RelatedGraph.nodes(story).map { it.key })
    }

    @Test fun theGraphStaysBounded() {
        var g = RelatedGraph()
        for (i in 0 until 700) g = g.record((0 until 4).map { node("Name$i Part$it") }, emptyList(), now + i)
        assertTrue(g.size <= RelatedGraph.MAX_EDGES)
    }

    @Test fun huntsWhatIsLinkedToYourStrongestInterestsButNotYetYours() {
        val plan = RelatedTopics.plan(graph(), model(), followed = emptySet(), now = now)
        // Monaco is linked too weakly; Lando Norris is the anchor itself.
        assertEquals(setOf("Oscar Piastri", "McLaren"), plan.map { it.query }.toSet())
        assertTrue(plan.all { it.anchor == "Lando Norris" && it.kind == RelatedTopics.Kind.RELATED })
        assertTrue(plan.all { it.sourceId.startsWith(RelatedTopics.RELATED_PREFIX) })
        // Something you already follow as a topic, or follow / mute as a name, isn't hunted.
        assertEquals(listOf("Oscar Piastri"), RelatedTopics.plan(graph(), model(), followed = setOf("mclaren"), now = now).map { it.query })
        val muted = model().mute(InterestKeys.entity("piastri"), true, now)
        assertEquals(listOf("McLaren"), RelatedTopics.plan(graph(), muted, emptySet(), now).map { it.query })
        // Nothing learned: nothing to hunt from.
        assertTrue(RelatedTopics.plan(graph(), InterestModel(), emptySet(), now).isEmpty())
    }

    @Test fun atMostSixSearchesTakingTurnsBetweenInterests() {
        var m = InterestModel()
        var g = RelatedGraph()
        for (a in 0 until 3) {
            val anchor = "Anchor$a Person$a"
            repeat(4) { m = m.apply(Signal.SAVE, StoryKeys("Topic", "src", "Outlet", listOf(e(anchor))), now) }
            for (r in 0 until 5) repeat(2) { g = g.record(listOf(node(anchor), node("Related$a Thing$r")), emptyList(), now) }
        }
        val plan = RelatedTopics.plan(g, m, emptySet(), now)
        assertEquals(RelatedTopics.MAX_RELATED, plan.size)
        // Each interest gets two before any gets a third.
        assertEquals(setOf(2), plan.groupingBy { it.anchor }.eachCount().values.toSet())
        assertTrue(RelatedTopics.plan(g, m, emptySet(), now, max = 0).isEmpty())
    }

    @Test fun rateLimitsAndDataSettings() {
        assertEquals(RelatedTopics.Budget(6, 3), RelatedTopics.budget(lighterFeed = false, metered = false))
        assertEquals(RelatedTopics.Budget(0, 0), RelatedTopics.budget(lighterFeed = true, metered = false))
        assertEquals(RelatedTopics.Budget(0, 0), RelatedTopics.budget(lighterFeed = true, metered = true))
        val metered = RelatedTopics.budget(lighterFeed = false, metered = true)
        assertTrue(metered.related in 1 until 6 && metered.volume in 1 until 3)
        // A plan holds for 6 hours (its searches are read from the cache in between).
        val state = RelatedTopics.State(listOf(RelatedTopics.Query(RelatedTopics.Kind.RELATED, "Oscar Piastri", "Lando Norris")), plannedAt = now)
        assertTrue(RelatedTopics.State().due(now))
        assertTrue(!state.due(now + 5 * hour))
        assertTrue(state.due(now + 6 * hour))
        assertTrue(state.due(now - hour))
        assertEquals(RelatedTopics.CACHE_MS, 6 * hour)
        assertEquals(mapOf("rel:oscar piastri" to "Lando Norris"), state.anchors)
        assertEquals(state, RelatedTopics.State.decode(state.encode()))
    }

    @Test fun volumeForInterestsTheFeedIsShortOf() {
        val m = model().pin(InterestKeys.entity("verstappen"), true, now, "Max Verstappen").pin(InterestKeys.entity("max"), true, now, "Max Verstappen")
        val wanted = RelatedTopics.volume(m, emptySet(), { if (it.label == "Lando Norris") 10 else 0 }, now)
        assertEquals(listOf("Max Verstappen"), wanted.map { it.query })
        assertTrue(wanted.all { it.kind == RelatedTopics.Kind.VOLUME && it.sourceId == "int:max verstappen" })
        // A topic you follow already brings it; a budget of 0 asks nothing.
        assertTrue(RelatedTopics.volume(m, setOf("max verstappen"), { 0 }, now).none { it.query == "Max Verstappen" })
        assertTrue(RelatedTopics.volume(m, emptySet(), { 0 }, now, max = 0).isEmpty())
    }

    @Test fun adjacencyFindsRelatedStoriesNotOnesYouKnow() {
        val adjacency = RelatedTopics.Adjacency(model(), graph(), mapOf("rel:mclaren" to "Lando Norris"), now)
        val piastri = StoryKeys("Sport", "src", "Outlet", listOf(e("Oscar Piastri")))
        assertEquals("Lando Norris", adjacency.anchorFor(piastri))
        // A story naming Norris himself is yours, not exploring.
        assertNull(adjacency.anchorFor(StoryKeys("Sport", "src", "Outlet", listOf(e("Oscar Piastri"), e("Lando Norris")))))
        // Unrelated: nothing.
        assertNull(adjacency.anchorFor(StoryKeys("Sport", "src", "Outlet", listOf(e("Ada Lovelace")))))
        // Anything the hunt fetched is adjacent to what it was hunted for.
        assertEquals("Lando Norris", adjacency.anchorFor(StoryKeys("McLaren", "rel:mclaren", "Outlet")))
    }
}

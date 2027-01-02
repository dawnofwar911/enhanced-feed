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
package dev.dawnofwar911.enhancedfeed.learning

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplorationAndWhyTest {
    private val now = 1_767_225_600_000L

    @Test fun slotsAreSpreadOutAndNeverAdjacent() {
        for (seed in 0 until 60) {
            for (progress in listOf(0.0, 0.5, 1.0)) {
                val slots = Exploration.slots(progress, seed)
                assertTrue(slots.first() in Exploration.FIRST_MIN..Exploration.FIRST_MIN + 2)
                slots.zipWithNext().forEach { (a, b) -> assertTrue("gap ${b - a} at seed $seed", b - a >= Exploration.MIN_GAP) }
            }
        }
        // Positions vary: not a fixed every-nth pattern, and not the same every day.
        val today = Exploration.slots(0.0, 1)
        assertTrue(today.zipWithNext().map { (a, b) -> b - a }.distinct().size > 1)
        assertTrue(today != Exploration.slots(0.0, 2))
        // Stable through the day: the same seed gives the same positions.
        assertEquals(today, Exploration.slots(0.0, 1))
    }

    @Test fun aboutOneInFiveColdAndOneInSixOrSevenMature() {
        fun averageGap(progress: Double): Double {
            val gaps = (0 until 200).flatMap { seed -> Exploration.slots(progress, seed).zipWithNext().map { (a, b) -> b - a } }
            return gaps.average()
        }
        val cold = averageGap(0.0)
        val mature = averageGap(1.0)
        assertTrue("cold gap $cold", cold in 4.7..5.3)
        assertTrue("mature gap $mature", mature in 6.0..7.0)
        assertTrue(averageGap(0.5) in cold..mature)
        assertEquals(Exploration.WARM_GAP, Exploration.meanGap(0.0), 1e-9)
        assertEquals(Exploration.MATURE_GAP, Exploration.meanGap(2.0), 1e-9)
    }

    @Test fun twoInThreeExploringCardsPreferAdjacent() {
        val wants = (0 until 30).map { Exploration.wantsAdjacent(it) }
        assertEquals(20, wants.count { it })
        assertEquals(listOf(true, true, false), wants.take(3))
    }

    @Test fun topicsTakeTurns() {
        data class C(val id: String, val topic: String)
        val cands = listOf(C("s1", "Science"), C("s2", "Science"), C("a1", "Arts"), C("h1", "Health"))
        // Sorted topics: arts, health, science; rotation picks the starting one
        assertEquals("a1", Exploration.pick(cands, { it.topic }, emptySet(), 0)?.id)
        assertEquals("h1", Exploration.pick(cands, { it.topic }, emptySet(), 1)?.id)
        assertEquals("s1", Exploration.pick(cands, { it.topic }, emptySet(), 2)?.id)
        assertEquals("s1", Exploration.pick(cands, { it.topic }, setOf("arts", "health"), 0)?.id)
        // Every topic used: start again from today's
        assertEquals("a1", Exploration.pick(cands, { it.topic }, setOf("arts", "health", "science"), 3)?.id)
        assertNull(Exploration.pick(emptyList<C>(), { it.topic }, emptySet(), 0))
        assertTrue(Exploration.rotation(now + InterestModel.DAY_MS) == Exploration.rotation(now) + 1)
    }

    private val mclaren = StoryKeys.Entity(setOf("mclaren"), "McLaren")
    private val story = StoryKeys("Formula 1", "bbc-f1", "BBC Sport", listOf(mclaren), "BBC Sport · Formula 1")

    @Test fun whyNamesTheStrongestReason() {
        val m = InterestModel().apply(Signal.HEART, story, now)
        assertEquals("Because you read about McLaren", WhyThis.text(story, m, now))
        assertEquals("Because you read about McLaren · New for you · Exploring: Science", WhyThis.text(story, m, now, exploring = "Science"))
        val pinned = m.pin(InterestKeys.entity("mclaren"), true, now)
        assertEquals("Because you follow McLaren", WhyThis.text(story, pinned, now))
    }

    @Test fun whyFallsBackToTopicOutletAndSource() {
        val plain = story.copy(entities = emptyList())
        val topic = InterestModel().nudge(mapOf(plain.topicKey to 0.3), emptyMap(), now)
        assertEquals("Because you read about Formula 1", WhyThis.text(plain, topic, now))
        val outlet = InterestModel().nudge(mapOf(plain.publisherKey to 0.3), emptyMap(), now)
        assertEquals("Because you often read BBC Sport", WhyThis.text(plain, outlet, now))
        assertEquals("Latest from BBC Sport · Formula 1, one of your sources", WhyThis.text(plain, InterestModel(), now))
        assertEquals("New for you · Exploring: Science", WhyThis.text(plain.copy(topic = "Science"), InterestModel(), now, "Science"))
        // Faded interests are no longer a reason
        assertFalse(WhyThis.text(plain, topic, now + 400L * InterestModel.DAY_MS).startsWith("Because"))
    }

    @Test fun whyNamesTheInterestAnAdjacentStoryIsRelatedTo() {
        val piastri = StoryKeys("Oscar Piastri", "rel:oscar piastri", "The Example Times", emptyList())
        assertEquals("Exploring: related to McLaren", WhyThis.text(piastri, InterestModel(), now, exploring = "Oscar Piastri", related = "McLaren"))
        // A reason naming the same interest isn't repeated.
        val m = InterestModel().apply(Signal.HEART, story, now)
        assertEquals("Exploring: related to McLaren", WhyThis.text(story, m, now, exploring = "Formula 1", related = "McLaren"))
        assertEquals(
            listOf(WhyThis.Kind.RELATED),
            WhyThis.reasons(piastri, InterestModel(), now, exploring = "Oscar Piastri", related = "McLaren").map { it.kind },
        )
    }
}

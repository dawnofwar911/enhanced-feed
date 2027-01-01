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

    @Test fun everyEighthSlot() {
        val slots = (0 until 40).filter { Exploration.isSlot(it) }
        assertEquals(listOf(7, 15, 23, 31, 39), slots)
    }

    @Test fun aWarmUpWeekExploresEveryFifthCard() {
        val day = InterestModel.DAY_MS
        assertEquals(listOf(4, 9, 14, 19), (0 until 20).filter { Exploration.isSlot(it, Exploration.WARM_UP_EVERY) })
        assertEquals(Exploration.WARM_UP_EVERY, Exploration.every(now, now))
        assertEquals(Exploration.WARM_UP_EVERY, Exploration.every(now, now + 7 * day - 1))
        assertEquals(Exploration.EVERY, Exploration.every(now, now + 7 * day))
        // An install from before warm-ups (0) never has one; a clock set back doesn't start one.
        assertEquals(Exploration.EVERY, Exploration.every(0L, now))
        assertEquals(Exploration.EVERY, Exploration.every(now, now - day))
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
        assertEquals("Because you read about McLaren · Exploring: Science", WhyThis.text(story, m, now, exploring = "Science"))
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
        assertEquals("Exploring: Science", WhyThis.text(plain.copy(topic = "Science"), InterestModel(), now, "Science"))
        // Faded interests are no longer a reason
        assertFalse(WhyThis.text(plain, topic, now + 400L * InterestModel.DAY_MS).startsWith("Because"))
    }
}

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
import org.junit.Test

/** The "Why this story" line ([WhyThis]): its reasons, in order, and their text. */
class WhyThisTest {
    private val now = 1_767_225_600_000L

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

    @Test fun whyReasonsAreStructuredForTranslation() {
        assertEquals(listOf(WhyThis.Reason(WhyThis.Kind.LATEST_FROM, "BBC Sport · Formula 1")), WhyThis.reasons(story, InterestModel(), now))
        assertEquals(listOf(WhyThis.Reason(WhyThis.Kind.TOP_STORIES, "")), WhyThis.reasons(story, InterestModel(), now, topStories = true))
        assertEquals(
            listOf(WhyThis.Reason(WhyThis.Kind.NEW_FOR_YOU, ""), WhyThis.Reason(WhyThis.Kind.EXPLORING, "Science")),
            WhyThis.reasons(story, InterestModel(), now, exploring = "Science", topStories = true),
        )
        assertEquals("From Top stories, headlines beyond your sources", WhyThis.text(story, InterestModel(), now, topStories = true))
    }
}

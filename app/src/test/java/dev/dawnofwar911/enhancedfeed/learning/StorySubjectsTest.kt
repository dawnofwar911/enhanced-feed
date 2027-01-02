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
import org.junit.Assert.assertTrue
import org.junit.Test

/** The card menu's Follow / Not interested ([StorySubjects]) and the localisable Why reasons. */
class StorySubjectsTest {
    private val now = 1_767_225_600_000L
    private val norris = StoryKeys.Entity(setOf("lando", "norris"), "Lando Norris")
    private val mclaren = StoryKeys.Entity(setOf("mclaren"), "McLaren")
    private val story = StoryKeys("Formula 1", "bbc-f1", "BBC Sport", listOf(norris, mclaren), "BBC Sport · Formula 1")

    @Test fun offersTheHeadlinesFirstEntityAndTheTopic() {
        val subjects = StorySubjects.of(story, InterestModel(), now)
        assertEquals(listOf(StorySubjects.Kind.ENTITY, StorySubjects.Kind.TOPIC), subjects.map { it.kind })
        assertEquals("Lando Norris", subjects[0].label)
        assertEquals(listOf("e:lando", "e:norris"), subjects[0].keys)
        assertEquals(listOf("t:formula 1"), subjects[1].keys)
        assertTrue(subjects.none { it.following })
    }

    @Test fun theStrongestEntityIsTheOneYouReadAboutMost() {
        val m = InterestModel().apply(Signal.HEART, story.copy(entities = listOf(mclaren)), now)
        assertEquals("McLaren", StorySubjects.of(story, m, now).first().label)
    }

    @Test fun followingPinsEveryTokenAndShowsFollowing() {
        val subject = StorySubjects.of(story, InterestModel(), now).first()
        val m = StorySubjects.follow(InterestModel(), subject, true, now)
        assertTrue(m["e:lando"]!!.pinned && m["e:norris"]!!.pinned)
        assertEquals("Lando Norris", m["e:norris"]!!.label)
        val again = StorySubjects.of(story, m, now).first()
        assertTrue(again.following)
        assertEquals(listOf(WhyThis.Reason(WhyThis.Kind.FOLLOW, "Lando Norris")), WhyThis.reasons(story, m, now))
        // Following ✓ again unfollows.
        val off = StorySubjects.follow(m, again, false, now)
        assertFalse(StorySubjects.of(story, off, now).first().following)
    }

    @Test fun notInterestedMutesSoTheStoryHides() {
        val topic = StorySubjects.of(story, InterestModel(), now).first { it.kind == StorySubjects.Kind.TOPIC }
        val m = StorySubjects.mute(InterestModel(), topic, now)
        assertTrue(m.isMuted("t:formula 1"))
        assertEquals(0.0, m.storyMultiplier(story, now), 0.0)
    }

    @Test fun theTopicIsLeftOutWhenAskedOrWhenItIsTheEntity() {
        assertEquals(listOf(StorySubjects.Kind.ENTITY), StorySubjects.of(story, InterestModel(), now, skipTopic = true).map { it.kind })
        val same = StoryKeys("McLaren", "s", "P", listOf(mclaren))
        assertEquals(1, StorySubjects.of(same, InterestModel(), now).size)
        val none = StoryKeys("Science", "s", "P")
        assertEquals(listOf(StorySubjects.Kind.TOPIC), StorySubjects.of(none, InterestModel(), now).map { it.kind })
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

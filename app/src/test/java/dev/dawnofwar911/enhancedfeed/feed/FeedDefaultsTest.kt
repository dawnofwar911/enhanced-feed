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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cold start (Jan 2027, docs/LEARNING.md): a new install follows nothing and nothing personal
 * ships; an install from before keeps its old defaults.
 */
class FeedDefaultsTest {
    @Test
    fun starterSetHasNoDuplicatesAndAddedIdsAreInIt() {
        val ids = FeedDefaults.sources().map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.containsAll(FeedDefaults.ADDED_DEC_2026))
    }

    @Test
    fun addedBuiltInsArriveOffOnAnExistingInstall() {
        FeedDefaults.sources().filter { it.id in FeedDefaults.ADDED_DEC_2026 }.forEach {
            assertFalse(FeedDefaults.forExistingInstall(it).enabled)
        }
        val other = FeedDefaults.sources().first { it.id !in FeedDefaults.ADDED_DEC_2026 }
        assertEquals(other, FeedDefaults.forExistingInstall(other))
    }

    @Test
    fun aNewInstallFollowsNothing() {
        for (edition in Edition.entries) {
            val sources = FeedDefaults.sources(edition)
            // No Google News topic ships; every publication is a suggestion, switched off.
            assertTrue("$edition ships no topics", sources.none { it.kind == FeedSource.Kind.GOOGLE_NEWS })
            assertTrue("$edition ships nothing on", sources.none { it.enabled })
            assertTrue(sources.none { it.fromReading != null })
        }
        // The niche picks of the old catalogue are gone from it.
        val niche = setOf("Formula 1", "Game development", "Cars", "Android", "Electric cars")
        assertTrue(Edition.entries.flatMap { FeedDefaults.sources(it) }.none { it.topic in niche })
        // Setup offers only broad topics, none followed.
        val chips = TopicChips.split(FeedDefaults.sources(Edition.UK), FeedDefaults.PRESET_TOPICS)
        assertTrue(chips.following.isEmpty())
        assertEquals(FeedDefaults.PRESET_TOPICS, chips.suggested)
        assertTrue(FeedDefaults.PRESET_TOPICS.none { it in niche || it == "Premier League" })
    }

    @Test
    fun anOlderInstallKeepsItsOldStarterSet() {
        val legacy = FeedDefaults.legacySources(Edition.UK)
        assertEquals(FeedDefaults.sources(Edition.UK).map { it.id }, legacy.map { it.id })
        val on = legacy.filter { it.enabled }.map { it.title }
        assertEquals(listOf("BBC News", "BBC Sport · Football", "BBC News · Technology", "BBC News · Science", "The Verge", "Ars Technica"), on)
        assertTrue(FeedDefaults.legacySources(Edition.DE).any { it.title == "tagesschau" && it.enabled })
        // Film & TV and Gaming were off in the old defaults too.
        assertTrue(legacy.none { it.enabled && (it.topic == FeedDefaults.FILM_TV || it.topic == FeedDefaults.GAMING) })
    }

    @Test
    fun retiredBuiltInsKeepTheirRegionsAndCountAsKnown() {
        val f1 = "rss:https://feeds.bbci.co.uk/sport/formula1/rss.xml"
        assertEquals(setOf(Edition.UK), FeedDefaults.regionsOf(f1))
        assertFalse(FeedDefaults.availableIn(f1, Edition.US))
        assertTrue(f1 in FeedDefaults.ALL_IDS)
    }

    @Test
    fun defaultsGenerationIsDecidedOnce() {
        assertEquals(DefaultsGen.NEUTRAL, DefaultsGen.decide(null, hadFeedData = false))
        assertEquals(DefaultsGen.LEGACY, DefaultsGen.decide(null, hadFeedData = true))
        // Once stored, it never changes (a new install's own data doesn't make it "existing").
        assertEquals(DefaultsGen.NEUTRAL, DefaultsGen.decide(2, hadFeedData = true))
        assertEquals(DefaultsGen.LEGACY, DefaultsGen.decide(1, hadFeedData = false))
        assertEquals(DefaultsGen.NEUTRAL, DefaultsGen.decide(99, hadFeedData = false))
    }

    @Test
    fun fromReadingSurvivesJson() {
        val s = FeedSource.googleNews("Lunar missions").copy(fromReading = "ph:lunar missions")
        assertEquals(s, FeedSource.fromJson(s.toJson()))
        val plain = FeedSource.googleNews("Climate")
        assertFalse(plain.toJson().has("fromReading"))
        assertEquals(plain, FeedSource.fromJson(plain.toJson()))
    }
}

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
import org.junit.Assert.assertNull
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

    @Test
    fun ukListIsThePublicationCatalogue() {
        // Jan 2027: only publications ship (no built-in Google News topics), all switched off.
        val uk = FeedDefaults.sources(Edition.UK)
        assertEquals(FeedDefaults.sources(), uk)
        // No topics and nothing switched on: aNewInstallFollowsNothing (every edition).
        assertTrue(uk.any { it.title == "BBC News" })
        assertFalse(uk.any { it.title == "NPR News" || it.title == "tagesschau" })
        assertEquals(20, uk.size)
        assertEquals(6, uk.count { it.id !in FILM_GAMING_IDS })
    }

    @Test
    fun filmTvAndGamingBuiltInsShipOffWithTheirRegionTags() {
        val uk = FeedDefaults.sources(Edition.UK)
        val us = FeedDefaults.sources(Edition.US)
        val de = FeedDefaults.sources(Edition.DE)
        // Every Film & TV and Gaming publication is off, counts towards its topic.
        val filmTv = uk.filter { it.kind == FeedSource.Kind.RSS && it.topic == FeedDefaults.FILM_TV }
        val gaming = uk.filter { it.kind == FeedSource.Kind.RSS && it.topic == FeedDefaults.GAMING }
        assertEquals(
            listOf("Collider", "IGN · Movies", "Empire", "Deadline", "Variety", "The Hollywood Reporter", "Screen Rant", "/Film",
                "BBC News · Entertainment & Arts", "BBC Culture", "The Guardian · Film"),
            filmTv.map { it.title },
        )
        assertEquals(listOf("IGN · Games", "Eurogamer", "VGC"), gaming.map { it.title })
        (filmTv + gaming).forEach {
            assertFalse("${it.title} ships off", it.enabled)
            assertTrue(it.builtIn)
            assertTrue(it.url.startsWith("https://"))
        }
        // UK-only: Empire, the BBC and the Guardian, Eurogamer; the rest are international.
        val ukOnly = setOf("Empire", "BBC News · Entertainment & Arts", "BBC Culture", "The Guardian · Film", "Eurogamer")
        (filmTv + gaming).forEach {
            if (it.title in ukOnly) {
                assertEquals(setOf(Edition.UK), FeedDefaults.regionsOf(it.id))
                assertFalse("${it.title} not in US", us.any { s -> s.id == it.id })
            } else {
                assertNull(FeedDefaults.regionsOf(it.id))
                assertTrue("${it.title} in DE", de.any { s -> s.id == it.id })
            }
        }
    }

    @Test
    fun everyEditionHasItsOwnNewsAndTheInternationalSites() {
        for (e in Edition.entries) {
            val list = FeedDefaults.sources(e)
            assertTrue("$e has The Verge", list.any { it.title == "The Verge" })
            assertTrue("$e has a regional publication", list.any { FeedDefaults.regionsOf(it.id)?.contains(e) == true })
            assertEquals("$e ids unique", list.size, list.map { it.id }.toSet().size)
            assertTrue("$e ships nothing switched on", list.none { it.enabled })
            assertTrue("$e ids are all known", FeedDefaults.ALL_IDS.containsAll(list.map { it.id }))
        }
    }

    private companion object {
        val FILM_GAMING_IDS: Set<String> by lazy {
            FeedDefaults.sources(Edition.UK)
                .filter { it.topic == FeedDefaults.FILM_TV || it.topic == FeedDefaults.GAMING }
                .mapTo(HashSet()) { it.id }
        }
    }
}

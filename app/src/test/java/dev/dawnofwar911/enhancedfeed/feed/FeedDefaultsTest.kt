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

/** The neutral starter set, and that an update doesn't switch new built-ins on for an existing feed. */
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
    fun aNewInstallStartsNeutral() {
        // Jan 2027: no personal topics on by default; they are suggestions in setup and Topics.
        for (edition in Edition.entries) {
            val sources = FeedDefaults.sources(edition)
            val topics = sources.filter { it.kind == FeedSource.Kind.GOOGLE_NEWS }
            assertTrue(topics.isNotEmpty())
            assertTrue("$edition topics ship off", topics.none { it.enabled })
            val niche = setOf("Formula 1", "Game development", "Cars", "Android", "Electric cars")
            assertTrue("$edition niche publications ship off", sources.none { it.enabled && it.topic in niche })
            // Something general is still on, besides Top stories.
            assertTrue("$edition has a publication on", sources.any { it.enabled && it.kind == FeedSource.Kind.RSS })
        }
        // The topics are offered as chips in first-run setup (suggestions).
        val chips = TopicChips.split(FeedDefaults.sources(Edition.UK), FeedDefaults.PRESET_TOPICS)
        assertTrue(chips.following.isEmpty())
        assertTrue(chips.suggested.containsAll(listOf("Formula 1", "Premier League", "Game development", "Electric cars", "Android")))
    }
}

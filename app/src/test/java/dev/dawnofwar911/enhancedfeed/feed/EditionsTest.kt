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

class EditionsTest {
    @Test
    fun editionFromLocale() {
        assertEquals(Edition.UK, Edition.fromLocale("en", "GB"))
        assertEquals(Edition.US, Edition.fromLocale("en", "US"))
        assertEquals(Edition.DE, Edition.fromLocale("de", "AT"))
        assertEquals(Edition.BR, Edition.fromLocale("pt", "BR"))
        assertEquals(Edition.BR, Edition.fromLocale("pt", "PT"))
        assertEquals(Edition.UK, Edition.fromLocale("en", "NZ"))
        assertEquals(Edition.DE, Edition.fromLocale("ja", "DE"))
        assertEquals(Edition.UK, Edition.fromLocale("ja", "JP"))
        assertEquals(Edition.UK, Edition.fromLocale(null, null))
    }

    @Test
    fun keysAreUniqueAndRoundTrip() {
        assertEquals(Edition.entries.size, Edition.entries.map { it.key }.toSet().size)
        for (e in Edition.entries) assertEquals(e, Edition.fromKey(e.key))
        assertNull(Edition.fromKey("xx"))
    }

    @Test
    fun legacyEditionKeepsTheExistingList() {
        // The UK list is what installs from before editions have (ids and Google News URLs), plus the
        // Film & TV and Gaming built-ins, which ship switched off.
        val uk = FeedDefaults.sources(Edition.UK)
        assertEquals(FeedDefaults.sources(), uk)
        assertTrue(uk.first { it.id == "gnews:formula 1" }.url.endsWith("&hl=en-GB&gl=GB&ceid=GB:en"))
        assertTrue(uk.any { it.title == "BBC News" })
        assertFalse(uk.any { it.title == "NPR News" || it.title == "tagesschau" })
        assertEquals(34, uk.size)
        assertEquals(18, uk.count { it.id !in FILM_GAMING_IDS })
    }

    @Test
    fun filmTvAndGamingBuiltInsShipOffWithTheirRegionTags() {
        val uk = FeedDefaults.sources(Edition.UK)
        val us = FeedDefaults.sources(Edition.US)
        val de = FeedDefaults.sources(Edition.DE)
        // Google News topics in every edition, searched in it, switched off (suggestions).
        for ((e, list) in listOf(Edition.UK to uk, Edition.US to us, Edition.DE to de)) {
            for (name in listOf("Film & TV", "Gaming")) {
                val t = list.first { it.id == "gnews:" + name.lowercase() }
                assertEquals(FeedSource.Kind.GOOGLE_NEWS, t.kind)
                assertTrue(t.builtIn)
                assertFalse("$name off in $e", t.enabled)
                assertTrue(t.url.endsWith(e.googleNewsParams))
            }
        }
        assertTrue(uk.first { it.id == "gnews:film & tv" }.url.contains("q=Film+%26+TV&"))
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
    fun filmTvAndGamingArePresetSuggestions() {
        assertTrue("Film & TV" in FeedDefaults.PRESET_TOPICS)
        assertTrue("Gaming" in FeedDefaults.PRESET_TOPICS)
        val chips = TopicChips.split(FeedDefaults.sources(Edition.UK), FeedDefaults.PRESET_TOPICS)
        assertTrue(chips.suggested.containsAll(listOf("Film & TV", "Gaming")))
        assertFalse(chips.following.any { it.query == "Film & TV" || it.query == "Gaming" })
    }

    private companion object {
        val FILM_GAMING_IDS: Set<String> by lazy {
            FeedDefaults.sources(Edition.UK)
                .filter { it.topic == FeedDefaults.FILM_TV || it.topic == FeedDefaults.GAMING }
                .mapTo(HashSet()) { it.id }
        }
    }

    @Test
    fun everyEditionHasItsOwnNewsAndTheInternationalSites() {
        for (e in Edition.entries) {
            val list = FeedDefaults.sources(e)
            assertTrue("$e has The Verge", list.any { it.title == "The Verge" })
            assertTrue("$e has a regional publication", list.any { FeedDefaults.regionsOf(it.id)?.contains(e) == true })
            assertEquals("$e ids unique", list.size, list.map { it.id }.toSet().size)
            list.filter { it.kind == FeedSource.Kind.GOOGLE_NEWS }.forEach { assertTrue(it.url.endsWith(e.googleNewsParams)) }
        }
    }

    @Test
    fun switchingMovesTopicsReplacesRegionalBuiltInsAndKeepsYours() {
        val mine = FeedSource.rss("https://example.com/feed", "Mine", "Stuff", null)
        val myTopic = FeedSource.googleNews("Godot Engine")
        val ukDisabledVerge = FeedDefaults.sources(Edition.UK).map { if (it.title == "The Verge") it.copy(enabled = false) else it }
        val de = Edition.switch(ukDisabledVerge + mine + myTopic, Edition.DE)
        assertFalse(de.any { it.title == "BBC News" })
        assertTrue(de.any { it.title == "tagesschau" && it.enabled })
        assertTrue(de.contains(mine))
        assertTrue(de.first { it.id == myTopic.id }.url.endsWith(Edition.DE.googleNewsParams))
        assertFalse("your choice on an international built-in stays", de.first { it.title == "The Verge" }.enabled)
        // And back: the UK built-ins return as shipped.
        val back = Edition.switch(de, Edition.UK)
        assertTrue(back.any { it.title == "BBC News" })
        assertFalse(back.any { it.title == "tagesschau" })
        assertTrue(back.first { it.id == "gnews:formula 1" }.url.endsWith(Edition.UK.googleNewsParams))
    }

    @Test
    fun allIdsCoverEveryEdition() {
        assertTrue(FeedDefaults.ALL_IDS.containsAll(FeedDefaults.sources(Edition.PL).map { it.id }))
        assertTrue(FeedDefaults.ALL_IDS.containsAll(FeedDefaults.sources(Edition.UK).map { it.id }))
    }

    @Test fun acceptLanguageFollowsTheEdition() {
        assertEquals("en-GB,en;q=0.8", Edition.UK.acceptLanguage)
        assertEquals("en-US,en;q=0.8", Edition.US.acceptLanguage)
        assertEquals("de,en;q=0.5", Edition.DE.acceptLanguage)
        assertEquals("pt-BR,pt;q=0.8,en;q=0.5", Edition.BR.acceptLanguage)
    }
}

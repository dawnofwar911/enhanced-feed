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
import org.junit.Assert.assertTrue
import org.junit.Test

/** The clickbait headline penalty ([Clickbait]) and its effect in the ranker. */
class ClickbaitTest {

    private val plain = listOf(
        "Norris wins Abu Dhabi Grand Prix to clinch first world title",
        "Bank of England holds interest rates at 4%",
        "NASA and ESA agree joint Mars sample return plan",
        "Godot 4.6 released with new rendering backend",
        "Tottenham sign Brazilian winger in record deal",
        "UK inflation falls to 2.1% in November",
        "This week in games: the biggest releases of December",
        "BBC and ITV confirm Christmas Day schedules",
    )

    private val bait = listOf(
        "You won't believe what this F1 driver said after the race",
        "This is why everyone is quitting their jobs",
        "Fans are losing it over the new trailer",
        "10 things you didn't know about the iPhone",
        "SHOCKING: YOU NEED TO SEE THIS INCREDIBLE FOOTAGE",
        "Here's what happened next",
        "Is this the end of the electric car?",
        "Doctors hate this one weird trick!",
        "The real reason the new console is late",
        "This simple trick will change everything",
    )

    @Test fun plainHeadlinesAreNotPenalised() {
        for (t in plain) assertEquals(t, 1.0, Clickbait.multiplier(t), 0.0)
    }

    @Test fun clickbaitHeadlinesArePenalised() {
        for (t in bait) assertTrue("$t scored ${Clickbait.score(t)}", Clickbait.multiplier(t) < 1.0)
    }

    @Test fun thePenaltyIsGentleAndBounded() {
        assertEquals(0.85, Clickbait.multiplier("Is this the end of the electric car?"), 1e-9)
        // Withheld information counts more than a question mark.
        assertTrue(Clickbait.multiplier("You won't believe what happened") < Clickbait.multiplier("Is it over?"))
        // Never below the floor, however much bait piles up.
        assertEquals(Clickbait.MIN_MULTIPLIER, Clickbait.multiplier("SHOCKING!! YOU WON'T BELIEVE WHAT HAPPENED NEXT?!"), 1e-9)
        for (t in plain + bait) assertTrue(Clickbait.multiplier(t) >= Clickbait.MIN_MULTIPLIER)
    }

    @Test fun acronymsAreNotShouting() {
        assertEquals(0, Clickbait.score("NASA and FIFA sign deal with UEFA"))
        assertTrue(Clickbait.score("BREAKING NEWS THIS CHANGES EVERYTHING") > 0)
    }

    @Test fun curlyApostrophesCount() {
        assertTrue(Clickbait.score("You won\u2019t believe the new Pixel") >= 2)
    }

    @Test fun theRankerPutsAPlainStoryAboveAnEquallyFreshClickbaitOne() {
        val now = 1_767_225_600_000L
        fun item(id: String, title: String) = FeedItem(
            id = id, sourceId = "src", topic = "Tech", title = title, link = "https://example.com/$id",
            publisher = "Outlet $id", publisherSite = null, publishedAt = now - 3_600_000L,
            imageUrl = "https://example.com/$id.jpg", fromGoogleNews = false,
        )
        val ranked = FeedRanker.rank(
            listOf(item("bait", "You won't believe this phone camera"), item("plain", "Pixel 11 review: a better camera at last")),
            emptyMap(), emptySet(), now,
        )
        assertEquals(listOf("plain", "bait"), ranked.map { it.lead.id })
    }
}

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

/**
 * Enhanced Feed: the built-in "Top stories" source (Settings › Your feed › Topics), Google News'
 * own headlines and section feeds in the current [Edition], read from Google's free public RSS.
 * Discover mixes general headlines in with your interests; without them the feed could only
 * explore inside the sources you already chose.
 *
 * Top stories never fill the feed by themselves. Their stories are the exploration pool (feed
 * learning v2: about one card in eight, labelled, [dev.dawnofwar911.enhancedfeed.learning.Exploration])
 * and, when "Top stories card" is on, the headlines of the [CARD_MIN]–[CARD_MAX] biggest stories
 * grouped into one card near the top ([CARD_POSITION]). A top story about the same event as one of
 * your own stories joins that card as more coverage. The sources are built from the edition on
 * every refresh, never stored, so they never show in the Topics or Publications lists. Pure
 * Kotlin, unit tested (TopStoriesTest).
 */
object TopStories {
    /** Every Top stories source id starts with this. */
    const val PREFIX = "top:"
    const val HEADLINES_ID = "top:headlines"

    /** The topic the headlines count towards (a section's stories count towards its own topic). */
    const val TOPIC = "Top stories"
    const val TITLE = "Top stories"

    /** The Top stories card holds this many headlines, or isn't shown. */
    const val CARD_MIN = 3
    const val CARD_MAX = 5

    /** Where the Top stories card goes: after the first two cards. */
    const val CARD_POSITION = 2

    /**
     * Google News sections, each with the topic its stories count towards, named like the feed's
     * own topics where there is one (Technology, Science, World news, Film & TV), so the learning
     * shares what it knows.
     */
    enum class Section(val code: String, val topic: String) {
        WORLD("WORLD", "World news"),
        BUSINESS("BUSINESS", "Business"),
        TECHNOLOGY("TECHNOLOGY", "Technology"),
        SCIENCE("SCIENCE", "Science"),
        ENTERTAINMENT("ENTERTAINMENT", FeedDefaults.FILM_TV),
        SPORTS("SPORTS", "Sport"),
        HEALTH("HEALTH", "Health"),
    }

    fun isPool(sourceId: String): Boolean = sourceId.startsWith(PREFIX)

    fun headlinesUrl(edition: Edition): String = "https://news.google.com/rss?${edition.googleNewsParams}"

    fun sectionUrl(section: Section, edition: Edition): String =
        "https://news.google.com/rss/headlines/section/topic/${section.code}?${edition.googleNewsParams}"

    /** The sources a refresh fetches when Top stories is on: the headlines, then each section. */
    fun sources(edition: Edition): List<FeedSource> =
        listOf(source(HEADLINES_ID, TITLE, headlinesUrl(edition), TOPIC)) +
            Section.entries.map { s -> source(PREFIX + s.code.lowercase(), "$TITLE · ${s.topic}", sectionUrl(s, edition), s.topic) }

    /**
     * Puts the Top stories [card] back after [FeedFreshness] has ordered the rest: at
     * [CARD_POSITION], but never below the "Seen earlier" line (at the top when nothing else is new).
     */
    fun place(result: FeedFreshness.Result, card: FeedCluster?): FeedFreshness.Result {
        if (card == null || result.items.isEmpty()) return result
        val at = CARD_POSITION.coerceAtMost(result.freshCount)
        return result.copy(items = result.items.toMutableList().apply { add(at, card) })
    }

    private fun source(id: String, title: String, url: String, topic: String) = FeedSource(
        id = id,
        kind = FeedSource.Kind.GOOGLE_NEWS,
        title = title,
        url = url,
        topic = topic,
        enabled = true,
        builtIn = true,
        siteUrl = "https://news.google.com",
    )
}

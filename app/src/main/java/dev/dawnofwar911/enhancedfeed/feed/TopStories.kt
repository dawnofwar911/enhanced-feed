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

import dev.dawnofwar911.enhancedfeed.learning.LearningMaturity
import kotlin.math.roundToInt

/**
 * Enhanced Feed: the built-in "Top stories" source (Settings › Your feed › Topics), Google News'
 * own headlines and section feeds in the current [Edition], read from Google's free public RSS.
 * Discover mixes general headlines in with your interests; without them the feed could only
 * explore inside the sources you already chose.
 *
 * Top stories never fill the feed by themselves. Their stories are the exploration pool (feed
 * learning v2: about one card in five to seven, labelled, [dev.dawnofwar911.enhancedfeed.learning.Exploration])
 * and, when "Top stories card" is on, the headlines of the [CARD_MIN]–[CARD_MAX] biggest stories
 * grouped into one card near the top ([CARD_POSITION]). Generic news gives way as the feed learns
 * you ([LearningMaturity]) but never goes: left on automatic ([CardChoice.AUTO]), the card is full
 * while the feed is cold, then shorter and lower, and stays as a compact [CARD_MIN]-headline card at
 * [AUTO_LAST_POSITION] once it is mature ([cardPlan]); top stories in the feed count for less
 * ([genericWeight]) unless they match what you read, but keep at least one card in [FEED_EVERY]
 * ([FeedRanker]). A story in the card never also shows as a feed card ([StoryDedupe]). A top story
 * about the same event as one of your own stories joins that card as more coverage. The sources are
 * built from the edition on every refresh, never stored, so they never show in the Topics or
 * Publications lists. Pure Kotlin, unit tested (TopStoriesTest).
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

    /** Headlines the card keeps in reserve ([FeedCluster.spares]) in case one is already a feed card. */
    const val CARD_SPARE = 1

    /** Where the Top stories card goes: after the first two cards. */
    const val CARD_POSITION = 2

    /** On automatic, the card moves down to here as the feed learns you, and stays there. */
    const val AUTO_LAST_POSITION = 6

    /**
     * With Top stories in your feed on, at least one card in this many is a top story, however
     * well the feed knows you, so the feed is never purely personal ([FeedRanker]).
     */
    const val FEED_EVERY = 10

    /** On automatic, top stories in the feed that match nothing you read count this much once the feed is mature. */
    const val GENERIC_FLOOR = 0.3

    /**
     * Settings › Your feed › Topics › Top stories card ("top_stories_card_choice"): [AUTO] (the
     * default) follows the learning ([cardPlan]); [ON] and [OFF] are your own choice, which always wins.
     */
    enum class CardChoice(val key: String) {
        AUTO("auto"),
        ON("on"),
        OFF("off"),
        ;

        companion object {
            fun fromKey(key: String?): CardChoice? = entries.firstOrNull { it.key == key }

            /**
             * The choice for an install from before it existed, from the old on/off switch: on was
             * mostly the default for new installs, so it becomes [AUTO]; off (the default for older
             * installs, or switched off) stays [OFF]; none: [AUTO].
             */
            fun migrate(oldSwitch: Boolean?): CardChoice = if (oldSwitch == false) OFF else AUTO
        }
    }

    /** What the Top stories card does now: shown or not, how many headlines, where. */
    data class CardPlan(val show: Boolean, val headlines: Int, val position: Int)

    /**
     * The card for [choice] at [maturityProgress] (0 cold … 1 mature, [LearningMaturity.Reading.progress]).
     * [CardChoice.ON]: full, at [CARD_POSITION]. [CardChoice.AUTO]: [CARD_MAX] headlines at
     * [CARD_POSITION] when cold, down to [CARD_MIN] at [AUTO_LAST_POSITION] as it grows, and kept
     * there once mature (since January 2027 automatic never hides the card; only [CardChoice.OFF] does).
     */
    fun cardPlan(choice: CardChoice, maturityProgress: Double): CardPlan = when (choice) {
        CardChoice.ON -> CardPlan(true, CARD_MAX, CARD_POSITION)
        CardChoice.OFF -> CardPlan(false, 0, CARD_POSITION)
        CardChoice.AUTO -> {
            val t = maturityProgress.coerceIn(0.0, 1.0)
            CardPlan(
                show = true,
                headlines = (CARD_MAX - t * (CARD_MAX - CARD_MIN)).roundToInt().coerceIn(CARD_MIN, CARD_MAX),
                position = (CARD_POSITION + t * (AUTO_LAST_POSITION - CARD_POSITION)).roundToInt(),
            )
        }
    }

    /**
     * What a card made only of top stories is multiplied by in the feed when it matches nothing you
     * read: 1 when cold, down to [GENERIC_FLOOR] once mature.
     */
    fun genericWeight(maturityProgress: Double): Double = 1.0 - (1.0 - GENERIC_FLOOR) * maturityProgress.coerceIn(0.0, 1.0)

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
     * Puts the Top stories [card] back after [FeedFreshness] has ordered the rest: at [position]
     * ([cardPlan]), but never below the "Seen earlier" line (at the top when nothing else is new).
     */
    fun place(result: FeedFreshness.Result, card: FeedCluster?, position: Int = CARD_POSITION): FeedFreshness.Result {
        if (card == null || result.items.isEmpty()) return result
        val at = position.coerceAtLeast(0).coerceAtMost(result.freshCount)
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

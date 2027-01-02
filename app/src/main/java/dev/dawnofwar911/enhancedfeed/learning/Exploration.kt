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

import java.util.Random

/**
 * Exploration, the anti filter bubble (docs/LEARNING.md, "Exploration"): cards smattered through the
 * feed that reach beyond what you already read. About one card in [WARM_GAP] while the feed is
 * cold, spreading to one in [MATURE_GAP] as it learns you ([LearningMaturity]), at positions that
 * vary ([slots]: gaps of a few cards either side of the average, changing every day), never two
 * next to each other, never among the first [FIRST_MIN] cards.
 *
 * Two kinds, taking turns ([wantsAdjacent]): about two in three are **adjacent**, stories about
 * something related to what you read (a name that keeps appearing next to one you follow,
 * [RelatedGraph], or a story the related-topic hunt fetched); one in three is **new for you**, a
 * good recent story from a topic you have no opinion on yet ([InterestModel.unexplored]). Topics
 * (for new) and the interests they relate to (for adjacent) take turns, starting from one that
 * changes every day ([rotation]). The ranker still applies its diversity rules (entity cap, no
 * three in a row of one topic) to the card it places.
 */
object Exploration {
    /** The average gap between exploring cards while the feed is cold. */
    const val WARM_GAP = 5.0

    /** ...and once it is mature (between 1 in 6 and 1 in 7). */
    const val MATURE_GAP = 6.5

    /** Gaps vary this much either side of the average (and are never below [MIN_GAP]). */
    private const val SPREAD = 1.5

    /** At least this many cards apart: two exploring cards are never adjacent. */
    const val MIN_GAP = 3

    /** The first exploring card comes at index [FIRST_MIN] to [FIRST_MIN] + 2 (the 4th to 6th card). */
    const val FIRST_MIN = 3

    /** Slots are laid out this far down the feed. */
    const val MAX_POSITION = 150

    /** A feed shorter than this has no room for exploring. */
    const val MIN_CARDS = 12

    /** Explored stories are at most this old. */
    const val MAX_AGE_MS = 24L * 60 * 60_000L

    /** Of every [ADJACENT_OF] exploring cards, [ADJACENT_OF] − 1 prefer adjacent candidates. */
    const val ADJACENT_OF = 3

    /** The average gap for a feed at [maturityProgress] (0 cold … 1 mature, [LearningMaturity.Reading.progress]). */
    fun meanGap(maturityProgress: Double): Double = WARM_GAP + (MATURE_GAP - WARM_GAP) * maturityProgress.coerceIn(0.0, 1.0)

    /**
     * Where exploring cards go (0-based positions), for a feed at [maturityProgress], laid out from
     * [seed] (the day, so positions hold steady through the day's re-ranks and change tomorrow).
     */
    fun slots(maturityProgress: Double, seed: Int, until: Int = MAX_POSITION): List<Int> {
        val random = Random(seed.toLong() * 0x9E3779B1L + 17L)
        val mean = meanGap(maturityProgress)
        val out = ArrayList<Int>()
        var at = FIRST_MIN + random.nextInt(3)
        while (at < until) {
            out += at
            val gap = Math.round(mean - SPREAD + random.nextDouble() * 2 * SPREAD).toInt().coerceAtLeast(MIN_GAP)
            at += gap
        }
        return out
    }

    /** Whether the [ordinal]th exploring card (0-based) prefers an adjacent candidate: two in three. */
    fun wantsAdjacent(ordinal: Int): Boolean = ordinal % ADJACENT_OF != ADJACENT_OF - 1

    /** Changes once a day, so exploration starts from a different topic each day. */
    fun rotation(now: Long): Int = Math.floorDiv(now, InterestModel.DAY_MS).toInt()

    /**
     * The candidate for one slot: [candidates] best first; the first topic in today's order that
     * hasn't been explored yet in this feed ([usedTopics], lowercase), its best candidate.
     */
    fun <T> pick(candidates: List<T>, topicOf: (T) -> String, usedTopics: Set<String>, rotation: Int): T? {
        if (candidates.isEmpty()) return null
        val topics = candidates.map { topicOf(it).trim().lowercase() }.distinct().sorted()
        val start = Math.floorMod(rotation, topics.size)
        val order = topics.indices.map { topics[(start + it) % topics.size] }
        val topic = order.firstOrNull { it !in usedTopics } ?: order.first()
        return candidates.first { topicOf(it).trim().lowercase() == topic }
    }
}

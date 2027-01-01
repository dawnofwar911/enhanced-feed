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

/**
 * Exploration, the anti filter bubble: about one card in [EVERY] (the 8th, 16th, 24th ...; the 5th,
 * 10th, 15th ... during the first [WARM_UP_MS] of a new install or after Reset, [WARM_UP_EVERY], so a
 * feed that knows nothing yet samples widely) is a good
 * story from outside your current interests ([InterestModel.unexplored]): recent, with a picture, and
 * the best such story of its topic. Topics take turns: each slot takes a topic not explored yet in
 * this feed, starting from one that changes every day ([rotation]). The ranker still applies its
 * diversity rules (entity cap, no three in a row of one topic) to the card it places.
 */
object Exploration {
    const val EVERY = 8

    /** While the learning is new ([WARM_UP_MS] since it started), every this many cards explores. */
    const val WARM_UP_EVERY = 5

    /** How long the warm-up lasts: 7 days from a new install or Reset all learning. */
    const val WARM_UP_MS = 7 * InterestModel.DAY_MS

    /**
     * How often exploration comes for learning that started at [since] (0: before warm-ups existed,
     * so never in warm-up).
     */
    fun every(since: Long, now: Long): Int =
        if (since > 0L && now - since in 0L until WARM_UP_MS) WARM_UP_EVERY else EVERY

    /** A feed shorter than this has no room for exploring. */
    const val MIN_CARDS = 12

    /** Explored stories are at most this old. */
    const val MAX_AGE_MS = 24L * 60 * 60_000L

    fun isSlot(position: Int, every: Int = EVERY): Boolean = position % every == every - 1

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

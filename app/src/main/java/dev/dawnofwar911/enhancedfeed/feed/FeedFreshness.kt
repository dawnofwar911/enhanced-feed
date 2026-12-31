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
 * Enhanced Feed: refreshes that bring fresh stories, like Google Discover. Pure Kotlin, unit tested
 * (FeedFreshnessTest).
 *
 * [FeedRanker] orders stories by recency × interest only, so before this a refresh re-ranked much
 * the same set and the same cards came back at the top. Now, applied to the ranker's order with the
 * [SeenStories] as they were when the view began (a refresh, or the feed opening after a long time
 * away; never while you look at it, so cards don't jump as you see them):
 * - cards you have never seen come first, in the ranker's order;
 * - cards you have seen but not opened follow, below a "Seen earlier" divider, fewest impressions
 *   first, at most [seenTail] of them (a few still-relevant cards, more when there is little new);
 *   after [DROP_AFTER] impressions a card leaves the feed;
 * - cards you opened leave the feed;
 * - a seen or opened card comes back as new when [UPDATE_STORIES] or more stories you have never
 *   seen joined it since (a major update to the event);
 * - when that would leave fewer than [MIN_CARDS] cards, cards seen [DROP_AFTER] times or more fill
 *   in at the end, so the feed is never empty for lack of news (opened ones stay out).
 */
object FeedFreshness {
    /** A seen, unopened card leaves the feed after this many impressions (feed sessions). */
    const val DROP_AFTER = 3

    /** New stories (never seen, published since you last saw the card) that make it news again. */
    const val UPDATE_STORIES = 2

    /** The fewest seen cards kept below the new ones. */
    const val SEEN_TAIL_MIN = 10

    /** Seen cards fill the feed up to this many cards when there is little new. */
    const val MIN_CARDS = 30

    enum class Kind { NEW, UPDATED, SEEN, WORN, OPENED }

    /** What the feed shows: [items] in order, and which of them are below the divider ([seenIds]). */
    data class Result(val items: List<FeedCluster>, val seenIds: Set<String>) {
        /** Cards above the divider (never seen, or seen but updated). */
        val freshCount: Int get() = items.size - seenIds.size
    }

    /** How [card] stands against [seen]. */
    fun classify(card: FeedCluster, seen: SeenStories): Kind {
        val items = card.items
        val known = items.mapNotNull { seen[it.id] }
        if (known.isEmpty()) return Kind.NEW
        val lastActive = known.maxOf { it.lastSeenAt }
        val joined = items.count { seen[it.id] == null && it.publishedAt > lastActive }
        if (joined >= UPDATE_STORIES) return Kind.UPDATED
        if (known.any { it.openedAt > 0L }) return Kind.OPENED
        return if (known.maxOf { it.impressions } >= DROP_AFTER) Kind.WORN else Kind.SEEN
    }

    /** How many seen cards stay below [fresh] new ones. */
    fun seenTail(fresh: Int): Int = (MIN_CARDS - fresh).coerceAtLeast(SEEN_TAIL_MIN)

    /** [ranked] (the ranker's order) as the feed shows it after a refresh; see the class doc. */
    fun order(ranked: List<FeedCluster>, seen: SeenStories): Result {
        if (seen.entries.isEmpty()) return Result(ranked, emptySet())
        val fresh = ArrayList<FeedCluster>()
        val seenCards = ArrayList<Pair<FeedCluster, Int>>()
        val worn = ArrayList<FeedCluster>()
        for (card in ranked) {
            when (classify(card, seen)) {
                Kind.NEW, Kind.UPDATED -> fresh += card
                Kind.SEEN -> seenCards += card to card.items.maxOf { seen[it.id]?.impressions ?: 0 }
                Kind.WORN -> worn += card
                Kind.OPENED -> Unit
            }
        }
        // Stable: among cards seen as often, the ranker's order.
        val tail = seenCards.sortedBy { it.second }.map { it.first }.take(seenTail(fresh.size)).toMutableList()
        val short = MIN_CARDS - fresh.size - tail.size
        if (short > 0) tail += worn.take(short)
        return Result(fresh + tail, tail.mapTo(LinkedHashSet()) { it.id })
    }
}

/** Where the feed draws its "Seen earlier" / "You're all caught up" line ([FeedFreshness]). */
object SeenDivider {
    /**
     * The index of the first card of [cards] in [seenIds] (the line goes above it): 0 means nothing
     * is new (the "You're all caught up" line at the top), null that there is no line.
     */
    fun at(cards: List<FeedCluster>, seenIds: Set<String>): Int? {
        if (seenIds.isEmpty()) return null
        val i = cards.indexOfFirst { it.id in seenIds }
        return if (i < 0) null else i
    }

    /** List rows the line adds above the card at [index] (0 or 1), to restore a scroll position. */
    fun rowsBefore(cards: List<FeedCluster>, seenIds: Set<String>, index: Int): Int {
        val split = at(cards, seenIds) ?: return 0
        return if (index >= split) 1 else 0
    }
}

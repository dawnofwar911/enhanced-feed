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
 * Enhanced Feed: the "↑ New stories" pill, Discover style. Pure Kotlin, unit tested
 * (PendingStoriesTest).
 *
 * The pill means a refresh fetched stories the feed did not have before. It used to show whenever a
 * re-rank of a held list contained a card the list didn't, but a re-rank of the *same* stories (a
 * learning nudge from scrolling past cards, a hide, a background refresh that brought back the same
 * set) churns which cards make the ranker's 150-card cut, so old stories counted as new; and tapping
 * it showed the ranker's order, where the top was unchanged. Now:
 * - only stories new to the feed count ([newStories]: not in the previous fetch by id, nor the same
 *   headline from the same outlet under another link);
 * - the pill shows only while the held-back ranking leads a card with one of them that the list
 *   doesn't show ([hasFresh]);
 * - tapping it puts those cards at the top, in the ranker's order among themselves, then the rest in
 *   the ranker's order ([apply]), and their ids are returned for a brief highlight.
 *
 * Like Discover, the pill is only for a list scrolled down into the stories. At (or within a few dp
 * of) the top ([nearTop]), new stories just appear in place: the cards led by them go in above what
 * the list shows, which keeps its own order ([toInsert], [arrival]). Scrolling back to the top while
 * the pill shows does the same and takes the pill away.
 */
object PendingStories {

    /** What a tap on the pill shows: the list, and the cards that are new (for the highlight). */
    data class Applied(val items: List<FeedCluster>, val freshIds: Set<String>)

    /**
     * The ids of [fetched] stories the feed didn't have in [previous]. An empty [previous] (the first
     * load) has nothing to compare against, so nothing counts as new.
     */
    fun newStories(previous: List<FeedItem>, fetched: List<FeedItem>): Set<String> {
        if (previous.isEmpty()) return emptySet()
        val ids = previous.mapTo(HashSet()) { it.id }
        val headlines = previous.mapTo(HashSet()) { headline(it) }
        return fetched.asSequence()
            .filter { it.id !in ids && headline(it) !in headlines }
            .mapTo(LinkedHashSet()) { it.id }
    }

    /** The cards of [ranked] led by a new story ([newIds]). */
    fun freshCards(ranked: List<FeedCluster>, newIds: Set<String>): List<FeedCluster> =
        if (newIds.isEmpty()) emptyList() else ranked.filter { it.lead.id in newIds }

    /**
     * Whether the pill should show: [ranked] has a card led by a new story, and none of that card's
     * stories is already among [shown] (the cards on screen).
     */
    fun hasFresh(ranked: List<FeedCluster>, newIds: Set<String>, shown: List<FeedCluster>): Boolean {
        val fresh = freshCards(ranked, newIds)
        if (fresh.isEmpty()) return false
        val shownStories = shown.flatMapTo(HashSet()) { c -> c.items.map { it.id } }
        return fresh.any { c -> c.items.none { it.id in shownStories } }
    }

    /** The list after a tap on the pill: new cards first (ranked among themselves), then the rest as ranked. */
    fun apply(ranked: List<FeedCluster>, newIds: Set<String>): Applied {
        val fresh = freshCards(ranked, newIds)
        if (fresh.isEmpty()) return Applied(ranked, emptySet())
        val freshIds = fresh.mapTo(LinkedHashSet()) { it.id }
        return Applied(fresh + ranked.filter { it.id !in freshIds }, freshIds)
    }

    /** What a held list does with a re-ranking ([arrival]). */
    enum class Arrival {
        /** Nothing new to show: keep the list as it is. */
        NONE,
        /** At the top: the new cards go in above the list, in place, with no pill. */
        IN_PLACE,
        /** Scrolled down: the new cards wait behind the "New stories" pill. */
        PILL,
    }

    /**
     * Whether the list counts as at the top: its first row (the header) is the first visible item and
     * it is scrolled by at most [thresholdPx].
     */
    fun nearTop(firstVisibleIndex: Int, firstVisibleOffset: Int, thresholdPx: Int): Boolean =
        firstVisibleIndex == 0 && firstVisibleOffset <= thresholdPx

    /** What a held list does: [hasFresh] from [hasFresh], [atTop] from [nearTop]. */
    fun arrival(hasFresh: Boolean, atTop: Boolean): Arrival = when {
        !hasFresh -> Arrival.NONE
        atTop -> Arrival.IN_PLACE
        else -> Arrival.PILL
    }

    /**
     * The cards to put above [shown] when new stories appear in place: those of [ranked] led by a
     * new story ([newIds]) with none of their stories already on screen, in the ranker's order.
     */
    fun toInsert(ranked: List<FeedCluster>, newIds: Set<String>, shown: List<FeedCluster>): List<FeedCluster> {
        val fresh = freshCards(ranked, newIds)
        if (fresh.isEmpty()) return emptyList()
        val shownStories = shown.flatMapTo(HashSet()) { c -> c.items.map { it.id } }
        val shownIds = shown.mapTo(HashSet()) { it.id }
        return fresh.filter { c -> c.id !in shownIds && c.items.none { it.id in shownStories } }
    }

    /** The same headline from the same outlet, whatever the link. */
    private fun headline(item: FeedItem): String =
        item.publisher.lowercase() + "|" + item.title.lowercase().filter { it.isLetterOrDigit() }
}
